package app.hed.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundsTest {
    private val rounds = Rounds()
    private var scheduled = 0
    private fun ask() = rounds.ask { scheduled++ }

    @Test fun `a job that does not run is scheduled`() {
        ask()
        ask()
        assertEquals(2, scheduled)
    }

    @Test fun `a job that runs is not scheduled over, and what came meanwhile is told at its end`() {
        rounds.begin()
        ask()
        assertEquals(0, scheduled)
        assertTrue(rounds.end())
        assertFalse(rounds.end())
        ask()
        assertEquals(1, scheduled)
    }

    @Test fun `a run that nothing came during asks for no other`() {
        rounds.begin()
        assertFalse(rounds.end())
    }
}
