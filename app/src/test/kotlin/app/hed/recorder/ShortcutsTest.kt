package app.hed.recorder

import app.hed.audio.Status
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The clock of the widget counts by itself, from a time it is given once. */
class ShortcutsTest {
    private val minute = 60 * 48_000L
    private val now = 1_000_000L

    @Test fun `what passed since the frames were read is counted too`() =
        assertEquals(now - 70_000, chronometerBase(Status(Status.Phase.RECORDING, frames = minute, at = now - 10_000), now))

    @Test fun `a pause stands where it was`() =
        assertEquals(now - 60_000, chronometerBase(Status(Status.Phase.PAUSED, frames = minute, at = now - 10_000), now))

    @Test fun `a time from before the phone was turned off is not believed`() =
        assertEquals(now - 60_000, chronometerBase(Status(Status.Phase.RECORDING, frames = minute, at = now + 5_000), now))

    private fun words(name: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/layout/$name.xml"))
        .getElementsByTagName("TextView").let { l -> (0 until l.length).map { l.item(it) as Element } }

    /** At one fixed size "Записать" and two of the three kinds were cut off before anything was recorded. */
    @Test fun `every word of the tall widget at rest shrinks to fit its button`() {
        val words = words("widget_idle_tall")
        assertEquals(listOf("@+id/label", "@+id/kind1", "@+id/kind2", "@+id/kind3"), words.map { it.getAttribute("android:id") })
        words.forEach { assertEquals("uniform", it.getAttribute("android:autoSizeTextType")) }
        // The record word is under its icon: beside it little more than half of the button was left.
        assertEquals("vertical", (words.first().parentNode as Element).getAttribute("android:orientation"))
        assertEquals("match_parent", words.first().getAttribute("android:layout_width"))
    }

    /** Beside its icon a word had half of a narrow widget's button, and was cut off in Russian and Arabic. */
    @Test fun `a word of the tall widget has the whole width of its button and shrinks to fit`() {
        val words = words("widget_recording_tall")
        assertEquals(listOf("@+id/pause_text", "@+id/mark_text"), words.map { it.getAttribute("android:id") })
        words.forEach {
            assertEquals("vertical", (it.parentNode as Element).getAttribute("android:orientation"))
            assertEquals("match_parent", it.getAttribute("android:layout_width"))
            assertEquals("uniform", it.getAttribute("android:autoSizeTextType"))
        }
    }
}
