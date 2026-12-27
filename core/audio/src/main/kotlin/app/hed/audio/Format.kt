package app.hed.audio

/** 16-bit little-endian PCM. Deeper formats arrive only where the device proves it delivers them. */
data class AudioSpec(val rate: Int, val channels: Int) {
    val bytesPerFrame get() = 2 * channels
    val bytesPerSecond get() = rate * bytesPerFrame
}

enum class Container(val extension: String, val mime: String) {
    M4A("m4a", "audio/mp4"), WAV("wav", "audio/x-wav"), FLAC("flac", "audio/flac"),
    /** Opus when we make it. An imported one may hold Vorbis. */
    OGG("ogg", "audio/ogg"),
    /** Imported, or made for others. Never recorded. */
    MP3("mp3", "audio/mpeg");

    val lossless get() = this == WAV || this == FLAC
}

enum class Input { MIC, VOICE, UNPROCESSED }

data class Profile(
    val id: String,
    val spec: AudioSpec,
    val container: Container,
    val bitrate: Int,
    val input: Input,
) {
    /** Size of the finished file, so that saving it always fits next to the raw audio. */
    fun finishedBytes(frames: Long): Long = when (container) {
        Container.WAV -> frames * spec.bytesPerFrame + 128
        Container.FLAC -> frames * spec.bytesPerFrame * 11 / 10 + 64 * 1024 // noise does not get smaller
        else -> frames / spec.rate * (bitrate / 8) * 11 / 10 + 256 * 1024
    }

    companion object {
        val all = listOf(
            Profile("meeting", AudioSpec(48_000, 1), Container.M4A, 96_000, Input.MIC),
            Profile("lecture", AudioSpec(48_000, 1), Container.M4A, 96_000, Input.VOICE),
            Profile("note", AudioSpec(48_000, 1), Container.M4A, 64_000, Input.MIC),
            Profile("interview", AudioSpec(48_000, 1), Container.M4A, 128_000, Input.MIC),
            Profile("music", AudioSpec(48_000, 2), Container.WAV, 0, Input.UNPROCESSED),
        )

        /** A kind the owner made. Its name follows, so that a recording keeps it also after the kind is gone. */
        const val MINE = "my:"

        /** The id of a kind of the owner's, or null when nothing is left of the name. */
        fun mine(name: String) = name.replace(Regex("[\\p{Cntrl}\\p{Cf}]"), " ").trim().take(30).trim().takeIf { it.isNotEmpty() }?.let { MINE + it }

        /** The profile name of a file that came from elsewhere. */
        const val IMPORTED = "import"
        /** Made here from other recordings. */
        const val EDITED = "edit"

        fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all.first()
    }
}
