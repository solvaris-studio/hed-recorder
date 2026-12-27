package app.hed.text

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Logger
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * One recording as the page lists it. [id]: the recording's own, which is also what the list of what left the phone holds.
 * It goes into an address as it is. [about]: the line under its name, the date and the length, as the app writes them.
 */
data class Item(val id: String, val name: String, val about: String, val cuts: Boolean = false, val hidden: Boolean = false)

/** One recording that is about to leave. */
interface Parcel {
    /** The name of the file, with its extension. */
    val name: String
    /** The bytes of it. When not [exact], those of the original, for the list of what left the phone. */
    val size: Long
    /** [write] gives exactly [size] bytes. Not so for a file that is made while it is written. */
    val exact: Boolean
    /** There is room on the phone to make it. */
    val fits: Boolean
    /**
     * Does not close [out], and leaves none of the file behind in a stream of its own. [cancelled]: nobody waits for it any more.
     * Throws when it does not finish, and then what arrived is never taken for a whole file.
     */
    fun write(out: OutputStream, cancelled: () -> Boolean)
}

/** What became of a file from the computer. [LATER]: the phone has it, and did not get to it yet. [STOPPED]: ended on the phone before it was taken in. */
enum class Took { ADDED, HERE, SILENT, UNREADABLE, FULL, LATER, STOPPED }

/** What the server may hand out and take in, asked from its own threads. Nothing here renames or removes. */
interface Shelf {
    /** What may leave, in the order of the page. */
    fun items(): List<Item>
    /** Only asked with an id out of [items]. Null when it may not leave after all. Quick: a ZIP asks twice, and what takes long belongs in [Parcel.write]. */
    fun open(id: String): Parcel?
    /** The longest file that can be taken in now. */
    fun room(): Long
    /**
     * [body] gives the [length] bytes of the file, and throws when the connection breaks before the last one: then nothing is taken in.
     * [name] is a title without an extension, and may be empty. It is never part of a path.
     */
    fun take(name: String, changedAt: Long, length: Long, body: InputStream): Took
}

/** The texts of the page, in the language of the app. [lang]: as a web page names it, like `he`. */
data class Words(
    val lang: String, val rtl: Boolean,
    val title: String, val code: String, val enter: String, val wrong: String, val taken: String, val empty: String,
    val hidden: String, val cuts: String, val download: String, val zip: String, val upload: String, val sending: String,
    val added: String, val here: String, val silent: String, val unreadable: String, val full: String, val later: String, val stopped: String, val lost: String, val busy: String,
)

/**
 * One visit of a computer: a code, and then one browser that may take recordings and send files. Only [Gate] makes one.
 * [host], "address:port", is the only name it answers to. [wrap] puts TLS over an accepted connection. [peer]: who may connect at all.
 * [note] writes down that a recording leaves, before its first byte. [clock] counts milliseconds. [told] is called from the threads of the server.
 * It opens no file by itself: what a request asks for goes to the [Shelf].
 */
class Serving internal constructor(
    private val server: ServerSocket, private val wrap: (Socket) -> Socket, private val host: String, private val shelf: Shelf, private val words: Words,
    private val peer: (InetAddress) -> Boolean, private val note: (id: String, bytes: Long, to: InetAddress) -> Unit, private val clock: () -> Long, private val told: (Status) -> Unit,
    /** The fingerprint of the certificate, as [Site.shown] takes it. */
    val print: String = "",
) : Closeable {
    /** [TRIES]: too many wrong codes. [NETWORK]: the network it was on went away. */
    enum class Stop { CLOSED, IDLE, TRIES, NETWORK, FAILED }
    /** What the screen of the phone shows. [sent]: recordings that went whole. */
    data class Status(val joined: Boolean = false, val sending: Boolean = false, val receiving: Boolean = false, val sent: Int = 0, val stopped: Stop? = null)

    /** What the owner types into the browser. */
    val address = "https://$host"
    private val random = SecureRandom()
    /** Shown on the phone only, and good once. */
    val code = random.nextInt(1_000_000).toString().padStart(6, '0')
    @Volatile var status = Status()
        private set

    private val lock = Any()
    private val telling = Any()
    private val visits = HashSet<Visit>()
    private var tries = 0
    /** The cookie of the one browser that joined, and where it is. */
    @Volatile private var token: String? = null
    private var only: InetAddress? = null
    /** A request came with the cookie, so the browser has it. */
    @Volatile private var used = false
    private val busy = AtomicBoolean()
    @Volatile private var alive = clock()
    @Volatile private var stopped: Stop? = null

    init {
        thread(isDaemon = true) { accept() }
        thread(isDaemon = true) { watch() }
    }

    override fun close() = stop(Stop.CLOSED)

    /** The network it was on went away. */
    internal fun lost() = stop(Stop.NETWORK)

    private fun stop(why: Stop) {
        val open = synchronized(lock) {
            if (stopped != null) return
            stopped = why
            visits.toList()
        }
        runCatching { server.close() }
        // Not on the thread of the caller, which may be the one of the screen, where Android allows no network.
        thread(isDaemon = true) { open.forEach { it.end() } }
        tell { copy(sending = false, receiving = false, stopped = why) }
    }

    private fun tell(change: Status.() -> Status) = synchronized(telling) {
        val next = status.change()
        if (next != status) {
            status = next
            runCatching { told(next) }
        }
    }

    /** One connection. Its socket is closed from below, never through TLS, which may wait for the very thing that is stuck. */
    private inner class Visit(val raw: Socket) {
        /** By when the request has to be here. */
        @Volatile var due = clock() + HEAD_TIME
        /** Since when a read or a write waits, or -1. */
        @Volatile var since = -1L
        @Volatile var working = false
        @Volatile var gone = false
        /** It carries the cookie. */
        var ours = false
        /** Its code was the wrong one too many. */
        var last = false
        var listener: Thread? = null
        lateinit var plain: InputStream
        lateinit var input: InputStream
        lateinit var output: OutputStream

        fun open(tls: Socket) {
            plain = tls.getInputStream()
            input = BufferedInputStream(reading(plain))
            output = writing(tls.getOutputStream())
        }

        fun end() {
            gone = true
            runCatching { raw.close() }
        }

        private fun <T> waiting(block: () -> T): T {
            since = clock()
            try {
                return block()
            } finally {
                since = -1
            }
        }

        private fun moved() {
            if (ours) alive = clock()
        }

        private fun reading(from: InputStream) = object : InputStream() {
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int) = waiting { from.read(b, off, len) }.also { if (it > 0) moved() }
        }

        /** In pieces, so a slow reader can be told from one that stopped. */
        private fun writing(to: OutputStream) = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                var at = off
                while (at < off + len) {
                    val n = minOf(PIECE, off + len - at)
                    waiting { to.write(b, at, n) }
                    moved()
                    at += n
                }
            }
            override fun flush() = waiting { to.flush() }
        }
    }

    private fun accept() {
        try {
            while (true) {
                val raw = server.accept()
                val from = raw.inetAddress
                val visit = synchronized(lock) {
                    val one = only
                    val no = stopped != null || !peer(from) || one != null && one != from || visits.size >= MOST || one == null && visits.count { it.raw.inetAddress == from } >= MOST_UNKNOWN
                    if (no) null else Visit(raw).also(visits::add)
                }
                if (visit == null) runCatching { raw.close() } else thread(isDaemon = true) { handle(visit) }
            }
        } catch (e: Throwable) {
            if (stopped != null) return
            log(e)
            stop(Stop.FAILED)
        }
    }

    /** Ends what takes too long: the head of a request, a read or a write that moves nothing, and at last the whole server. */
    private fun watch() {
        while (stopped == null) {
            Thread.sleep(TICK)
            val now = clock()
            for (v in synchronized(lock) { visits.toList() }) {
                val since = v.since
                if (now > v.due || since >= 0 && now - since > STILL) v.end()
                else if (v.working && since < 0) alive = now // the phone is busy making what was asked for
            }
            if (now - alive > IDLE) stop(Stop.IDLE)
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    /** The request is not one that is answered. */
    private class No(val code: Int) : Exception()

    private fun handle(v: Visit) {
        var asked = false
        try {
            v.open(wrap(v.raw))
            try {
                val r = request(v) ?: return
                asked = true
                answer(v, r)
            } catch (e: No) {
                send(v, e.code, "text/plain", "")
            }
            finish(v)
        } catch (e: Throwable) {
            // A browser drops connections as it pleases, and refuses some before it asks anything: not worth a line.
            if (asked || e !is IOException) log(e)
        } finally {
            v.end()
            synchronized(lock) { visits.remove(v) }
            if (v.last) stop(Stop.TRIES) // after the answer to that try went
        }
    }

    /** Closes so that the answer arrives: a socket closed over what the browser still sends is reset, and the answer may be lost with it. */
    private fun finish(v: Visit) {
        runCatching {
            v.output.flush()
            v.raw.shutdownOutput()
            val listener = v.listener
            if (listener != null) return listener.join(LINGER.toLong())
            v.raw.soTimeout = LINGER
            val rest = v.raw.getInputStream()
            val b = ByteArray(PIECE)
            var most = 1 shl 20
            v.due = clock() + LINGER // for all of it: a byte now and then would otherwise hold the connection for weeks
            while (most > 0) most -= rest.read(b).also { if (it < 0) return }
        }
    }

    /** The head of one request, no longer than [HEAD]. Null when the connection ended first. */
    private fun request(v: Visit): Request? {
        val lines = ArrayList<String>()
        val line = StringBuilder()
        var left = HEAD
        while (true) {
            val b = v.input.read()
            if (b < 0) return null
            if (--left < 0) throw No(431)
            if (b != '\n'.code) {
                line.append(b.toChar())
                continue
            }
            val s = line.toString().removeSuffix("\r")
            if (s.isEmpty()) break
            lines.add(s)
            line.setLength(0)
        }
        val first = lines.firstOrNull()?.split(' ')
        if (first == null || first.size != 3 || !first[2].startsWith("HTTP/1.")) throw No(400)
        val headers = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val name = l.substringBefore(':', "").lowercase()
            if (name.isEmpty() || name.any(Char::isWhitespace)) throw No(400)
            if (headers.put(name, l.substringAfter(':').trim()) != null && name in ONCE) throw No(400)
        }
        return Request(first[0], first[1], headers)
    }

    private fun answer(v: Visit, r: Request) {
        if (r.headers["host"] != host) throw No(403) // a name of another site that was made to lead here
        if ("transfer-encoding" in r.headers) throw No(400)
        v.ours = cookie(r)
        if (v.ours) {
            alive = clock()
            used = true
            if (r.path != "/code" && r.path != "/zip") v.due = Long.MAX_VALUE // those have a short body, which is due with the head
        }
        val get = r.method == "GET"
        val post = r.method == "POST"
        when {
            get && r.path == "/" -> home(v)
            get && r.path == "/app.js" -> send(v, 200, "text/javascript; charset=utf-8", Page.SCRIPT)
            get && r.path == "/app.css" -> send(v, 200, "text/css; charset=utf-8", Page.STYLE)
            post && r.path == "/code" -> { fromHere(r); join(v, r) }
            get && r.path.startsWith("/r/") -> { sameOrigin(r); joined(v); one(v, r.path.removePrefix("/r/")) }
            post && r.path == "/zip" -> { fromHere(r); joined(v); zip(v, r) }
            post && r.path == "/up" -> { fromHere(r); joined(v); upload(v, r) }
            get && r.path == "/turn" -> { sameOrigin(r); joined(v); word(v, 200, if (busy.get()) "busy" else "free") }
            !get && !post || r.path in PATHS -> throw No(405)
            else -> throw No(404)
        }
    }

    private fun sameOrigin(r: Request) {
        if (r.headers["sec-fetch-site"].let { it == "cross-site" || it == "same-site" }) throw No(403)
    }

    /** A POST comes from this page and from nowhere else. */
    private fun fromHere(r: Request) {
        if (r.headers["origin"] != address) throw No(403)
        sameOrigin(r)
    }

    private fun joined(v: Visit) {
        if (!v.ours) throw No(403)
    }

    private fun cookie(r: Request): Boolean {
        val mine = (token ?: return false).toByteArray()
        return r.headers["cookie"].orEmpty().split(';').map(String::trim).any { it.startsWith("$COOKIE=") && MessageDigest.isEqual(it.removePrefix("$COOKIE=").toByteArray(), mine) }
    }

    /** Digits and nothing else, and few enough of them to be a number. */
    private fun length(r: Request): Long {
        val s = r.headers["content-length"] ?: throw No(411)
        if (s.length !in 1..18 || s.any { it !in '0'..'9' }) throw No(400)
        return s.toLong()
    }

    /** What the short body of a form holds under [name]. */
    private fun form(v: Visit, r: Request, name: String): List<String> {
        val length = length(r)
        if (length > FORM) throw No(413)
        val b = ByteArray(length.toInt())
        var got = 0
        while (got < b.size) got += v.input.read(b, got, b.size - got).also { if (it < 0) throw IOException("serve: cut short") }
        v.due = Long.MAX_VALUE
        return b.toString(Charsets.UTF_8).split('&').filter { it.substringBefore('=') == name }
            .map { runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: throw No(400) }
    }

    private fun home(v: Visit) = page(
        v, 200,
        when {
            v.ours -> Page.list(words, shelf.items())
            token != null -> Page.note(words, words.taken)
            else -> Page.code(words, wrong = false)
        },
    )

    private fun join(v: Visit, r: Request) {
        val typed = form(v, r, "code").firstOrNull().orEmpty().filterNot(Char::isWhitespace).toByteArray()
        var right: Boolean? = null // stays so when the code was used already
        // Checked and counted in one step, so tries that come at once count one by one.
        synchronized(lock) {
            if (stopped != null || tries >= TRIES) throw No(403)
            val same = MessageDigest.isEqual(typed, code.toByteArray())
            // Later it is taken only from the browser that joined, or from a second Enter, which dropped the first answer and the cookie in it.
            if (token == null) {
                right = same
                if (same) {
                    token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
                    only = v.raw.inetAddress
                } else v.last = ++tries >= TRIES
            } else if (v.ours || same && !used && v.raw.inetAddress == only) right = true
        }
        when (right) {
            null -> page(v, 403, Page.note(words, words.taken))
            false -> page(v, 403, Page.code(words, wrong = true))
            true -> {
                v.ours = true
                alive = clock()
                // What another address opened before this does not stay either.
                synchronized(lock) { visits.filter { it.raw.inetAddress != only } }.forEach { it.end() }
                tell { copy(joined = true) }
                send(v, 303, "text/plain", "", "Location: /\r\nSet-Cookie: $COOKIE=$token; Path=/; Secure; HttpOnly; SameSite=Strict\r\n")
            }
        }
    }

    /** One transfer at a time. False, and [block] does not run, while there is another, also after waiting [patience] for it to end. */
    private inline fun alone(v: Visit, patience: Long = 0, block: () -> Unit): Boolean {
        val until = clock() + patience
        while (!busy.compareAndSet(false, true)) {
            if (clock() >= until || stopped != null || v.gone) return false
            Thread.sleep(TICK)
        }
        v.working = true
        try {
            block()
        } finally {
            v.working = false
            busy.set(false)
            tell { copy(sending = false, receiving = false) }
        }
        return true
    }

    /** Written down before the first byte of it goes. */
    private fun leaves(v: Visit, id: String, p: Parcel) {
        note(id, p.size, v.raw.inetAddress)
        tell { copy(sending = true) }
    }

    /** Nothing more is expected from the browser, so whatever ends the reading means that it left. The result says whether anyone still waits. */
    private fun listen(v: Visit): () -> Boolean {
        v.listener = thread(isDaemon = true) {
            runCatching {
                val b = ByteArray(512)
                while (v.plain.read(b) >= 0) continue
            }
            v.gone = true
        }
        return { v.gone || stopped != null }
    }

    /** All of [p] into [out], or an exception: what stops early is never ended as if it were whole. */
    private fun give(p: Parcel, out: OutputStream, cancelled: () -> Boolean) {
        val whole = Whole(out, if (p.exact) p.size else -1)
        val pieces = BufferedOutputStream(whole, PIECE) // thrown away with what is in it when the parcel fails
        p.write(pieces, cancelled)
        if (cancelled()) throw IOException("serve: nobody waits")
        pieces.flush()
        whole.end()
    }

    private fun one(v: Visit, id: String) {
        if (shelf.items().none { it.id == id }) throw No(404)
        val free = alone(v) {
            val p = shelf.open(id) ?: throw No(404)
            if (!p.fits) return@alone page(v, 507, Page.note(words, words.full))
            leaves(v, id, p)
            head(v, 200, "Content-Type: application/octet-stream\r\n" + attachment(p.name) + if (p.exact) "Content-Length: ${p.size}\r\n" else CHUNKED)
            v.output.flush() // before a long rendering, so the browser knows that a file is coming
            val cancelled = listen(v)
            if (p.exact) give(p, v.output, cancelled)
            else Chunks(v.output).let {
                give(p, it, cancelled)
                it.end()
            }
            tell { copy(sent = sent + 1) }
        }
        if (!free) page(v, 503, Page.note(words, words.busy))
    }

    private fun zip(v: Visit, r: Request) {
        val asked = form(v, r, "id").toHashSet()
        val chosen = shelf.items().filter { asked.isEmpty() || it.id in asked }
        if (chosen.isEmpty()) throw No(404)
        val free = alone(v) {
            // Asked before the answer begins: afterwards it can only break off.
            if (chosen.any { shelf.open(it.id)?.fits == false }) return@alone page(v, 507, Page.note(words, words.full))
            head(v, 200, "Content-Type: application/zip\r\n" + attachment("Hed.zip") + CHUNKED)
            v.output.flush()
            val cancelled = listen(v)
            val chunks = Chunks(v.output)
            val names = HashSet<String>()
            var whole = 0
            val zip = ZipOutputStream(BufferedOutputStream(chunks, PIECE))
            try {
                zip.setLevel(Deflater.NO_COMPRESSION) // sound does not shrink, and an entry that is only stored needs its size in advance
                for (i in chosen) {
                    val p = shelf.open(i.id) ?: continue // locked or removed a moment ago
                    if (!p.fits) throw IOException("serve: no room")
                    leaves(v, i.id, p)
                    zip.putNextEntry(ZipEntry(another(safe(p.name), names)))
                    give(p, zip, cancelled)
                    zip.closeEntry()
                    whole++
                }
                zip.close()
            } catch (e: Throwable) {
                chunks.dead = true // what closing writes would make half an archive look like a whole one
                runCatching { zip.close() }
                throw e
            }
            chunks.end()
            tell { copy(sent = sent + whole) }
        }
        if (!free) page(v, 503, Page.note(words, words.busy))
    }

    private fun upload(v: Visit, r: Request) {
        val length = length(r)
        // A page elsewhere cannot add a header without asking first, and that is never allowed.
        val name = r.headers["x-name"] ?: throw No(400)
        if (length == 0L) return word(v, 400, Took.SILENT.name) // an empty file, said in a word that the page knows
        val now = System.currentTimeMillis()
        val changed = r.headers["x-changed"]?.toLongOrNull()?.coerceIn(1, now) ?: now
        val body = Body(v.input, length)
        var code = 503
        var said = "busy"
        // Refused at once, all of it would be sent for nothing. Not read while it waits, so the browser holds it back.
        alone(v, TURN) {
            if (length > shelf.room()) {
                code = 507
                said = Took.FULL.name
            } else {
                tell { copy(receiving = true) }
                code = 200
                said = try {
                    shelf.take(title(name), changed, length, body).name
                } catch (e: Exception) {
                    log(e)
                    Took.UNREADABLE.name
                }
            }
        }
        // The rest of the file is read first: a browser that is answered while it still sends shows only that the network failed.
        runCatching { body.drain() }
        word(v, code, said) // after its turn ended, so the file that follows does not find it taken
    }

    /** A word that the script of the page knows. */
    private fun word(v: Visit, code: Int, word: String) = send(v, code, "text/plain; charset=utf-8", word.lowercase())

    private fun head(v: Visit, code: Int, more: String) = v.output.write("HTTP/1.1 $code ${REASONS[code]}\r\n$more$ALWAYS\r\n".toByteArray())

    private fun send(v: Visit, code: Int, type: String, body: String, more: String = "") {
        val b = body.toByteArray()
        head(v, code, "Content-Type: $type\r\nContent-Length: ${b.size}\r\n$more")
        v.output.write(b)
    }

    private fun page(v: Visit, code: Int, html: String) = send(v, code, "text/html; charset=utf-8", html)

    /** The kind of error and the line, never what was asked for. */
    private fun log(e: Throwable) = Logger.getLogger("HED").warning("serve: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")

    /**
     * What a parcel writes into. With a [size] it lets not one byte too many through, and holds the last one back until [end]:
     * a browser that was told the length never takes a file that went wrong for a whole one.
     */
    private class Whole(private val out: OutputStream, private val size: Long) : OutputStream() {
        private var n = 0L
        private var last = 0
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            if (size >= 0 && len > size - n) throw IOException("serve: longer than said")
            n += len
            if (n == size) {
                last = b[off + len - 1].toInt()
                out.write(b, off, len - 1)
            } else out.write(b, off, len)
        }
        override fun flush() = out.flush()
        fun end() {
            if (size >= 0 && n != size) throw IOException("serve: shorter than said")
            if (size > 0) out.write(last)
            out.flush()
        }
    }

    /** An answer whose length is not known. Only [end] says that all of it went. */
    private class Chunks(private val out: OutputStream) : OutputStream() {
        /** Nothing more goes. */
        var dead = false
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0 || dead) return
            out.write("${len.toString(16)}\r\n".toByteArray())
            out.write(b, off, len)
            out.write("\r\n".toByteArray())
        }
        override fun flush() = out.flush()
        fun end() {
            out.write("0\r\n\r\n".toByteArray())
            out.flush()
        }
    }

    /** The file inside a request: [left] bytes and not one more. A connection that ends before them is an error, never the end of the file. */
    internal class Body(private val from: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left <= 0) return -1
            val n = from.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw IOException("serve: cut short")
            left -= n
            return n
        }
        /** All that is left, however much was declared: a sender that stops is cut off by [watch]. */
        fun drain() {
            val b = ByteArray(PIECE)
            while (read(b, 0, b.size) >= 0) continue
        }
    }

    private companion object {
        const val COOKIE = "__Host-hed"
        const val HEAD = 16 shl 10
        const val HEAD_TIME = 15_000L
        const val STILL = 60_000L
        const val IDLE = 600_000L
        const val TICK = 200L
        const val LINGER = 2_000
        /** How long a file that comes in waits for the transfer before it. */
        const val TURN = 240_000L
        const val FORM = 64L shl 10
        const val MOST = 8
        const val MOST_UNKNOWN = 4
        const val TRIES = 5
        const val PIECE = 16 shl 10
        const val CHUNKED = "Transfer-Encoding: chunked\r\n"
        /**
         * On every answer. Not `no-referrer`: with it a browser says `Origin: null` when it sends a form.
         * `img-src data:` is for the empty icon of the page, which keeps a browser from asking for one. No picture comes from any address.
         */
        const val ALWAYS = "Connection: close\r\n" +
            "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'self'; img-src data:; frame-ancestors 'none'; base-uri 'none'\r\n" +
            "X-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\nReferrer-Policy: same-origin\r\nCross-Origin-Resource-Policy: same-origin\r\n"
        /** Twice any of these, and it is not clear which was meant. */
        val ONCE = setOf("host", "origin", "cookie", "content-length")
        val PATHS = setOf("/", "/app.js", "/app.css", "/code", "/zip", "/up", "/turn")
        val REASONS = mapOf(
            200 to "OK", 303 to "See Other", 400 to "Bad Request", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 411 to "Length Required",
            413 to "Content Too Large", 431 to "Request Header Fields Too Large", 503 to "Service Unavailable", 507 to "Insufficient Storage",
        )
    }
}

/**
 * The name a file had on the computer, as a title: decoded once, the last part of any path, without the extension and
 * without what plays tricks on a screen. Empty when it cannot be read.
 */
internal fun title(sent: String): String {
    if (sent.length > 3000) return ""
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < sent.length) {
        if (sent[i] == '%') {
            val hex = sent.substring(i + 1, minOf(i + 3, sent.length))
            if (hex.length != 2 || hex.any { it !in "0123456789abcdefABCDEF" }) return ""
            bytes.write(hex.toInt(16))
            i += 3
        } else {
            if (sent[i] !in ' '..'~') return ""
            bytes.write(sent[i++].code)
        }
    }
    val name = runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString() }.getOrNull() ?: return ""
    val title = name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\p{Cc}\\p{Cf}]"), "").substringBeforeLast('.').trim().take(200)
    return if (title.lastOrNull()?.isHighSurrogate() == true) title.dropLast(1) else title
}

/** A file name and nothing else: no path, and nothing that plays tricks on a screen. */
private fun safe(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cc}\\p{Cf}]"), " ").trim(' ', '.').ifEmpty { "recording" }

/** The name goes as letters, digits and percent signs, so none can end the line of a header. */
private fun attachment(name: String) = "Content-Disposition: attachment; filename*=UTF-8''" + safe(name).toByteArray().joinToString("") {
    val c = (it.toInt() and 0xff).toChar()
    if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._") c.toString() else "%" + c.code.toString(16).padStart(2, '0')
} + "\r\n"

/** [name], or with a number after it when the ZIP has one like it already. Windows does not tell capitals apart. */
private fun another(name: String, used: MutableSet<String>): String {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    var free = name
    var i = 2
    while (!used.add(free.lowercase())) free = "${name.substring(0, dot)} (${i++})${name.substring(dot)}"
    return free
}
