package app.hed.audio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private val spec = AudioSpec(8_000, 1)
private val wav = Profile("test", spec, Container.WAV, 0, Input.MIC)

private fun recorder(t: RecordingDir, onEnd: () -> Unit) = Recorder(
    t, wav, { PatternSource(spec, { System.nanoTime() / 1_000_000 }, longArrayOf(0)) },
    object : Recorder.Listener {
        override fun onChange() {}
        override fun onEnd(end: Recorder.End) = onEnd()
    }, { Long.MAX_VALUE / 4 },
)

/** Runs in a process of its own until it is killed. Says on its output what is already on the disk. */
object Writer {
    @JvmStatic fun main(args: Array<String>) {
        val r = recorder(RecordingDir(File(args[0]))) {}
        r.start()
        while (r.writtenFrames == 0L) Thread.sleep(1)
        fun sure(kept: Boolean) { if (!kept) while (!r.notes.write()) Thread.sleep(1) }
        var n = 0
        while (true) {
            n++
            sure(r.notes.name("שם $n", "תיקייה $n"))
            val at = if (n % 3 == 0) r.mark() else r.place()
            sure(r.notes.note(at, "הערה $n"))
            println("$n $at")
        }
    }
}

class NotesTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(90)

    private fun target(title: String? = null) = RecordingDir(tmp.newFolder()).also { it.meta.writeAtomically(RecordingDir.Meta(wav, 1, "UTC", title).toJson().toString()) }
    private fun finish(t: RecordingDir, step: (String) -> Unit = {}) = Finalizer({ WavEncoder }, step).run(t, recovered = true)

    private fun assertPattern(f: File) {
        val b = f.readBytes()
        for (i in 0 until (b.size - Wav.HEADER) / 2) {
            val s = (b[Wav.HEADER + 2 * i].toInt() and 0xFF) or ((b[Wav.HEADER + 2 * i + 1].toInt() and 0xFF) shl 8)
            if (s != PatternSource.sample(i.toLong())) throw AssertionError("sample $i")
        }
    }

    /** Records for a moment, with [during] in the middle of it. */
    private fun record(t: RecordingDir, during: (Recorder) -> Unit) {
        val end = CountDownLatch(1)
        val r = recorder(t) { end.countDown() }
        r.start()
        while (r.frames < 1_000) Thread.sleep(2)
        during(r)
        r.stop()
        assertTrue(end.await(10, TimeUnit.SECONDS))
    }

    @Test fun `a note goes to its marker, and one without a marker becomes a marker`() {
        val t = target()
        var marked = 0L
        var alone = 0L
        var silent = 0L
        record(t) { r ->
            r.notes.name("  פגישה ", "עבודה")
            silent = r.mark(30_000)
            marked = r.mark()
            alone = r.place()
            Thread.sleep(100) // the writing takes time, and the moment does not move
            r.notes.note(alone, "בלי סימניה")
            r.notes.note(marked, "טעות")
            r.notes.note(marked, " על הסימניה ")
            val gone = r.place()
            r.notes.note(gone, "נמחקת")
            r.notes.note(gone, " ")
        }
        assertTrue(finish(t) is Finalizer.Result.Done)
        assertEquals(0L, silent)
        assertEquals("פגישה" to "עבודה", t.readUser().let { it.title to it.folder })
        val found = t.readInfo().markers
        assertEquals(found.sortedBy { it.frame }, found)
        assertEquals(listOf(Marker(silent, null), Marker(marked, "על הסימניה"), Marker(alone, "בלי סימניה")), found)
    }

    @Test fun `every moment is a different one, also while paused`() {
        val t = target()
        record(t) { r ->
            r.pause()
            Thread.sleep(100)
            val at = List(5) { if (it % 2 == 0) r.mark() else r.place() }
            assertEquals(5, at.distinct().size)
            at.forEachIndexed { i, f -> r.notes.note(f, "$i") }
        }
        finish(t)
        assertEquals(listOf("0", "1", "2", "3", "4"), t.readInfo().markers.map { it.text })
    }

    @Test fun `what a rule decided stays, and clearing the name brings its name back`() {
        val t = target("מהיומן")
        t.user.writeAtomically(UserMeta(folder = "של הכלל", tags = listOf("א", "ב")).toJson().toString())
        val notes = Notes(t)
        notes.name("שלי", "של הכלל")
        assertEquals(UserMeta("שלי", "של הכלל", listOf("א", "ב")), t.readUser())
        notes.name(" ", null)
        assertEquals(UserMeta(tags = listOf("א", "ב")), t.readUser())
        assertEquals("מהיומן", t.readMeta().title)
    }

    @Test fun `a refused write is tried again and nothing is forgotten`() {
        val t = target()
        var full = false
        val notes = Notes(t) { f, s -> if (full) throw IOException("ENOSPC") else f.writeAtomically(s) }
        assertTrue(notes.name("ראשון", null))
        assertTrue(notes.note(5, "א"))
        full = true
        assertFalse(notes.name("שני", "תיקייה"))
        assertFalse(notes.note(9, "ב"))
        assertEquals("ראשון", t.readUser().title)
        assertEquals(mapOf(5L to "א"), t.readNotes())
        full = false
        assertTrue(notes.write())
        assertEquals("שני" to "תיקייה", t.readUser().let { it.title to it.folder })
        assertEquals(mapOf(5L to "א", 9L to "ב"), t.readNotes())
    }

    @Test fun `cut off in the middle of a write, the one before it is there`() {
        val t = target()
        record(t) { r ->
            r.notes.name("שם", "תיקייה")
            r.notes.note(40, "הערה")
        }
        File(t.dir, "user.json.tmp").writeText("""{"title":"חצ""")
        File(t.dir, "notes.json.tmp").writeText("""{"v":1,"notes":[{"fra""")
        for (at in listOf("encoded", "renamed", "described")) {
            try {
                finish(t) { if (it == at) throw InterruptedException(at) }
                throw AssertionError("did not stop at $at")
            } catch (_: InterruptedException) {
            }
            assertEquals("שם" to "תיקייה", t.readUser().let { it.title to it.folder })
        }
        assertPattern((finish(t) as Finalizer.Result.Done).file)
        assertEquals(listOf(Marker(40, "הערה")), t.readInfo().markers)
        assertEquals("שם", t.readUser().title)
    }

    @Test fun `damaged notes do not keep the sound from being saved`() {
        for (bad in listOf("", "{", """{"notes":[{"frame":"x"}]}""", "\u0000\u0000\u0000")) {
            val t = target()
            record(t) { r -> r.mark() }
            t.notes.writeText(bad)
            assertPattern((finish(t) as Finalizer.Result.Done).file)
            assertEquals(1, t.readInfo().markers.size)
            assertNull(t.readInfo().markers[0].text)
        }
    }

    /** Not an imitation: the process is killed from outside, wherever it is, and another one saves what is on the disk. */
    @Test fun `killed while writing, the sound, the name and the notes come back`() {
        val with = listOf(Writer::class.java, Recorder::class.java, JSONObject::class.java, Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).path }.distinct().joinToString(File.pathSeparator)
        val java = File(System.getProperty("java.home"), "bin/java").path
        for (wait in listOf(5, 40, 90, 150, 260)) {
            val t = target("מהיומן")
            val p = ProcessBuilder(java, "-Dstdout.encoding=UTF-8", "-cp", with, Writer::class.java.name, t.dir.path).redirectErrorStream(true).start()
            val said = ArrayList<List<String>>()
            p.inputStream.bufferedReader().use { out ->
                fun next() = said.add((out.readLine() ?: throw AssertionError("it ended by itself")).split(" "))
                next()
                val until = System.nanoTime() + wait * 1_000_000L
                while (System.nanoTime() < until) next()
                p.destroyForcibly().waitFor()
                out.forEachLine { l -> l.split(" ").let { if (it.size == 2 && it[1].isNotEmpty()) said += it } }
            }
            assertFalse(t.isFinished)
            val d = finish(t) as Finalizer.Result.Done
            assertTrue(d.recovered)
            assertPattern(d.file)
            val last = said.size
            assertEquals((1..last).toList(), said.map { it[0].toInt() })
            // One more of each may have reached the disk before it could say so.
            val u = t.readUser()
            assertTrue("${u.title} after $last", u.title in setOf("שם $last", "שם ${last + 1}"))
            assertEquals(u.title!!.drop(3), u.folder!!.drop(7))
            val texts = t.readInfo().markers.filter { it.text != null }.map { it.text!!.drop(5).toInt() }
            assertTrue("${texts.size} notes after $last", texts.sorted() == (1..last).toList() || texts.sorted() == (1..last + 1).toList())
            // The last number may be cut in the middle, so it is not compared.
            for ((n, at) in said.dropLast(1)) assertEquals(at.toLong(), t.readInfo().markers.single { it.text == "הערה $n" }.frame)
        }
    }
}
