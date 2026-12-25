package app.hed.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class HaltTest {
    @Test fun `a stop ends the piece that is heard and not the next one`() {
        var flag = false
        val halt = Halt { flag = it }
        fun hear(cancel: Boolean) = halt.piece {
            if (cancel) halt.stop()
            if (flag) null else "words"
        }
        assertNull(hear(true))
        assertEquals("words", hear(false))
    }

    @Test fun `a stop asked before the piece began still arrives`() {
        val flag = AtomicBoolean()
        val halt = Halt(flag::set)
        val end = whenever({ true }) { halt.stop() }
        try {
            Thread.sleep(50)
            halt.piece {
                val until = System.nanoTime() + 2_000_000_000
                while (!flag.get() && System.nanoTime() < until) Thread.sleep(10)
                assertTrue(flag.get())
            }
        } finally {
            end()
        }
    }
}
