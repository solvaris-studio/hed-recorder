package app.hed.data

import app.hed.audio.Profile
import app.hed.audio.Recorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SpaceTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun file(path: String, bytes: Int) = File(tmp.root, path).also { it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(bytes)) }

    @Test fun `every file is counted once`() {
        file("files/recordings/a/audio.m4a", 100)
        file("files/recordings/a/user.json", 5)
        file("files/recordings/b/audio.m4a", 200)
        file("files/models/speech.bin", 1000)
        file("files/models-live/x/y.onnx", 50)
        file("files/rules.json", 7)
        file("databases/index.db", 30)
        file("cache/exports/1/x.mp3", 11)
        val files = File(tmp.root, "files")
        val s = measure(tmp.root, files, File(files, "recordings"), 999) { Taken(sizeOf(it), if (it.name == "b") 200 else 0, it.name == "b") }
        assertEquals(listOf(105L, 200L, 200L, 1050L, 48L, 999L), listOf(s.recordings, s.trash, s.copies, s.models, s.other, s.free))
        assertEquals(400, s.of(listOf("b", "gone")))
        val none = File(tmp.root, "nothing")
        assertEquals(0, measure(none, none, none, 0) { error("") }.other)
    }

    @Test fun `only what was left alone for an hour may go`() {
        val now = System.currentTimeMillis()
        val old = file("exports/1/a.mp3", 1).parentFile!!
        val busy = file("exports/2/a.mp3", 1).parentFile!!
        for (f in listOf(File(old, "a.mp3"), old, busy)) f.setLastModified(now - 4_000_000)
        assertEquals(listOf(old), idle(old.parentFile!!, now))
        assertTrue(idle(File(tmp.root, "none"), now).isEmpty())
    }

    @Test fun `hours that still fit`() {
        val p = Profile.byId("meeting")
        val hour = 3600 * p.spec.bytesPerSecond + p.finishedBytes(3600L * p.spec.rate)
        assertTrue(p.secondsIn(Recorder.RESERVE + 10L * hour) in 35_900L..36_100L)
        assertEquals(0, p.secondsIn(1000))
    }

    @Test fun `what is left to set up`() {
        val none = setup(text = false, backup = false, widget = false, tile = false)
        assertEquals(listOf(Setup.TEXT, Setup.BACKUP, Setup.BUTTON), none.keys.toList())
        assertTrue(offered(recorded = true, closed = false, none))
        assertFalse(offered(recorded = false, closed = false, none))
        assertFalse(offered(recorded = true, closed = true, none))
        assertEquals(true, setup(text = false, backup = false, widget = false, tile = true)[Setup.BUTTON])
        assertEquals(true, setup(text = false, backup = false, widget = true, tile = false)[Setup.BUTTON])
        assertTrue(offered(recorded = true, closed = false, setup(text = true, backup = false, widget = true, tile = true)))
        assertFalse(offered(recorded = true, closed = false, setup(text = true, backup = true, widget = true, tile = false)))
    }
}
