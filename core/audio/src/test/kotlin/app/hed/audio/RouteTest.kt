package app.hed.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which input and which voice link a chosen Bluetooth microphone means, and when to say it is not heard. */
class RouteTest {
    private val sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    private val ble = AudioDeviceInfo.TYPE_BLE_HEADSET

    @Test fun `only the Bluetooth microphones need a link`() {
        assertTrue(isBluetooth(sco))
        assertTrue(isBluetooth(ble))
        for (type in listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)) assertFalse(isBluetooth(type))
    }

    @Test fun `the link is the one of the chosen headset`() {
        val input = Port(sco, "AA", "Buds")
        val other = Port(sco, "BB", "Car", 1)
        val byAddress = Port(sco, "AA", "Other name", 2)
        val byName = Port(sco, "", "Buds", 3)
        assertEquals(byAddress, sink(input, listOf(other, byName, byAddress)))
        assertEquals(byName, sink(input, listOf(other, byName)))
        assertEquals(other, sink(input, listOf(Port(ble, "AA", "Buds"), other)))
        assertNull(sink(input, listOf(Port(ble, "AA", "Buds"))))
    }

    @Test fun `a headset that connected again is known again`() {
        val chosen = Port(sco, "AA", "Buds", 7)
        assertEquals(chosen, pick(chosen, listOf(chosen)))
        val again = Port(sco, "AA", "Buds", 12)
        assertEquals(again, pick(chosen, listOf(Port(sco, "BB", "Buds", 13), again)))
        assertEquals(Port(sco, "", "Buds", 14), pick(chosen.copy(address = ""), listOf(Port(sco, "", "Car", 15), Port(sco, "", "Buds", 14))))
        assertNull(pick(chosen, listOf(Port(ble, "AA", "Buds", 7))))
    }

    @Test fun `a wrong route is told after the grace time, and anew once it was right`() {
        val watch = RouteWatch(5_000)
        assertEquals(0, watch.tell(wanted = true, there = false, now = 0))
        assertEquals(0, watch.tell(wanted = true, there = false, now = 4_999))
        assertEquals(1, watch.tell(wanted = true, there = false, now = 5_000))
        assertEquals(0, watch.tell(wanted = true, there = false, now = 5_200))
        assertEquals(2, watch.tell(wanted = true, there = false, now = 10_000))
        assertEquals(0, watch.tell(wanted = true, there = true, now = 10_200))
        assertEquals(0, watch.tell(wanted = true, there = false, now = 10_400))
        assertEquals(1, watch.tell(wanted = true, there = false, now = 15_400))
        assertEquals(0, watch.tell(wanted = false, there = false, now = 30_000))
        assertEquals(0, watch.tell(wanted = false, there = false, now = 40_000))
    }

    @Test fun `the route is asked for again three times and no more, until it was right`() {
        val watch = RouteWatch()
        var asked = 0
        watch.retry { false } // nothing to ask for does not count
        repeat(5) { watch.retry { asked++; true } }
        assertEquals(3, asked)
        watch.tell(wanted = true, there = true, now = 0)
        watch.retry { asked++; true }
        assertEquals(4, asked)
    }
}
