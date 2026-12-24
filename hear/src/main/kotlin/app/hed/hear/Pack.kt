package app.hed.hear

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream

/**
 * A small model that the owner adds, as one zip file. Only the files that are known here are taken, by their fingerprints:
 * a model is a program for the engine that runs it, so an unknown one is never opened.
 */
enum class Pack(val id: String, private val known: Map<String, String>) {
    LIVE("live", mapOf(
        "encoder.int8.onnx" to "6c6febcb74a09435315a1d872a6539f6e7fc2c333533f14c74edc0e85c49ffcd", "decoder.int8.onnx" to "feb03e7c8aa761593a9284a6fa1e91259be3702de75f630062256c1a59c5a906", "joiner.int8.onnx" to "1d2c6d8e6dabc5eb52de52e95718e9bdfbffbfe7ead3808fb5ffd74e83bd9cae", "tokens.txt" to "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a",
    )),
    MEANING("meaning", mapOf(
        "model_int8.onnx" to "4d24e2bc01a447951524466ef533e52944bf48509e6552810bcee1a2711cb02c",
        "sentencepiece.bpe.model" to "cfc8146abe2a0488e9e2a0c56de7952f7c11ab059eca145a0a727afce0db2865",
    ));

    class NotPack : IOException("not a pack")
    class NoSpace : IOException("no space")

    fun dir(ctx: Context) = File(ctx.filesDir, "models-$id")
    fun ready(ctx: Context) = dir(ctx).isDirectory
    fun bytes(ctx: Context) = dir(ctx).listFiles().orEmpty().sumOf { it.length() }
    fun remove(ctx: Context) { dir(ctx).deleteRecursively() }

    /** Nothing changes before all of it is here. */
    fun import(ctx: Context, from: InputStream, size: Long, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val tmp = File(ctx.filesDir, "models-$id.tmp").apply { deleteRecursively(); check(mkdirs()) }
        try {
            if (tmp.usableSpace < maxOf(size, 0) + (300L shl 20)) throw NoSpace()
            unpack(from, tmp, cancelled) { if (size > 0) progress((it.toFloat() / size).coerceAtMost(1f)) }
            dir(ctx).deleteRecursively()
            if (!tmp.renameTo(dir(ctx))) throw IOException("rename")
        } finally {
            tmp.deleteRecursively()
        }
    }

    internal fun unpack(from: InputStream, to: File, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        val left = known.toMutableMap()
        var done = 0L
        val b = ByteArray(1 shl 18)
        val zip = ZipInputStream(from.buffered(1 shl 18))
        while (true) {
            val e = (try { zip.nextEntry } catch (_: java.util.zip.ZipException) { throw NotPack() }) ?: break
            // The name is only looked up, and never becomes a path by itself.
            val name = e.name.substringAfterLast('/')
            val print = left.remove(name) ?: continue
            val sha = MessageDigest.getInstance("SHA-256")
            FileOutputStream(File(to, name)).use { out ->
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = zip.read(b)
                    if (n < 0) break
                    out.write(b, 0, n)
                    sha.update(b, 0, n)
                    done += n
                    if (done > MOST) throw NotPack()
                    progress(done)
                }
                out.fd.sync()
            }
            if (sha.digest().joinToString("") { "%02x".format(it) } != print) throw NotPack()
        }
        if (left.isNotEmpty()) throw NotPack()
    }

    companion object {
        private const val MOST = 300L shl 20

        /** Which one a file is, by the name of the first thing in it. Null when it is no zip file, or another one. */
        fun of(from: InputStream): Pack? = runCatching {
            val zip = ZipInputStream(from.buffered())
            generateSequence { zip.nextEntry }.take(5).map { it.name.substringAfterLast('/') }.firstNotNullOfOrNull { n -> entries.find { n in it.known } }
        }.getOrNull()
    }
}
