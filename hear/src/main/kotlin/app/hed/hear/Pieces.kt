package app.hed.hear

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer

/** Cuts text into the pieces that the meaning model knows, the most likely way (SentencePiece, unigram). */
class Pieces(file: File) {
    private val ids = HashMap<String, Int>(400_000)
    private val scores = ArrayList<Float>(260_000)
    private var longest = 1
    private val unknown: Float

    init {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        fun number(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                val x = b.get().toInt()
                v = v or ((x and 0x7F).toLong() shl shift)
                if (x >= 0) return v
                shift += 7
            }
        }
        fun skip(kind: Int) {
            when (kind) {
                0 -> number()
                1 -> b.position(b.position() + 8)
                2 -> number().toInt().let { b.position(b.position() + it) }
                5 -> b.position(b.position() + 4)
                else -> error("pieces")
            }
        }
        while (b.hasRemaining()) {
            val key = number().toInt()
            if (key != (1 shl 3 or 2)) { skip(key and 7); continue }
            val end = number().toInt() + b.position()
            var text = ""
            var score = 0f
            var type = 1
            while (b.position() < end) {
                val k = number().toInt()
                when (k) {
                    1 shl 3 or 2 -> text = ByteArray(number().toInt()).also(b::get).decodeToString()
                    2 shl 3 or 5 -> score = b.getFloat()
                    3 shl 3 -> type = number().toInt()
                    else -> skip(k and 7)
                }
            }
            if (type == 1) {
                ids[text] = scores.size
                longest = maxOf(longest, text.length)
            }
            scores += score
        }
        unknown = scores.min() - 10
    }

    /** With the marks of the beginning and the end, at most [most] in all. The model counts one more than the file does. */
    fun of(text: String, most: Int): LongArray {
        val s = "▁" + Normalizer.normalize(text, Normalizer.Form.NFKC).filter { it == '\t' || it == '\n' || Character.getType(it).let { t -> t != Character.CONTROL.toInt() && t != Character.FORMAT.toInt() } }
            .trim().split(Regex("\\s+")).joinToString("▁")
        val best = FloatArray(s.length + 1) { Float.NEGATIVE_INFINITY }
        val from = IntArray(s.length + 1)
        val id = IntArray(s.length + 1)
        best[0] = 0f
        for (i in s.indices) {
            if (best[i] == Float.NEGATIVE_INFINITY) continue
            val one = if (s[i].isHighSurrogate() && i + 1 < s.length) 2 else 1
            var single = false
            for (j in i + 1..minOf(s.length, i + longest)) {
                val p = ids[s.substring(i, j)] ?: continue
                if (j == i + one) single = true
                if (best[i] + scores[p] > best[j]) { best[j] = best[i] + scores[p]; from[j] = i; id[j] = p + 1 }
            }
            if (!single && best[i] + unknown > best[i + one]) { best[i + one] = best[i] + unknown; from[i + one] = i; id[i + one] = UNKNOWN }
        }
        val out = ArrayList<Long>()
        var at = s.length
        while (at > 0) {
            // Several unknown letters in a row are one unknown piece.
            if (id[at] != UNKNOWN || out.lastOrNull() != UNKNOWN.toLong()) out += id[at].toLong()
            at = from[at]
        }
        return longArrayOf(0) + out.asReversed().take(most - 2) + 2L
    }

    private companion object {
        const val UNKNOWN = 3
    }
}
