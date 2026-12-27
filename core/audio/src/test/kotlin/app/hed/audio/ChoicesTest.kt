package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class ChoicesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `whatever was chosen, the file can hold it`() {
        for (c in Container.entries) for (rate in listOf(0, 7_000, 16_000, 22_050, 44_100, 96_000)) for (channels in 0..2) for (kbps in listOf(0, 1, 96, 9_999)) for (from in listOf(8_000, 22_050, 48_000, 96_000)) {
            val p = FileChoice(c, rate, channels, kbps).of(AudioSpec(from, 6))
            assertTrue("$p", p.spec.channels in 1..2 && (Choices.rates(c).isEmpty() || p.spec.rate in Choices.rates(c)))
            assertEquals("$p", c.lossless, p.bitrate == 0)
            if (c == Container.M4A && kbps > 0) assertTrue("$p", p.bitrate <= 6 * p.spec.rate * p.spec.channels || p.bitrate == 24_000)
        }
        assertEquals(FileChoice(Container.MP3, 44_100, 2, 192, true), FileChoice.parse(FileChoice(Container.MP3, 44_100, 2, 192, true).toJson().toString()))
        assertEquals(FileChoice(), FileChoice.parse("{"))
    }

    @Test fun `every format has something to offer at every rate`() {
        for (c in listOf(Container.M4A, Container.MP3, Container.OGG)) for (r in Choices.rates(c)) for (n in 1..2) assertTrue("$c $r $n", Choices.kbps(c, AudioSpec(r, n)).isNotEmpty())
        for (c in Choices.recorded) for (r in Choices.recordRates(c)) assertEquals(0, r % 20)
    }

    @Test fun `a kind of recording is changed, kept, and put back`() {
        val s = Store(tmp.root)
        val p = Profile.byId("meeting")
        s.change(p.copy(spec = AudioSpec(16_000, 2), container = Container.FLAC, bitrate = 5, input = Input.UNPROCESSED))
        assertEquals(Profile("meeting", AudioSpec(16_000, 2), Container.FLAC, 0, Input.UNPROCESSED), Store(tmp.root).profile("meeting"))
        assertEquals(Profile.byId("note"), s.profile("note"))
        s.change(p)
        assertEquals("{}", s.profiles)
        File(tmp.root, "profiles.json").writeText("""{"meeting":{"rate":1,"channels":9,"container":"MP3","bitrate":-4,"input":"MIC"},"note":{"rate":"x"},"music":7}""")
        s.profile("meeting").let { assertTrue("$it", it.container in Choices.recorded && it.spec == AudioSpec(48_000, 2) && it.bitrate > 0) }
        assertEquals(Profile.byId("note"), s.profile("note"))
        assertEquals(Profile.byId("music"), s.profile("music"))
    }

    @Test fun `an mp3 has the packets it should, and the length in its first one`() {
        for (spec in listOf(AudioSpec(44_100, 1), AudioSpec(48_000, 2), AudioSpec(16_000, 1), AudioSpec(22_050, 2))) {
            val frames = spec.rate * 3L
            val sound = ByteArray((frames * spec.bytesPerFrame).toInt())
            for (i in 0 until frames.toInt()) for (c in 0 until spec.channels) (sin(2 * PI * 440 * i / spec.rate) * 12_000).toInt().let { v ->
                val at = i * spec.bytesPerFrame + 2 * c
                sound[at] = v.toByte()
                sound[at + 1] = (v shr 8).toByte()
            }
            var at = 0
            // Odd sizes, as they come from a converter
            val pcm = object : Pcm {
                override fun read(b: ByteArray): Int = if (at == sound.size) -1 else minOf(b.size, sound.size - at, 1000 * spec.bytesPerFrame).also { sound.copyInto(b, 0, at, at + it); at += it }
            }
            val profile = FileChoice(Container.MP3, kbps = 96).of(spec)
            val out = tmp.newFile()
            Mp3Encoder.encode(pcm, frames, profile, out)
            val b = out.readBytes()
            val perPacket = if (spec.rate >= 32_000) 1152 else 576
            var n = 0
            var p = 0
            while (p + 4 <= b.size) {
                assertEquals("$spec packet $n", 0xFFE0, (b[p].toInt() and 0xFF shl 8 or (b[p + 1].toInt() and 0xE0)))
                val index = b[p + 2].toInt() shr 4 and 15
                val rates = if (spec.rate >= 32_000) listOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320) else listOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
                p += perPacket / 8 * rates[index] * 1000 / spec.rate + (b[p + 2].toInt() shr 1 and 1)
                n++
            }
            assertEquals("$spec", b.size, p)
            assertTrue("$spec $n", (n - 1L) * perPacket in frames..frames + 4 * perPacket)
            val head = String(b, 0, 200, Charsets.ISO_8859_1)
            assertTrue("$spec", "Xing" in head || "Info" in head)
            val tagged = File(tmp.root, "t.mp3")
            Tags("שלום", "2026-12-23").write(out, tagged, Container.MP3)
            val t = tagged.readBytes()
            assertEquals("ID3", String(t, 0, 3))
            val size = (6..9).fold(0) { a, i -> a shl 7 or t[i].toInt() }
            assertEquals(b.size + 10 + size, t.size)
            assertEquals(b[0], t[10 + size])
        }
    }

    @Test fun `a kind can be left out of the recording screen, and renamed`() {
        val s = Store(tmp.root)
        val id = s.addKind("Lesson")!!
        assertEquals(true, s.show("meeting", false))
        assertEquals(true, s.shown().none { it.id == "meeting" })
        assertEquals(true, s.show(id, false))
        val new = s.renameKind(id, "Class")!!
        assertEquals(false, s.isShown(new))
        assertEquals(null, s.renameKind(new, " "))
        assertEquals(null, s.renameKind("meeting", "x"))
        for (k in s.kinds()) if (k.id != "note") s.show(k.id, false)
        assertEquals(false, s.show("note", false))
        assertEquals(listOf("note"), s.shown().map { it.id })
        assertEquals("note", s.lastProfile)
    }

    @Test fun `a kind of the owner's is named by its id`() {
        assertEquals("my:שיעור פרטי", Profile.mine("  שיעור\nפרטי "))
        assertEquals(null, Profile.mine(" \u2068 "))
        assertEquals(Profile.MINE.length + 30, Profile.mine("a".repeat(50))!!.length)
    }
}
