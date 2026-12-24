package app.hed.hear

import app.hed.audio.AudioSpec
import app.hed.audio.RecordingDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class HearTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun models(path: String): File {
        val f = File(System.getProperty("hed.models") ?: "none", path)
        assumeTrue("no models here", f.exists())
        return f
    }

    @Test fun `a real Hebrew clip becomes its words`() {
        val m = models("streaming/ivrit-zipformer2-66m-he")
        val clips = File(System.getProperty("hed.clips") ?: "none")
        assumeTrue("no clip here", File(clips, "clip.wav").exists())
        val began = System.nanoTime()
        Live(m, 2).use { live ->
            val sound = File(clips, "clip.wav").readBytes().let { b -> ShortArray((b.size - 44) / 2) { (b[44 + 2 * it].toInt() and 0xFF or (b[45 + 2 * it].toInt() shl 8)).toShort() } }
            for (at in sound.indices step 3200) minOf(3200, sound.size - at).let { n -> live.add(FloatArray(n) { sound[at + it] / 32768f }, n) }
            repeat(15) { live.add(FloatArray(3200), 3200) }
            fun words(s: String) = s.replace(Regex("[^\\p{L}\\d ]"), "").split(Regex("\\s+")).filter { it.isNotEmpty() }
            val want = words(File(clips, "clip.txt").readText())
            val got = words((live.done + live.now).joinToString(" "))
            var row = IntArray(got.size + 1) { it }
            for (i in 1..want.size) {
                val next = IntArray(got.size + 1)
                next[0] = i
                for (j in 1..got.size) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (want[i - 1] == got[j - 1]) 0 else 1)
                row = next
            }
            println("live: ${row.last()} of ${want.size} words wrong, ${live.done.size} paragraphs, ${(System.nanoTime() - began) / 1_000_000} ms")
            println((live.done + live.now).joinToString("\n"))
            assertTrue("${row.last()} of ${want.size}", row.last() <= want.size / 5)
        }
    }

    @Test fun `texts about the same thing are near`() {
        val m = models("meaning/multilingual-e5-small")
        val said = listOf(
            "צריך להתקשר לאינסטלטור כי יש נזילה מתחת לכיור במטבח", "הטיסה לאתונה יוצאת ביום חמישי בשבע בבוקר", "הבוס הסכים להעלות לי את המשכורת מהחודש הבא",
            "השרת נפל בלילה ואיבדנו חלק מהנתונים", "אמא מחלימה מהניתוח ומרגישה יותר טוב", "קבענו להיפגש עם הלקוח ולסגור את החוזה", "כן אוקיי בסדר גמור אז נדבר", "המורה הסבירה על פוטוסינתזה ועל תפקיד הכלורופיל",
        )
        val asked = listOf("בעיות אינסטלציה בבית" to 0, "חופשה בחו״ל" to 1, "כסף ושכר" to 2, "תקלה במחשבים" to 3, "מצב בריאותי של המשפחה" to 4, "עסקה עם קונה" to 5, "ביולוגיה של צמחים" to 7, "plumber" to 0, "vacation flight" to 1)
        val pieces = Pieces(File(m, "sentencepiece.bpe.model"))
        // What the library of its makers gives for the same texts.
        assertEquals(listOf(0L, 41, 1294, 12, 6, 95063, 224252, 1644, 32670, 28499, 2), pieces.of("query: בעיות אינסטלציה בבית", 100).toList())
        assertEquals(listOf(0L, 46692, 12, 1529, 2804, 52, 43659, 63, 106, 5885, 27, 1751, 24001, 213313, 1644, 45259, 2050, 21119, 244218, 1022, 2), pieces.of("passage: He said “100%” ① ﬁne… שָׁלוֹם 😀😀 x", 100).toList())
        assertEquals(12, pieces.of("query: " + "מילה ".repeat(50), 12).size)
        Meaning(m, 2).use { model ->
            val began = System.nanoTime()
            val v = said.map { model.of(it, false) }
            println("meaning: ${(System.nanoTime() - began) / said.size / 1_000_000} ms each")
            val right = asked.count { (q, want) ->
                val a = model.of(q, true)
                val near = Compare(a, emptyList()).let { c -> v.map(c::near) }
                println("$q -> ${near.withIndex().sortedByDescending { it.value }.take(3).joinToString { "%d %.3f".format(it.index, it.value) }} (want $want, mean ${"%.3f".format(near.average())})")
                near.indexOf(near.max()) == want
            }
            for (q in listOf("מתכון לעוגת שוקולד", "משחק הכדורגל אתמול")) println("$q -> ${Compare(model.of(q, true), emptyList()).let { c -> v.map(c::near) }.sortedDescending().take(3)}")
            assertTrue("$right of ${asked.size}", right >= asked.size - 2)
        }
    }

    @Test fun `follows a recording that is still written, over its parts`() {
        val d = RecordingDir(tmp.newFolder())
        val spec = AudioSpec(48_000, 2)
        val total = 48_000 * 2
        fun sample(i: Int) = (i % 30_011).toShort()
        val writer = thread {
            var i = 0
            for (s in 0..3) d.segment(s).outputStream().use { o ->
                repeat(20) {
                    val b = ByteArray(1200 * 4)
                    for (k in 0 until 2400) sample(i++).toInt().let { v -> b[2 * k] = v.toByte(); b[2 * k + 1] = (v shr 8).toByte() }
                    o.write(b, 0, 4798) // a frame may be on the disk in part
                    Thread.sleep(3)
                    o.write(b, 4798, 2)
                }
            }
        }
        val f = Follow(d, spec) { false }
        val part = ShortArray(700 * 2)
        var at = 0
        while (at < total * 2) {
            val n = f.read(part, 700)
            for (k in 0 until n * 2) assertEquals(sample(at + k), part[k])
            at += n * 2
        }
        writer.join()
        assertEquals(0, f.ahead())
        val late = Follow(d, spec) { false }
        late.toEnd(30_000)
        assertEquals(30_000, late.ahead())
        val n = late.read(part, 700)
        assertEquals(700, n)
        assertEquals(sample((total - 30_000) * 2), part[0])
        val stopped = Follow(RecordingDir(tmp.newFolder()), spec) { true }
        assertEquals(-1, stopped.read(part, 10))
    }

    @Test fun `only the files that are known are taken`() {
        fun zip(vararg f: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> f.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b) } } }.toByteArray().inputStream()
        val to = tmp.newFolder()
        for (bad in listOf(zip(), zip("tokens.txt" to ByteArray(9)), zip("../../tokens.txt" to ByteArray(9)), "not a zip".byteInputStream(), ByteArray(0).inputStream()))
            assertTrue(runCatching { Pack.LIVE.unpack(bad, to, { false }) {} }.exceptionOrNull() is Pack.NotPack)
        assertTrue(to.parentFile!!.listFiles()!!.none { it.name == "tokens.txt" })
        val m = models("streaming/ivrit-zipformer2-66m-he")
        Pack.LIVE.unpack(zip(*m.listFiles()!!.filter { it.isFile }.map { "x/" + it.name to it.readBytes() }.toTypedArray()), to, { false }) {}
        assertEquals(setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), to.list()!!.toSet())
    }
}
