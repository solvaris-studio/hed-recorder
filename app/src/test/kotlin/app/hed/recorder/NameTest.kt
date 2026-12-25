package app.hed.recorder

import org.junit.Assert.assertEquals
import org.junit.Test

class NameTest {
    @Test fun `a name inside a line runs the way most of it runs, not the way its first word does`() {
        assertEquals("\u2067Zoom עם דני\u2069", isolated("Zoom עם דני"))
        assertEquals("\u2066Team meeting\u2069", isolated("Team meeting"))
    }

    @Test fun `a name with no letters is left to right, or its groups of digits would change places`() {
        for (name in listOf("20240305_101500", "+1 555 0100")) assertEquals("\u2066$name\u2069", isolated(name))
    }
}
