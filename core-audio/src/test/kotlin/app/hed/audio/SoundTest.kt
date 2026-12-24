package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class SoundTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Gives odd amounts, like a real decoder. */
    private class Made(override val spec: AudioSpec, val frames: Int, val at: (Int, Int) -> Int) : Samples {
        private var i = 0
        private val random = Random(3)
        override fun read(out: ShortArray, frames: Int): Int {
            val n = minOf(frames, this.frames - i, random.nextInt(1, 700))
            if (n <= 0) return -1
            for (k in 0 until n) for (c in 0 until spec.channels) out[k * spec.channels + c] = at(i + k, c).toShort()
            i += n
            return n
        }
    }

    private fun all(s: Samples): ShortArray {
        val out = ArrayList<Short>()
        val b = ShortArray(1000 * s.spec.channels)
        while (true) {
            val n = s.read(b, 1000)
            if (n < 0) return out.toShortArray()
            assertTrue(n > 0)
            for (i in 0 until n * s.spec.channels) out += b[i]
        }
    }

    private val mono = AudioSpec(48_000, 1)
    private fun tone(hz: Int, level: Int, rate: Int = 48_000) = { i: Int, _: Int -> (sin(2 * PI * hz * i / rate) * level).toInt() }

    @Test fun `cuts and keeps add up, in any order`() {
        val a = Edits(listOf(Op(Op.Type.CUT, 10, 20), Op(Op.Type.KEEP, 5, 80), Op(Op.Type.CUT, 15, 30)))
        assertEquals(listOf(Span(0, 5), Span(10, 30), Span(80, 100)), a.removed(100))
        assertEquals(listOf(Span(5, 10), Span(30, 80)), a.kept(100))
        assertEquals(a.kept(100), Edits(a.ops.reversed()).kept(100))
        assertEquals(55, a.length(100))
        assertEquals(listOf(Span(5, 10), Span(20, 80)), (a - a.ops.last()).kept(100))
        assertEquals(listOf(null, 0L, null, 5L, 54L, null), listOf(4L, 5L, 10L, 30L, 79L, 80L).map { a.place(it, 100) })
        assertEquals(listOf(Span(0, 100)), Edits().kept(100))
        assertEquals(emptyList<Span>(), Edits(listOf(Op(Op.Type.CUT, -5, 500))).kept(100))
        assertEquals(a, Edits.parse(a.toJson()))
    }

    @Test fun `random cuts match a slow and simple count`() {
        val random = Random(11)
        repeat(300) {
            val ops = List(random.nextInt(1, 21)) { val x = random.nextLong(0, 200); Op(if (random.nextInt(6) == 0) Op.Type.KEEP else Op.Type.CUT, x, x + random.nextLong(0, 60)) }
            val simple = (0L until 200).filter { f -> ops.all { if (it.type == Op.Type.CUT) f !in it.from until it.to else f in it.from until it.to } }
            assertEquals(simple, Edits(ops).kept(200).flatMap { it.from until it.to })
        }
    }

    @Test fun `kept stretches come out exactly, apart from the smoothed meeting point`() {
        val spans = listOf(Span(100, 5_000), Span(9_000, 12_345))
        val got = all(KeptSamples(Made(AudioSpec(48_000, 2), 20_000) { i, c -> i % 30_000 + c }, spans))
        assertEquals((4_900 + 3_345) * 2, got.size)
        val ramp = 48_000 / 250
        for (i in 0 until 4_900 - ramp) assertEquals(100 + i, got[2 * i].toInt())
        for (i in ramp until 3_345) assertEquals(9_000 + i + 1, got[2 * (4_900 + i) + 1].toInt())
        assertTrue(abs(got[2 * 4_899].toInt()) < 100 && abs(got[2 * 4_900].toInt()) < 100)
    }

    @Test fun `louder without distortion, nothing lost and nothing moved`() {
        // Quiet speech level, with one bang in the middle
        val got = all(LeveledSamples(Made(mono, 48_000) { i, _ -> if (i in 24_000..24_200) 30_000 else if (i % 2 == 0) 1_000 else -1_000 }, 12.0))
        assertEquals(48_000, got.size)
        assertEquals(3_981.0, got[1_000].toDouble(), 2.0)
        assertEquals(3_981.0, got[47_000].toDouble(), 2.0)
        assertTrue(got.maxOf { abs(it.toInt()) } <= 29_205)
        assertTrue(got[24_100] > 28_000)
        assertEquals(0, all(LeveledSamples(Made(mono, 0) { _, _ -> 0 }, 6.0)).size)
        assertEquals(1, all(LeveledSamples(Made(mono, 1) { _, _ -> 5 }, 0.0)).size)
    }

    @Test fun `no gain changes no sample`() {
        val source = { Made(AudioSpec(44_100, 2), 10_001) { i, c -> (i * 7 + c) % 20_000 } }
        assertTrue(all(source()).contentEquals(all(LeveledSamples(source(), 0.0))))
    }

    @Test fun `fade starts and ends in silence and leaves the middle alone`() {
        val got = all(FadedSamples(Made(mono, 48_000) { _, _ -> 10_000 }, 48_000, 0.25))
        assertEquals(0, got.first().toInt())
        assertEquals(0, got.last().toInt())
        assertEquals(10_000, got[24_000].toInt())
        assertTrue(got[6_000] in 6_900..7_200)
    }

    @Test fun `another sample rate keeps length, pitch and level`() {
        for ((from, to) in listOf(44_100 to 48_000, 48_000 to 16_000, 8_000 to 48_000, 48_000 to 44_100, 22_050 to 48_000, 11_025 to 8_000)) {
            val got = all(ResampledSamples(Made(AudioSpec(from, 1), from, tone(440, 10_000, from)), to))
            assertEquals("$from to $to", to.toDouble(), got.size.toDouble(), 1.0)
            val worst = (to / 10 until to * 9 / 10).maxOf { abs(got[it] - sin(2 * PI * 440 * it / to) * 10_000) }
            assertTrue("$from to $to: $worst", worst < 60)
        }
    }

    @Test fun `what the new rate cannot hold is gone and not folded back`() {
        val got = all(ResampledSamples(Made(mono, 48_000, tone(11_000, 10_000)), 16_000))
        assertTrue((2_000 until 14_000).maxOf { abs(got[it].toInt()) } < 40)
    }

    @Test fun `channels`() {
        assertEquals(listOf<Short>(7, 7, 8, 8), all(RemixedSamples(Made(mono, 2) { i, _ -> 7 + i }, 2)).toList())
        assertEquals(listOf<Short>(15), all(RemixedSamples(Made(AudioSpec(8_000, 2), 1) { _, c -> 10 + 10 * c }, 1)).toList())
        assertEquals(listOf<Short>(20, 30), all(RemixedSamples(Made(AudioSpec(8_000, 4), 1) { _, c -> 10 + 10 * c }, 2)).toList())
    }

    @Test fun `loudness agrees with the standard`() {
        // EBU Tech 3341: a 1 kHz stereo sine at -23 dBFS measures -23 LUFS
        fun measure(rate: Int, channels: Int, seconds: Int, level: (Int) -> Double) = Loudness(AudioSpec(rate, channels)).also { l ->
            val b = ShortArray(rate * channels)
            for (s in 0 until seconds) {
                for (i in 0 until rate) for (c in 0 until channels) b[i * channels + c] = (sin(2 * PI * 1000 * i / rate) * 32768 * Math.pow(10.0, level(s) / 20)).toInt().toShort()
                l.add(b, rate)
            }
        }
        assertEquals(-23.0, measure(48_000, 2, 20) { -23.0 }.value()!!, 0.1)
        assertEquals(-23.0, measure(44_100, 2, 20) { -23.0 }.value()!!, 0.1)
        assertEquals(-33.0, measure(48_000, 2, 20) { -33.0 }.value()!!, 0.1)
        // Tech 3341 case 3: the quiet parts do not count
        assertEquals(-23.0, measure(48_000, 2, 80) { if (it < 10 || it >= 70) -36.0 else -23.0 }.value()!!, 0.1)
        assertEquals(7.0, measure(48_000, 2, 5) { -23.0 }.gainDb(), 0.1)
        assertEquals(null, Loudness(mono).value())
        assertEquals(0.0, Loudness(mono).also { it.add(ShortArray(48_000), 48_000) }.gainDb(), 0.0)
    }

    @Test fun `our own wav is read back, and parts are joined`() {
        val f = tmp.newFile()
        f.writeBytes(Wav.header(mono, 200) + ByteArray(200) { (it / 2 * (1 - it % 2)).toByte() })
        val both = all(JoinedSamples(mono, listOf({ WavSamples(f, mono) }, { WavSamples(f, mono) })))
        assertEquals((0 until 100).toList() + (0 until 100).toList(), both.map { it.toInt() })
        val meter = PeakMeter(mono)
        val pcm = PcmSamples(WavSamples(f, mono), meter)
        val b = ByteArray(64)
        while (pcm.read(b) > 0) { }
        assertEquals(100, pcm.frames)
    }

    @Test fun `ten back and ten forward count only what is left`() {
        val e = Edits(listOf(Op(Op.Type.CUT, 90, 190)))
        assertEquals(80, e.step(200, -20, 220))
        assertEquals(200, e.step(80, 20, 220))
        assertEquals(0, e.step(30, -100, 220))
        assertEquals(220, e.step(200, 100, 220))
        assertEquals(190, e.step(120, 0, 220)) // from inside a cut
        assertEquals(30, Edits().step(20, 10, 220))
    }
}
