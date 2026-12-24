package app.hed.hear

import app.hed.audio.AudioSpec
import app.hed.audio.RecordingDir
import app.hed.audio.Samples
import java.io.RandomAccessFile

/** Reads a recording while it is being written, one part after the other. Only reads: the recorder does not know that anybody does. */
class Follow(private val d: RecordingDir, override val spec: AudioSpec, private val stopped: () -> Boolean) : Samples {
    private var index = 0
    private var file: RandomAccessFile? = null
    private var bytes = ByteArray(0)

    /** How many frames are on the disk after the place that was read. */
    fun ahead(): Long {
        var n = -(file?.filePointer ?: 0)
        var i = index
        while (true) {
            val f = d.segment(i++)
            if (!f.exists()) break
            n += f.length()
        }
        return n.coerceAtLeast(0) / spec.bytesPerFrame
    }

    /** Goes to [frames] before the end. */
    fun toEnd(frames: Long) {
        var skip = (ahead() - frames).coerceAtLeast(0) * spec.bytesPerFrame
        while (skip > 0) {
            val f = open() ?: return
            val left = f.length() - f.filePointer
            if (skip < left || !d.segment(index + 1).exists()) return f.seek(minOf(f.filePointer + skip, f.length()))
            skip -= left
            next()
        }
    }

    private fun open(): RandomAccessFile? = file ?: d.segment(index).takeIf { it.exists() }?.let { runCatching { RandomAccessFile(it, "r") }.getOrNull() }?.also { file = it }

    private fun next() {
        file?.close()
        file = null
        index++
    }

    /** Waits for the recorder when there is nothing new. */
    override fun read(out: ShortArray, frames: Int): Int {
        while (!stopped()) {
            val n = take(out, frames)
            if (n > 0) return n
            Thread.sleep(100)
        }
        return -1
    }

    private fun take(out: ShortArray, frames: Int): Int {
        while (true) {
            val more = d.segment(index + 1).exists() // looked at first: once there is a next part, this one does not grow
            val f = open() ?: return 0
            val whole = ((f.length() - f.filePointer) / spec.bytesPerFrame).toInt().coerceAtMost(frames)
            if (whole == 0) {
                if (!more) return 0
                next()
                continue
            }
            val n = whole * spec.bytesPerFrame
            if (bytes.size < n) bytes = ByteArray(n)
            f.readFully(bytes, 0, n)
            for (i in 0 until n / 2) out[i] = (bytes[2 * i].toInt() and 0xFF or (bytes[2 * i + 1].toInt() shl 8)).toShort()
            return whole
        }
    }

    override fun close() {
        file?.close()
        file = null
    }
}
