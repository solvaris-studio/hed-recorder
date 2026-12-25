package app.hed.audio

/**
 * The recordings that are being recorded or saved right now. One for the whole process:
 * a save may outlive the service that asked for it, and the next service has to leave that folder alone.
 */
internal class Busy {
    private val ids = HashSet<String>()

    /** False when it is taken already. */
    @Synchronized
    fun take(id: String) = ids.add(id)

    @Synchronized
    fun release(id: String) {
        ids.remove(id)
    }

    /** How many are being saved: all that are taken, besides the one that records. */
    @Synchronized
    fun saves(recording: String?) = ids.count { it != recording }
}

/** A recording that could not be made into a file stays as it is on the disk, and is tried again. */
internal fun waits(r: Finalizer.Result) = r is Finalizer.Result.NoSpace || r is Finalizer.Result.Failed

/** What a rescue has to tell: whether something that was cut short is saved now, and whether something still waits. */
internal fun told(results: List<Finalizer.Result>) = results.any { it is Finalizer.Result.Done && it.recovered } to results.any(::waits)

/** What becomes of the service once something ended. */
internal enum class Next {
    /** It records or listens, and that goes on. */
    AS_IS,
    /** Something is still being saved, and the notification says so. */
    SHOW_SAVING,
    /** The same in the background, where a notification would never be taken down. */
    SAVE_UNSEEN,
    /** It waits for a rule again. */
    STAND,
    LEAVE,
    ;

    val saving get() = this == SHOW_SAVING || this == SAVE_UNSEEN
}

/**
 * A paused recording needs nothing from the processor, unless it has a time to stop, which is counted only while the phone is awake,
 * or was stopped and still has to be saved.
 */
internal fun keepsAwake(paused: Boolean, timed: Boolean, stopping: Boolean) = !paused || timed || stopping

internal fun settled(recording: Boolean, listening: Boolean, saves: Int, standing: Boolean, front: Boolean) = when {
    recording || listening -> Next.AS_IS
    saves > 0 -> if (front) Next.SHOW_SAVING else Next.SAVE_UNSEEN
    standing -> Next.STAND
    else -> Next.LEAVE
}
