package app.hed.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndedTest {
    private fun notice(vararg keys: String) = Notice(emptyList<Ended>().told(keys.map { Ended(it) }))

    @Test fun `a key says what it is and about which recording`() {
        assertEquals(listOf("a", "a", "a"), listOf("a", "sum:a", "write:EMAIL:a").map { Ended(it).recording })
        assertEquals(listOf(Ended.What.TEXT, Ended.What.SUM, Ended.What.WRITTEN), listOf("a", "sum:a", "write:EMAIL:a").map { Ended(it).what })
    }

    @Test fun `one recording opens on what came last`() {
        notice("a").let { assertEquals("a", it.open); assertEquals(Ended.What.TEXT, it.last) }
        notice("a", "sum:a").let {
            assertEquals("a", it.open)
            assertEquals(1, it.recordings.size)
            assertEquals(Ended.What.SUM, it.last)
            assertEquals(setOf(Ended.What.TEXT, Ended.What.SUM), it.kinds)
        }
    }

    @Test fun `several recordings are one count, and each is counted once`() {
        val n = notice("a", "sum:a", "b", "c", "b")
        assertEquals(listOf("a", "b", "c"), n.recordings)
        assertNull(n.open)
    }

    @Test fun `the last thing that happened is the one that is told`() {
        val failed = emptyList<Ended>().told(listOf(Ended("a", "AWAY"), Ended("b", "AWAY")))
        val then = failed.told(listOf(Ended("a")))
        assertEquals(listOf(Ended("b", "AWAY"), Ended("a")), then)
        assertEquals(listOf(Ended("a"), Ended("b", "SPACE")), then.told(listOf(Ended("b", "SPACE"))))
    }

    @Test fun `the same reason is said once`() = assertEquals(listOf("AWAY", "SPACE"), Notice(listOf(Ended("a", "AWAY"), Ended("b", "SPACE"), Ended("c", "AWAY"))).reasons)
}
