package app.hed.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Silence after the sound. The encoder of Android 12 keeps the last blocks to itself, and this way they hold nothing we need. */
private const val TAIL = 3 * 1024

/** What an encoder may add at the end: the silence above, and the blocks it holds back. It may never be shorter than the sound. */
fun fits(length: Long, frames: Long, spec: AudioSpec) = length in frames..frames + maxOf(spec.rate / 10, 8 * 1024)

/** AAC in M4A, or Opus in Ogg, with the encoders of the phone. */
class CodecEncoder(private val mime: String, private val muxerFormat: Int) : Encoder {
    override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
        val spec = profile.spec
        val format = MediaFormat.createAudioFormat(mime, spec.rate, spec.channels).apply {
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, profile.bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        val muxer = try {
            MediaMuxer(out.path, muxerFormat)
        } catch (e: Exception) {
            codec.release()
            throw e
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var track = -1
            var sent = 0L
            var inputDone = false
            var chunk = ByteArray(0)
            var tail = TAIL * spec.bytesPerFrame
            while (true) {
                // Give the encoder all it can take, and wait only for its output. Waiting on both made an hour take half an hour.
                while (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val b = codec.getInputBuffer(i)!!
                    val size = b.capacity() / spec.bytesPerFrame * spec.bytesPerFrame
                    if (chunk.size != size) chunk = ByteArray(size)
                    val time = sent * 1_000_000 / spec.rate
                    var n = pcm.read(chunk)
                    if (n < 0 && tail > 0) {
                        n = minOf(tail, size)
                        chunk.fill(0, 0, n)
                        tail -= n
                    }
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        b.put(chunk, 0, n)
                        codec.queueInputBuffer(i, 0, n, time, 0)
                        sent += n / spec.bytesPerFrame
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            muxer.stop()
        } finally {
            runCatching { codec.release() }
            runCatching { muxer.release() }
        }
        RandomAccessFile(out, "rw").use { it.fd.sync() }
    }

    /** Walks over every packet, and decodes the beginning to be sure it is really audio. */
    override fun verify(file: File, frames: Long, profile: Profile): Long {
        if (mime != MediaFormat.MIMETYPE_AUDIO_AAC) return countFrames(file)
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            check(ex.trackCount == 1) { "tracks" }
            val format = ex.getTrackFormat(0)
            ex.selectTrack(0)
            decodeStart(ex, format)
            ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val b = ByteBuffer.allocate(1 shl 16)
            var packets = 0L
            while (ex.readSampleData(b, 0) >= 0) {
                packets++
                ex.advance()
            }
            check(packets * 1024 >= frames) { "packets" }
            return format.getLong(MediaFormat.KEY_DURATION) * profile.spec.rate / 1_000_000
        } finally {
            ex.release()
        }
    }

    private fun decodeStart(ex: MediaExtractor, format: MediaFormat) {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            repeat(200) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        inputDone = n < 0
                        codec.queueInputBuffer(i, 0, maxOf(n, 0), maxOf(ex.sampleTime, 0), if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!inputDone) ex.advance()
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    codec.releaseOutputBuffer(o, false)
                    if (info.size > 0) return
                }
            }
            error("decode")
        } finally {
            codec.release()
        }
    }
}

/** Decodes everything. The only check that also finds damage in the middle. */
fun countFrames(file: File): Long = openSound(file).use { s ->
    val b = ShortArray(8192 * s.spec.channels)
    var n = 0L
    while (true) {
        val k = s.read(b, 8192)
        if (k < 0) break
        n += k
    }
    n
}

val AacEncoder = CodecEncoder(MediaFormat.MIMETYPE_AUDIO_AAC, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
val OpusEncoder = CodecEncoder(MediaFormat.MIMETYPE_AUDIO_OPUS, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)

/** What the encoder of the phone gives is a FLAC file without a length. We add the length, and the fingerprint of the sound that other programs check against. */
object FlacEncoder : Encoder {
    override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
        val spec = profile.spec
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, spec.rate, spec.channels).apply {
            setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            setInteger(MediaFormat.KEY_BIT_RATE, 0)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC)
        val print = MessageDigest.getInstance("MD5")
        var sent = 0L
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            RandomAccessFile(out, "rw").use { file ->
                file.setLength(0)
                file.write(ByteArray(HEADER))
                val info = MediaCodec.BufferInfo()
                var header: ByteArray? = null
                var inputDone = false
                var chunk = ByteArray(0)
                while (true) {
                    while (!inputDone) {
                        val i = codec.dequeueInputBuffer(0)
                        if (i < 0) break
                        val b = codec.getInputBuffer(i)!!
                        val size = b.capacity() / spec.bytesPerFrame * spec.bytesPerFrame
                        if (chunk.size != size) chunk = ByteArray(size)
                        val time = sent * 1_000_000 / spec.rate
                        val n = pcm.read(chunk)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            print.update(chunk, 0, n)
                            b.put(chunk, 0, n)
                            codec.queueInputBuffer(i, 0, n, time, 0)
                            sent += n / spec.bytesPerFrame
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) codec.outputFormat.getByteBuffer("csd-0")?.let { b -> header = ByteArray(b.remaining()).also(b::get) }
                    if (o < 0) continue
                    if (info.size > 0) {
                        val b = codec.getOutputBuffer(o)!!
                        val data = ByteArray(info.size).also { b.position(info.offset); b.get(it) }
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) { if (header == null) header = data } else file.write(data)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                val h = checkNotNull(header) { "flac header" }
                check(h.size >= HEADER && String(h, 0, 4) == "fLaC" && h[4].toInt() and 0x7F == 0) { "flac header" }
                val b = ByteBuffer.wrap(h.copyOf(HEADER))
                b.put(4, 0x80.toByte()) // the only description block, so also the last
                b.putLong(18, b.getLong(18) and -0x1000000000L or (sent and 0xFFFFFFFFFL)) // 36 bits
                b.position(26)
                b.put(print.digest())
                file.seek(0)
                file.write(b.array())
                file.fd.sync()
            }
        } finally {
            runCatching { codec.release() }
        }
    }

    override fun verify(file: File, frames: Long, profile: Profile): Long = countFrames(file)

    private const val HEADER = 42
}

fun encoder(container: Container): Encoder = when (container) {
    Container.M4A -> AacEncoder
    Container.WAV -> WavEncoder
    Container.FLAC -> FlacEncoder
    Container.OGG -> OpusEncoder
    Container.MP3 -> Mp3Encoder
}
