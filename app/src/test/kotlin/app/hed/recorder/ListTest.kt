package app.hed.recorder

import app.hed.data.Recording
import app.hed.data.SmartFolder
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListTest {
    private fun rec(id: String, at: String, seconds: Long = 60, bytes: Long = 1, title: String? = id, folder: String? = null, tags: String = "", favorite: Boolean = false, locked: Boolean = false, deletedAt: Long = 0) = Recording(
        id, "meeting", title, LocalDateTime.parse(at).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), seconds, seconds, false, 48000, "a.m4a", bytes, false, folder, tags, favorite, locked, deletedAt, 0, 0, false, 0, null, ByteArray(0), 0,
    )

    // As the library gives them: the newest first.
    private val all = listOf(
        rec("d", "2026-12-24T10:00", 10, 900, "ברכה", "work", "a\nb"), rec("c", "2026-12-24T08:00", 300, 5, "אבא", "work", "b", favorite = true), rec("gone", "2026-12-23T08:00", deletedAt = 5),
        rec("b", "2026-12-01T08:00", 20, 70, "גינה", "home", "a"), rec("shut", "2026-11-30T09:00", locked = true), rec("a", "2026-11-02T08:00", 40, 60, "Zoo"),
    )

    private fun ids(filter: Filter = Filter(), order: Order = Order.NEW, query: String? = null, heard: Map<String, Int> = emptyMap()) =
        arrange(all, query, filter, { it.title.orEmpty() }, { heard }, order).ids

    @Test fun orders() {
        assertEquals(listOf("d", "c", "b", "a"), ids())
        assertEquals(listOf("a", "b", "c", "d"), ids(order = Order.OLD))
        assertEquals(listOf("c", "a", "b", "d"), ids(order = Order.LONG))
        assertEquals(listOf("d", "b", "a", "c"), ids(order = Order.BIG))
        assertEquals(setOf("c", "d", "b"), ids(order = Order.NAME).let { it - "a" }.toSet())
        assertEquals(listOf("c", "d", "b"), ids(order = Order.NAME) - "a") // א, ב, ג
    }

    @Test fun `a folder and a tag together`() {
        assertEquals(listOf("d", "c"), ids(Filter(folder = "work")))
        assertEquals(listOf("d"), ids(Filter(folder = "work", tag = "a")))
        assertEquals(listOf("c"), ids(Filter(favorites = true, tag = "b")))
        assertEquals(listOf("shut"), ids(Filter(locked = true)))
        assertTrue(ids(Filter(folder = "home", tag = "b")).isEmpty())
    }

    @Test fun `days have headings only when the list is by date`() {
        val new = arrange(all, null, Filter(), { "" }, { emptyMap() })
        assertEquals(listOf(310L, 20L, 40L), new.lines.filterIsInstance<Day>().map { it.seconds })
        assertTrue(arrange(all, null, Filter(), { "" }, { emptyMap() }, Order.BIG).lines.all { it is Recording })
    }

    @Test fun `every month points at its first day`() {
        for (order in listOf(Order.NEW, Order.OLD)) {
            val lines = arrange(all, null, Filter(), { "" }, { emptyMap() }, order).lines
            val months = months(lines)
            assertEquals(mapOf(YearMonth.of(2026, 12) to 3, YearMonth.of(2026, 11) to 1), months.associate { it.month to it.count })
            months.forEach { assertEquals(it.month, YearMonth.from((lines[it.line] as Day).date)) }
        }
        assertTrue(months(emptyList()).isEmpty())
    }

    @Test fun `a word may be in the name or in what was said`() {
        assertEquals(listOf("b"), ids(query = "גינה"))
        assertEquals(listOf("d"), ids(query = "word", heard = mapOf("d" to 2)))
        assertEquals(2, arrange(all, "word", Filter(), { "" }, { mapOf("d" to 2) }).said["d"])
    }

    @Test fun `the words of a smart folder are looked for in the names and in what was said`() {
        val garden = Filter(smart = SmartFolder("s", "n", words = "גינה"))
        assertEquals(listOf("b"), ids(garden))
        assertEquals(listOf("d"), ids(Filter(smart = SmartFolder("s", "n", words = "word")), heard = mapOf("d" to 2)))
        // With what is typed, both are needed.
        assertEquals(listOf("b"), ids(garden, query = "גינה"))
        assertTrue(ids(garden, query = "אבא").isEmpty())
    }

    @Test fun `only what was typed is quoted`() {
        val find = { word: String -> mapOf("d" to if (word == "y") 5 else 2) }
        val filter = Filter(smart = SmartFolder("s", "n", words = "y"))
        assertEquals(2, arrange(all, "x", filter, { "" }, find).said["d"])
        assertTrue(arrange(all, null, filter, { "" }, find).said.isEmpty())
    }

    @Test fun `a smart folder never shows locked or trashed ones, and a chip narrows inside it`() {
        val long = SmartFolder("s", "n", atLeast = 1) // every recording is long enough
        assertEquals(listOf("d", "c", "b", "a"), ids(Filter(smart = long)))
        assertTrue(ids(Filter(locked = true, smart = long)).isEmpty())
        assertEquals(listOf("d", "c"), ids(Filter(folder = "work", smart = long)))
        assertEquals(listOf("d"), ids(Filter(tag = "a", smart = SmartFolder("s", "n", folder = "work"))))
    }
}
