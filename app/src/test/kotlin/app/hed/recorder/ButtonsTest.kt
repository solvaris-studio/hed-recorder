package app.hed.recorder

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonsTest {
    @Test fun `with nothing chosen every button is there`() {
        assertEquals(Buttons(marker = true, note = true, name = true, live = true, microphone = true), Buttons.parse(JSONObject("{}")))
    }

    @Test fun `what was chosen comes back as it was written`() {
        val mixed = Buttons(marker = false, note = true, name = false, live = true, microphone = false)
        assertEquals(mixed, Buttons.parse(JSONObject(mixed.toJson().toString())))
    }

    @Test fun `a button that this version does not know is passed over`() {
        assertEquals(Buttons(note = false), Buttons.parse(JSONObject("""{"note":false,"camera":false}""")))
    }

    @Test fun `putting one away leaves the others`() {
        assertEquals(Buttons(marker = false), Buttons.parse(JSONObject("""{"marker":false}""")))
        assertEquals(Buttons(note = false), Buttons.parse(JSONObject("""{"note":false}""")))
        assertEquals(Buttons(name = false), Buttons.parse(JSONObject("""{"name":false}""")))
        assertEquals(Buttons(live = false), Buttons.parse(JSONObject("""{"live":false}""")))
        assertEquals(Buttons(microphone = false), Buttons.parse(JSONObject("""{"microphone":false}""")))
    }
}
