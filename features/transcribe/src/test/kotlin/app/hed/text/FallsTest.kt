package app.hed.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallsTest {
    @Test fun `three deaths in a row give up`() {
        val f = Falls()
        assertFalse(f.fell())
        assertFalse(f.fell())
        assertTrue(f.fell())
    }

    @Test fun `deaths with something done between them never give up`() {
        val f = Falls()
        repeat(10) {
            assertFalse(f.fell())
            assertFalse(f.fell())
            f.went()
        }
    }
}
