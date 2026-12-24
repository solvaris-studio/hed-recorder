package app.hed.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The first sound track of anything Android can read, decoded. */
class DecodedSamples(file: File) : Samples {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var closed: Closed.Source? = null
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    private var encoding = AudioFormat.ENCODING_PCM_16BIT
    private val raw = ByteBuffer.allocateDirect(1 shl 18).order(ByteOrder.LITTLE_ENDIAN)
    private var pending: ByteBuffer? = null
    private var pendingIndex = -1
    override var spec = AudioSpec(0, 0)
        private set

    init {
        try {
            if (Closed.isClosed(file)) extractor.setDataSource(Closed.Source(file).also { closed = it }) else extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IOException("no sound")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            read(format)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            if (mime != MediaFormat.MIMETYPE_AUDIO_RAW) {
                encoding = AudioFormat.ENCODING_PCM_16BIT
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                codec = MediaCodec.createDecoderByType(mime).apply { configure(format, null, null, 0); start() }
            }
            // The file may promise one rate and the decoder give another, so the first real sound decides.
            if (!next()) check(spec.rate > 0) { "empty" }
        } catch (e: Exception) {
            close()
            throw if (e is IOException) e else IOException("cannot decode", e)
        }
    }

    private fun read(f: MediaFormat) {
        spec = AudioSpec(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
    }

    /** Makes [pending] the next piece of sound. */
    private fun next(): Boolean {
        val codec = codec
        if (codec == null) {
            raw.clear()
            val n = extractor.readSampleData(raw, 0)
            if (n < 0) return false
            extractor.advance()
            raw.position(0).limit(n)
            pending = raw
            return true
        }
        if (pendingIndex >= 0) {
            codec.releaseOutputBuffer(pendingIndex, false)
            pendingIndex = -1
            pending = null
        }
        var idle = 0
        while (!outputDone) {
            while (!inputDone) {
                val i = codec.dequeueInputBuffer(0)
                if (i < 0) break
                val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                inputDone = n < 0
                codec.queueInputBuffer(i, 0, maxOf(n, 0), maxOf(extractor.sampleTime, 0), if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (!inputDone) extractor.advance()
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val before = spec
                read(codec.outputFormat)
                if (started && spec != before) throw IOException("the format changes in the middle")
            }
            if (o < 0) {
                if (++idle > 1000) throw IOException("the decoder is stuck")
                continue
            }
            idle = 0
            outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size == 0) {
                codec.releaseOutputBuffer(o, false)
                continue
            }
            started = true
            pendingIndex = o
            pending = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).apply { position(info.offset); limit(info.offset + info.size) }
            return true
        }
        return false
    }

    private var started = false

    override fun read(out: ShortArray, frames: Int): Int {
        val size = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
            else -> 2
        }
        while (pending == null || pending!!.remaining() < size * spec.channels) try {
            if (!next()) return -1
        } catch (e: IllegalStateException) {
            throw IOException("cannot decode", e) // MediaCodec reports damaged input this way
        }
        val b = pending!!
        val n = minOf(frames, b.remaining() / size / spec.channels)
        if (encoding == AudioFormat.ENCODING_PCM_16BIT) { // nearly always, so it goes in one piece
            b.asShortBuffer().get(out, 0, n * spec.channels)
            b.position(b.position() + n * spec.bytesPerFrame)
            return n
        }
        for (i in 0 until n * spec.channels) out[i] = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> (((b.get().toInt() and 0xFF) - 128) shl 8).toShort()
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> { b.get(); b.getShort() }
            AudioFormat.ENCODING_PCM_32BIT -> (b.getInt() shr 16).toShort()
            AudioFormat.ENCODING_PCM_FLOAT -> Math.round(b.getFloat() * 32767).coerceIn(-32768, 32767).toShort()
            else -> throw IOException("encoding")
        }
        return n
    }

    override fun close() {
        runCatching { codec?.release() }
        extractor.release()
        closed?.close()
    }
}

/** Our own WAV is read directly, because Android does not read more than 4 GB of it. */
fun openSound(file: File): Samples = ownWav(file)?.let { WavSamples(file, it) } ?: DecodedSamples(file)

private fun ownWav(f: File): AudioSpec? = Closed.open(f).use { r ->
    if (r.size < Wav.HEADER) return null
    val b = ByteBuffer.wrap(ByteArray(Wav.HEADER).also { if (r.read(0, it, 0, it.size) != it.size) return null }).order(ByteOrder.LITTLE_ENDIAN)
    fun id(at: Int) = String(b.array(), at, 4)
    val ours = id(0) in setOf("RIFF", "RF64") && id(8) == "WAVE" && id(12) in setOf("JUNK", "ds64") && b.getInt(16) == 28 && id(48) == "fmt " &&
        b.getInt(52) == 16 && b.getShort(56).toInt() == 1 && b.getShort(70).toInt() == 16 && id(72) == "data"
    if (ours && Wav.dataBytes(f) == r.size - Wav.HEADER) AudioSpec(b.getInt(60), b.getShort(58).toInt()) else null
}
