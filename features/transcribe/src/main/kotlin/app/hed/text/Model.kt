package app.hed.text

import android.content.Context
import android.net.Uri
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** The model that turns Hebrew speech into text. It is too large for the app, so the owner brings it once: from a file, or from the computer at home. */
class Model(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "models")
    private val prefs = ctx.getSharedPreferences("model", Context.MODE_PRIVATE)
    val file = File(dir, "speech.bin")
    val ready get() = file.exists()
    val name: String get() = prefs.getString("name", null) ?: "whisper"
    val bytes get() = file.length()

    class NotModel : IOException("not a model")
    class NoSpace : IOException("no space")

    fun import(uri: Uri, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val size = ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        (ctx.contentResolver.openInputStream(uri) ?: throw IOException("open")).use { import(it, size, null, cancelled, progress) }
    }

    /** Takes the place of the one before only when it is here in full. */
    fun import(from: InputStream, size: Long, sha256: String?, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        dir.mkdirs()
        val tmp = File(dir, "speech.tmp")
        if (size > 0 && dir.usableSpace < size + (500L shl 20)) throw NoSpace()
        try {
            val hex = receive(from, tmp, size, sha256, cancelled, progress)
            if (!tmp.renameTo(file)) throw IOException("rename")
            prefs.edit().putString("name", KNOWN[hex] ?: "whisper-" + hex.take(8)).apply()
        } finally {
            tmp.delete()
        }
    }

    fun remove() {
        dir.deleteRecursively()
    }

    /** Finds where somebody speaks. Small, so it is part of the app. */
    fun voice(): File = File(ctx.filesDir, "voice-6.2.0.bin").also { f ->
        if (f.exists()) return@also
        val tmp = File(f.path + ".tmp")
        ctx.assets.open("silero-v6.2.0.bin").use { i -> tmp.outputStream().use { i.copyTo(it) } }
        tmp.renameTo(f)
    }
}

private val KNOWN = mapOf(
    "123a936e686b06d45b52dc1790251a1418841352ca94079ae643d57893ffc9a6" to "ivrit.ai turbo q8",
    "6c1da92e8e41dd64b8cc402eee7eb7a433d2152567e1a4d9cf181fefcc67a572" to "ivrit.ai turbo q5",
    "c8090411113357097bfafc2b8e228ec1639fa7f5fe4ecb5d054ac0ccef8641b1" to "ivrit.ai turbo",
)

/** How many parts a model of the supported shape has. */
private const val PARTS = 587

/** Copies a model to [to] and says its hash. Only one of the right shape that is here in full gets through. */
internal fun receive(from: InputStream, to: File, size: Long, sha256: String?, cancelled: () -> Boolean, progress: (Float) -> Unit, parts: Int = PARTS): String {
    val sha = MessageDigest.getInstance("SHA-256")
    val head = ByteArray(48)
    var got = 0
    var done = 0L
    FileOutputStream(to).use { out ->
        val b = ByteArray(1 shl 18)
        while (true) {
            if (cancelled()) throw CancellationException()
            val n = from.read(b)
            if (n < 0) break
            // One read may bring less than the beginning that is looked at.
            if (got < head.size) {
                val more = minOf(n, head.size - got)
                b.copyInto(head, got, 0, more)
                got += more
                if (got == head.size) check(head)
            }
            out.write(b, 0, n)
            sha.update(b, 0, n)
            done += n
            if (size > 0) progress(done.toFloat() / size)
        }
        out.fd.sync()
    }
    if (got < head.size) throw Model.NotModel()
    val hex = sha.digest().joinToString("") { "%02x".format(it) }
    // A file that was copied only in part starts well and ends badly.
    if (size > 0 && done != size || sha256 != null && hex != sha256) throw Model.NotModel()
    // With no hash to compare and no model that we know, the file itself has to tell that it is all here.
    if (sha256 == null && hex !in KNOWN && !whole(to, parts)) throw Model.NotModel()
    return hex
}

/** The first bytes tell the family. Only the "turbo" shape of the large model is supported: it is the only one whose word times we know how to read. */
private fun check(head: ByteArray) {
    val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
    if (h.getInt(0) != 0x67676d6c || h.getInt(4) != 51866 || h.getInt(20) != 32 || h.getInt(36) != 4) throw Model.NotModel()
}

/** Whether a model file is all here: every part it announces, and nothing missing at the end. A kind of number not known here passes. */
internal fun whole(f: File, parts: Int = PARTS): Boolean {
    RandomAccessFile(f, "r").use { r ->
        val end = r.length()
        fun int() = Integer.reverseBytes(r.readInt())
        fun skip(n: Long) {
            if (n < 0 || n > end - r.filePointer) throw EOFException()
            r.seek(r.filePointer + n)
        }
        try {
            skip(48) // the magic number and eleven numbers about the shape
            skip(4L * int() * int()) // the sound filters: rows, columns, and a number for each
            repeat(int()) { skip(int().toLong()) } // the words
            var found = 0
            while (r.filePointer < end) {
                val dims = int()
                val name = int()
                val type = int()
                if (dims !in 0..4) return false
                var count = 1L
                repeat(dims) { count *= int() }
                skip(name.toLong())
                // Bytes for so many numbers, as ggml packs them.
                val (size, block) = when (type) { 0 -> 4 to 1; 1 -> 2 to 1; 2 -> 18 to 32; 3 -> 20 to 32; 6 -> 22 to 32; 7 -> 24 to 32; 8 -> 34 to 32; else -> return true }
                skip(count / block * size)
                found++
            }
            return found == parts
        } catch (_: EOFException) {
            return false
        }
    }
}
