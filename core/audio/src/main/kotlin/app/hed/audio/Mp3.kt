package app.hed.audio

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.MPGLib
import java.io.File
import java.io.RandomAccessFile

/** Android reads MP3 and does not write it, so this is LAME, in its Java form. Only for files that go elsewhere: recordings are never kept in it. */
object Mp3Encoder : Encoder {
    override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
        val spec = profile.spec
        val lame = Lame()
        val tag = VBRTag()
        val bits = BitStream()
        val version = Version()
        val gain = GainAnalysis()
        val reservoir = Reservoir()
        val presets = Presets()
        val huffman = Takehiro()
        val steps = QuantizePVT()
        val quantize = Quantize()
        val labels = ID3Tag()
        val decoder = MPGLib()
        lame.setModules(gain, bits, presets, steps, quantize, tag, version, labels, decoder)
        bits.setModules(gain, decoder, version, tag)
        labels.setModules(bits, version)
        presets.setModules(lame)
        quantize.setModules(bits, reservoir, steps, huffman)
        steps.setModules(huffman, reservoir, lame.enc.psy)
        reservoir.setModules(bits)
        huffman.setModules(steps)
        tag.setModules(lame, bits, version)
        val f = lame.lame_init()
        f.num_channels = spec.channels
        f.in_samplerate = spec.rate
        f.out_samplerate = spec.rate
        f.mode = if (spec.channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        f.brate = profile.bitrate / 1000
        f.quality = 5
        f.write_id3tag_automatic = false
        check(lame.lame_init_params(f) >= 0) { "mp3" }
        RandomAccessFile(out, "rw").use { file ->
            file.setLength(0)
            val b = ByteArray(1152 * 8 * spec.bytesPerFrame)
            val left = IntArray(b.size / spec.bytesPerFrame)
            val right = if (spec.channels == 1) left else IntArray(left.size)
            val made = ByteArray(left.size * 5 / 4 + 7200)
            while (true) {
                val n = pcm.read(b)
                if (n < 0) break
                val count = n / spec.bytesPerFrame
                for (i in 0 until count) {
                    val at = i * spec.bytesPerFrame
                    left[i] = (b[at].toInt() and 0xFF shl 16) or (b[at + 1].toInt() shl 24)
                    if (spec.channels == 2) right[i] = (b[at + 2].toInt() and 0xFF shl 16) or (b[at + 3].toInt() shl 24)
                }
                val size = lame.lame_encode_buffer_int(f, left, right, count, made, 0, made.size)
                check(size >= 0) { "mp3 $size" }
                file.write(made, 0, size)
            }
            val size = lame.lame_encode_flush(f, made, 0, made.size)
            check(size >= 0) { "mp3 $size" }
            file.write(made, 0, size)
            // The first packet tells players the exact length, and how much silence the encoder added.
            // Written from here and not by the library, which puts it ten bytes too far in a file without a title.
            val first = ByteArray(2880)
            val n = tag.getLameTagFrame(f, first)
            if (n in 1..first.size) {
                file.seek(0)
                file.write(first, 0, n)
            }
            file.fd.sync()
        }
        lame.lame_close(f)
    }

    override fun verify(file: File, frames: Long, profile: Profile): Long = countFrames(file)
}
