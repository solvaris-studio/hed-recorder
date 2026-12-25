package app.hed.audio

/** Where samples come from. Replaceable, so the whole chain is testable without a microphone. */
interface PcmSource : AutoCloseable {
    /** Blocks until there is something. Zero or less means the source is gone and has to be opened again. */
    fun read(buffer: ByteArray): Int

    /** Holds sound from earlier that was not read yet. A recording that is stopped takes it all before it ends. */
    val behind: Boolean get() = false
}

interface SourceEvents {
    /** The system gives another app the microphone and gives us zeros. */
    fun onSilenced(silenced: Boolean)
}

fun interface SourceFactory {
    /** Throws when the source is not available right now. */
    fun open(events: SourceEvents): PcmSource
}

/** Raw PCM from a file, in real time and in a loop. Speech for tests and screenshots without a microphone. */
class FileSource(private val spec: AudioSpec, file: java.io.File, private val clockMs: () -> Long) : PcmSource {
    private val input = java.io.RandomAccessFile(file, "r").also { check(it.length() >= spec.bytesPerSecond) { "too short" } }
    private val openedAt = clockMs()
    private var sent = 0L
    @Volatile private var closed = false

    override fun read(buffer: ByteArray): Int {
        while (!closed && clockMs() < openedAt + sent * 1000 / spec.bytesPerSecond) Thread.sleep(1)
        if (closed) return 0
        if (input.length() - input.filePointer < buffer.size) input.seek(0)
        input.readFully(buffer)
        sent += buffer.size
        return buffer.size
    }

    override fun close() {
        closed = true
        input.close()
    }
}

/**
 * A known sequence delivered in real time. A finished file can be checked sample by sample:
 * anything lost, repeated or reordered shows up.
 */
class PatternSource(private val spec: AudioSpec, private val clockMs: () -> Long, private val position: LongArray, private val paced: Boolean = true) : PcmSource {
    private val openedAt = clockMs()
    private val startFrame = position[0]
    @Volatile private var closed = false

    override fun read(buffer: ByteArray): Int {
        val frames = buffer.size / spec.bytesPerFrame
        val due = openedAt + (position[0] - startFrame + frames) * 1000 / spec.rate
        while (paced && !closed && clockMs() < due) Thread.sleep(1)
        if (closed) return 0
        var at = 0
        for (i in 0 until frames) {
            val s = sample(position[0] + i)
            repeat(spec.channels) {
                buffer[at++] = s.toByte()
                buffer[at++] = (s shr 8).toByte()
            }
        }
        position[0] += frames
        return at
    }

    override fun close() {
        closed = true
    }

    companion object {
        fun sample(frame: Long): Int = ((frame * 2_654_435_761L) ushr 16).toInt() and 0xFFFF
    }
}
