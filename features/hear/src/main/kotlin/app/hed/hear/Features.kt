package app.hed.hear

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** What the live model reads instead of sound: 80 numbers for every 10 ms, computed exactly as they were when it was trained (Kaldi's filter bank). Sound comes at 16 kHz. */
class Features {
    private val samples = FloatBox()
    private var first = 0L // the number of the first sample that is still kept
    private var frames = 0L

    private val window = FloatArray(LENGTH) { (0.5 - 0.5 * cos(2 * PI * it / (LENGTH - 1))).pow(0.85).toFloat() }
    private val banks: List<Pair<Int, FloatArray>> = run {
        fun mel(hz: Double) = 1127.0 * ln(1 + hz / 700)
        val low = mel(20.0)
        val step = (mel(RATE / 2 - 400.0) - low) / (BANDS + 1)
        (0 until BANDS).map { b ->
            val left = low + b * step
            val weights = (0 until SIZE / 2).map { i ->
                val m = mel(i * RATE.toDouble() / SIZE)
                if (m <= left || m >= left + 2 * step) 0f else (if (m <= left + step) (m - left) / step else (left + 2 * step - m) / step).toFloat()
            }
            val from = weights.indexOfFirst { it > 0 }
            from to weights.subList(from, weights.indexOfLast { it > 0 } + 1).toFloatArray()
        }
    }
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)

    /** Adds [n] samples between -1 and 1, and hands over every frame that is whole now. */
    fun add(x: FloatArray, n: Int, frame: (FloatArray) -> Unit) {
        samples.add(x, n)
        // The middle of a frame is in the middle of its 10 ms, so the first one looks a little before the beginning.
        while (frames * SHIFT + SHIFT / 2 + LENGTH / 2 <= first + samples.size) {
            val start = frames * SHIFT + SHIFT / 2 - LENGTH / 2
            for (i in 0 until LENGTH) {
                val at = start + i
                re[i] = samples[((if (at < 0) -at - 1 else at) - first).toInt()]
            }
            frame(compute())
            frames++
            val old = (frames * SHIFT - LENGTH - first).toInt()
            if (old > 16_000) {
                samples.drop(old)
                first += old
            }
        }
    }

    private fun compute(): FloatArray {
        var mean = 0f
        for (i in 0 until LENGTH) mean += re[i]
        mean /= LENGTH
        for (i in 0 until LENGTH) re[i] -= mean
        for (i in LENGTH - 1 downTo 1) re[i] -= 0.97f * re[i - 1]
        re[0] -= 0.97f * re[0]
        for (i in 0 until LENGTH) re[i] *= window[i]
        re.fill(0f, LENGTH)
        im.fill(0f)
        fft()
        return FloatArray(BANDS) { b ->
            val (from, weights) = banks[b]
            var sum = 0f
            for (i in weights.indices) sum += weights[i] * (re[from + i] * re[from + i] + im[from + i] * im[from + i])
            ln(maxOf(sum, 1.1920929e-7f))
        }
    }

    private fun fft() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
        }
        var len = 2
        while (len <= SIZE) {
            val half = len / 2
            val stride = SIZE / len
            for (i in 0 until SIZE step len) for (k in 0 until half) {
                val c = COS[k * stride]
                val s = SIN[k * stride]
                val a = i + k
                val b = a + half
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            len *= 2
        }
    }

    private class FloatBox {
        private var a = FloatArray(32_000)
        var size = 0
            private set

        operator fun get(i: Int) = a[i]
        fun add(x: FloatArray, n: Int) {
            if (size + n > a.size) a = a.copyOf(maxOf(a.size * 2, size + n))
            x.copyInto(a, size, 0, n)
            size += n
        }

        fun drop(n: Int) {
            a.copyInto(a, 0, n, size)
            size -= n
        }
    }

    companion object {
        const val RATE = 16_000
        const val BANDS = 80
        const val SHIFT = 160
        private const val LENGTH = 400
        private const val SIZE = 512
        private val COS = FloatArray(SIZE / 2) { cos(-2 * PI * it / SIZE).toFloat() }
        private val SIN = FloatArray(SIZE / 2) { sin(-2 * PI * it / SIZE).toFloat() }
    }
}
