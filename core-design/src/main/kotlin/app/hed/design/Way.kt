package app.hed.design

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/** A place in a recording that one can jump to: a marker or the start of a chapter. */
@Immutable
data class Stop(val ms: Long, val name: String?)

/** Both kinds in one order. A place that was cut out moves to where the sound goes on, and a chapter that begins next to a marker is the same place. */
fun together(markers: List<Stop>, chapters: List<Stop>, cuts: List<LongRange>, length: Long): List<Stop> {
    fun heard(all: List<Stop>) = all.map { s -> cuts.firstOrNull { s.ms in it }?.let { s.copy(ms = it.last + 1) } ?: s }.filter { it.ms < length - 1_000 }
    val marked = heard(markers)
    return (marked + heard(chapters).filter { c -> marked.none { abs(it.ms - c.ms) < 2_000 } }).distinctBy { it.ms }.sortedBy { it.ms }
}

/** What is around a place. Without a [previous] one there is still the beginning of the recording. */
@Immutable
data class Around(val previous: Stop?, val here: Stop?, val next: Stop?)

/** Of stops in order. Like in music players, back goes first to the start of the present one, and within [grace] from there to the one before it. */
fun List<Stop>.around(ms: Long, grace: Long = 3_000): Around {
    // A little ahead, so that whoever just jumped to a stop is at it and not before it.
    val i = binarySearchBy(ms + 300) { it.ms }.let { if (it < 0) -it - 2 else it }
    return Around(getOrNull(if (i >= 0 && ms - this[i].ms > grace) i else i - 1), getOrNull(i), getOrNull(i + 1))
}

/** The way back to [ms] after a long jump, offered [until] then. */
@Immutable
data class Trail(val ms: Long, val until: Long)

/** After a jump at [now]. Who jumps again while the way back is still offered is searching, and it goes on leading to where the search began. */
fun Trail?.after(from: Long, to: Long, now: Long, lasts: Long): Trail? {
    val home = if (this != null && now < until) ms else from
    return if (abs(to - home) > 15_000) Trail(home, now + lasts) else null
}

/** 1:02:03 and 12:34 as they are, and digits alone from the right: 1234 is 12:34. In milliseconds, or null when it is not a time. 90 seconds and 75 minutes are fine. */
fun typedTime(text: CharSequence): Long? {
    val t = text.trim()
    val parts = if (t.all(Char::isDigit)) (listOf(0) + colons(t.length).reversed() + t.length).zipWithNext { a, b -> t.substring(a, b) } else t.split(':', '.', ' ')
    if (parts.size > 3) return null
    return parts.fold(0L) { sum, p -> sum * 60 + (p.takeIf { it.length in 1..5 && it.all(Char::isDigit) }?.toLong() ?: return null) } * 1000
}

/** Where colons go in [digits] typed digits, the last one first. */
fun colons(digits: Int): List<Int> = listOf(digits - 2, digits - 4).filter { it > 0 }

/** How far the head goes for each step of a finger that drags along the strip, by how far away from it the finger is, in dp. */
fun pace(away: Float): Float = when {
    away < 40 -> 1f
    away < 100 -> 0.5f
    away < 160 -> 0.25f
    else -> 0.1f
}
