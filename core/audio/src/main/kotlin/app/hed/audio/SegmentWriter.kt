package app.hed.audio

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Raw audio in 30-second files. Bytes are handed to the system at once, so killing the process loses
 * nothing that was written. Once a second they are also forced to the disk, on another thread, so a slow
 * disk never delays the next write.
 */
class SegmentWriter(
    private val target: RecordingDir,
    private val spec: AudioSpec,
    private val open: (File) -> Out = { FileOut(it) },
    private val segmentSeconds: Int = 30,
) : AutoCloseable {
    interface Out : AutoCloseable {
        fun write(b: ByteArray, n: Int)
        fun sync()
    }

    class FileOut(f: File) : Out {
        private val s = FileOutputStream(f)
        override fun write(b: ByteArray, n: Int) = s.write(b, 0, n)
        override fun sync() = s.channel.force(false)
        override fun close() = s.close()
    }

    private val syncer = Executors.newSingleThreadExecutor { Thread(it, "hed-sync") }
    private val syncing = AtomicBoolean()
    @Volatile private var syncError: Exception? = null
    private var index = 0
    private var out = open(target.segment(0))
    private var inSegment = 0L
    private var sinceSync = 0

    fun write(b: ByteArray, n: Int) {
        syncError?.let { throw it }
        val limit = segmentSeconds.toLong() * spec.bytesPerSecond
        if (inSegment + n > limit) {
            val old = out
            out = open(target.segment(++index))
            inSegment = 0
            syncer.execute { guard { old.sync() }; runCatching { old.close() } }
        }
        out.write(b, n)
        inSegment += n
        sinceSync += n
        if (sinceSync >= spec.bytesPerSecond && syncing.compareAndSet(false, true)) {
            sinceSync = 0
            val now = out
            syncer.execute { guard { now.sync() }; syncing.set(false) }
        }
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            syncError = e
        }
    }

    override fun close() {
        syncer.shutdown()
        syncer.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)
        try {
            out.sync()
        } finally {
            out.close()
        }
    }
}

/** One byte per 50 ms: the square root of the peak, so quiet speech is still visible. */
class PeakMeter(private val spec: AudioSpec) {
    private val columnSamples = spec.rate / 20 * spec.channels
    private var count = 0
    private var peak = 0
    private var pending = -1
    private var bytes = java.io.ByteArrayOutputStream()

    @Volatile var level = 0
        private set
    /** The last frame with anything above about -40 dB. */
    @Volatile var loudAt = 0L
        private set
    @Volatile var clippedAt = -1L
        private set

    fun add(b: ByteArray, n: Int, frame: Long) {
        for (i in 0 until n) {
            val v = b[i].toInt()
            if (pending < 0) {
                pending = v and 0xFF
                continue
            }
            val s = (v shl 8) or pending
            pending = -1
            val a = if (s < 0) -s else s
            if (a > peak) peak = a
            if (a >= 32_760) clippedAt = frame
            if (++count == columnSamples) {
                level = (Math.sqrt(peak / 32_768.0) * 255).toInt().coerceIn(0, 255)
                bytes.write(level)
                if (level > QUIET) loudAt = frame
                count = 0
                peak = 0
            }
        }
    }

    fun take(): ByteArray {
        if (bytes.size() == 0) return NONE
        return bytes.toByteArray().also { bytes.reset() }
    }

    private companion object {
        val NONE = ByteArray(0)
        const val QUIET = 25
    }
}
