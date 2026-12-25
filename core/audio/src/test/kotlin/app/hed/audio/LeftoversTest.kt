package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LeftoversTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(path: String) = File(tmp.root, path).apply { parentFile!!.mkdirs(); writeText("x") }
    private fun found() = halfMade(File(tmp.root, "no"), File(tmp.root, "cache"), File(tmp.root, "files"))

    @Test fun `only what work that was cut short left behind`() {
        listOf(
            "no/making/1/source", "no/received/1/x", "no/text/sound.pcm", "no/quick/1", "no/restore-20260101-100000/audio.wav", "no/phone",
            "cache/making/2/source", "cache/exports/1/a", "files/models/speech.tmp", "files/models/speech.bin", "files/models-x.tmp/a",
            "files/models-x/a", "files/recordings/1/seg-00000.pcm", "files/recorder.json",
        ).forEach(::file)
        assertEquals(
            listOf("cache/making", "files/models-x.tmp", "files/models/speech.tmp", "no/making", "no/quick", "no/received", "no/restore-20260101-100000", "no/text"),
            found().map { it.relativeTo(tmp.root).invariantSeparatorsPath }.sorted(),
        )
    }

    @Test fun `a folder left empty by work that went well is nothing to ask about`() {
        File(tmp.root, "no/making").mkdirs()
        assertEquals(1, found().size)
        assertFalse(somethingIn(found()))
        file("no/making/1/source")
        assertTrue(somethingIn(found()))
    }
}
