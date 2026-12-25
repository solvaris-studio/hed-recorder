package app.hed.text

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** The way to a place that keeps a backup, against real servers on this computer. The keys are made here, for this run only. */
class DoorTest {
    private lateinit var dir: File
    private val servers = mutableListOf<HttpsServer>()
    private val got = java.util.Collections.synchronizedList(mutableListOf<String>())
    private lateinit var mine: Id

    /** A server's own certificate. */
    private inner class Id(name: String, vararg more: String) {
        private val pass = "test-only".toCharArray()
        private val keys: KeyStore
        init {
            val store = File(dir, "$name.p12")
            val made = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=$name", "-ext", "san=dns:localhost,dns:box.example",
                "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "test-only", *more,
            ).redirectErrorStream(true).start()
            made.inputStream.readBytes()
            assertEquals(0, made.waitFor())
            keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, pass) } }
        }
        val secure: SSLContext = SSLContext.getInstance("TLS").apply { init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, pass) }.keyManagers, null, null) }
        val print = MessageDigest.getInstance("SHA-256").digest(keys.getCertificate("t").encoded).joinToString("") { "%02x".format(it) }
        val trust = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("t", keys.getCertificate("t")) }
            .let { k -> TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(k) }.trustManagers.filterIsInstance<X509TrustManager>().single() }
    }

    private fun serve(id: Id = mine, answer: (String, ByteArray) -> Reply = { _, _ -> Reply(200, byteArrayOf()) }): Int {
        val s = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.httpsConfigurator = HttpsConfigurator(id.secure)
        s.createContext("/") { x ->
            val body = x.requestBody.readBytes()
            got += "${x.requestMethod} ${x.requestURI.rawPath}"
            val r = answer("${x.requestMethod} ${x.requestURI.rawPath}", body)
            r.headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
            x.sendResponseHeaders(r.code, if (r.body.isEmpty()) -1 else r.body.size.toLong())
            runCatching { x.responseBody.use { it.write(r.body) } }
            x.close()
        }
        s.start()
        servers += s
        return s.address.port
    }

    /** As if this computer were somewhere on the internet. */
    private fun door(site: Site, trust: X509TrustManager? = mine.trust, still: Long = 5_000, nearby: Boolean = true) =
        Door(site, { nearby }, { Where.OUT }, { listOf(InetAddress.getByName("127.0.0.1")) }, trust, still)

    @Before fun start() {
        dir = Files.createTempDirectory("hed").toFile()
        mine = Id("box")
    }

    @After fun stop() {
        servers.forEach { it.stop(0) }
        dir.deleteRecursively()
    }

    @Test fun `every kind of request goes through as it was written`() {
        val seen = mutableListOf<ByteArray>()
        val port = serve { _, b -> seen += b; Reply(207, "<a/>".toByteArray(), mapOf("DAV" to "1")) }
        val d = door(Site.of("https://box.example:$port/dav")!!)
        val r = d(Ask("PROPFIND", "https://box.example:$port/dav/a", mapOf("Depth" to "1"), "<x/>".toByteArray()))
        assertEquals(207, r.code)
        assertEquals("<a/>", String(r.body))
        assertEquals("1", r.headers["dav"])
        d(Ask("MKCOL", "https://box.example:$port/dav/a/"))
        d(Ask("MOVE", "https://box.example:$port/dav/a/b", mapOf("Destination" to "https://box.example:$port/dav/a/c")))
        d(Ask("PUT", "https://box.example:$port/dav/a/b", body = ByteArray(300_000) { it.toByte() }))
        d(Ask("DELETE", "https://box.example:$port/dav/a/b"))
        assertEquals(listOf("PROPFIND /dav/a", "MKCOL /dav/a/", "MOVE /dav/a/b", "PUT /dav/a/b", "DELETE /dav/a/b"), got)
        assertEquals("<x/>", String(seen[0]))
        assertArrayEquals(ByteArray(300_000) { it.toByte() }, seen[3])
    }

    @Test fun `nobody is sent on to another address`() {
        val other = serve()
        val port = serve { _, _ -> Reply(307, byteArrayOf(), mapOf("Location" to "https://box.example:$other/dav/x")) }
        assertEquals(307, door(Site.of("https://box.example:$port/dav")!!)(Ask("PUT", "https://box.example:$port/dav/x", body = byteArrayOf(1))).code)
        assertEquals(listOf("PUT /dav/x"), got)
    }

    @Test fun `only what is under the approved address`() {
        val port = serve()
        val site = Site.of("https://box.example:$port/dav/me/")!!
        val d = door(site)
        d(Ask("GET", "https://box.example:$port/dav/me/a%20b"))
        got.clear()
        val bad = listOf(
            "http://box.example:$port/dav/me/a", "https://box.example:$port/dav/other", "https://box.example:$port/dav/meme", "https://box.example:$port/", "https://box.example/dav/me/a", "https://evil.example:$port/dav/me/a",
            "https://box.example:$port@evil.example/dav/me/a", "https://a:b@box.example:$port/dav/me/a", "https://box.example:$port/dav/me/../other", "https://box.example:$port/dav/me/%2e%2e/other", "https://box.example:$port/dav/me/..%2fother", "https://box.example:$port/dav/me/a%5c..%5cb", "x", "",
        )
        for (u in bad) {
            assertThrows(u, Gate.Blocked::class.java) { d(Ask("GET", u)) }
            assertThrows(u, Gate.Blocked::class.java) { d(Ask("MOVE", "https://box.example:$port/dav/me/a", mapOf("destination" to u))) }
        }
        assertThrows(Gate.Blocked::class.java) { d(Ask("GET", site.base, mapOf("X" to "א"))) }
        assertTrue(got.isEmpty())
    }

    @Test fun `what counts as an address`() {
        assertEquals("https://cloud.example.com/remote.php/dav/", Site.of(" cloud.example.com/remote.php/dav ")!!.base)
        assertEquals("https://cloud.example.com/", Site.of("HTTPS://Cloud.Example.com")!!.base)
        assertEquals("https://192.168.1.5:5006/dav/", Site.of("https://192.168.1.5:5006/dav/")!!.base)
        for (no in listOf("", " ", "http://example.com", "ftp://example.com", "https://", "https://me:pw@example.com", "https://me@example.com", "https://example.com/?a=1", "https://example.com/#a", "https://example.com:99999", "https://example.com/a%2f..%2fb", "https://exa mple.com", "https://example.com/" + "a".repeat(1000))) assertNull(no, Site.of(no))
        val print = "ab".repeat(32)
        assertEquals(print, Site.of("example.com", print = Site.shown(print))!!.print)
        assertNull(Site.of("example.com", print = "ab"))
        assertFalse(Site.of("https://box.example/dav")!!.toString().contains("box"))
    }

    @Test fun `addresses are sorted by where they are`() {
        fun of(s: String) = where(InetAddress.getByName(s))
        for (a in listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "2001:4860::8888", "64:ff9b::808:808")) assertEquals(a, Where.OUT, of(a))
        for (a in listOf("192.168.1.7", "10.0.2.2", "172.16.0.1", "100.64.0.1", "100.127.255.1", "fd00::1", "::ffff:10.0.0.1", "64:ff9b::a00:1")) assertEquals(a, Where.HOME, of(a))
        for (a in listOf("127.0.0.1", "127.9.9.9", "0.0.0.0", "0.1.2.3", "169.254.1.1", "224.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "ff02::1", "::ffff:127.0.0.1", "::7f00:1", "64:ff9b::7f00:1")) assertEquals(a, Where.NEVER, of(a))
    }

    @Test fun `a name or a number that leads to this phone or into a home is refused`() {
        val port = serve()
        fun at(host: String, a: String, home: Boolean = false) = Door(Site.of("https://$host:$port/", home)!!, resolve = { listOf(InetAddress.getByName(a)) }, trust = mine.trust)(Ask("GET", "https://$host:$port/"))
        assertThrows(Gate.Blocked::class.java) { at("box.example", "127.0.0.1") }
        assertThrows(Gate.Blocked::class.java) { at("box.example", "127.0.0.1", home = true) }
        assertThrows(Gate.Blocked::class.java) { at("127.0.0.1", "127.0.0.1", home = true) }
        assertThrows(Gate.Blocked::class.java) { at("box.example", "169.254.169.254", home = true) }
        assertThrows(Gate.Inside::class.java) { at("box.example", "192.168.1.5") }
        assertThrows(Gate.Inside::class.java) { at("10.0.0.7", "10.0.0.7") }
        assertTrue(got.isEmpty())
    }

    @Test fun `a server at home needs the permission of Android`() {
        val port = serve()
        val site = Site.of("https://box.example:$port/", home = true)!!
        assertThrows(Gate.NotAllowed::class.java) { door(site, nearby = false)(Ask("GET", site.base)) }
        assertEquals(200, door(site)(Ask("GET", site.base)).code)
        assertEquals(1, got.size)
    }

    @Test fun `a certificate that nobody vouches for is shown and never accepted silently`() {
        val port = serve()
        val site = Site.of("https://box.example:$port/")!!
        assertFalse(assertThrows(Gate.Untrusted::class.java) { door(site, trust = null)(Ask("GET", site.base)) }.clock)
        assertEquals(mine.print, door(site, trust = null).print())
        assertThrows(Gate.Untrusted::class.java) { door(Site.of(site.base, print = "ab".repeat(32))!!)(Ask("GET", site.base)) }
        assertTrue("until it was approved the server gets nothing", got.isEmpty())
        assertEquals(200, door(Site.of(site.base, print = mine.print)!!, trust = null)(Ask("GET", site.base)).code)
        // The name in it is not the name of the server.
        val named = Site.of("https://other.example:$port/")!!
        assertThrows(Gate.Untrusted::class.java) { door(named)(Ask("GET", named.base)) }
        assertEquals(1, got.size)
    }

    @Test fun `a certificate from the future means that the clock is wrong`() {
        val port = serve(Id("later", "-startdate", "+10d"))
        val site = Site.of("https://box.example:$port/")!!
        val dated = object : X509TrustManager {
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = chain[0].checkValidity()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        assertTrue(assertThrows(Gate.Untrusted::class.java) { door(site, dated)(Ask("GET", site.base)) }.clock)
    }

    @Test fun `an answer that is too long is not read`() {
        val port = serve { _, _ -> Reply(200, ByteArray(200_000)) }
        val site = Site.of("https://box.example:$port/")!!
        assertEquals(200_000, door(site)(Ask("GET", site.base, most = 200_000)).body.size)
        assertThrows(IOException::class.java) { door(site)(Ask("GET", site.base, most = 199_999)) }
    }

    /** Agrees to everything, and then takes nothing. */
    private fun deaf(what: (Int) -> Unit) {
        val s = mine.secure.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val open = mutableListOf<SSLSocket>()
        val t = Thread { runCatching { while (true) (s.accept() as SSLSocket).let { open += it; it.receiveBufferSize = 4096; it.startHandshake() } } }.apply { start() }
        try { what(s.localPort) } finally { s.close(); open.forEach { runCatching { it.close() } }; t.join(5_000) }
    }

    @Test(timeout = 30_000) fun `a server that takes nothing is given up`() = deaf { port ->
        val site = Site.of("https://box.example:$port/")!!
        val e = assertThrows(IOException::class.java) { door(site, still = 700)(Ask("PUT", site.base + "a", body = ByteArray(40 shl 20))) }
        assertFalse(e.toString(), "box" in e.toString() || "127" in e.toString() || e.cause != null)
    }

    @Test(timeout = 30_000) fun `it stops in the middle of sending`() = deaf { port ->
        val site = Site.of("https://box.example:$port/")!!
        val stop = AtomicBoolean()
        Thread { Thread.sleep(500); stop.set(true) }.start()
        val from = System.nanoTime()
        assertThrows(CancellationException::class.java) { door(site, still = 20_000)(Ask("PUT", site.base + "a", body = ByteArray(40 shl 20)), stop::get) }
        assertTrue((System.nanoTime() - from) / 1_000_000 < 5_000)
    }

    @Test fun `the computer at home is known by its fingerprint`() {
        val port = serve { what, _ -> Reply(200, what.toByteArray()) }
        fun at(print: String, where: Where = Where.HOME, nearby: Boolean = true) = Door(Paired(Pairing("PC", listOf("nowhere.example", "127.0.0.1"), port, print, "s".repeat(43))), { nearby }, { where }, { if (it == "127.0.0.1") listOf(InetAddress.getByName(it)) else throw java.net.UnknownHostException() })
        assertEquals("GET /shelf/x", String(at(mine.print)(Ask("GET", "https://${Door.HOME}:$port/shelf/x")).body))
        assertThrows(IOException::class.java) { at("ab".repeat(32))(Ask("GET", "https://${Door.HOME}:$port/shelf/x")) }
        assertThrows(IOException::class.java) { at(mine.print, Where.OUT)(Ask("GET", "https://${Door.HOME}:$port/shelf/x")) }
        assertThrows(Gate.NotAllowed::class.java) { at(mine.print, nearby = false)(Ask("GET", "https://${Door.HOME}:$port/shelf/x")) }
        assertEquals(1, got.size)
    }

    /** What the transcript and the summary use to reach the computer at home. */
    @Test fun `another certificate is told apart from no answer`() {
        val port = serve()
        fun open(print: String) = (URL("https://127.0.0.1:$port/").openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
            sslSocketFactory = Door.secure(Door.only(print), "TLSv1.3")
            setHostnameVerifier { _, _ -> true }
        }
        assertEquals(200, open(mine.print).responseCode)
        assertTrue(Door.mismatch(assertThrows(IOException::class.java) { open("ab".repeat(32)).connect() }))
        assertFalse(Door.mismatch(ConnectException()))
    }
}
