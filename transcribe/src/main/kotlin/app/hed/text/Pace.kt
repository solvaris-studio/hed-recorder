package app.hed.text

import android.content.Context
import androidx.core.content.edit
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * How long is left, from how fast it really goes. [work]: how much there is, in whatever the speed is counted in. [from]: where in the progress the work itself begins.
 * [usual]: the speed of the times before, asked for once, when the work begins.
 */
class Pace(private val work: Float, private val from: Float = 0f, private val usual: () -> Float? = { null }) {
    /** At [at] it looked as if it would all be ready at [end]. Both in seconds. */
    private class Guess(val at: Double, val end: Double)

    private var began = -1.0
    private var at = 0.0
    private var first = 0f
    private var done = 0f
    private var before: Float? = null
    // What was done lately and how long it took. The older it is, the less it counts.
    private var much = 0.0
    private var long = 0.0
    private val guesses = ArrayDeque<Guess>()
    private var shown: Int? = null
    private var wrong = false

    /**
     * Minutes left, or zero for less than one. Null while nobody can tell. The number only goes down: when it turns out to have been too small
     * nothing is said until it is true again.
     */
    fun left(progress: Float, nowMs: Long): Int? {
        val p = (progress - from) / (1 - from)
        if (work <= 0 || p <= 0) return null
        val now = nowMs / 1000.0
        if (began < 0) { // the first piece also waited for the model to load, so the clock starts after it
            began = now
            at = now
            first = p
            done = p
            before = usual()
            return null
        }
        if (p > done && now > at) {
            val fade = exp((at - now) / FADE)
            much = much * fade + (p - done) * work
            long = long * fade + (now - at)
            at = now
            done = p
            // The times before are believed only while this one goes about as they did.
            val usual = before?.takeIf { much / long in it * 0.7..it * 1.4 }
            guess((1 - p) * work * if (usual == null) long / much else (long + TRUST) / (much + usual * TRUST), usual != null)
        }
        return shown?.takeIf { !wrong }
    }

    private fun guess(left: Double, known: Boolean) {
        guesses += Guess(at, at + left)
        while (guesses.size > ENOUGH && guesses[1].at <= at - STEADY) guesses.removeFirst()
        val steady = guesses.size >= ENOUGH && at - guesses.first().at >= STEADY && (known || at - began >= 2 * STEADY) &&
            guesses.maxOf { it.end } - guesses.minOf { it.end } <= maxOf(30.0, left / 4)
        val m = minutes(left)
        val old = shown
        if (steady && (old == null || m <= old)) {
            shown = m
            wrong = false
        } else if (old != null && left > (old * 1.25 + 1) * 60) wrong = true
    }

    /** What was measured this time, once it is enough to learn from. */
    fun speed(): Float? = if (began < 0 || at - began < STEADY) null else ((done - first) * work / (at - began)).toFloat()

    companion object {
        private const val STEADY = 20.0
        /** One piece is full of words and the next is almost silent. With fewer than these, a few quick ones in a row look like a quick phone. */
        private const val ENOUGH = 7
        /** What the times before said counts like this many seconds of this time. */
        private const val TRUST = 60.0
        /** A phone that got warm is slower than it was a few minutes ago. */
        private const val FADE = 180.0

        /** Nobody needs to know that it is 43 minutes and not 45. */
        internal fun minutes(seconds: Double): Int {
            val m = (seconds / 60).let { if (it < 0.75) 0 else maxOf(1, it.roundToInt()) }
            val step = if (m <= 15) 1 else if (m <= 60) 5 else 10
            return (m.toDouble() / step).roundToInt() * step
        }

        internal fun average(old: Float?, new: Float) = if (old == null) new else old * 0.7f + new * 0.3f
    }
}

/** How fast it went the last times, for each engine and model by its name. */
class Speeds(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("pace", Context.MODE_PRIVATE)
    operator fun get(name: String): Float? = prefs.getFloat(name, 0f).takeIf { it > 0 }

    fun learn(name: String, from: Pace) {
        val new = from.speed()?.takeIf { it > 0 } ?: return
        prefs.edit { putFloat(name, Pace.average(get(name), new)) }
    }
}
