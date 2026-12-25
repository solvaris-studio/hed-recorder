package app.hed.recorder

import app.hed.audio.Transcript
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screen of a message that is not kept asks, to know whether anybody still works on it. */
class QuickTest {
    private val id = Texts.QUICK + "message"

    @After fun clear() {
        Texts.cancelAll()
        Texts.now.value = null
        Texts.quick.value = emptyMap()
        Texts.failed.value = emptyMap()
    }

    @Test fun `it is held while it waits, and not after it was cancelled`() {
        assertFalse(Texts.holds(id))
        Texts.line(listOf(id))
        assertTrue(Texts.holds(id))
        Texts.cancel(id)
        assertFalse(Texts.holds(id))
    }

    @Test fun `it is held while it runs, also while it is letting go after a cancel`() {
        Texts.now.value = Texts.Now(id)
        assertTrue(Texts.holds(id))
        Texts.cancelAll()
        assertTrue(Texts.holds(id))
        Texts.now.value = null
        assertFalse(Texts.holds(id))
    }

    @Test fun `what has a result or a reason why not is held`() {
        Texts.quick.value = mapOf(id to Transcript("test", 0, emptyList()))
        assertTrue(Texts.holds(id))
        Texts.quick.value = emptyMap()
        Texts.failed.value = mapOf(id to R.string.quick_failed)
        assertTrue(Texts.holds(id))
    }
}
