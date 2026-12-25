package app.hed.audio

import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The recording itself. One thread reads the source and does nothing else, a second one writes to disk.
 * Knows nothing about screens, services or databases.
 */
class Recorder(
    val target: RecordingDir,
    val profile: Profile,
    private val source: SourceFactory,
    private val listener: Listener,
    private val freeBytes: () -> Long = { target.dir.usableSpace },
    private val openSegment: ((java.io.File) -> SegmentWriter.Out)? = null,
    private val prioritize: () -> Unit = {},
    /** The first source holds sound from before the start. It is taken even when the stop comes at once. */
    private val reachesBack: Boolean = false,
) {
    enum class End { STOPPED, DISK_FULL, WRITE_FAILED }

    interface Listener {
        /** Something the person should know changed: paused, silenced, lost, marker. */
        fun onChange()
        fun onEnd(end: End)
    }

    private class Chunk(val bytes: ByteArray, var size: Int = 0)

    private val spec = profile.spec
    private val chunkBytes = spec.bytesPerSecond / 50
    private val free = ArrayBlockingQueue<Chunk>(CHUNKS).apply { repeat(CHUNKS) { add(Chunk(ByteArray(chunkBytes))) } }
    private val full = ArrayBlockingQueue<Chunk>(CHUNKS + 1)
    private val endOfStream = Chunk(ByteArray(0))
    private val journal = Journal(target.journal)
    val notes = Notes(target)
    private val taken = HashSet<Long>()
    private val meter = PeakMeter(spec)
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()

    @Volatile var frames = 0L
        private set
    @Volatile var writtenFrames = 0L
        private set
    @Volatile var paused = false
        private set
    @Volatile var markers = 0
        private set
    /** Wall time since when nothing is heard, or 0. */
    @Volatile var silencedSince = 0L
        private set
    @Volatile var lostSince = 0L
        private set
    /** It was told to stop. A recording stopped from a pause stays [paused] until it has ended. */
    @Volatile var stopping = false
        private set
    @Volatile private var end = End.STOPPED
    /** Quiet is counted from here at the earliest: what came in while another app had the microphone says nothing about the room. */
    @Volatile private var quietFrom = 0L

    val level get() = if (paused || lostSince > 0 || silencedSince > 0) 0 else meter.level
    val clippedAtFrame get() = meter.clippedAt
    val quietFrames get() = if (paused || silencedSince > 0 || lostSince > 0) 0 else (writtenFrames - maxOf(meter.loudAt, quietFrom)).coerceAtLeast(0)

    /** How much longer this can go on, keeping room for the finished file. */
    fun secondsLeft(): Long {
        val perSecond = spec.bytesPerSecond + profile.finishedBytes(3600L * spec.rate) / 3600
        return ((freeBytes() - RESERVE - profile.finishedBytes(writtenFrames)) / perSecond).coerceAtLeast(0)
    }

    fun start() {
        thread(name = "hed-write") { writeLoop() }
        thread(name = "hed-capture") { captureLoop() }
    }

    fun pause(): Unit = synchronized(lock) {
        if (paused || stopping) return
        paused = true
        note("pause")
    }

    fun resume(): Unit = synchronized(lock) {
        if (!paused || stopping) return
        paused = false
        note("resume")
        lock.notifyAll()
    }

    /** This moment, or the one [backMs] ago, in frames. Nobody gets the same one twice, also while paused, so a note knows which marker it is on. */
    fun place(backMs: Long = 0): Long = synchronized(taken) {
        var at = (frames - backMs * spec.rate / 1000).coerceAtLeast(0)
        while (!taken.add(at)) at++
        at
    }

    fun mark(backMs: Long = 0, text: String? = null): Long {
        val at = place(backMs)
        markers++
        runCatching { journal.add("mark", at, "text" to text) }
        listener.onChange()
        return at
    }

    fun stop(): Unit = synchronized(lock) {
        stopping = true
        lock.notifyAll()
    }

    fun note(type: String, vararg extra: Pair<String, Any?>) {
        runCatching { journal.add(type, frames, *extra) }
        listener.onChange()
    }

    private val events = object : SourceEvents {
        override fun onSilenced(silenced: Boolean) {
            if (silenced == (silencedSince > 0) || stopping) return
            if (!silenced) quietFrom = frames // not writtenFrames: the zeros that still wait to be written came while silenced
            silencedSince = if (silenced) System.currentTimeMillis() else 0
            note(if (silenced) "silenced" else "heard")
        }
    }

    private fun captureLoop() {
        prioritize()
        var src: PcmSource? = null
        var untouched = reachesBack
        try {
            // What is still waiting is taken before a stop or a pause, unless the disk refuses it.
            while (!stopping || end == End.STOPPED && (untouched || src?.behind == true)) {
                if (paused && !untouched && src?.behind != true) {
                    src?.close()
                    src = null
                    synchronized(lock) { while (paused && !stopping) lock.wait() }
                    continue
                }
                if (src == null) {
                    untouched = false
                    src = try {
                        source.open(events)
                    } catch (e: Exception) {
                        lost(e.javaClass.simpleName)
                        synchronized(lock) { if (!stopping) lock.wait(RETRY_MS) }
                        continue
                    }
                }
                val chunk = free.poll(1, TimeUnit.SECONDS) ?: continue // the disk is more than 10 seconds behind
                val n = try {
                    src.read(chunk.bytes)
                } catch (e: Exception) {
                    -1
                }
                if (n <= 0) {
                    free.add(chunk)
                    src.close()
                    src = null
                    if (!stopping && !paused) lost("read")
                    synchronized(lock) { if (!stopping) lock.wait(50) }
                    continue
                }
                if (lostSince > 0) {
                    lostSince = 0
                    note("found")
                }
                chunk.size = n
                frames += n / spec.bytesPerFrame
                full.put(chunk)
            }
        } finally {
            runCatching { src?.close() }
            full.put(endOfStream)
        }
    }

    private fun lost(reason: String) {
        if (lostSince > 0) return
        lostSince = System.currentTimeMillis()
        note("lost", "why" to reason)
    }

    private fun writeLoop() {
        var writer: SegmentWriter? = null
        var peaks: FileOutputStream? = null
        try {
            writer = if (openSegment == null) SegmentWriter(target, spec) else SegmentWriter(target, spec, openSegment)
            peaks = FileOutputStream(target.peaks)
            var nextCheck = 0L
            while (true) {
                val chunk = full.take()
                if (chunk === endOfStream) break
                if (writtenFrames == 0L) runCatching { journal.add("begin", 0) }
                writer.write(chunk.bytes, chunk.size)
                writtenFrames += chunk.size / spec.bytesPerFrame
                meter.add(chunk.bytes, chunk.size, writtenFrames)
                free.add(chunk)
                val p = meter.take()
                if (p.isNotEmpty()) runCatching { peaks.write(p) }
                if (writtenFrames >= nextCheck && end == End.STOPPED) {
                    nextCheck = writtenFrames + spec.rate
                    if (freeBytes() < RESERVE + profile.finishedBytes(writtenFrames)) {
                        end = End.DISK_FULL
                        stop() // what is already in memory still fits, so keep writing until the stream ends
                    }
                }
            }
        } catch (e: Exception) {
            end = End.WRITE_FAILED
        }
        stop()
        // Let the capture thread finish even if nobody reads the queue any more.
        while (end == End.WRITE_FAILED) if (full.poll(2, TimeUnit.SECONDS).let { it == null || it === endOfStream }) break
        try {
            writer?.close()
        } catch (e: Exception) {
            if (end == End.STOPPED) end = End.WRITE_FAILED
        }
        runCatching { peaks?.close() }
        runCatching { journal.add("stop", writtenFrames, "why" to end.name) }
        runCatching { journal.close() }
        listener.onEnd(end)
    }

    companion object {
        /** 10 seconds of audio may wait in memory for a slow disk. */
        private const val CHUNKS = 500
        private const val RETRY_MS = 400L
        const val RESERVE = 64L * 1024 * 1024
    }
}
