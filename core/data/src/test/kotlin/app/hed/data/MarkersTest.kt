package app.hed.data

import app.hed.audio.Marker
import app.hed.audio.UserMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class MarkersTest {
    private val made = listOf(Marker(10, "made"), Marker(30, null))

    @Test fun `the first change keeps the markers the recording was made with`() {
        val u = UserMeta().withMarkers({ made }) { it + Marker(20, null) }
        assertEquals(listOf(Marker(10, "made"), Marker(20, null), Marker(30, null)), u.markers)
    }

    @Test fun `two additions one after the other keep both`() {
        val u = UserMeta().withMarkers({ made }) { it + Marker(40, null) }.withMarkers({ made }) { it + Marker(50, null) }
        assertEquals(listOf(10L, 30L, 40L, 50L), u.markers!!.map { it.frame })
    }

    @Test fun `what the owner has is kept, also when nothing is left of it`() {
        var read = 0
        val u = UserMeta(markers = emptyList()).withMarkers({ read++; made }) { it }
        assertEquals(emptyList<Marker>(), u.markers)
        assertEquals(0, read)
        assertEquals(listOf(Marker(30, null)), UserMeta().withMarkers({ made }) { it - made[0] }.markers)
    }

    @Test fun `a text goes to its marker after another was added before it`() {
        val now = listOf(Marker(5, null)) + made
        assertEquals(listOf(Marker(5, null), Marker(10, "new"), Marker(30, null)), now.replaced(made[0], Marker(10, "new")))
        assertEquals(now, now.replaced(Marker(99, null), Marker(99, "x")))
    }

    @Test fun `when the recording cannot be read nothing is changed`() {
        assertThrows(IOException::class.java) { UserMeta().withMarkers({ throw IOException("read") }) { it } }
    }
}
