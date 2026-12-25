package app.hed.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTest {
    private fun backup() = JSONObject().put("v", 1).put("fileName", "date name").put("headset", false).put("profiles", "{}").put("profile", "music")
        .put("speed", 1.5).put("rules", JSONArray()).put("terms", "[]")

    @Test fun `a phone with recordings of its own keeps what nothing marks as chosen, the kind of recording too`() {
        val o = backup()
        assertEquals(setOf("v", "speed", "rules", "terms"), offered(o, take = false).keys().asSequence().toSet())
        assertEquals("the backup itself is not changed", backup().toString(), o.toString())
    }

    @Test fun `an empty phone and an imported settings file take everything`() {
        assertEquals(backup().toString(), offered(backup(), take = true).toString())
    }
}
