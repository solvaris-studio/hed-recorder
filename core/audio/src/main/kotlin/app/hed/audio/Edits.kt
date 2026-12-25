package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject

/** Frames [from] up to, not including, [to]. */
data class Span(val from: Long, val to: Long) {
    val length get() = to - from
}

/** One thing the owner did. Places are always in the original recording, so the order never matters and every step can be taken back. */
data class Op(val type: Type, val from: Long = 0, val to: Long = 0, val value: Double = 0.0) {
    /** HIDE is for others: the owner still hears it, and whatever leaves the app has a tone in its place. */
    enum class Type { CUT, KEEP, LEVEL, FADE, HIDE }
}

/** Editing never touches the sound file. This list is all there is, and it is applied while playing and exporting. */
data class Edits(val ops: List<Op> = emptyList()) {
    val isEmpty get() = ops.isEmpty()

    /** In decibels. Zero leaves the sound as it was. */
    val gainDb get() = ops.lastOrNull { it.type == Op.Type.LEVEL }?.value ?: 0.0
    /** Seconds, at the beginning and at the end. */
    val fade get() = ops.lastOrNull { it.type == Op.Type.FADE }?.value ?: 0.0

    /** What is left out, in order and without overlaps. */
    fun removed(frames: Long): List<Span> = joined(
        ops.flatMap {
            when (it.type) {
                Op.Type.CUT -> listOf(Span(it.from, it.to))
                Op.Type.KEEP -> listOf(Span(0, it.from), Span(it.to, frames))
                else -> emptyList()
            }
        },
        frames,
    )

    /**
     * What nobody else hears or reads. A decoder may give a little more sound than the [frames] that were recorded, and that can be the end of what was said.
     * So what is hidden up to the end, or beyond it, has no end.
     */
    fun hidden(frames: Long): List<Span> = joined(ops.filter { it.type == Op.Type.HIDE }.map { Span(it.from, if (it.to < frames) it.to else Long.MAX_VALUE) }, Long.MAX_VALUE)

    private fun joined(spans: List<Span>, frames: Long): List<Span> {
        val all = spans.map { Span(it.from.coerceIn(0, frames), it.to.coerceIn(0, frames)) }.filter { it.length > 0 }.sortedBy { it.from }
        val joined = ArrayList<Span>()
        for (s in all) {
            val last = joined.lastOrNull()
            if (last != null && s.from <= last.to) joined[joined.size - 1] = Span(last.from, maxOf(last.to, s.to)) else joined += s
        }
        return joined
    }

    fun kept(frames: Long): List<Span> {
        val left = ArrayList<Span>()
        var at = 0L
        for (s in removed(frames)) {
            if (s.from > at) left += Span(at, s.from)
            at = s.to
        }
        if (at < frames) left += Span(at, frames)
        return left
    }

    fun length(frames: Long) = kept(frames).sumOf { it.length }

    /** Where a place in the original ends up, or null when it was cut out. */
    fun place(frame: Long, frames: Long): Long? {
        var before = 0L
        for (s in kept(frames)) {
            if (frame < s.from) return null
            if (frame < s.to) return before + frame - s.from
            before += s.length
        }
        return null
    }

    /** The place in the original that is [by] frames away, counting only what can be heard. So ten seconds back never lands in a cut. */
    fun step(frame: Long, by: Long, frames: Long): Long {
        val kept = kept(frames)
        val heard = kept.sumOf { (minOf(frame, it.to) - it.from).coerceAtLeast(0) }
        var left = (heard + by).coerceIn(0, kept.sumOf { it.length })
        for (s in kept) {
            if (left < s.length || s === kept.last()) return s.from + left
            left -= s.length
        }
        return frame
    }

    operator fun plus(op: Op) = Edits(ops + op)
    operator fun minus(op: Op) = Edits(ops - op)
    fun without(type: Op.Type) = Edits(ops.filter { it.type != type })

    fun toJson() = JSONArray(ops.map { JSONObject().put("op", it.type.name.lowercase()).put("from", it.from).put("to", it.to).put("value", it.value) })

    companion object {
        fun parse(a: JSONArray?): Edits = if (a == null) Edits() else Edits(
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Op(Op.Type.valueOf(it.getString("op").uppercase()), it.getLong("from"), it.getLong("to"), it.getDouble("value")) } },
        )
    }
}

/**
 * The markers of the recordings that a new one is made of, each at its place in it, at [rate] samples a second. One that was cut out is not there.
 * Nor is one inside a hidden part: the new sound has a tone there and no list of hidden parts goes with it, so nothing would keep its words from leaving.
 */
internal fun carried(parts: List<Pair<RecordingDir, Edits>>, infos: List<Info>, rate: Int): List<Marker> {
    val markers = mutableListOf<Marker>()
    var before = 0.0 // seconds
    parts.forEachIndexed { i, (d, e) ->
        val was = infos[i].meta.profile.spec.rate.toDouble()
        val gone = e.hidden(infos[i].frames)
        for (m in d.readUser().markers ?: infos[i].markers) {
            if (gone.any { m.frame >= it.from && m.frame < it.to }) continue
            e.place(m.frame, infos[i].frames)?.let { markers += m.copy(frame = ((before + it / was) * rate).toLong()) }
        }
        before += e.length(infos[i].frames) / was
    }
    return markers.sortedBy { it.frame }
}
