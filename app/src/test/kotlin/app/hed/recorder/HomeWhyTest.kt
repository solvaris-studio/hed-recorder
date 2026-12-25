package app.hed.recorder

import app.hed.text.Gate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HomeWhyTest {
    @Test fun `each failure of the computer at home has its own words`() {
        assertEquals(News.Why.AWAY, News.Why.of(Gate.Away()))
        assertEquals(News.Why.STRANGER, News.Why.of(Gate.Stranger()))
        assertEquals(News.Why.HOME_CHANGED, News.Why.of(Gate.Untrusted(false)))
        assertEquals(News.Why.NEARBY, News.Why.of(Gate.NotAllowed()))
        assertEquals(News.Why.HOME_BUSY, News.Why.of(Gate.Refused(503)))
        assertEquals(News.Why.HOME_FULL, News.Why.of(Gate.Refused(507)))
        assertEquals(News.Why.HOME_FAILED, News.Why.of(Gate.Refused(400)))
        assertEquals(News.Why.HOME_FAILED, News.Why.of(Gate.HomeFailed("MemoryError")))
        assertNull(News.Why.of(IOException()))
    }

    @Test fun `what the computer did not do is asked again later, and not by a phone it forgot`() {
        for (e in listOf(Gate.Away(), Gate.Refused(503), Gate.Refused(507), Gate.HomeFailed("x"), Gate.Untrusted(false), Gate.NotAllowed())) assertTrue("$e", Texts.later(e))
        for (e in listOf(Gate.Stranger(), IOException(), IllegalStateException())) assertFalse("$e", Texts.later(e))
    }

    @Test fun `what the computer tried and could not do is counted, and what it could not take is not`() {
        for (e in listOf(Gate.HomeFailed("x"), Gate.Refused(400))) assertEquals("$e", Texts.End.BROKE, Texts.failure(e))
        for (e in listOf(Gate.Away(), Gate.Refused(503), Gate.Refused(507), Gate.Untrusted(false), Gate.NotAllowed())) assertEquals("$e", Texts.End.AWAY, Texts.failure(e))
        assertEquals(Texts.End.FAILED, Texts.failure(IOException()))
    }
}
