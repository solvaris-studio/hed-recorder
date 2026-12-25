package app.hed.audio

import java.io.File
import java.io.FileInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** Sound that is pulled from one step to the next. Every step is a [Samples] around another one, and none keeps the whole recording in memory. */
interface Samples : AutoCloseable {
    val spec: AudioSpec

    /** Interleaved. Returns how many frames were read, never 0, or -1 at the end. */
    fun read(out: ShortArray, frames: Int): Int
    override fun close() {}
}

/** The audio of a WAV file this app wrote, also above 4 GB. */
class WavSamples(file: File, override val spec: AudioSpec) : Samples {
    private val input = Closed.stream(file).apply { skipFully(Wav.HEADER.toLong()) }
    private var left = Wav.dataBytes(file) / spec.bytesPerFrame
    private var bytes = ByteArray(0)

    override fun read(out: ShortArray, frames: Int): Int {
        val n = minOf(frames.toLong(), left).toInt()
        if (n == 0) return -1
        val size = n * spec.bytesPerFrame
        if (bytes.size < size) bytes = ByteArray(size)
        check(input.readFully(bytes, size) == size) { "short file" }
        for (i in 0 until n * spec.channels) out[i] = ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        left -= n
        return n
    }

    override fun close() = input.close()
}

/** Only the given stretches. A few milliseconds are smoothed wherever two of them meet, so a cut does not click. */
class KeptSamples(private val source: Samples, private val spans: List<Span>) : Samples {
    override val spec = source.spec
    private val ramp = (spec.rate / 250).coerceAtLeast(1)
    private var index = 0
    private var at = 0L // in the source
    private val waste = ShortArray(4096 * spec.channels)

    override fun read(out: ShortArray, frames: Int): Int {
        while (index < spans.size) {
            val s = spans[index]
            if (at >= s.to) { index++; continue }
            if (at < s.from) {
                val n = source.read(waste, minOf(4096L, s.from - at).toInt())
                if (n < 0) return -1
                at += n
                continue
            }
            val n = source.read(out, minOf(frames.toLong(), s.to - at).toInt())
            if (n < 0) return -1
            for (i in 0 until n) {
                val f = at + i
                val start = if (index > 0) (f - s.from + 1).toDouble() / ramp else 1.0
                val end = if (index < spans.size - 1) (s.to - f).toDouble() / ramp else 1.0
                val g = minOf(start, end)
                if (g < 1) for (c in 0 until spec.channels) out[i * spec.channels + c] = (out[i * spec.channels + c] * g).toInt().toShort()
            }
            at += n
            return n
        }
        return -1
    }

    override fun close() = source.close()
}

/** A tone instead of the given stretches. Nothing of what was there is left in it. */
class HiddenSamples(private val source: Samples, private val spans: List<Span>) : Samples {
    override val spec = source.spec
    private val ramp = (spec.rate / 200).coerceAtLeast(1)
    private var index = 0
    private var at = 0L

    override fun read(out: ShortArray, frames: Int): Int {
        val n = source.read(out, frames)
        for (i in 0 until n) {
            val f = at + i
            while (index < spans.size && f >= spans[index].to) index++
            val s = spans.getOrNull(index)?.takeIf { f >= it.from } ?: continue
            val soft = minOf(1.0, (f - s.from + 1).toDouble() / ramp, (s.to - f).toDouble() / ramp)
            val v = (LOUD * soft * sin(2 * PI * TONE * f / spec.rate)).toInt().toShort()
            for (c in 0 until spec.channels) out[i * spec.channels + c] = v
        }
        if (n > 0) at += n
        return n
    }

    override fun close() = source.close()

    companion object {
        const val TONE = 1000
        private const val LOUD = 3000.0 // about as loud as somebody who speaks quietly
    }
}

/** In at the beginning and out at the end. [length] is known in advance, because the end has to be recognized. */
class FadedSamples(private val source: Samples, private val length: Long, seconds: Double) : Samples {
    override val spec = source.spec
    private val fade = minOf((seconds * spec.rate).toLong(), length / 2)
    private var at = 0L

    override fun read(out: ShortArray, frames: Int): Int {
        val n = source.read(out, frames)
        for (i in 0 until n) {
            val g = gain(at + i, length, fade)
            if (g < 1) for (c in 0 until spec.channels) out[i * spec.channels + c] = (out[i * spec.channels + c] * g).toInt().toShort()
        }
        if (n > 0) at += n
        return n
    }

    override fun close() = source.close()

    companion object {
        /** Quarter of a sine, which sounds even. */
        fun gain(at: Long, length: Long, fade: Long): Double {
            if (fade <= 0) return 1.0
            val near = minOf(at, length - 1 - at)
            return if (near >= fade) 1.0 else if (near <= 0) 0.0 else sin(PI / 2 * near / fade)
        }
    }
}

/**
 * Makes the sound louder or quieter, and holds back the peaks that would distort. It looks 5 ms ahead,
 * so the volume goes down before a peak and not in it. What goes in comes out: the same number of samples, not moved.
 */
class Leveler(private val channels: Int, rate: Int, gainDb: Double) {
    @Volatile var gain = 10.0.pow(gainDb / 20)
    private val block = (rate / 200).coerceAtLeast(1) * channels
    private var waiting = ShortArray(block) // the block that leaves next
    private var waitingSize = 0
    private var filling = ShortArray(block)
    private var filled = 0
    private var allowed = -1.0 // the gain the waiting block can take
    private var edge = -1.0 // the gain at its start
    private var out = ShortArray(block * 4)
    private var ready = 0

    fun add(b: ShortArray, n: Int) {
        var i = 0
        while (i < n) {
            val k = minOf(n - i, block - filled)
            b.copyInto(filling, filled, i, i + k)
            filled += k
            i += k
            if (filled == block) turn()
        }
    }

    /** Everything still inside comes out. */
    fun finish() {
        if (filled > 0) turn()
        emit(allowed)
        waitingSize = 0
        allowed = -1.0
        edge = -1.0
    }

    fun take(into: ShortArray): Int {
        val n = minOf(ready, into.size)
        out.copyInto(into, 0, 0, n)
        out.copyInto(out, 0, n, ready)
        ready -= n
        return n
    }

    val available get() = ready

    private fun turn() {
        var peak = 0
        for (i in 0 until filled) peak = maxOf(peak, abs(filling[i].toInt()))
        val can = if (peak == 0) gain else minOf(gain, CEILING / peak)
        if (edge < 0) edge = can else emit(minOf(allowed, can, edge + gain * RELEASE))
        val t = waiting
        waiting = filling
        waitingSize = filled
        filling = t
        filled = 0
        allowed = can
    }

    /** The waiting block leaves, sliding from [edge] to [to]. Both are within what it can take, so nothing in it is cut off. */
    private fun emit(to: Double) {
        if (waitingSize == 0) return
        if (ready + waitingSize > out.size) out = out.copyOf(maxOf(out.size * 2, ready + waitingSize))
        val frames = waitingSize / channels
        for (f in 0 until frames) {
            val g = edge + (to - edge) * f / frames
            for (c in 0 until channels) out[ready++] = Math.round(waiting[f * channels + c] * g).coerceIn(-32768, 32767).toShort()
        }
        edge = to
    }

    private companion object {
        val CEILING = 32767 * 10.0.pow(-1.0 / 20)
        const val RELEASE = 0.02 // back to full in about a quarter of a second
    }
}

class LeveledSamples(private val source: Samples, gainDb: Double) : Samples {
    override val spec = source.spec
    private val leveler = Leveler(spec.channels, spec.rate, gainDb)
    private val buffer = ShortArray(4096 * spec.channels)
    private var ended = false

    override fun read(out: ShortArray, frames: Int): Int {
        while (leveler.available == 0) {
            if (ended) return -1
            val n = source.read(buffer, 4096)
            if (n < 0) {
                ended = true
                leveler.finish()
            } else leveler.add(buffer, n * spec.channels)
        }
        val part = ShortArray(minOf(leveler.available, frames * spec.channels))
        leveler.take(part)
        part.copyInto(out)
        return part.size / spec.channels
    }

    override fun close() = source.close()
}

/** One or two channels from any number of them. */
class RemixedSamples(private val source: Samples, channels: Int) : Samples {
    override val spec = AudioSpec(source.spec.rate, channels)
    private val from = source.spec.channels
    private var buffer = ShortArray(0)

    override fun read(out: ShortArray, frames: Int): Int {
        if (buffer.size < frames * from) buffer = ShortArray(frames * from)
        val n = source.read(buffer, frames)
        for (i in 0 until n) for (c in 0 until spec.channels) {
            if (from == 1) { out[i * spec.channels + c] = buffer[i]; continue }
            // To mono: all of them. To stereo: left is every even channel, right every odd one.
            var sum = 0
            var count = 0
            var k = c
            while (k < from) { sum += buffer[i * from + k]; count++; k += spec.channels }
            out[i * spec.channels + c] = (sum / count).toShort()
        }
        return n
    }

    override fun close() = source.close()
}

/** Another sample rate, with a filter that keeps what the new rate can hold and nothing above it. */
class ResampledSamples(private val source: Samples, rate: Int) : Samples {
    override val spec = AudioSpec(rate, source.spec.channels)
    private val channels = spec.channels
    private val common = gcd(source.spec.rate, rate)
    private val up = rate / common
    private val down = source.spec.rate / common
    private val phases = minOf(up, 2048)
    private val half: Int
    private val table: FloatArray
    private var history: FloatArray // frames from [first] on
    private var first: Long
    private var stored = 0
    private var ended = false
    private var total = Long.MAX_VALUE // input frames, once known
    private var made = 0L
    private val input = ShortArray(2048 * channels)

    init {
        val cutoff = minOf(1.0, rate.toDouble() / source.spec.rate) * 0.95
        half = Math.ceil(24 / cutoff).toInt()
        table = FloatArray(phases * half * 2)
        for (p in 0 until phases) {
            var sum = 0.0
            for (t in 0 until half * 2) {
                val x = t - half + 1 - p.toDouble() / phases
                val window = Math.cos(PI / 2 * x / half).let { it * it }
                val v = if (abs(x) >= half) 0.0 else if (x == 0.0) cutoff else sin(PI * x * cutoff) / (PI * x) * window
                table[p * half * 2 + t] = v.toFloat()
                sum += v
            }
            for (t in 0 until half * 2) table[p * half * 2 + t] = (table[p * half * 2 + t] / sum).toFloat()
        }
        // Silence before the first sample, so the filter has something to look back at.
        history = FloatArray((half * 4 + 8192) * channels)
        stored = half
        first = -half.toLong()
    }

    override fun read(out: ShortArray, frames: Int): Int {
        var n = 0
        while (n < frames) {
            val place = made * down
            val at = place / up
            if (at >= total) break
            if (!fill(at + half + 1)) continue
            val phase = ((place % up) * phases / up).toInt() * half * 2
            val base = (at - half + 1 - first).toInt() * channels
            for (c in 0 until channels) {
                var v = 0f
                for (t in 0 until half * 2) v += history[base + t * channels + c] * table[phase + t]
                out[n * channels + c] = Math.round(v).coerceIn(-32768, 32767).toShort()
            }
            n++
            made++
        }
        return if (n == 0) -1 else n
    }

    /** Input up to [until]. False when the end was just found, so the caller looks again whether it is past it. */
    private fun fill(until: Long): Boolean {
        while (first + stored < until) {
            val drop = (made * down / up - half - first).toInt().coerceIn(0, stored)
            if (drop > 4096) {
                history.copyInto(history, 0, drop * channels, stored * channels)
                stored -= drop
                first += drop
            }
            if ((stored + 2048) * channels > history.size) history = history.copyOf(history.size * 2)
            if (ended) {
                history.fill(0f, stored * channels, (stored + 2048) * channels)
                stored += 2048
                continue
            }
            val n = source.read(input, 2048)
            if (n < 0) {
                ended = true
                total = first + stored
                return false
            }
            for (i in 0 until n * channels) history[stored * channels + i] = input[i].toFloat()
            stored += n
        }
        return true
    }

    override fun close() = source.close()

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

/** One after the other. Each is opened only when its turn comes. */
class JoinedSamples(override val spec: AudioSpec, private val parts: List<() -> Samples>) : Samples {
    private var index = 0
    private var now: Samples? = null

    override fun read(out: ShortArray, frames: Int): Int {
        while (true) {
            val s = now ?: (if (index == parts.size) return -1 else parts[index++]().also { now = it; check(it.spec == spec) { "spec" } })
            val n = s.read(out, frames)
            if (n > 0) return n
            s.close()
            now = null
        }
    }

    override fun close() {
        now?.close()
    }
}

/**
 * How loud a person would say it is, by ITU-R BS.1770: weighted by what the ear hears, and without the pauses.
 * That is why two recordings brought to the same number really sound the same.
 */
class Loudness(private val spec: AudioSpec) {
    private class Filter(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        fun next(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private fun shelf(): Filter {
        val k = tan(PI * 1681.974450955533 / spec.rate)
        val vh = 10.0.pow(3.999843853973347 / 20)
        val vb = vh.pow(0.4996667741545416)
        val q = 0.7071752369554196
        val a0 = 1 + k / q + k * k
        return Filter((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    private fun highPass(): Filter {
        val k = tan(PI * 38.13547087602444 / spec.rate)
        val q = 0.5003270373238773
        val a0 = 1 + k / q + k * k
        return Filter(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    private val first = List(spec.channels) { shelf() }
    private val second = List(spec.channels) { highPass() }
    private val step = spec.rate / 10
    private var inStep = 0
    private var energy = 0.0
    private val steps = java.io.ByteArrayOutputStream()
    private val out = java.io.DataOutputStream(steps)

    fun add(b: ShortArray, frames: Int) {
        for (i in 0 until frames) {
            for (c in 0 until spec.channels) {
                val y = second[c].next(first[c].next(b[i * spec.channels + c] / 32768.0))
                energy += y * y
            }
            if (++inStep == step) {
                out.writeDouble(energy / step)
                inStep = 0
                energy = 0.0
            }
        }
    }

    /** In LUFS, or null when there is nothing to hear. */
    fun value(): Double? {
        val d = java.io.DataInputStream(steps.toByteArray().inputStream())
        val e = DoubleArray(steps.size() / 8) { d.readDouble() }
        val blocks = (0..e.size - 4).map { (e[it] + e[it + 1] + e[it + 2] + e[it + 3]) / 4 }.ifEmpty { if (e.isEmpty()) emptyList() else listOf(e.average()) }
        fun lufs(p: Double) = -0.691 + 10 * log10(p)
        val heard = blocks.filter { it > 0 && lufs(it) > -70 }
        if (heard.isEmpty()) return null
        val gate = lufs(heard.average()) - 10
        return lufs(heard.filter { lufs(it) > gate }.average())
    }

    /** What to add so that it sounds as loud as a podcast. Not more than 24 dB, because that only brings up noise. */
    fun gainDb(): Double = value()?.let { (TARGET - it).coerceIn(-24.0, 24.0) } ?: 0.0

    companion object {
        const val TARGET = -16.0
    }
}

/** What an encoder reads. */
interface Pcm {
    /** Whole frames, 16 bit little endian. Returns bytes, or -1 at the end. */
    fun read(b: ByteArray): Int
}

/** The end of the chain: samples as bytes, and the wave drawn on the way. */
class PcmSamples(private val source: Samples, private val meter: PeakMeter? = null, private val each: (Long) -> Unit = {}) : Pcm {
    private var buffer = ShortArray(0)
    var frames = 0L
        private set

    override fun read(b: ByteArray): Int {
        val spec = source.spec
        val room = b.size / spec.bytesPerFrame
        if (buffer.size < room * spec.channels) buffer = ShortArray(room * spec.channels)
        val n = source.read(buffer, room)
        if (n < 0) return -1
        for (i in 0 until n * spec.channels) {
            b[2 * i] = buffer[i].toByte()
            b[2 * i + 1] = (buffer[i].toInt() shr 8).toByte()
        }
        frames += n
        val bytes = n * spec.bytesPerFrame
        meter?.add(b, bytes, frames)
        each(frames)
        return bytes
    }
}
