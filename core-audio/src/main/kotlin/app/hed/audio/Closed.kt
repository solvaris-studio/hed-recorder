package app.hed.audio

import android.content.Context
import android.media.MediaDataSource
import org.json.JSONObject
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The key of the locked recordings. It comes from a code that the owner wrote down, and the phone keeps the code closed in its own key store.
 * When the phone lost what closes it, for example after moving to another phone, the code opens everything again.
 */
object Keys {
    enum class State { /** No code was ever made. */ NONE, READY, /** There is a code, and only the owner knows it now. */ LOST }

    /** The key is not here, or it is another one. */
    class Missing : IOException("lock: no key")

    @Volatile private var file: File? = null
    @Volatile private var safe: Pair<(String) -> String, (String) -> String>? = null
    @Volatile private var master: ByteArray? = null
    private var root: File? = null

    internal fun init(ctx: Context) {
        if (file == null) Safe("lock").let { init(File(ctx.filesDir, "lock-key"), it::seal, it::open, File(ctx.filesDir, "recordings")) }
    }

    /** [seal] and [open] are the phone's key store, and something simpler in a test. */
    fun init(at: File, seal: (String) -> String, open: (String) -> String, recordings: File? = null) = synchronized(this) {
        master = null
        root = recordings
        safe = seal to open
        file = at
    }

    /** What the owner wrote down, or null when the phone cannot tell. */
    fun code(): String? = runCatching { safe!!.second(JSONObject(file!!.readText()).getString("code")) }.getOrNull()

    /** Something that is closed here, to try a code on. Also when the file of the key is gone, nothing new may be made in its place. */
    private fun samples(): Sequence<ByteArray> = root?.list()?.asSequence()?.filter { File(root, "$it/${RecordingDir.SHUT}").exists() }?.mapNotNull { id ->
        runCatching { Base64.getDecoder().decode(JSONObject(File(root, "$id/user.json").readText()).getString("closed")) }.getOrNull()
    }.orEmpty()

    val state: State get() = if (key() != null) State.READY else if (file?.exists() == true || samples().any()) State.LOST else State.NONE

    /** Read again after a failure, because the key store sometimes only needs a moment. Another process may have made the code since. */
    internal fun key(): ByteArray? = master ?: synchronized(this) { master ?: code()?.let(::of)?.takeIf { name(it) == known() }?.also { master = it } }

    private fun known(): String? = runCatching { JSONObject(file!!.readText()).getString("id") }.getOrNull()

    /** Keeps [code] on this phone. False when it is not the one that closed what is here. */
    @Synchronized fun set(code: String): Boolean {
        val key = of(code)
        val right = known()?.let { it == name(key) } ?: if (samples().none()) null else samples().any { s -> runCatching { Closed.from(s, key) }.isSuccess } // one of them may be damaged
        if (right == false) return false
        // It opens what is here, also on a phone whose key store does not work any more.
        if (right == true) master = key
        try {
            keep(code, key)
        } catch (e: Exception) {
            if (right == true) return true
            file!!.delete() // nothing was closed with it yet
            throw e
        }
        master = key
        return true
    }

    private fun keep(code: String, key: ByteArray) {
        val before = runCatching { JSONObject(file!!.readText()) }.getOrElse { JSONObject().put("v", 1) }
        file!!.writeAtomically(before.put("id", name(key)).put("code", safe!!.first(code)).toString())
        // Nothing is closed with a key that cannot be read back.
        if (this.code() != code) throw IOException("lock: key store")
    }

    /** A code of another phone, from before. It only opens what comes back from its backup. */
    fun also(code: String) = synchronized(this) {
        val o = JSONObject(file!!.readText())
        file!!.writeAtomically(o.put("also", (o.optJSONArray("also") ?: org.json.JSONArray()).put(safe!!.first(code))).toString())
    }

    /** Every code that is known here, the one in use first. */
    fun codes(): List<String> = listOfNotNull(code()) + runCatching {
        JSONObject(file!!.readText()).optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { i -> runCatching { safe!!.second(a.getString(i)) }.getOrNull() } }.orEmpty()
    }.getOrDefault(emptyList())

    internal fun of(code: String) = mac("hed lock v1".toByteArray(), code.toByteArray())
    private fun name(key: ByteArray) = mac(key, "id".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    internal fun mac(key: ByteArray, what: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(what)
}

/** Reads a file from any place in it, whether it is closed or not. */
interface Bytes : Closeable {
    val size: Long
    /** As many as there are up to [length], or -1 at the end. */
    fun read(at: Long, to: ByteArray, offset: Int, length: Int): Int
}

/**
 * Files that only the key of the locked recordings opens. Any place in them can be read without what is before it, so playing and jumping work as always.
 *
 *   8 bytes   the mark
 *   16 bytes  chosen at random. Together with the key it makes a key for this file only
 *   8 bytes   how long the file really is
 *   pieces of 64 KB, each with its own 16 bytes that tell whether anything in it was changed
 */
object Closed {
    /** What is there is not what was written. */
    class Damaged : IOException("lock: damaged")

    private val MARK = "HEDLOCK1".toByteArray()
    private const val HEAD = 32
    private const val PIECE = 1 shl 16
    private const val TAG = 16
    private const val AES = "AES/GCM/NoPadding"

    private fun head(f: File): ByteArray? = if (f.length() < HEAD) null else f.inputStream().use { i ->
        ByteArray(HEAD).takeIf { b -> i.readFully(b) == HEAD && MARK.indices.all { b[it] == MARK[it] } }
    }

    fun isClosed(f: File): Boolean = head(f) != null

    /** How long the file is when it is open. */
    fun size(f: File): Long = head(f)?.let { ByteBuffer.wrap(it).getLong(24) } ?: f.length()

    fun open(f: File): Bytes = head(f)?.let { Pieces(f, it) } ?: Plain(f)

    fun stream(f: File): InputStream = if (isClosed(f)) Flow(open(f)) else f.inputStream()
    fun bytes(f: File): ByteArray = stream(f).use { it.readBytes() }
    fun text(f: File): String = bytes(f).toString(Charsets.UTF_8)

    internal fun of(plain: ByteArray): ByteArray = java.io.ByteArrayOutputStream().also { write(plain.inputStream(), plain.size.toLong(), it) }.toByteArray()

    internal fun from(closed: ByteArray, key: ByteArray? = Keys.key()): ByteArray {
        if (closed.size < HEAD || !MARK.indices.all { closed[it] == MARK[it] }) throw Damaged()
        val head = closed.copyOf(HEAD)
        val c = Pieced(head, key)
        val out = java.io.ByteArrayOutputStream()
        var at = HEAD
        for (i in 0 until c.count) {
            val n = c.length(i)
            if (at + n + TAG > closed.size) throw Damaged()
            out.write(c.open(i, closed, at, n + TAG))
            at += n + TAG
        }
        return out.toByteArray()
    }

    private fun write(from: InputStream, size: Long, to: java.io.OutputStream) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val head = ByteBuffer.allocate(HEAD).put(MARK).put(salt).putLong(size).array()
        val c = Pieced(head)
        to.write(head)
        val b = ByteArray(PIECE)
        for (i in 0 until c.count) {
            val n = c.length(i)
            if (from.readFully(b, n) != n) throw EOFException()
            to.write(c.close(i, b, n))
        }
        if (from.read() >= 0) throw IOException("lock: the file grew")
    }

    /**
     * Closes one file. What was written is read back and compared with what went in, and only then takes its place.
     * Whatever stops it in the middle, the file is there: as it was, or closed.
     */
    fun close(f: File) {
        if (!f.exists() || isClosed(f)) return
        swap(f) { tmp ->
            val before = MessageDigest.getInstance("SHA-256")
            FileOutputStream(tmp).use { o ->
                val out = o.buffered(1 shl 17)
                java.security.DigestInputStream(f.inputStream(), before).use { write(it, f.length(), out) }
                out.flush()
                o.fd.sync()
            }
            before.digest()
        }
    }

    /**
     * Makes it an ordinary file again, as carefully. With [patch], a piece that was damaged on the disk becomes silence instead of keeping everything else closed.
     * At least one piece has to be whole, because otherwise it is the key that is wrong.
     */
    fun unclose(f: File, patch: Boolean = false) {
        if (!f.exists() || !isClosed(f)) return
        swap(f) { tmp ->
            val from = Pieces(f, head(f)!!, patch)
            val before = MessageDigest.getInstance("SHA-256")
            FileOutputStream(tmp).use { o ->
                java.security.DigestInputStream(Flow(from), before).use { it.copyTo(o, 1 shl 17) }
                o.fd.sync()
            }
            if (from.lost > 0 && from.whole == 0) throw Damaged()
            before.digest()
        }
    }

    private fun swap(f: File, make: (File) -> ByteArray) {
        val tmp = File(f.parentFile, "${f.name}.tmp")
        val changed = f.lastModified()
        try {
            val before = make(tmp)
            val after = MessageDigest.getInstance("SHA-256")
            stream(tmp).use { i -> val b = ByteArray(1 shl 17); while (true) { val n = i.read(b); if (n < 0) break; after.update(b, 0, n) } }
            if (!before.contentEquals(after.digest()) || f.lastModified() != changed) throw Damaged()
            tmp.replace(f)
        } finally {
            tmp.delete()
        }
    }

    private class Pieced(private val head: ByteArray, master: ByteArray? = Keys.key()) {
        val size = ByteBuffer.wrap(head).getLong(24)
        val count: Int
        private val key = SecretKeySpec(Keys.mac(master ?: throw Keys.Missing(), "file".toByteArray() + head.copyOfRange(8, 24)), "AES")

        init {
            if (size < 0 || size > PIECE.toLong() * Int.MAX_VALUE) throw Damaged()
            count = ((size + PIECE - 1) / PIECE).toInt()
        }

        fun length(i: Int) = minOf(PIECE.toLong(), size - i.toLong() * PIECE).toInt()

        private fun cipher(mode: Int, i: Int) = Cipher.getInstance(AES).apply {
            // Every file has its own key, so the number of the piece is never used twice with the same one.
            init(mode, key, GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putInt(8, i).array()))
            updateAAD(head)
        }

        fun close(i: Int, b: ByteArray, n: Int): ByteArray = cipher(Cipher.ENCRYPT_MODE, i).doFinal(b, 0, n)
        fun open(i: Int, b: ByteArray, at: Int, n: Int): ByteArray = try {
            cipher(Cipher.DECRYPT_MODE, i).doFinal(b, at, n)
        } catch (_: GeneralSecurityException) {
            throw Damaged()
        }
    }

    private class Pieces(f: File, head: ByteArray, private val patch: Boolean = false) : Bytes {
        var whole = 0
        var lost = 0
        private val c = Pieced(head)
        private val file = RandomAccessFile(f, "r")
        private val raw = ByteArray(PIECE + TAG)
        private var have = -1
        private var piece = ByteArray(0)
        override val size = c.size

        @Synchronized override fun read(at: Long, to: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (at < 0 || at >= size) return -1
            var done = 0
            while (done < length && at + done < size) {
                val i = ((at + done) / PIECE).toInt()
                if (i != have) {
                    have = -1
                    val n = c.length(i) + TAG
                    piece = try {
                        file.seek(HEAD + i.toLong() * (PIECE + TAG))
                        try { file.readFully(raw, 0, n) } catch (_: EOFException) { throw Damaged() }
                        c.open(i, raw, 0, n).also { whole++ }
                    } catch (e: Damaged) {
                        if (!patch) throw e
                        lost++
                        ByteArray(n - TAG)
                    }
                    have = i
                }
                val from = ((at + done) % PIECE).toInt()
                val n = minOf(length - done, piece.size - from)
                piece.copyInto(to, offset + done, from, from + n)
                done += n
            }
            return done
        }

        override fun close() = file.close()
    }

    private class Plain(f: File) : Bytes {
        private val file = RandomAccessFile(f, "r")
        override val size = file.length()
        @Synchronized override fun read(at: Long, to: ByteArray, offset: Int, length: Int): Int {
            file.seek(at)
            return file.read(to, offset, length)
        }
        override fun close() = file.close()
    }

    private class Flow(private val b: Bytes) : InputStream() {
        private var at = 0L
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
        override fun read(to: ByteArray, off: Int, len: Int): Int = b.read(at, to, off, len).also { if (it > 0) at += it }
        override fun skip(n: Long): Long = n.coerceIn(0, b.size - at).also { at += it }
        override fun available(): Int = (b.size - at).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        override fun close() = b.close()
    }

    /** For the parts of Android that read sound by themselves. */
    class Source(f: File) : MediaDataSource() {
        private val b = open(f)
        override fun getSize() = b.size
        override fun readAt(at: Long, to: ByteArray, offset: Int, length: Int) = b.read(at, to, offset, length)
        override fun close() = b.close()
    }

    // A description that has to be read also without the key: what it says about the content is closed, and the rest is not.

    internal fun pack(full: JSONObject, open: JSONObject): JSONObject = open.put("closed", Base64.getEncoder().encodeToString(of(full.toString().toByteArray())))

    /** Null when the key is not here, or when it was damaged. */
    internal fun unpack(o: JSONObject): JSONObject? = if (!o.has("closed")) o else try {
        JSONObject(from(Base64.getDecoder().decode(o.getString("closed"))).toString(Charsets.UTF_8))
    } catch (_: Keys.Missing) {
        null
    } catch (_: Damaged) {
        null
    }
}

/** Writes the whole file or nothing, and closed when it belongs to a recording that is. */
fun File.save(text: String) {
    if (!File(parentFile, RecordingDir.SHUT).exists()) return writeAtomically(text)
    val tmp = File(parentFile, "$name.tmp")
    FileOutputStream(tmp).use {
        it.write(Closed.of(text.toByteArray()))
        it.fd.sync()
    }
    tmp.replace(this)
}
