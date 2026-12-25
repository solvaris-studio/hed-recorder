package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import app.hed.text.To
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private val HERE: InetAddress = InetAddress.getByName("127.0.0.1")

/** rclone on this computer, with a certificate that is made for one test. [files]: what it shows. Whoever has no rclone skips the test. */
class Rclone(speaks: String, files: File, tmp: File, vararg more: String) : AutoCloseable {
    val port = ServerSocket(0, 1, HERE).use { it.localPort }
    /** The fingerprint of its certificate. */
    val print: String
    private val said = StringBuffer()
    private val process: Process

    init {
        val exe = System.getProperty("hed.rclone")
        assumeNotNull(exe)
        val store = File(tmp, "$port.p12")
        val made = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=box", "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "test-only").redirectErrorStream(true).start()
        made.inputStream.readBytes()
        assertEquals(0, made.waitFor())
        val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "test-only".toCharArray()) } }
        fun file(what: String, b: ByteArray) = File(tmp, "$port $what").apply { writeText("-----BEGIN $what-----\n${Base64.getMimeEncoder().encodeToString(b)}\n-----END $what-----\n") }.path
        val cert = keys.getCertificate("t").encoded
        print = Vault.sha(cert)
        // Without the settings of whoever uses this computer.
        val none = File(tmp, "$port.conf").apply { writeText("") }.path
        process = ProcessBuilder(
            exe, "serve", speaks, files.path, "--addr", "127.0.0.1:$port", "--config", none, "--cache-dir", File(tmp, "cache").path, "--dir-cache-time", "0",
            "--cert", file("CERTIFICATE", cert), "--key", file("PRIVATE KEY", keys.getKey("t", "test-only".toCharArray()).encoded), *more,
        ).apply { environment().keys.removeAll { it.startsWith("RCLONE_") } }.redirectErrorStream(true).start()
        thread(isDaemon = true) { try { process.inputStream.bufferedReader().forEachLine { said.append(it).append('\n') } } catch (_: IOException) { } }
        Runtime.getRuntime().addShutdownHook(Thread { process.destroyForcibly() })
        val end = System.nanoTime() + 20_000_000_000
        while (true) {
            try { Socket(HERE, port).close(); break } catch (e: IOException) { if (!process.isAlive || System.nanoTime() > end) { close(); throw IOException("$said", e) } }
            Thread.sleep(50)
        }
    }

    override fun close() {
        process.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
    }
}

/** The wire between the phone and a server. */
class Wire(private val to: Int) : AutoCloseable {
    /** After so many bytes from the phone it is cut, and the next connection works again. */
    @Volatile var every = Long.MAX_VALUE
    /** Nothing gets through any more. */
    @Volatile var down = false
        set(value) { field = value; if (value) cut() }
    /** After so many bytes from the phone the rest is never taken, and nobody says so. */
    @Volatile var stuck = Long.MAX_VALUE
    @Volatile var cuts = 0
    private var since = 0L
    private val listen = ServerSocket(0, 50, HERE)
    private val open = Collections.synchronizedList(ArrayList<Socket>())
    val port get() = listen.localPort

    init {
        thread(isDaemon = true) {
            while (true) {
                val a = try { listen.accept() } catch (_: IOException) { break }
                if (down) { a.close(); continue }
                val b = Socket(HERE, to)
                open += a
                open += b
                pass(a, b, true)
                pass(b, a, false)
            }
        }
    }

    private fun pass(from: Socket, into: Socket, up: Boolean) = thread(isDaemon = true) {
        val b = ByteArray(8192)
        try {
            while (true) {
                val n = from.getInputStream().read(b)
                if (n < 0) break
                if (up) synchronized(this) { since += n }
                while (up && since > stuck && !from.isClosed) Thread.sleep(20)
                if (up && since > every) { synchronized(this) { since = 0 }; cuts++; cut(); break }
                into.getOutputStream().write(b, 0, n)
            }
        } catch (_: IOException) { }
        from.close()
        into.close()
    }

    private fun cut() = synchronized(open) { open.forEach(Socket::close); open.clear() }
    override fun close() { listen.close(); cut() }
}

/** The door of the gate as the app has it, except that every name leads to this computer. It belongs to another module, which shows it only to its own code. */
fun door(to: To, still: Long = 20_000, cancelled: () -> Boolean = { false }): (Ask) -> Reply {
    val out = Class.forName("app.hed.text.Where").enumConstants.first { "$it" == "OUT" }
    val nearby: () -> Boolean = { true }
    val where: (InetAddress) -> Any = { out }
    val resolve: (String) -> List<InetAddress> = { listOf(HERE) }
    val door = Class.forName("app.hed.text.Door").constructors.first { it.parameterCount == 7 }.newInstance(to, nearby, where, resolve, null, still, 60_000L)
    val send = door.javaClass.methods.first { it.name == "invoke" && it.parameterCount == 2 }
    return { ask -> try { send(door, ask, cancelled) as Reply } catch (e: InvocationTargetException) { throw e.targetException } }
}
