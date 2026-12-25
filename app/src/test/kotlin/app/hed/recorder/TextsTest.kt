package app.hed.recorder

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextsTest {
    @After fun clear() {
        Texts.cancelAll()
        Texts.now.value = null
    }

    @Test fun `what the phone put in line by itself waits for its own run, until somebody asks`() {
        Texts.alone += "a"
        Texts.waiting.value = listOf("a")
        assertFalse(Texts.forOwner("a"))
        assertFalse(Texts.wanted)
        Texts.line(listOf("a"))
        assertTrue(Texts.forOwner("a"))
        assertTrue(Texts.wanted)
        assertTrue("in neither list", Texts.forOwner("b"))
    }

    @Test fun `what somebody asked for is still wanted while it runs, and what runs by itself is not`() {
        Texts.now.value = Texts.Now("a")
        assertFalse(Texts.wanted)
        Texts.line(listOf("a"))
        assertEquals("it runs, so it does not go in the line again", emptyList<String>(), Texts.waiting.value)
        assertTrue(Texts.wanted)
    }

    @Test fun `asking for what is in the line already is still news`() {
        Texts.alone += "a"
        Texts.waiting.value = listOf("a")
        val before = Texts.asks.value
        Texts.line(listOf("a"))
        assertEquals("the line itself says nothing", listOf("a"), Texts.waiting.value)
        assertTrue(Texts.asks.value > before)
    }
}
