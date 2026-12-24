package app.hed.text

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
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
            val sha = MessageDigest.getInstance("SHA-256")
            var done = 0L
            FileOutputStream(tmp).use { out ->
                val b = ByteArray(1 shl 18)
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = from.read(b)
                    if (n < 0) break
                    if (done == 0L) check(b, n)
                    out.write(b, 0, n)
                    sha.update(b, 0, n)
                    done += n
                    if (size > 0) progress(done.toFloat() / size)
                }
                out.fd.sync()
            }
            val hex = sha.digest().joinToString("") { "%02x".format(it) }
            // A file that was copied only in part starts well and ends badly.
            if (size > 0 && done != size || sha256 != null && hex != sha256) throw NotModel()
            if (!tmp.renameTo(file)) throw IOException("rename")
            prefs.edit().putString("name", KNOWN[hex] ?: "whisper-" + hex.take(8)).apply()
        } finally {
            tmp.delete()
        }
    }

    /** The first bytes tell the family. Only the "turbo" shape of the large model is supported: it is the only one whose word times we know how to read. */
    private fun check(b: ByteArray, n: Int) {
        if (n < 48) throw NotModel()
        val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (h.getInt(0) != 0x67676d6c || h.getInt(4) != 51866 || h.getInt(20) != 32 || h.getInt(36) != 4) throw NotModel()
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

    private companion object {
        val KNOWN = mapOf(
            "123a936e686b06d45b52dc1790251a1418841352ca94079ae643d57893ffc9a6" to "ivrit.ai turbo q8",
            "6c1da92e8e41dd64b8cc402eee7eb7a433d2152567e1a4d9cf181fefcc67a572" to "ivrit.ai turbo q5",
            "c8090411113357097bfafc2b8e228ec1639fa7f5fe4ecb5d054ac0ccef8641b1" to "ivrit.ai turbo",
        )
    }
}
