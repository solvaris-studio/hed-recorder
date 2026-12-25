package app.hed.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val file by lazy { File(tmp.root, "line.json") }

    @Test fun `what is written is read again`() {
        val items = listOf(Line.Item("a"), Line.Item("sum:b", "own:\"שיעור\"\nשני", locked = true, tries = 2, broke = 1), Line.Item("write:EMAIL:c"))
        Line(file).write(items)
        assertEquals(items, Line(file).read())
    }

    @Test fun `no file and a damaged file give nothing`() {
        assertEquals(emptyList<Line.Item>(), Line(file).read())
        file.writeText("[{\"key\":")
        assertEquals(emptyList<Line.Item>(), Line(file).read())
    }

    @Test fun `a message that is not kept is never written, and an empty line leaves no file`() {
        Line(file).write(listOf(Line.Item("quick:/somewhere"), Line.Item("a")))
        assertEquals(listOf(Line.Item("a")), Line(file).read())
        assertFalse("quick" in file.readText())
        Line(file).write(listOf(Line.Item("quick:/somewhere")))
        assertFalse(file.exists())
    }

    @Test fun `what is gone or was locked since is dropped, and what was begun three times is set apart`() {
        val items = listOf(
            Line.Item("open", tries = 2), Line.Item("gone"), Line.Item("locked since"), Line.Item("locked then", locked = true),
            Line.Item("too often", tries = 3), Line.Item("gone too often", tries = 3),
        )
        val (back, often) = Line.sort(items) { i -> if (i.key.startsWith("gone")) Line.Found.GONE else if (i.key.startsWith("locked")) Line.Found.LOCKED else Line.Found.OPEN }
        assertEquals(listOf("open", "locked then"), back.map { it.key })
        assertEquals(listOf("too often"), often.map { it.key })
    }
}
