package app.hed.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class VoicesTest {
    @Test fun `how loud a voice is does not matter, only what it is like`() {
        assertEquals(0f, Voices.apart(floatArrayOf(1f, 2f, 2f), floatArrayOf(3f, 6f, 6f)), 1e-6f)
        assertEquals(1.4142f, Voices.apart(floatArrayOf(1f, 0f), floatArrayOf(0f, 5f)), 1e-3f)
        assertEquals(2f, Voices.apart(floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f)), 1e-6f)
    }

    @Test fun `a name that was corrected leaves no voice behind`() {
        val v = org.json.JSONArray(listOf(1.0, 0.0))
        val all = Voices.learned(org.json.JSONObject(), "a", null, "Dani", v)
        assertEquals("""{"Daniel":{"a":[1,0]}}""", Voices.learned(all, "a", "Dani", "Daniel", v).toString().replace(".0", ""))
        assertEquals(setOf("Daniel"), Voices.learned(Voices.learned(all, "b", null, "Dana", v), "b", "Dana", "", null).keys().asSequence().toSet())
    }

    @Test fun `a person is the average of their recordings`() = assertArrayEquals(floatArrayOf(2f, 0f), Voices.average(listOf(floatArrayOf(1f, 1f), floatArrayOf(3f, -1f))), 1e-6f)
}
