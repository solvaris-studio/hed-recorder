package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** What every kind of place has to do. [open] opens the same one again, which remembers nothing of the time before. */
fun contract(open: () -> Place) {
    val place = open().let { first -> { if (first is Shelf) first else open() } }
    val v = "ab".repeat(16)
    val none = "cd".repeat(16)
    fun gone(what: () -> Unit) = try { what(); fail("it should be gone") } catch (_: Vault.Damaged) { }

    assertEquals("nothing is there, and that is no error", emptyList<String>(), place().vaults())
    assertEquals(emptyMap<String, Long>(), place().list(v))
    gone { place().get(v, Backup.HOLDER) }
    assertNull(place().sha(v, Backup.HOLDER))
    place().remove(v, Backup.HOLDER)

    val files = (0 until 30).associate { "${"%024x".format(it)}-p00000-${"%016x".format(it)}" to ByteArray(1000 + it) { b -> (b * it).toByte() } } + (Backup.ABOUT to "{}".toByteArray())
    val p = place()
    files.forEach { (n, b) -> assertEquals("the fingerprint is of what is there", Vault.sha(b), p.put(v, n, b)) }
    assertEquals(listOf(v), place().vaults())
    assertEquals(files.keys, place().list(v).keys)
    place().list(v).forEach { (n, size) -> assertTrue("$n: $size", size < 0 || size == files.getValue(n).size.toLong()) }
    files.forEach { (n, b) -> assertArrayEquals(b, place().get(v, n)) }
    assertEquals("another backup is another folder", emptyMap<String, Long>(), place().list(none))

    // Put twice, it is there once, and the later one counts.
    val again = byteArrayOf(9, 8, 7)
    assertEquals(Vault.sha(again), place().put(v, Backup.ABOUT, again))
    assertArrayEquals(again, place().get(v, Backup.ABOUT))
    assertEquals(Vault.sha(again), place().sha(v, Backup.ABOUT))
    assertEquals(files.size, place().list(v).size)

    place().remove(v, Backup.ABOUT)
    place().remove(v, Backup.ABOUT)
    gone { place().get(v, Backup.ABOUT) }
    assertNull(place().sha(v, Backup.ABOUT))
    assertEquals(files.keys - Backup.ABOUT, place().list(v).keys)
    assertNull(probe(place(), v))
    assertEquals(files.keys - Backup.ABOUT, place().list(v).keys)
}

/** A server on this computer that takes every method, and the way to it instead of the gate. The addresses of a place can be as they are: [ask] sends all of them here. */
class Local(private val answer: (Ask) -> Reply) : AutoCloseable {
    /** Everything that arrived. */
    val got: MutableList<Ask> = java.util.Collections.synchronizedList(mutableListOf())
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val a = Ask(x.requestMethod, x.requestURI.toString(), x.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }, x.requestBody.readBytes())
            got += a
            val r = answer(a)
            r.headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
            x.sendResponseHeaders(r.code, if (r.body.isEmpty() || a.method == "HEAD") -1 else r.body.size.toLong())
            if (r.body.isNotEmpty() && a.method != "HEAD") x.responseBody.write(r.body)
            x.close()
        }
        start()
    }
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

    val ask: (Ask) -> Reply = { a ->
        val u = URI(a.url)
        val to = URI("http://127.0.0.1:${server.address.port}${u.rawPath}${u.rawQuery?.let { "?$it" }.orEmpty()}")
        val r = client.send(HttpRequest.newBuilder(to).method(a.method, HttpRequest.BodyPublishers.ofByteArray(a.body ?: ByteArray(0))).apply { a.headers.forEach { (k, v) -> header(k, v) } }.build(), HttpResponse.BodyHandlers.ofByteArray())
        Reply(r.statusCode(), r.body(), r.headers().map().entries.associate { it.key.lowercase() to it.value.first() })
    }

    override fun close() = server.stop(0)
}
