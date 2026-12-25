package app.hed.audio

import android.os.Bundle

/** What the recorder process tells the screens. */
data class Status(
    val phase: Phase = Phase.IDLE,
    val id: String? = null,
    val profile: String = "meeting",
    val frames: Long = 0,
    val rate: Int = 48_000,
    /** SystemClock.elapsedRealtime when [frames] was read. */
    val at: Long = 0,
    val level: Int = 0,
    val markers: Int = 0,
    val silencedSince: Long = 0,
    val lostSince: Long = 0,
    val clipped: Boolean = false,
    val secondsLeft: Long = 0,
    val microphone: String? = null,
    /** Why the last recording ended by itself: DISK_FULL, WRITE_FAILED, or a start error. */
    val problem: String? = null,
    /** The last finished recording, and how many were rescued after a crash since the process started. */
    val lastDone: String? = null,
    val rescued: Int = 0,
    /** While listening without recording: how far back it is meant to reach. [frames] is how far it reaches now. */
    val backSeconds: Int = 0,
    /** Goes up whenever finished files on disk changed. */
    val revision: Int = 0,
    /** The mark that whoever started this recording gave it, when it was a rule. */
    val by: String? = null,
    /** Goes up whenever the name, the folder or a note of the running recording reached the disk. What they say is only there, never here. */
    val written: Int = 0,
    /** Recordings on the disk that could not be made into a file yet, as far as this process has tried. */
    val unsaved: Int = 0,
) {
    enum class Phase { IDLE, READY, RECORDING, PAUSED, SAVING }

    fun toBundle() = Bundle().apply {
        putString("phase", phase.name); putString("id", id); putString("profile", profile)
        putLong("frames", frames); putInt("rate", rate); putLong("at", at); putInt("level", level); putInt("markers", markers)
        putLong("silenced", silencedSince); putLong("lost", lostSince); putBoolean("clipped", clipped)
        putLong("left", secondsLeft); putString("mic", microphone); putString("problem", problem)
        putString("done", lastDone); putInt("rescued", rescued); putInt("revision", revision); putInt("back", backSeconds); putString("by", by); putInt("written", written)
        putInt("unsaved", unsaved)
    }

    companion object {
        fun from(b: Bundle) = Status(
            Phase.valueOf(b.getString("phase")!!), b.getString("id"), b.getString("profile")!!, b.getLong("frames"), b.getInt("rate"),
            b.getLong("at"), b.getInt("level"), b.getInt("markers"), b.getLong("silenced"), b.getLong("lost"), b.getBoolean("clipped"),
            b.getLong("left"), b.getString("mic"), b.getString("problem"), b.getString("done"), b.getInt("rescued"), b.getInt("back"), b.getInt("revision"), b.getString("by"), b.getInt("written"),
            b.getInt("unsaved"),
        )
    }
}
