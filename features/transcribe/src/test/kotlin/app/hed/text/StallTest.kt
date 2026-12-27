package app.hed.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StallTest {
    @Test fun `only a write that waits too long is stuck`() {
        var now = 0L
        val stall = Stall(60_000) { now }
        now += 100_000_000_000
        assertFalse("nothing is being written", stall.stuck())
        stall.during {
            now += 59_000_000_000
            assertFalse(stall.stuck())
            now += 2_000_000_000
            assertTrue(stall.stuck())
        }
        assertFalse(stall.stuck())
    }
}
