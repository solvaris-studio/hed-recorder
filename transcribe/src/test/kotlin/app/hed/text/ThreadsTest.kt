package app.hed.text

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreadsTest {
    @Test fun `strong cores work and weak ones do not`() {
        val none = emptyList<Int>()
        // A recent flagship chip: no weak cores at all, and two that are faster than the rest
        assertEquals(6, PhoneEngine.threads(8, List(6) { 765 } + List(2) { 1024 }, List(6) { 3532800 } + List(2) { 4473600 }))
        assertEquals("four of each", 4, PhoneEngine.threads(8, List(4) { 380 } + List(4) { 1024 }, none))
        assertEquals("one strong core only", 4, PhoneEngine.threads(8, List(7) { 300 } + 1024, none))
        assertEquals("all the same", 4, PhoneEngine.threads(4, List(4) { 1024 }, none))
        assertEquals("only the speeds are known", 4, PhoneEngine.threads(8, none, List(4) { 1800000 } + List(4) { 2400000 }))
        assertEquals("nothing is known", 4, PhoneEngine.threads(8, none, none))
    }
}
