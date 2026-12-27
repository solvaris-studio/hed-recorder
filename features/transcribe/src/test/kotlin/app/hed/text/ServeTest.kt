package app.hed.text

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread
import kotlin.random.Random

/** The page for a computer, asked by real connections on this computer. The other addresses of it, 127.0.0.2 and on, stand for other computers. */
class ServeTest {
    private class Thing(
        override val name: String, private val sound: ByteArray, override val exact: Boolean = true, override val fits: Boolean = true,
        override val size: Long = sound.size.toLong(), private val how: ((OutputStream, () -> Boolean) -> Unit)? = null,
    ) : Parcel {
        override fun write(out: OutputStream, cancelled: () -> Boolean) = how?.invoke(out, cancelled) ?: out.write(sound)
    }

    private class Taken(val name: String, val changedAt: Long, val length: Long, val bytes: ByteArray)

    private class Box : Shelf {
        @Volatile var all = listOf(Item("a", "First", "1 min"), Item("b", "Second", "2 min"))
        val sounds = ConcurrentHashMap<String, Parcel>(mapOf("a" to Thing("First.m4a", "sound of a".toByteArray()), "b" to Thing("Second.m4a", "sound of b".toByteArray())))
        val calls = CopyOnWriteArrayList<String>()
        val taken = CopyOnWriteArrayList<Taken>()
        @Volatile var left = Long.MAX_VALUE
        @Volatile var taking = { Took.ADDED }
        /** Opens when the file that [taking] holds is there. */
        @Volatile var onTake = CountDownLatch(0)
        override fun items() = all.also { calls += "items" }
        override fun open(id: String) = sounds[id].also { calls += "open" }
        override fun room() = left.also { calls += "room" }
        override fun take(name: String, changedAt: Long, length: Long, body: InputStream): Took {
            calls += "take"
            taken += Taken(name, changedAt, length, body.readBytes())
            return taking()
        }
    }

    private class Answer(val code: Int, val head: Map<String, String>, val body: ByteArray, val whole: Boolean) {
        val text get() = body.toString(Charsets.UTF_8)
    }

    private val words = Words(
        "he", true, "w-title", "w-code", "w-enter", "w-wrong", "w-taken", "w-empty", "w-hidden", "w-cuts", "w-download", "w-zip", "w-upload", "w-sending",
        "w-added", "w-here", "w-silent", "w-unreadable", "w-full", "w-later", "w-stopped", "w-lost", "w-busy",
    )
    private val shelf = Box()
    private val servers = mutableListOf<Serving>()
    private val notes = CopyOnWriteArrayList<Pair<String, Long>>()
    private val told = CopyOnWriteArrayList<Serving.Status>()
    /** How far the clock of the server was pushed ahead. */
    private val later = AtomicLong()

    private fun start(peer: (InetAddress) -> Boolean = { true }, wrap: (Socket) -> Socket = { it }): Serving {
        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        return Serving(
            socket, wrap, "127.0.0.1:${socket.localPort}", shelf, words, peer, { id, bytes, _ -> notes += id to bytes },
            { System.nanoTime() / 1_000_000 + later.get() }, { told += it },
        ).also(servers::add)
    }

    @After fun close() = servers.forEach { it.close() }

    private val Serving.host get() = address.removePrefix("https://")
    private val Serving.port get() = address.substringAfterLast(':').toInt()

    private fun Serving.connect(from: String? = null) = Socket().also {
        if (from != null) it.bind(InetSocketAddress(from, 0))
        it.soTimeout = 10_000
        it.connect(InetSocketAddress("127.0.0.1", port), 5_000)
    }

    private fun Serving.request(method: String, path: String, vararg headers: String, host: String? = this.host) =
        "$method $path HTTP/1.1\r\n" + (if (host == null) "" else "Host: $host\r\n") + headers.joinToString("") { "$it\r\n" } + "\r\n"

    private fun send(to: Socket, head: String, body: ByteArray = ByteArray(0), end: Boolean = false) {
        runCatching {
            to.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
            if (end) to.shutdownOutput()
        }
    }

    /** What came until the connection ended. Code 0: it ended without an answer. */
    private fun read(from: InputStream): Answer {
        val got = ByteArrayOutputStream()
        runCatching { from.copyTo(got) }
        val all = got.toByteArray()
        val text = String(all, Charsets.ISO_8859_1)
        val at = text.indexOf("\r\n\r\n")
        if (at < 0) return Answer(0, emptyMap(), ByteArray(0), false)
        val lines = text.substring(0, at).split("\r\n")
        val head = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        var body = all.copyOfRange(at + 4, all.size)
        var whole = head["content-length"]?.let { body.size == it.toInt() } ?: true
        if (head["transfer-encoding"] == "chunked") {
            val joined = ByteArrayOutputStream()
            var i = at + 4
            whole = false
            while (true) {
                val end = text.indexOf("\r\n", i)
                if (end < 0) break
                val n = text.substring(i, end).toInt(16)
                if (n == 0) whole = true
                if (n == 0 || end + 2 + n > all.size) break
                joined.write(all, end + 2, n)
                i = end + 4 + n
            }
            body = joined.toByteArray()
        }
        return Answer(lines[0].split(' ')[1].toInt(), head, body, whole)
    }

    private fun Serving.ask(head: String, body: ByteArray = ByteArray(0), from: String? = null) = connect(from).use { send(it, head, body); read(it.getInputStream()) }
    private fun Serving.get(path: String, vararg headers: String) = ask(request("GET", path, *headers))
    private fun Serving.post(path: String, body: ByteArray, vararg headers: String) = ask(request("POST", path, "Origin: $address", "Content-Length: ${body.size}", *headers), body)
    private fun Serving.join(code: String = this.code, from: String? = null) =
        ask(request("POST", "/code", "Origin: $address", "Content-Length: ${code.length + 5}"), "code=$code".toByteArray(), from)
    private fun Serving.cookie() = "Cookie: " + join().head.getValue("set-cookie").substringBefore(';')
    private fun Serving.wrong() = if (code == "000000") "111111" else "000000"

    private fun waitFor(what: () -> Boolean) {
        repeat(500) {
            if (what()) return
            Thread.sleep(20)
        }
        fail("waited too long")
    }

    /** One byte now and then, until the other side closes. */
    private fun dribble(to: Socket) = thread(isDaemon = true) {
        runCatching {
            while (true) {
                to.getOutputStream().write('x'.code)
                Thread.sleep(100)
            }
        }
    }

    private fun ended(s: Socket) = try {
        s.getInputStream().read() < 0
    } catch (_: SocketException) {
        true
    }

    private fun encoded(name: String) = URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    private fun unzip(zip: ByteArray) = ZipInputStream(zip.inputStream()).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes().toString(Charsets.UTF_8) } }

    /** A file that never ends, to fill what lies between the two sides. */
    private fun endless(failed: CountDownLatch) = Thing("big.wav", ByteArray(0), exact = false) { out, _ ->
        val piece = ByteArray(64 shl 10)
        try {
            repeat(8000) { out.write(piece) }
        } catch (e: IOException) {
            failed.countDown()
            throw e
        }
    }

    @Test fun `only its own name is answered`() {
        val s = start()
        for (host in listOf(null, "evil.example:${s.port}", "127.0.0.1", "localhost:${s.port}")) assertEquals(403, s.ask(s.request("GET", "/", host = host)).code)
        assertTrue(shelf.calls.isEmpty())
        assertEquals(200, s.get("/").code)
    }

    @Test fun `without the cookie nothing is listed, handed out or taken`() {
        val s = start()
        fun nothing(vararg cookie: String) {
            val home = s.get("/", *cookie)
            assertFalse("First" in home.text)
            assertEquals(403, s.get("/r/a", *cookie).code)
            assertEquals(403, s.post("/zip", "id=a".toByteArray(), *cookie).code)
            assertEquals(403, s.post("/up", "new".toByteArray(), "X-Name: x", *cookie).code)
        }
        assertTrue("name=\"code\"" in s.get("/").text)
        nothing()
        nothing("Cookie: __Host-hed=guess")
        s.join()
        nothing()
        nothing("Cookie: __Host-hed=guess")
        assertTrue(shelf.calls.isEmpty())
        assertTrue(notes.isEmpty())
    }

    @Test fun `the code is good once`() {
        val s = start()
        assertTrue(Regex("\\d{6}").matches(s.code))
        val first = s.join()
        assertEquals(303, first.code)
        assertEquals("/", first.head["location"])
        assertTrue(Regex("__Host-hed=[A-Za-z0-9_-]{43}; Path=/; Secure; HttpOnly; SameSite=Strict").matches(first.head.getValue("set-cookie")))
        assertTrue(s.status.joined)
        // Enter pressed twice: the browser dropped the first answer, and the cookie with it.
        val again = s.join()
        assertEquals(303, again.code)
        assertEquals(first.head["set-cookie"], again.head["set-cookie"])
        assertTrue(words.taken in s.join(s.wrong()).text)
        val cookie = "Cookie: " + first.head.getValue("set-cookie").substringBefore(';')
        assertTrue("First" in s.get("/", cookie).text)
        // The browser has its cookie now, so the code is dead.
        val second = s.join()
        assertEquals(403, second.code)
        assertNull(second.head["set-cookie"])
        assertTrue(words.taken in second.text)
        assertTrue(words.taken in s.get("/").text)
        // And the browser that has it gets to its list also when it sends the form once more.
        val reload = s.ask(s.request("POST", "/code", "Origin: ${s.address}", cookie, "Content-Length: 11"), "code=${s.code}".toByteArray())
        assertEquals(303, reload.code)
        assertEquals("/", reload.head["location"])
        assertNull(s.status.stopped)
    }

    @Test fun `what does not come from the page is not a try`() {
        val s = start()
        val typed = "code=${s.wrong()}".toByteArray()
        repeat(8) {
            assertEquals(403, s.ask(s.request("POST", "/code", "Origin: https://evil.example", "Content-Length: 11"), typed).code)
            assertEquals(403, s.ask(s.request("POST", "/code", "Origin: ${s.address}", "Content-Length: 11", host = "evil.example"), typed).code)
        }
        val answers = CopyOnWriteArrayList<Answer>()
        (1..4).map { thread { answers += s.join(s.wrong()) } }.forEach { it.join() }
        assertEquals(4, answers.count { it.code == 403 && words.wrong in it.text })
        assertNull(s.status.stopped)
        assertEquals(303, s.join(s.code.chunked(3).joinToString("+")).code)
    }

    @Test fun `five wrong codes stop it, also when they come at once`() {
        val s = start()
        val answers = CopyOnWriteArrayList<Answer>()
        (1..8).map { n -> thread { answers += s.join(s.wrong(), from = "127.0.0.${2 + n % 2}") } }.forEach { it.join() }
        waitFor { s.status.stopped == Serving.Stop.TRIES }
        assertTrue(answers.count { words.wrong in it.text } <= 5)
        assertTrue(answers.none { "set-cookie" in it.head })
        assertThrows(IOException::class.java) { s.connect() }
    }

    @Test fun `the fifth wrong code gets its answer and then nothing more is listened to`() {
        val s = start()
        repeat(5) { assertTrue(words.wrong in s.join(s.wrong()).text) }
        waitFor { s.status.stopped == Serving.Stop.TRIES }
        assertThrows(IOException::class.java) { s.connect() }
    }

    @Test fun `a fifth wrong code from a sender that goes on sending stops it all the same`() {
        val s = start()
        repeat(4) { s.join(s.wrong()) }
        s.connect().use {
            send(it, s.request("POST", "/code", "Origin: ${s.address}", "Content-Length: 11"), "code=${s.wrong()}".toByteArray())
            dribble(it)
            waitFor { s.status.stopped == Serving.Stop.TRIES }
        }
    }

    @Test fun `a post or a file that another site asks for is refused`() {
        val s = start()
        val cookie = s.cookie()
        shelf.calls.clear()
        val bad = listOf(
            emptyList(), listOf("Origin: https://evil.example"), listOf("Origin: null"),
            listOf("Origin: ${s.address}", "Sec-Fetch-Site: cross-site"), listOf("Origin: ${s.address}", "Sec-Fetch-Site: same-site"),
        )
        for (more in bad) for (path in listOf("/zip", "/up", "/code"))
            assertEquals(403, s.ask(s.request("POST", path, cookie, "X-Name: x", "Content-Length: 2", *more.toTypedArray()), "id".toByteArray()).code)
        assertEquals(403, s.get("/r/a", cookie, "Sec-Fetch-Site: cross-site").code)
        assertEquals(403, s.get("/r/a", cookie, "Sec-Fetch-Site: same-site").code)
        assertTrue(shelf.calls.isEmpty())
        val asked = s.ask(s.request("OPTIONS", "/up", "Origin: https://evil.example", "Access-Control-Request-Method: POST"))
        assertEquals(405, asked.code)
        assertTrue(asked.head.keys.none { it.startsWith("access-control") })
        assertEquals(405, s.get("/up", cookie).code)
        assertEquals(200, s.get("/r/a", cookie, "Sec-Fetch-Site: same-origin").code)
    }

    @Test fun `every answer keeps the page to itself`() {
        val s = start()
        for (a in listOf(s.get("/"), s.get("/app.js"), s.get("/app.css"), s.get("/nothing"), s.join())) {
            assertTrue(a.head.getValue("content-security-policy").startsWith("default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'self';"))
            assertEquals("nosniff", a.head["x-content-type-options"])
            assertEquals("no-store", a.head["cache-control"])
            assertEquals("same-origin", a.head["referrer-policy"])
            assertEquals("same-origin", a.head["cross-origin-resource-policy"])
            assertEquals("close", a.head["connection"])
        }
    }

    @Test fun `the empty icon of the page is allowed by its own rules, and no picture of an address is`() {
        val page = start().get("/")
        assertTrue("<link rel=\"icon\" href=\"data:,\">" in page.text)
        val pictures = page.head.getValue("content-security-policy").split("; ").single { it.startsWith("img-src ") }
        assertEquals("img-src data:", pictures)
    }

    @Test fun `a name is words and never markup`() {
        shelf.all = listOf(Item("a", "<script>alert(\"1\")</script> & 'so'", "<b>2</b>", cuts = true, hidden = true))
        val s = start()
        val page = s.get("/", s.cookie()).text
        assertFalse("<script>alert" in page)
        assertFalse("<b>" in page)
        assertTrue("&lt;script&gt;alert(&quot;1&quot;)&lt;/script&gt; &amp; &#39;so&#39;" in page)
        assertTrue("dir=\"rtl\"" in page && "<bdi" in page && words.cuts in page && words.hidden in page)
        // A link into a tab of its own. With `download` a browser that was let past the warning does not fetch it at all.
        assertTrue("<a href=\"/r/a\" target=\"_blank\"" in page)
        assertFalse(Regex("<a [^>]*\\bdownload\\b[^>]*>").containsMatchIn(page))
        shelf.all = emptyList()
        val empty = start()
        assertTrue(words.empty in empty.get("/", empty.cookie()).text)
    }

    @Test fun `the page has a word for every answer to an upload`() {
        val s = start()
        val page = s.get("/", s.cookie()).text
        for (took in Took.entries) assertTrue(took.name, "data-${took.name.lowercase()}=\"" in page)
        assertTrue("data-stopped=\"${words.stopped}\"" in page)
    }

    @Test fun `the name of an upload is a title and never a path`() {
        assertEquals("הקלטה, ראשונה", title(encoded("הקלטה, ראשונה.m4a")))
        assertEquals("passwd", title("..%2F..%2Fetc%2Fpasswd"))
        assertEquals("song", title("C%3A%5Cmusic%5Csong.m4a"))
        assertEquals("abc", title("a%0Ab%00c.mp3"))
        assertEquals("xfdp", title("x%E2%80%AEfdp.exe"))
        assertEquals("%2Fx", title("%252Fx.mp3"))
        for (broken in listOf("%zz", "%", "a%2", "%E2%80", "%C3%28", "%+1", "é", "a".repeat(3001))) assertEquals("", title(broken))
        assertEquals("a".repeat(200), title("a".repeat(250) + ".wav"))
        assertEquals("a".repeat(199), title("a".repeat(199) + encoded("😀")))
    }

    @Test fun `an upload arrives with its name and its time`() {
        val s = start()
        val cookie = s.cookie()
        val before = System.currentTimeMillis()
        val a = s.post("/up", "sound".toByteArray(), cookie, "X-Name: ${encoded("שיעור ראשון.mp3")}", "X-Changed: 1700000000000")
        assertEquals(200, a.code)
        assertEquals("added", a.text)
        shelf.taken.single().let {
            assertEquals("שיעור ראשון", it.name)
            assertEquals(1_700_000_000_000, it.changedAt)
            assertEquals(5L, it.length)
            assertArrayEquals("sound".toByteArray(), it.bytes)
        }
        for (time in listOf("X-Changed: 99999999999999999", "X-Changed: soon", "X-None: 1")) {
            s.post("/up", "x".toByteArray(), cookie, "X-Name: x", time)
            assertTrue(shelf.taken.last().changedAt in before..System.currentTimeMillis())
        }
        s.post("/up", "x".toByteArray(), cookie, "X-Name: x", "X-Changed: -5")
        assertEquals(1L, shelf.taken.last().changedAt)
        for (took in Took.entries) {
            shelf.taking = { took }
            assertEquals(took.name.lowercase(), s.post("/up", "x".toByteArray(), cookie, "X-Name: x").text)
        }
        shelf.taking = { error("could not") }
        assertEquals("unreadable", s.post("/up", "x".toByteArray(), cookie, "X-Name: x").text)
    }

    @Test fun `an upload gives the declared bytes and not one more, and a short one is not taken in`() {
        val s = start()
        val cookie = s.cookie()
        val head = arrayOf("Origin: ${s.address}", cookie, "X-Name: x")
        assertEquals("added", s.ask(s.request("POST", "/up", *head, "Content-Length: 10"), "0123456789EXTRA".toByteArray()).text)
        assertArrayEquals("0123456789".toByteArray(), shelf.taken.single().bytes)
        shelf.taken.clear()
        s.connect().use {
            send(it, s.request("POST", "/up", *head, "Content-Length: 100"), ByteArray(10), end = true)
            read(it.getInputStream())
        }
        assertEquals(2, shelf.calls.count { it == "take" })
        assertTrue(shelf.taken.isEmpty())
    }

    @Test fun `what is too big or not understood is refused`() {
        val s = start()
        val cookie = s.cookie()
        assertEquals(431, s.get("/", "X-Long: " + "a".repeat(20_000)).code)
        assertEquals(400, s.ask("GET /\r\n\r\n").code)
        assertEquals(400, s.get("/", "Host: ${s.host}").code)
        assertEquals(400, s.get("/", " folded: line").code)
        fun up(vararg more: String) = s.ask(s.request("POST", "/up", "Origin: ${s.address}", cookie, "X-Name: x", *more))
        assertEquals(400, up("Transfer-Encoding: chunked").code)
        assertEquals(411, up().code)
        for (length in listOf("-5", "+5", "5x", "0x10", "99999999999999999999", "")) assertEquals(400, up("Content-Length: $length").code)
        val empty = up("Content-Length: 0")
        assertEquals(400, empty.code)
        assertEquals("silent", empty.text)
        assertEquals(400, up("Content-Length: 5", "Content-Length: 6").code)
        assertEquals(400, s.ask(s.request("POST", "/up", "Origin: ${s.address}", cookie, "Content-Length: 1"), "x".toByteArray()).code)
        for (path in listOf("/..", "/r/../a", "/r/..%2Fa", "/r/", "/r/a/", "//", "/app.js/", "/?x", "/r/gone")) assertEquals(path, 404, s.get(path, cookie).code)
        assertEquals(413, s.post("/zip", ByteArray(70_000) { 'a'.code.toByte() }, cookie).code)
        shelf.left = 100
        val huge = s.connect().use {
            send(it, s.request("POST", "/up", "Origin: ${s.address}", cookie, "X-Name: x", "Content-Length: 999999999999999999"), ByteArray(10), end = true)
            read(it.getInputStream())
        }
        assertEquals(507, huge.code)
        assertEquals("full", huge.text)
        assertFalse("take" in shelf.calls)
    }

    /** The next file that is taken in stays until the result is opened. */
    private fun holdTaking(): CountDownLatch {
        val taking = CountDownLatch(1)
        val hold = CountDownLatch(1)
        shelf.taking = {
            taking.countDown()
            hold.await(30, TimeUnit.SECONDS)
            Took.ADDED
        }
        shelf.onTake = taking
        return hold
    }

    private fun Serving.upload(cookie: String, body: ByteArray, name: String) = CompletableFuture.supplyAsync { post("/up", body, cookie, "X-Name: $name") }

    @Test fun `one transfer at a time, and a file that comes in waits for its turn`() {
        val s = start()
        val cookie = s.cookie()
        val hold = holdTaking()
        val first = s.upload(cookie, "one".toByteArray(), "a")
        assertTrue(shelf.onTake.await(10, TimeUnit.SECONDS))
        assertTrue(s.status.receiving)
        val second = s.upload(cookie, ByteArray(4 shl 20), "b")
        val page = s.get("/r/a", cookie)
        assertEquals(503, page.code)
        assertTrue(words.busy in page.text)
        assertEquals(503, s.post("/zip", ByteArray(0), cookie).code)
        assertEquals(200, s.get("/", cookie).code)
        assertTrue(notes.isEmpty())
        Thread.sleep(500)
        assertFalse(second.isDone)
        assertEquals(1, shelf.calls.count { it == "take" })
        hold.countDown()
        assertEquals("added", first.get(10, TimeUnit.SECONDS).text)
        assertEquals("added", second.get(10, TimeUnit.SECONDS).text)
        assertEquals(4 shl 20, shelf.taken.last().bytes.size)
        waitFor { !s.status.receiving }
        shelf.left = 5
        shelf.calls.clear()
        val full = s.post("/up", ByteArray(4 shl 20), cookie, "X-Name: c")
        assertEquals(507, full.code)
        assertEquals("full", full.text)
        assertFalse("take" in shelf.calls)
    }

    @Test fun `a file that waited too long for its turn is read to its end and told that the phone is busy`() {
        val s = start()
        val cookie = s.cookie()
        val hold = holdTaking()
        val first = s.upload(cookie, "one".toByteArray(), "a")
        assertTrue(shelf.onTake.await(10, TimeUnit.SECONDS))
        val second = s.upload(cookie, ByteArray(4 shl 20), "b")
        Thread.sleep(500)
        assertFalse(second.isDone)
        later.addAndGet(241_000)
        second.get(10, TimeUnit.SECONDS).let {
            assertEquals(503, it.code)
            assertEquals("busy", it.text)
        }
        assertEquals(1, shelf.calls.count { it == "take" })
        hold.countDown()
        assertEquals("added", first.get(10, TimeUnit.SECONDS).text)
    }

    @Test fun `whoever asks for a turn is told whether the phone is busy, and only with the cookie`() {
        val s = start()
        assertEquals(403, s.get("/turn").code)
        val cookie = s.cookie()
        assertEquals("free", s.get("/turn", cookie).text)
        val hold = holdTaking()
        val first = s.upload(cookie, "one".toByteArray(), "a")
        assertTrue(shelf.onTake.await(10, TimeUnit.SECONDS))
        assertEquals("busy", s.get("/turn", cookie).text)
        hold.countDown()
        assertEquals("added", first.get(10, TimeUnit.SECONDS).text)
        waitFor { s.get("/turn", cookie).text == "free" }
    }

    @Test fun `the file after one whose sender went silent gets in when that one is cut off`() {
        val s = start()
        val cookie = s.cookie()
        s.connect().use { gone ->
            send(gone, s.request("POST", "/up", "Origin: ${s.address}", cookie, "X-Name: a", "Content-Length: 100"), ByteArray(10))
            waitFor { s.status.receiving }
            val next = s.upload(cookie, "two".toByteArray(), "b")
            Thread.sleep(500)
            assertFalse(next.isDone)
            later.addAndGet(61_000)
            assertEquals("added", next.get(10, TimeUnit.SECONDS).text)
            assertEquals("b", shelf.taken.single().name)
        }
    }

    @Test fun `a refused file is read to the end of what was declared, however large`() {
        val endless = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = len // nothing is copied, so this is quick
        }
        val body = Serving.Body(endless, 5L shl 30)
        body.drain()
        assertEquals(-1, body.read(ByteArray(1)))
    }

    @Test fun `a large file arrives whole, and it was written down before its first byte`() {
        val sound = Random(1).nextBytes((8 shl 20) + 3)
        val early = AtomicBoolean()
        fun big(name: String, exact: Boolean) = Thing(name, sound, exact = exact) { out, _ ->
            if (notes.isEmpty()) early.set(true)
            var at = 0
            while (at < sound.size) {
                val n = minOf(50_000, sound.size - at)
                out.write(sound, at, n)
                at += n
            }
        }
        val names = mapOf("a" to "שלום, \"א\" + ב.m4a", "b" to "Big.wav")
        shelf.sounds["a"] = big("שלום, \"א\" + ב.m4a", true)
        shelf.sounds["b"] = big("Big.wav", false)
        val s = start()
        val cookie = s.cookie()
        for ((id, name) in names) {
            notes.clear()
            val a = s.get("/r/$id", cookie)
            assertEquals(200, a.code)
            assertTrue(a.whole)
            assertArrayEquals(sound, a.body)
            assertEquals(if (id == "a") "${sound.size}" else null, a.head["content-length"])
            val said = a.head.getValue("content-disposition")
            assertTrue(Regex("attachment; filename\\*=UTF-8''[A-Za-z0-9%._-]+").matches(said))
            assertEquals(name.replace('"', ' '), URLDecoder.decode(said.substringAfter("''"), "UTF-8"))
            assertEquals(listOf(id to sound.size.toLong()), notes.toList())
        }
        assertFalse(early.get())
        waitFor { s.status.sent == 2 && !s.status.sending }
        assertTrue(told.any { it.sending })
    }

    @Test fun `a file that breaks off is never ended as a whole one`() {
        val sound = Random(2).nextBytes(100_000)
        val s = start()
        val cookie = s.cookie()
        val broken = listOf(
            Thing("x.wav", sound, exact = false) { out, _ -> out.write(sound, 0, 40_000); throw IOException("broke") },
            Thing("x.wav", sound) { out, _ -> out.write(sound); throw IOException("broke") }, // all of it, and then it says that it is not right
            Thing("x.wav", sound) { out, _ -> out.write(sound, 0, sound.size - 1) },
            Thing("x.wav", sound) { out, _ -> out.write(sound); out.write(1) },
        )
        for (parcel in broken) {
            shelf.sounds["a"] = parcel
            val a = s.get("/r/a", cookie)
            assertEquals(200, a.code)
            assertFalse(a.whole)
        }
        assertEquals(0, s.status.sent)
        shelf.sounds["a"] = Thing("x.wav", sound)
        assertTrue(s.get("/r/a", cookie).whole)
        shelf.sounds["a"] = Thing("x.wav", sound, fits = false)
        notes.clear()
        val full = s.get("/r/a", cookie)
        assertEquals(507, full.code)
        assertTrue(words.full in full.text)
        assertTrue(notes.isEmpty())
    }

    @Test fun `the zip holds the chosen files, under names of their own`() {
        shelf.all = listOf(Item("a", "Talk", "1"), Item("b", "talk", "2"), Item("c", "Other", "3"), Item("d", "Locked since", "4"))
        shelf.sounds["a"] = Thing("Talk.m4a", "one".toByteArray())
        shelf.sounds["b"] = Thing("talk.m4a", "two".toByteArray(), exact = false)
        shelf.sounds["c"] = Thing("../../x:y.wav", "three".toByteArray())
        val s = start()
        val cookie = s.cookie()
        val all = s.post("/zip", ByteArray(0), cookie)
        assertEquals(200, all.code)
        assertTrue(all.whole)
        assertEquals("application/zip", all.head["content-type"])
        assertEquals(mapOf("Talk.m4a" to "one", "talk (2).m4a" to "two", "x y.wav" to "three"), unzip(all.body))
        assertEquals(listOf("a", "b", "c"), notes.map { it.first })
        waitFor { s.status.sent == 3 && !s.status.sending }
        assertEquals(mapOf("talk.m4a" to "two", "x y.wav" to "three"), unzip(s.post("/zip", "id=c&id=b".toByteArray(), cookie).body))
        assertEquals(404, s.post("/zip", "id=gone".toByteArray(), cookie).code)
        waitFor { !s.status.sending }

        shelf.sounds["c"] = Thing("c.wav", "three".toByteArray(), fits = false)
        notes.clear()
        assertEquals(507, s.post("/zip", ByteArray(0), cookie).code)
        assertTrue(notes.isEmpty())

        shelf.sounds["c"] = Thing("c.wav", ByteArray(0), exact = false) { out, _ -> out.write(ByteArray(100_000)); throw IOException("broke") }
        val broken = s.post("/zip", ByteArray(0), cookie)
        assertFalse(broken.whole)
        assertFalse("PK\u0005\u0006" in String(broken.body, Charsets.ISO_8859_1)) // and it has no table of contents
        assertEquals(200, s.get("/", cookie).code)
    }

    @Test fun `after one joined another address is not let in, nor is one from outside the network`() {
        assertEquals(0, start(peer = { false }).get("/").code)
        val s = start()
        assertEquals(200, s.ask(s.request("GET", "/"), from = "127.0.0.2").code)
        s.join()
        assertEquals(0, s.ask(s.request("GET", "/"), from = "127.0.0.2").code)
        assertEquals(200, s.get("/").code)
    }

    @Test fun `no one address takes all the connections`() {
        val s = start()
        val idle = (1..4).map { s.connect() }
        assertEquals(0, s.get("/").code)
        assertEquals(200, s.ask(s.request("GET", "/"), from = "127.0.0.2").code)
        val more = (1..4).map { s.connect("127.0.0.3") }
        assertEquals(0, s.ask(s.request("GET", "/"), from = "127.0.0.2").code)
        (idle + more).forEach { it.close() }
        waitFor { s.get("/").code == 200 }
    }

    @Test fun `what another address had open ends when the code is taken`() {
        val s = start()
        s.connect("127.0.0.2").use { other ->
            assertEquals(200, s.ask(s.request("GET", "/"), from = "127.0.0.2").code) // and by now the first one was accepted too
            s.join()
            assertTrue(ended(other))
        }
    }

    @Test fun `one byte now and then after the answer does not hold a connection`() {
        val s = start()
        val held = (1..4).map { s.connect() }
        held.forEach {
            send(it, s.request("GET", "/app.css"))
            dribble(it)
        }
        waitFor { s.get("/").code == 200 } // the four places of this address are free again
        held.forEach { it.close() }
    }

    @Test fun `a sender of one byte now and then is cut off at the deadline`() {
        val s = start()
        s.connect().use {
            it.getOutputStream().write('G'.code)
            Thread.sleep(500)
            later.addAndGet(10_000)
            it.getOutputStream().write('E'.code)
            Thread.sleep(500)
            later.addAndGet(6_000)
            assertTrue(ended(it))
        }
        assertNull(s.status.stopped)
    }

    @Test fun `a reader that stops is cut off, and then the server goes idle`() {
        val failed = CountDownLatch(1)
        shelf.sounds["a"] = endless(failed)
        val s = start()
        val cookie = s.cookie()
        s.connect().use {
            send(it, s.request("GET", "/r/a", cookie))
            assertFalse(failed.await(2, TimeUnit.SECONDS))
            later.addAndGet(61_000)
            assertTrue(failed.await(10, TimeUnit.SECONDS))
        }
        waitFor { !s.status.sending }
        assertNull(s.status.stopped)
        later.addAndGet(601_000)
        waitFor { s.status.stopped == Serving.Stop.IDLE }
        assertEquals(0, s.status.sent)
    }

    @Test fun `a long making and a slow sending are not waiting`() {
        shelf.sounds["a"] = Thing("slow.wav", ByteArray(0), exact = false) { out, _ ->
            later.addAndGet(700_000) // more than ten minutes before the first byte
            Thread.sleep(600)
            repeat(4) {
                later.addAndGet(50_000)
                out.write(ByteArray(20_000))
                Thread.sleep(300)
            }
        }
        val s = start()
        val a = s.get("/r/a", s.cookie())
        assertTrue(a.whole)
        assertEquals(80_000, a.body.size)
        assertNull(s.status.stopped)
    }

    @Test fun `a browser that leaves stops the making of a file`() {
        val noticed = CountDownLatch(1)
        shelf.sounds["a"] = Thing("r.wav", ByteArray(0), exact = false) { _, cancelled ->
            var waited = 0
            while (!cancelled() && waited++ < 500) Thread.sleep(20)
            if (cancelled()) noticed.countDown()
        }
        val s = start()
        val cookie = s.cookie()
        s.connect().use {
            send(it, s.request("GET", "/r/a", cookie))
            DataInputStream(it.getInputStream()).readFully(ByteArray(15))
        }
        assertTrue(noticed.await(5, TimeUnit.SECONDS))
        waitFor { !s.status.sending }
        assertEquals(0, s.status.sent)
    }

    @Test fun `closing returns at once and ends what is open, also while a write is stuck`() {
        val failed = CountDownLatch(1)
        shelf.sounds["a"] = endless(failed)
        val s = start()
        val cookie = s.cookie()
        s.connect().use { stuck ->
            s.connect().use { silent ->
                send(stuck, s.request("GET", "/r/a", cookie))
                assertFalse(failed.await(2, TimeUnit.SECONDS))
                val before = System.nanoTime()
                s.close()
                assertTrue(System.nanoTime() - before < 1_000_000_000)
                assertTrue(failed.await(10, TimeUnit.SECONDS))
                assertTrue(ended(silent))
            }
        }
        assertEquals(Serving.Stop.CLOSED, s.status.stopped)
        assertThrows(IOException::class.java) { s.connect() }
        s.close()
        assertEquals(1, told.count { it.stopped != null && !it.sending })
    }

    @Test fun `the part of the network is compared bit by bit`() {
        fun same(a: String, b: String, prefix: Int) = Gate.sameNet(InetAddress.getByName(a), InetAddress.getByName(b), prefix)
        assertTrue(same("192.168.1.10", "192.168.1.200", 24))
        assertFalse(same("192.168.1.10", "192.168.2.10", 24))
        assertTrue(same("192.168.0.5", "192.168.1.5", 23))
        assertFalse(same("192.168.1.5", "192.168.2.5", 23))
        assertTrue(same("10.1.2.3", "10.200.0.1", 8))
        assertTrue(same("10.1.2.3", "10.1.2.3", 32))
        assertFalse(same("10.1.2.3", "10.1.2.3", 0))
        assertFalse(same("10.1.2.3", "10.1.2.3", 33))
        assertFalse(same("10.1.2.3", "fd00::1", 8))
    }

    @Test fun `over TLS the page is served and a file arrives whole`() {
        val dir = Files.createTempDirectory("serve").toFile()
        try {
            val pass = "test-only".toCharArray()
            val store = File(dir, "serve.p12")
            val made = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=serve",
                "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "test-only",
            ).redirectErrorStream(true).start()
            made.inputStream.readBytes()
            assertEquals(0, made.waitFor())
            val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, pass) } }
            val mine = SSLContext.getInstance("TLS").apply { init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, pass) }.keyManagers, null, null) }.socketFactory
            val trusted = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("t", keys.getCertificate("t")) }
            val browser = SSLContext.getInstance("TLS").apply { init(null, TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }.trustManagers, null) }.socketFactory

            val sound = Random(3).nextBytes(3 shl 20)
            shelf.sounds["a"] = Thing("x.wav", sound)
            shelf.sounds["b"] = Thing("y.wav", sound, exact = false)
            val s = start(wrap = { (mine.createSocket(it, it.inetAddress.hostAddress, it.port, true) as SSLSocket).apply { useClientMode = false } })
            fun ask(head: String, body: String = "") = (browser.createSocket("127.0.0.1", s.port) as SSLSocket).use {
                it.soTimeout = 10_000
                send(it, head, body.toByteArray())
                read(it.getInputStream())
            }
            // One that does not speak TLS, and one that leaves without a word: neither is a try, and neither stops anything.
            assertEquals(0, s.get("/").code)
            s.connect().close()
            assertTrue("name=\"code\"" in ask(s.request("GET", "/")).text)
            val joined = ask(s.request("POST", "/code", "Origin: ${s.address}", "Content-Length: 11"), "code=${s.code}")
            assertEquals(303, joined.code)
            val cookie = "Cookie: " + joined.head.getValue("set-cookie").substringBefore(';')
            for (id in listOf("a", "b")) {
                val a = ask(s.request("GET", "/r/$id", cookie))
                assertTrue(a.whole)
                assertArrayEquals(sound, a.body)
            }
            assertEquals("added", ask(s.request("POST", "/up", "Origin: ${s.address}", cookie, "X-Name: x", "Content-Length: 5"), "sound").text)
        } finally {
            dir.deleteRecursively()
        }
    }
}
