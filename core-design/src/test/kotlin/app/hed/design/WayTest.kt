package app.hed.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WayTest {
    private val a = Stop(60_000, "a")
    private val b = Stop(120_000, null)
    private val c = Stop(3_600_000, "c")
    private val stops = listOf(a, b, c)

    @Test fun `next and previous`() {
        assertEquals(Around(null, null, a), stops.around(0))
        assertEquals(Around(a, a, b), stops.around(80_000))
        assertEquals(Around(b, b, c), stops.around(3_000_000))
        assertEquals(Around(c, c, null), stops.around(4_000_000))
        assertEquals(Around(null, null, null), emptyList<Stop>().around(5_000))
    }

    @Test fun `back goes to the start of the present one and then to the one before`() {
        assertEquals(b, stops.around(123_001).previous)
        assertEquals(a, stops.around(123_000).previous)
        assertEquals(a, stops.around(120_000).previous)
        assertNull(stops.around(60_000).previous)
        // Played fast, the same moment of grace is a longer way.
        assertEquals(a, stops.around(125_000, 9_000).previous)
    }

    @Test fun `a jump lands at the stop and not before it`() {
        assertEquals(Around(a, b, c), stops.around(120_000))
        assertEquals(Around(a, b, c), stops.around(119_800))
        assertEquals(b, stops.around(119_600).next)
        // Pressing on and on reaches every one of them, also when they are close.
        val close = listOf(Stop(1_000, null), Stop(1_500, null), Stop(2_100, null))
        assertEquals(listOf(1_000L, 1_500, 2_100), generateSequence(close.around(0).next) { close.around(it.ms).next }.map { it.ms }.toList())
        assertEquals(listOf(1_500L, 1_000), generateSequence(close.around(2_100).previous) { close.around(it.ms).previous }.map { it.ms }.toList())
    }

    @Test fun `a chapter next to a marker is the same place`() {
        val chapters = listOf(Stop(0, "first"), Stop(61_500, "near"), Stop(90_000, "second"))
        assertEquals(listOf(Stop(0, "first"), a, Stop(90_000, "second"), b), together(listOf(b, a), chapters, emptyList(), 4_000_000))
        assertEquals(listOf(a), together(listOf(a, a.copy(name = "again")), emptyList(), emptyList(), 4_000_000))
    }

    @Test fun `what was cut out is not a place to stop at`() {
        val cuts = listOf(50_000L until 70_000, 3_500_000L until 4_000_000)
        // The first moves to the end of its cut, the last is in a cut that never ends.
        assertEquals(listOf(Stop(70_000, "a"), b), together(stops, emptyList(), cuts, 4_000_000))
        assertEquals(listOf(b, Stop(70_000, "x")).sortedBy { it.ms }, together(listOf(b), listOf(Stop(50_000, "x"), Stop(69_999, "y")), cuts, 4_000_000))
        assertEquals(listOf(a), together(listOf(a, b), emptyList(), emptyList(), 120_500))
    }

    @Test fun `the way back is offered after a long jump only`() {
        assertNull(null.after(760_000, 775_000, 0, 20_000))
        assertEquals(Trail(760_000, 20_000), null.after(760_000, 775_001, 0, 20_000))
        assertEquals(Trail(760_000, 20_000), null.after(760_000, 100, 0, 20_000))
    }

    @Test fun `while searching the way back stays, and later it begins anew`() {
        val t = null.after(760_000, 2_000_000, 1_000, 20_000)
        assertEquals(Trail(760_000, 25_000), t.after(2_003_000, 3_000_000, 5_000, 20_000))
        // A small step far from home changes nothing but the time.
        assertEquals(Trail(760_000, 25_000), t.after(2_003_000, 2_005_000, 5_000, 20_000))
        // Whoever came back by themselves needs no way back.
        assertNull(t.after(2_003_000, 761_000, 5_000, 20_000))
        assertEquals(Trail(2_020_000, 41_000), t.after(2_020_000, 3_000_000, 21_000, 20_000))
    }

    @Test fun `a typed time`() {
        fun s(text: String) = typedTime(text)?.div(1000)
        assertEquals(5L, s("5"))
        assertEquals(90L, s("90"))
        assertEquals(12 * 60 + 34L, s("1234"))
        assertEquals(3723L, s("10203"))
        assertEquals(3723L, s("010203"))
        assertEquals(3723L, s("1:02:03"))
        assertEquals(12 * 60 + 34L, s(" 12:34 "))
        assertEquals(7 * 60 + 5L, s("7:5"))
        assertEquals(12 * 60 + 34L, s("12.34"))
        assertEquals(75 * 60L, s("75:00"))
        assertEquals(75 * 60L, s("7500"))
        assertEquals(12 * 3600L, s("120000"))
        for (wrong in listOf("", " ", ":", "12:", "a", "1:2:3:4", "-5", "99999999:00")) assertNull(wrong, typedTime(wrong))
    }

    @Test fun `colons come by themselves`() {
        fun shown(digits: String) = StringBuilder(digits).also { b -> colons(digits.length).forEach { b.insert(it, ":") } }.toString()
        assertEquals(listOf("", "1", "12", "1:23", "12:34", "1:23:45", "12:34:56"), listOf("", "1", "12", "123", "1234", "12345", "123456").map(::shown))
    }

    @Test fun `the further the finger the finer the step`() {
        assertEquals(1f, pace(0f))
        val all = (0..400).map { pace(it.toFloat()) }
        assertEquals(all.sortedDescending(), all)
        assertEquals(setOf(1f, 0.5f, 0.25f, 0.1f), all.toSet())
    }
}
