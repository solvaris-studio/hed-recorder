package app.hed.audio

import android.media.AudioDeviceInfo

/** A microphone or an earpiece, as far as choosing one needs to know it. Its number is new every time it connects. */
internal data class Port(val type: Int, val address: String, val name: String, val id: Int = 0)

/** These send nothing before the phone opens a voice link to them. */
internal fun isBluetooth(type: Int) = type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET

/** The chosen input among those that are connected now: by its number, else by its kind and address, or its name when it has no address. */
internal fun pick(chosen: Port, inputs: List<Port>): Port? {
    val same = inputs.filter { it.type == chosen.type }
    return same.firstOrNull { it.id == chosen.id }
        ?: same.firstOrNull { if (chosen.address.isEmpty()) it.name == chosen.name else it.address == chosen.address }
}

/** The output whose voice link brings this input: of its kind, with its address, else its name, else any. Addresses may be empty or masked. */
internal fun sink(input: Port, sinks: List<Port>): Port? {
    val same = sinks.filter { it.type == input.type }
    return same.firstOrNull { input.address.isNotEmpty() && it.address == input.address }
        ?: same.firstOrNull { it.name == input.name }
        ?: same.firstOrNull()
}

/** Counts how long the sound has not come from where it should. */
internal class RouteWatch(private val graceMs: Long = 5_000) {
    private var since = -1L
    private var periods = 0
    private var tries = 0

    /**
     * 1 when the route was wrong for the whole grace time, 2 after as long again, and so on, each once. 0 at any other time.
     * A route that is right, or that nobody asks for, starts it over.
     */
    fun tell(wanted: Boolean, there: Boolean, now: Long): Int {
        if (!wanted || there) {
            since = -1
            periods = 0
            tries = 0
            return 0
        }
        if (since < 0) since = now
        if (now - since < graceMs) return 0
        since = now
        return ++periods
    }

    /** [again] asks for the route once more, and says whether there was anything to ask. No more than three times until the route is right. */
    fun retry(again: () -> Boolean) {
        if (tries < 3 && again()) tries++
    }
}
