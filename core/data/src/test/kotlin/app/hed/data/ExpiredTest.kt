package app.hed.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpiredTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    @Test fun `being old once erases nothing, and days later it does`() {
        val trash = mapOf("old" to now - 31 * day, "new" to now - 29 * day, "kept" to 0L)
        val (due, seen) = expired(trash, emptyMap(), now)
        assertEquals(emptyList<String>(), due)
        assertEquals(mapOf("old" to now), seen)
        assertEquals(emptyList<String>(), expired(trash, seen, now + 2 * day).first)
        val later = expired(trash, seen, now + 3 * day)
        assertEquals(listOf("old"), later.first)
        assertEquals(mapOf("old" to now, "new" to now + 3 * day), later.second)
    }

    @Test fun `a clock that jumped ahead and was set right erases nothing`() {
        val trash = mapOf("a" to now - day)
        val ahead = expired(trash, emptyMap(), now + 730 * day)
        assertEquals(emptyList<String>(), ahead.first)
        val back = expired(trash, ahead.second, now)
        assertEquals(emptyList<String>(), back.first)
        assertEquals(emptyMap<String, Long>(), back.second)
        // When its time does come, it waits the same days again.
        val first = expired(trash, back.second, now + 30 * day)
        assertEquals(emptyList<String>(), first.first)
        assertEquals(listOf("a"), expired(trash, first.second, now + 33 * day).first)
    }

    @Test fun `a sighting from the future or from before counts for nothing`() {
        val trash = mapOf("a" to now - 40 * day)
        assertEquals(mapOf("a" to now), expired(trash, mapOf("a" to now + day), now).second)
        // Seen, restored and moved to the trash again: the old sighting is from before its time was up.
        assertEquals(mapOf("a" to now), expired(trash, mapOf("a" to now - 20 * day), now).second)
    }
}
