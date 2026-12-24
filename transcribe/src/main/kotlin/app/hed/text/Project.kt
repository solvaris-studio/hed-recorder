package app.hed.text

import java.io.IOException
import java.io.InputStream
import java.net.URI

/** Where the app comes from: the project page, the models it offers, and whether there is a newer version. */
object Project {
    private const val PATH = "solvaris-studio/hed-recorder"
    const val PAGE = "https://github.com/$PATH"
    const val ISSUES = "$PAGE/issues"
    const val PRIVACY = "$PAGE/blob/main/PRIVACY.md"
    const val RELEASES = "$PAGE/releases"
    internal const val NEWEST = "https://api.github.com/repos/$PATH/releases?per_page=30"

    /** The models, exactly as they were tried. A file that is different by one letter is not taken. */
    enum class File(internal val id: String, internal val asset: String, val bytes: Long, val sha256: String) {
        SPEECH("speech", "ivrit-ai-whisper-turbo-q8.bin", 874_188_075, "123a936e686b06d45b52dc1790251a1418841352ca94079ae643d57893ffc9a6"),
        LIVE("live", "live.zip", 72_324_095, "120274cdc28c9ae11773529e2a481614770850edc22146502317344c1dfa0ce3"),
        MEANING("meaning", "meaning.zip", 123_123_894, "86d58dd3416c0fe6793e3ab3d5b618a1579163a7736c7497017fe18df7198ac3");

        internal val url get() = "$PAGE/releases/download/models-1/$asset"

        companion object {
            fun of(pack: String) = entries.first { it.id == pack }
        }
    }

    /** The files of this project, and the two places where GitHub keeps them. */
    fun allows(url: String): Boolean = runCatching { URI(url) }.getOrNull()?.let { u ->
        u.scheme == "https" && ".." !in u.rawPath && "%2" !in u.rawPath && when (u.rawAuthority) {
            "github.com" -> u.rawPath.startsWith("/$PATH/releases/download/models-")
            "release-assets.githubusercontent.com", "objects.githubusercontent.com" -> true
            else -> false
        }
    } ?: false

    /** The newest version among [tags] when it is newer than [mine]. Tags of anything else are passed over. */
    fun newer(tags: List<String>, mine: String): String? {
        fun parts(v: String) = Regex("""v?(\d{1,4})\.(\d{1,4})\.(\d{1,4})""").matchEntire(v)?.destructured?.toList()?.map(String::toInt)
        val order = compareBy<List<Int>>({ it[0] }, { it[1] }, { it[2] })
        val here = parts(mine) ?: return null
        return tags.mapNotNull(::parts).maxWithOrNull(order)?.takeIf { order.compare(it, here) > 0 }?.joinToString(".")
    }
}

/** A long file from the network that goes on from where it broke. [open] begins at a place in it. [go] throws when it should stop. */
internal class Steady(private val size: Long, private val go: () -> Unit = {}, private val wait: (Int) -> Unit = { n -> repeat(5 shl n) { go(); Thread.sleep(200) } }, private val open: (Long) -> InputStream) : InputStream() {
    private var from: InputStream? = null
    private var at = 0L
    private var looked = 0L
    private var broke = 0

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

    override fun read(to: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (at >= size) return -1
        while (true) {
            if (from == null || at - looked > 1 shl 20) {
                go()
                looked = at
            }
            try {
                val s = from ?: open(at).also { from = it }
                val n = s.read(to, off, minOf(len.toLong(), size - at).toInt())
                if (n < 0) throw IOException("cut")
                at += n
                broke = 0
                return n
            } catch (e: IOException) {
                close()
                if (e is Gate.Blocked || e is Gate.Refused || ++broke > 5) throw if (e is Gate.Blocked || e is Gate.Refused) e else Gate.Away(e)
                wait(broke)
            }
        }
    }

    override fun close() {
        runCatching { from?.close() }
        from = null
    }
}
