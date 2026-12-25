package app.hed.audio

import java.util.ArrayDeque
import kotlin.concurrent.thread

/**
 * Listens before a recording starts, and keeps only the last [seconds] of it, in memory. Nothing is written anywhere.
 * When recording starts, [take] hands over what is kept and then goes on with the same open microphone, so there is no gap between the two.
 */
class Rewind(val spec: AudioSpec, val seconds: Int, private val source: SourceFactory, private val onChange: () -> Unit) {
    private class Chunk(val bytes: ByteArray, var size: Int = 0)

    private val limit = seconds * 50
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()
    private val kept = ArrayDeque<Chunk>()
    private var spare: Chunk? = null
    private var bytes = 0L
    private var taken: SourceEvents? = null
    private var held = false
    private var closed = false
    private var ended = false

    @Volatile var silencedSince = 0L
        private set
    @Volatile var lostSince = 0L
        private set

    /** How much a recording that starts now would reach back. */
    val frames get() = synchronized(lock) { bytes / spec.bytesPerFrame }

    /**
     * While a recording is made ready nothing is let go, because the oldest of what is kept is where it will begin. At most a minute more.
     * False again when it did not start. Returns [frames] as they are at this moment.
     */
    fun hold(on: Boolean): Long = synchronized(lock) {
        held = on
        frames
    }

    private val events = object : SourceEvents {
        override fun onSilenced(silenced: Boolean) {
            val to = synchronized(lock) {
                if (silenced != (silencedSince > 0)) silencedSince = if (silenced) System.currentTimeMillis() else 0
                taken
            }
            if (to != null) to.onSilenced(silenced) else onChange()
        }
    }

    fun start() {
        thread(name = "hed-rewind") { listen() }
    }

    private fun listen() {
        var src: PcmSource? = null
        try {
            while (true) {
                synchronized(lock) { if (closed || taken != null && src == null) return }
                if (src == null) {
                    src = try {
                        source.open(events)
                    } catch (_: Exception) {
                        lost()
                        continue
                    }
                }
                val c = spare ?: Chunk(ByteArray(spec.bytesPerSecond / 50))
                spare = null
                val n = try {
                    src.read(c.bytes)
                } catch (_: Exception) {
                    -1
                }
                if (n <= 0) {
                    src.close()
                    src = null
                    lost()
                    continue
                }
                if (lostSince > 0) {
                    lostSince = 0
                    onChange()
                }
                c.size = n
                synchronized(lock) {
                    // After the handover nothing may be dropped. If nobody reads, the microphone waits.
                    while (taken != null && kept.size > limit + 3_000 && !closed) lock.wait()
                    kept.add(c)
                    bytes += n
                    if (taken == null) while (kept.size > limit + (if (held) 3_000 else 0)) spare = kept.removeFirst().also { bytes -= it.size }
                    lock.notifyAll()
                }
            }
        } finally {
            runCatching { src?.close() }
            synchronized(lock) {
                ended = true
                lock.notifyAll()
            }
        }
    }

    private fun lost() {
        synchronized(lock) {
            if (closed || taken != null) return
            if (lostSince == 0L) lostSince = System.currentTimeMillis()
        }
        onChange()
        synchronized(lock) { if (!closed && taken == null) lock.wait(400) }
    }

    /** From now on everything goes to the recording. */
    fun take(to: SourceEvents): PcmSource {
        synchronized(lock) {
            taken = to
            lock.notifyAll()
        }
        if (silencedSince > 0) to.onSilenced(true)
        return object : PcmSource {
            override val behind get() = synchronized(lock) { kept.isNotEmpty() }

            override fun read(buffer: ByteArray): Int = synchronized(lock) {
                // A microphone that gives nothing for this long is stuck. Zero makes the recorder open it again, and lets a stop through.
                val until = System.nanoTime() + 2_000_000_000
                while (kept.isEmpty() && !ended && !closed) {
                    val left = (until - System.nanoTime()) / 1_000_000
                    if (left <= 0) return 0
                    lock.wait(left)
                }
                val c = kept.pollFirst() ?: return 0
                bytes -= c.size
                lock.notifyAll()
                c.bytes.copyInto(buffer, 0, 0, c.size)
                c.size
            }

            override fun close() = this@Rewind.close()
        }
    }

    fun close(): Unit = synchronized(lock) {
        closed = true
        lock.notifyAll()
    }
}
