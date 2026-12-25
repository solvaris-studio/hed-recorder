package app.hed.audio

import java.io.File
import java.util.concurrent.CancellationException

/** Makes new files out of recordings. The recordings themselves are only read. */
object Render {
    class Part(val file: File, val frames: Long, val edits: Edits)
    class Made(val frames: Long, val peaks: ByteArray)

    /** Opus always plays at 48 kHz, whatever went in. AAC knows a list of rates. */
    fun rate(container: Container, wanted: Int): Int = when (container) {
        Container.OGG -> 48_000
        Container.M4A -> wanted.coerceIn(8_000, 48_000).let { r -> listOf(8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000).first { it >= r } }
        else -> wanted
    }

    /** Good for speech and music alike, per channel. */
    fun bitrate(container: Container, spec: AudioSpec): Int = when (container) {
        Container.M4A -> if (spec.rate < 32_000) 48_000 * spec.channels else 96_000 * spec.channels
        Container.OGG -> 48_000 * spec.channels
        Container.MP3 -> if (spec.rate < 32_000) 64_000 * spec.channels else 128_000 + 64_000 * (spec.channels - 1)
        else -> 0
    }

    private fun open(p: Part, spec: AudioSpec): Samples {
        val kept = p.edits.kept(p.frames)
        var s = openSound(p.file)
        try {
            p.edits.hidden(p.frames).takeIf { it.isNotEmpty() }?.let { s = HiddenSamples(s, it) }
            // Decoders add a little at the end of some formats. A recording without cuts keeps it.
            if (p.edits.removed(p.frames).isNotEmpty()) s = KeptSamples(s, kept)
            if (p.edits.gainDb != 0.0) s = LeveledSamples(s, p.edits.gainDb)
            if (p.edits.fade > 0) s = FadedSamples(s, kept.sumOf { it.length }, p.edits.fade)
            if (s.spec.channels != spec.channels) s = RemixedSamples(s, spec.channels)
            if (s.spec.rate != spec.rate) s = ResampledSamples(s, spec.rate)
            return s
        } catch (e: Exception) {
            s.close()
            throw e
        }
    }

    /**
     * Writes [out], and reads all of it back before saying it is done. [progress] is 0 to 1.
     * The encoders run in a service of the system, and it may die in the middle. Then it starts again by itself, and so do we, once.
     */
    fun run(parts: List<Part>, profile: Profile, out: File, tags: Tags? = null, cancelled: () -> Boolean, progress: (Float) -> Unit): Made = twice { once(parts, profile, out, tags, cancelled, progress) }

    private inline fun <T> twice(what: () -> T): T = try {
        what()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Thread.sleep(500)
        what()
    }

    private fun once(parts: List<Part>, profile: Profile, out: File, tags: Tags?, cancelled: () -> Boolean, progress: (Float) -> Unit): Made {
        val spec = profile.spec
        val expected = parts.sumOf { p -> p.edits.length(p.frames) } // each in its own rate, good enough to show how far it is
        check(expected > 0) { "nothing left" }
        val meter = PeakMeter(spec)
        val wave = java.io.ByteArrayOutputStream()
        val source = JoinedSamples(spec, parts.map { { open(it, spec) } })
        try {
            val pcm = PcmSamples(source, meter) { n ->
                if (cancelled()) throw CancellationException()
                wave.write(meter.take())
                progress((n.toFloat() / expected).coerceAtMost(1f) * 0.9f)
            }
            if (tags == null) encoder(profile.container).encode(pcm, expected, profile, out) else {
                val plain = File(out.path + ".part")
                try {
                    encoder(profile.container).encode(pcm, expected, profile, plain)
                    tags.write(plain, out, profile.container)
                } finally {
                    plain.delete()
                }
            }
            val length = countFrames(out)
            check(fits(length, pcm.frames, spec)) { "length" }
            progress(1f)
            return Made(pcm.frames, wave.toByteArray())
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            source.close()
        }
    }

    /** How much louder a recording has to be to sound like others. */
    fun loudness(file: File, spans: List<Span>, cancelled: () -> Boolean, progress: (Float) -> Unit): Double = twice {
        val total = spans.sumOf { it.length }.coerceAtLeast(1)
        KeptSamples(openSound(file), spans).use { s ->
            val l = Loudness(s.spec)
            val b = ShortArray(8192 * s.spec.channels)
            var done = 0L
            while (true) {
                if (cancelled()) throw CancellationException()
                val n = s.read(b, 8192)
                if (n < 0) break
                l.add(b, n)
                done += n
                progress((done.toFloat() / total).coerceAtMost(1f))
            }
            l.gainDb()
        }
    }
}
