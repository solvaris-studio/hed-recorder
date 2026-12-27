package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the service keeps count of, and what it does once something ended. */
class BusyTest {
    @Test fun `a save that is left still counts after another one ended`() {
        val busy = Busy()
        assertEquals(0, busy.saves(null))
        assertTrue(busy.take("a"))
        assertTrue(busy.take("b"))
        busy.release("a")
        assertEquals(1, busy.saves(null))
    }

    @Test fun `the recording that goes on is not a save`() {
        val busy = Busy().apply { take("a"); take("b") }
        assertEquals(1, busy.saves("b"))
    }

    @Test fun `nothing is taken twice`() {
        val busy = Busy()
        assertTrue(busy.take("a"))
        assertFalse(busy.take("a"))
    }

    @Test fun `the service leaves only when nothing is left`() {
        assertEquals(Next.AS_IS, settled(recording = true, listening = false, saves = 1, standing = true, front = true))
        assertEquals(Next.AS_IS, settled(recording = false, listening = true, saves = 1, standing = false, front = true))
        assertEquals(Next.SHOW_SAVING, settled(recording = false, listening = false, saves = 1, standing = true, front = true))
        assertEquals(Next.SHOW_SAVING, settled(recording = false, listening = false, saves = 1, standing = false, front = true))
        assertEquals(Next.SAVE_UNSEEN, settled(recording = false, listening = false, saves = 1, standing = false, front = false))
        assertEquals(Next.STAND, settled(recording = false, listening = false, saves = 0, standing = true, front = true))
        assertEquals(Next.LEAVE, settled(recording = false, listening = false, saves = 0, standing = false, front = true))
        assertTrue(Next.SAVE_UNSEEN.saving)
        assertFalse(Next.STAND.saving)
    }

    @Test fun `the phone may sleep only in a pause that nothing waits on`() {
        assertTrue(keepsAwake(paused = false, timed = false, stopping = false))
        assertFalse(keepsAwake(paused = true, timed = false, stopping = false))
        assertTrue("its time to stop is counted only while the phone is awake", keepsAwake(paused = true, timed = true, stopping = false))
        assertTrue("stopped from a pause, and not saved yet", keepsAwake(paused = true, timed = false, stopping = true))
    }

    @Test fun `a rescue says saved only for what it saved, and names what still waits`() {
        val done = Finalizer.Result.Done(File("audio.wav"), 1, recovered = true)
        assertEquals(false to true, told(listOf(Finalizer.Result.NoSpace)))
        assertEquals(true to true, told(listOf(done, Finalizer.Result.Failed("io"))))
        assertEquals(false to false, told(listOf(Finalizer.Result.Empty)))
        assertEquals(false to false, told(listOf(done.copy(recovered = false))))
    }

    @Test fun `a start while the recorder closes waits for it, and a rule that gets none hears it`() {
        assertEquals(Again.LATER, startWhile(true, null, null, false, null))
        assertEquals(Again.LATER, startWhile(true, "b", "a", false, null))
        assertEquals(Again.BUSY, startWhile(true, "c", "a", true, "b"))
        assertEquals(Again.NOTHING, startWhile(true, "b", "a", true, "b"))
        assertEquals(Again.BUSY, startWhile(false, "b", null, false, null))
        assertEquals(Again.NOTHING, startWhile(false, "a", "a", false, null))
        assertEquals(Again.NOTHING, startWhile(false, null, "a", false, null))
    }
}
