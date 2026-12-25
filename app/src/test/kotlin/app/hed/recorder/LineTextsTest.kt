package app.hed.recorder

import app.hed.text.Line
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What was asked for and not done is on the disk, and comes back. */
class LineTextsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val file by lazy { File(tmp.root, "line.json") }
    private val open = { _: String -> Line.Found.OPEN }
    private fun saved() = Line(file).read().map { it.key }

    @Before fun start() {
        Texts.restore(Line(file), open)
    }

    @After fun clear() {
        Texts.cancelAll()
        Texts.disk = null
        Texts.now.value = null
        Texts.failed.value = emptyMap()
    }

    /** As a new process finds it: nothing in memory, and the file as it was. */
    private fun anew(found: (String) -> Line.Found = open): List<String> {
        val kept = file.takeIf { it.exists() }?.readText()
        Texts.disk = null
        Texts.cancelAll()
        Texts.now.value = null
        Texts.failed.value = emptyMap()
        kept?.let(file::writeText)
        return Texts.restore(Line(file), found)
    }

    /** As [Texts.work] takes the first of the line. */
    private fun take(): String {
        val id = Texts.waiting.value.first()
        Texts.now.value = Texts.Now(id)
        Texts.waiting.value -= id
        Texts.begun(id)
        return id
    }

    private fun end(how: Texts.End, stopped: Boolean = false) {
        Texts.ended(Texts.now.value!!.id, how, stopped)
        Texts.now.value = null
    }

    @Test fun `what was asked for is there after the app was ended, and goes on`() {
        Texts.line(listOf("a", "b"))
        take()
        anew()
        assertEquals("nothing runs by itself before somebody says so", emptyList<String>(), Texts.waiting.value)
        assertTrue(Texts.left())
        assertEquals(listOf("a", "b"), Texts.back(phone = true, home = false, open))
        assertEquals(listOf("a", "b"), Texts.waiting.value)
        assertTrue(Texts.wanted)
    }

    @Test fun `what was done or cancelled does not come back`() {
        Texts.line(listOf("a", "b", "c"))
        take()
        end(Texts.End.DONE)
        assertEquals(listOf("b", "c"), saved())
        Texts.cancel("b")
        assertEquals(listOf("c"), saved())
        take()
        Texts.cancel("c")
        end(Texts.End.STOPPED)
        assertFalse(file.exists())
        Texts.line(listOf("d", "e"))
        Texts.cancelAll()
        assertFalse(file.exists())
        assertFalse(Texts.left())
    }

    @Test fun `a message that is not kept goes first and is never written down`() {
        Texts.line(listOf("a", "b"))
        Texts.line(listOf(Texts.QUICK + "/message"))
        assertEquals(listOf(Texts.QUICK + "/message", "a", "b"), Texts.waiting.value)
        assertEquals(listOf("a", "b"), saved())
    }

    @Test fun `what is asked again while it lets go is taken again`() {
        Texts.line(listOf("a"))
        take()
        Texts.cancel("a")
        Texts.line(listOf("a"))
        assertEquals(listOf("a"), Texts.waiting.value)
        end(Texts.End.STOPPED)
        assertEquals(listOf("a"), Texts.waiting.value)
        assertEquals(listOf("a"), saved())
    }

    @Test fun `the end of Android's time keeps what was asked for, and nothing else`() {
        Texts.line(listOf("a", "b", Texts.QUICK + "/message"))
        Texts.alone += "c"
        Texts.waiting.value += "c"
        take() // the message
        end(Texts.End.DONE)
        take()
        assertEquals(listOf("a", "b"), Texts.pause())
        assertEquals(emptyList<String>(), Texts.waiting.value)
        assertEquals("still there if the app ends before it has let go", listOf("a", "b"), saved())
        Texts.follow("a") // it was too far to stop, and a summary follows it
        end(Texts.End.STOPPED)
        assertEquals(listOf("b", "a", "sum:a"), saved().sortedBy { listOf("b", "a", "sum:a").indexOf(it) })
        assertEquals(emptyList<String>(), Texts.waiting.value)
    }

    @Test fun `opening the app while it lets go takes it again, once`() {
        Texts.line(listOf("a"))
        take()
        Texts.pause()
        Texts.waiting.value = listOf("b") // a rule
        assertEquals(listOf("a"), Texts.back(phone = true, home = false, open))
        end(Texts.End.STOPPED)
        assertEquals(listOf("b", "a"), Texts.waiting.value)
        assertEquals(listOf("a"), saved())
    }

    @Test fun `with the computer away it is kept until the computer answers or the phone can`() {
        Texts.line(listOf("a", "sum:b", "write:EMAIL:c"))
        repeat(3) {
            take()
            end(Texts.End.AWAY)
        }
        assertEquals(listOf("a", "sum:b", "write:EMAIL:c"), saved())
        assertEquals(emptyList<String>(), Texts.back(phone = false, home = false, open))
        assertEquals("the phone only transcribes", listOf("a"), Texts.back(phone = true, home = false, open))
        assertEquals(listOf("sum:b", "write:EMAIL:c"), Texts.back(phone = true, home = true, open))
    }

    @Test fun `what the computer tries and cannot do is not sent for ever`() {
        Texts.line(listOf("sum:a"))
        repeat(2) {
            take()
            end(Texts.End.BROKE)
            anew()
            assertEquals(listOf("sum:a"), Texts.back(phone = false, home = true, open))
        }
        take()
        end(Texts.End.BROKE)
        assertFalse(file.exists())
        assertFalse(Texts.left())
        Texts.line(listOf("sum:a")) // the owner asks again, and it is counted from the start
        take()
        end(Texts.End.BROKE)
        assertTrue(Texts.kept("sum:a"))
    }

    @Test fun `opening the app just as it is put aside does not lose it`() {
        Texts.line(listOf("a"))
        take()
        Texts.ended("a", Texts.End.AWAY, false) // whoever worked on it has not let go of it yet
        assertEquals(emptyList<String>(), Texts.back(phone = true, home = false, open))
        assertTrue(Texts.kept("a"))
        assertEquals(listOf("a"), saved())
        Texts.now.value = null
        assertEquals(listOf("a"), Texts.back(phone = true, home = false, open))
    }

    @Test fun `what did not work for another reason is not kept`() {
        Texts.line(listOf("a"))
        take()
        end(Texts.End.FAILED)
        assertFalse(file.exists())
    }

    @Test fun `what was thrown away or locked since it was asked for is dropped`() {
        Texts.line(listOf("gone", "locked since"))
        Texts.line(listOf("locked then"), locked = listOf("locked then"))
        val now = { k: String -> if (k == "gone") Line.Found.GONE else Line.Found.LOCKED }
        anew()
        assertEquals(listOf("locked then"), Texts.back(phone = true, home = false, now))
        assertEquals(listOf("locked then"), saved())
        anew(now)
        assertEquals(listOf("locked then"), saved())
    }

    @Test fun `what is in the line already is not put there twice`() {
        Texts.line(listOf("a"))
        anew()
        Texts.waiting.value = listOf("a")
        assertEquals(emptyList<String>(), Texts.back(phone = true, home = false, open))
        assertEquals(listOf("a"), Texts.waiting.value)
        assertEquals(listOf("a"), saved())
    }

    @Test fun `what ends the app three times is not begun by itself again`() {
        Texts.line(listOf("a"))
        repeat(2) {
            take()
            assertEquals(emptyList<String>(), anew())
            Texts.back(phone = true, home = false, open)
        }
        take()
        assertEquals(listOf("a"), anew())
        assertFalse(file.exists())
        assertTrue("says why", "a" in Texts.failed.value)
    }

    @Test fun `what got somewhere is begun again as often as it takes`() {
        Texts.line(listOf("a"))
        repeat(5) {
            take()
            Texts.heard("a")
            assertEquals(emptyList<String>(), anew())
            assertEquals(listOf("a"), Texts.back(phone = true, home = false, open))
        }
    }

    @Test fun `when whoever works is stopped it is first for whoever works next`() {
        Texts.line(listOf("a", "b"))
        take()
        end(Texts.End.STOPPED, stopped = true)
        assertEquals(listOf("a", "b"), Texts.waiting.value)
        assertEquals(listOf("a", "b"), saved())
    }

    @Test fun `asked while Android lets nothing begin it is kept`() {
        Texts.keep(listOf("a"))
        assertEquals(emptyList<String>(), Texts.waiting.value)
        assertTrue(Texts.kept("a"))
        assertEquals(listOf("a"), saved())
    }

    @Test fun `after Cancel no summary follows`() {
        Texts.line(listOf("a"))
        take()
        Texts.cancelAll()
        Texts.follow("a")
        end(Texts.End.DONE)
        assertEquals(emptyList<String>(), Texts.waiting.value)
        assertFalse(file.exists())
    }
}
