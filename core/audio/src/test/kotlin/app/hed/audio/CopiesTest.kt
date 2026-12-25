package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which copies go when room is made, and what stays written down of them. */
class CopiesTest {
    private fun copy(vararg stale: String) = Copies.Copy("now", "a.m4a", "there", "sha", 7, stale.toList())

    @Test fun `a copy on the phone itself is told apart from one on a card or with a service`() {
        assertTrue(Copies.onPhone("media", null))
        assertTrue(Copies.onPhone("com.android.externalstorage.documents", "primary:Recordings/Hed/a.m4a"))
        assertTrue(Copies.onPhone("com.android.externalstorage.documents", "home:a.m4a"))
        // The Downloads shortcut of the folder picker.
        assertTrue(Copies.onPhone("com.android.providers.downloads.documents", "msf:1000000123"))
        assertFalse(Copies.onPhone("com.android.externalstorage.documents", "1A2B-3C4D:Hed/a.m4a"))
        assertFalse(Copies.onPhone("com.android.externalstorage.documents", null))
        assertFalse(Copies.onPhone("com.google.android.apps.docs.storage", "doc=1"))
        assertFalse(Copies.onPhone(null, null))
    }

    @Test fun `an older copy goes also when the current one stays where it is`() {
        val c = copy("old", "older")
        assertEquals(copy(), Copies.after(c, listOf("old", "older"), emptyList()))
        assertEquals(copy("older"), Copies.after(c, listOf("old", "older"), listOf("older")))
    }

    @Test fun `two processes that copy one recording at once forget neither file`() {
        // Both begin when "now" is the copy, and each makes a file of its own. One writes it down, then the other.
        val begun = listOf("now")
        val first = copy().copy(uri = "first", stale = Copies.older(begun, copy(), "first"))
        val second = copy().copy(uri = "second", stale = Copies.older(begun, first, "second"))
        assertEquals(listOf("now", "first"), second.stale)
        // The first one then strikes out what it removed, and what the second wrote stays.
        assertEquals(second.copy(stale = listOf("first")), Copies.without(second, listOf("now")))
    }

    @Test fun `a new copy at the address of one that was gone is not taken for an older one`() {
        assertEquals(listOf("old"), Copies.older(listOf("old", "now"), copy("old"), "now"))
        assertEquals(listOf("old"), Copies.older(listOf("old"), null, "new"))
    }

    @Test fun `without the current copy nothing is taken for a good one`() {
        assertNull(Copies.after(copy("old"), listOf("old", "now"), emptyList()))
        val gone = Copies.after(copy("card"), listOf("now"), emptyList())!!
        assertEquals(listOf("card", "", "", "0"), listOf(gone.uri, gone.name, gone.content, gone.stamp.toString()))
        assertEquals(emptyList<String>(), gone.stale)
        val stayed = Copies.after(copy("card", "old"), listOf("old", "now"), listOf("now"))!!
        assertEquals("now" to listOf("card"), stayed.uri to stayed.stale)
        assertEquals("", stayed.content)
    }
}
