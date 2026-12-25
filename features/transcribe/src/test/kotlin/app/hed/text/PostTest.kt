package app.hed.text

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManagerFactory

/** What a rule sends, against a real server on this computer. The key is made here, for this run only. */
class PostTest {
    private lateinit var dir: File
    private lateinit var server: HttpsServer
    private lateinit var secure: SSLContext
    private val got = mutableListOf<Pair<String, String>>()

    @Before fun start() {
        dir = Files.createTempDirectory("hed").toFile()
        val store = File(dir, "k.p12")
        val made = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=localhost", "-ext", "san=dns:localhost",
            "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "test-only",
        ).redirectErrorStream(true).start()
        made.inputStream.readBytes()
        assertEquals(0, made.waitFor())
        val pass = "test-only".toCharArray()
        val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, pass) } }
        val trusted = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("t", keys.getCertificate("t")) }
        secure = SSLContext.getInstance("TLS").apply {
            init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, pass) }.keyManagers, TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }.trustManagers, null)
        }
        server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(secure)
            createContext("/") { x ->
                got += x.requestURI.path to x.requestBody.readBytes().toString(Charsets.UTF_8)
                if (x.requestURI.path == "/moved") x.responseHeaders.add("Location", "/elsewhere")
                x.sendResponseHeaders(when (x.requestURI.path) { "/ok" -> 204; "/moved" -> 307; else -> 500 }, -1)
                x.close()
            }
            start()
        }
    }

    @After fun stop() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun post(path: String, trust: Boolean = true) = Gate.post("https://localhost:${server.address.port}$path", "{\"a\":\"שלום\"}".toByteArray(), if (trust) secure.socketFactory else null)

    @Test fun `it arrives as it was written`() {
        post("/ok")
        assertEquals(listOf("/ok" to "{\"a\":\"שלום\"}"), got)
    }

    @Test fun `nobody is sent on to another address`() {
        assertThrows(Gate.Refused::class.java) { post("/moved") }
        assertEquals(listOf("/moved"), got.map { it.first })
    }

    @Test fun `an answer that is not yes is a refusal`() {
        assertThrows(Gate.Refused::class.java) { post("/bad") }
    }

    @Test fun `a server that nobody vouches for gets nothing`() {
        assertThrows(SSLException::class.java) { post("/ok", trust = false) }
        assertTrue(got.isEmpty())
    }
}
