package app.hed.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PaceTest {
    /** An hour of sound in pieces of half a minute. [cost]: how many seconds the piece that begins there takes. Returns what was shown after each piece, with the minutes that were really left. */
    private fun run(pace: Pace, work: Int = 3600, piece: Int = 30, from: Float = 0.04f, cost: (Int) -> Double): List<Pair<Int?, Double>> {
        val pieces = (0 until work step piece).map(cost)
        var t = 1000.0
        var left = pieces.sum()
        return pieces.mapIndexed { i, c ->
            t += c
            left -= c
            pace.left(from + (1 - from) * (i + 1) * piece / work, (t * 1000).toLong()) to left / 60
        }
    }

    private fun onlyDown(all: List<Pair<Int?, Double>>) = all.mapNotNull { it.first }.zipWithNext().forEach { (a, b) -> assertTrue("$a and then $b", b <= a) }

    @Test fun `an even speed counts down and is true`() {
        val all = run(Pace(3600f, 0.04f)) { 10.0 }
        onlyDown(all)
        assertNull("one piece says nothing", all[0].first)
        assertNotNull("a minute and a half is enough", all[8].first)
        all.filter { it.first != null }.forEach { (shown, left) -> assertEquals(left, shown!!.toDouble(), 1.0 + left / 8) }
        assertEquals(0, all.last().first)
    }

    @Test fun `what was learned before is shown sooner`() {
        val new = run(Pace(3600f, 0.04f)) { 4.0 }.indexOfFirst { it.first != null }
        val old = run(Pace(3600f, 0.04f) { 7.5f }) { 4.0 }.indexOfFirst { it.first != null }
        assertTrue("$old before $new", old < new)
    }

    @Test fun `a wrong speed from before is not believed for long`() {
        val all = run(Pace(3600f, 0.04f) { 9f }) { 10.0 } // it goes at a third of that
        onlyDown(all)
        all.filter { it.first != null }.forEach { (shown, left) -> assertTrue("$shown said, $left left", left <= shown!! * 1.5 + 1.5) }
        assertNotNull(all[all.size / 2].first)
    }

    @Test fun `pieces that take longer and shorter never move it up`() {
        val all = (1..200).flatMap { seed ->
            val r = Random(seed)
            run(Pace(3600f, 0.04f) { 3f }) { 10 * r.nextDouble(0.4, 1.6) }.also {
                onlyDown(it)
                assertTrue("seed $seed: mostly shown", it.count { it.first != null } > it.size / 2)
            }
        }
        val said = all.filter { it.first != null }
        val far = said.count { (shown, left) -> left > shown!! * 1.4 + 1 }
        assertTrue("$far of ${said.size} are far from the truth", far * 200 < said.size)
    }

    @Test fun `when the phone slows down it says nothing before it says something wrong`() {
        val all = run(Pace(3600f, 0.04f)) { if (it < 1200) 10.0 else 30.0 }
        onlyDown(all)
        val after = all.drop(45)
        assertTrue("it was silent for a while", after.any { it.first == null })
        assertNotNull("and came back", all[all.size - 4].first)
        after.filter { it.first != null }.forEach { (shown, left) -> assertTrue("$shown said, $left left", left <= shown!! * 1.4 + 2) }
    }

    @Test fun `a short one is over before anybody can tell`() = assertTrue(run(Pace(60f, 0.04f), work = 60) { 5.0 }.all { it.first == null })

    @Test fun `going on from the middle is not taken for speed`() {
        val pace = Pace(3600f, 0.04f)
        // Three quarters were ready from the last time, and the first report already tells of them.
        val all = (0 until 30).map { i -> pace.left(0.04f + 0.96f * (0.75f + (i + 1) / 120f), 1_000_000L + i * 10_000L) }
        assertEquals(4, all.first { it != null })
        assertEquals(3f, pace.speed()!!, 0.05f)
    }

    @Test fun `before the work itself nothing is counted`() {
        val pace = Pace(3600f, 0.2f)
        for (i in 0..20) assertNull(pace.left(i / 100f, i * 10_000L))
        assertNull(pace.speed())
    }

    @Test fun `without a length there is nothing to say`() {
        val pace = Pace(0f)
        for (i in 1..50) assertNull(pace.left(i / 50f, i * 10_000L))
        assertNull(pace.speed()?.takeIf { it > 0 })
    }

    @Test fun `the same report again changes nothing`() {
        val pace = Pace(3600f)
        for (i in 1..12) pace.left(i / 120f, i * 10_000L)
        val shown = pace.left(0.1f, 121_000L)
        assertNotNull(shown)
        repeat(50) { assertEquals(shown, pace.left(0.1f, 122_000L + it * 100)) }
    }

    @Test fun `round numbers`() = assertEquals(listOf(0, 1, 1, 2, 10, 12, 15, 20, 45, 60, 60, 70, 180), listOf(40.0, 50.0, 80.0, 100.0, 600.0, 700.0, 900.0, 1100.0, 43 * 60.0, 3600.0, 3800.0, 4000.0, 10_900.0).map(Pace::minutes))

    @Test fun `the average moves slowly`() {
        assertEquals(4f, Pace.average(null, 4f), 0f)
        assertEquals(3.4f, Pace.average(4f, 2f), 1e-5f)
    }
}
