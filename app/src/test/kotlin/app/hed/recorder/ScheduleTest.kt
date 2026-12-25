package app.hed.recorder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {
    @Test fun `a periodic job is set again when a restart would forget it`() {
        assertTrue(anew(null))
        assertTrue(anew(false)) // the one 0.12.0 set
        assertFalse(anew(true))
    }
}
