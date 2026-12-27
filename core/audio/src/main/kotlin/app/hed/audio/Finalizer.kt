package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Turns finished PCM into the final file. */
interface Encoder {
    /** Writes [frames] frames into [out] and leaves it on the disk. */
    fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File)

    /** Opens the result like a player would. Returns its length in frames, or throws. */
    fun verify(file: File, frames: Long, profile: Profile): Long
}

/** The segments as one stream. A segment cut in the middle of a frame loses only that frame. */
class PcmReader(segments: List<File>, private val spec: AudioSpec, private val meter: PeakMeter? = null) : Pcm, AutoCloseable {
    private val parts = segments.map { it to it.length() / spec.bytesPerFrame * spec.bytesPerFrame }.filter { it.second > 0 }
    val frames = parts.sumOf { it.second } / spec.bytesPerFrame
    private var next = 0
    private var input: FileInputStream? = null
    private var left = 0L
    private var position = 0L

    override fun read(b: ByteArray): Int {
        while (left == 0L) {
            input?.close()
            if (next == parts.size) return -1
            input = FileInputStream(parts[next].first)
            left = parts[next].second
            next++
        }
        val n = input!!.read(b, 0, minOf(b.size.toLong(), left).toInt())
        check(n > 0) { "segment shrank" }
        left -= n
        position += n
        meter?.add(b, n, position / spec.bytesPerFrame)
        return n
    }

    override fun close() {
        input?.close()
    }
}

/**
 * Builds the finished file from the segments. Safe to repeat after a crash at any point: the raw audio is
 * removed only after the finished file was opened, checked and described on disk.
 */
class Finalizer(
    private val encoders: (Container) -> Encoder,
    private val step: (String) -> Unit = {}, // tests stop here to imitate a crash
) {
    sealed interface Result {
        data class Done(val file: File, val frames: Long, val recovered: Boolean) : Result
        data object Empty : Result
        data object NoSpace : Result
        data class Failed(val error: String) : Result
    }

    /** Never throws, short of being interrupted: the caller has a recording to release and more of them to save. */
    fun run(target: RecordingDir, recovered: Boolean): Result = try {
        attempt(target, recovered)
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) {
        runCatching { File(target.dir, "audio.part").delete() }
        Result.Failed(e.javaClass.simpleName)
    }

    private fun attempt(target: RecordingDir, recovered: Boolean): Result {
        if (target.isEmpty) return Result.Empty
        if (target.isFinished) {
            val o = JSONObject(target.done.readText())
            val done = Result.Done(File(target.dir, o.getString("file")), o.getLong("frames"), o.getBoolean("recovered"))
            target.segments().forEach(File::delete) // only once the description was read
            return done
        }
        val segments = target.segments()
        val meta = try {
            target.readMeta()
        } catch (e: Exception) {
            // Killed before the first sample. With audio but no description there is still something to save.
            if (segments.sumOf { it.length() } == 0L) return empty(target)
            return Result.Failed("meta")
        }
        val profile = meta.profile
        val meter = PeakMeter(profile.spec)
        return try {
            PcmReader(segments, profile.spec, meter).use { pcm ->
                if (pcm.frames == 0L) return empty(target)
                val part = File(target.dir, "audio.part")
                part.delete()
                if (target.dir.usableSpace < profile.finishedBytes(pcm.frames)) return Result.NoSpace
                val encoder = encoders(profile.container)
                encoder.encode(pcm, pcm.frames, profile, part)
                step("encoded")
                val length = encoder.verify(part, pcm.frames, profile)
                check(fits(length, pcm.frames, profile.spec)) { "length" }
                val file = File(target.dir, "audio.${profile.container.extension}")
                val hash = sha256(part)
                part.replace(file)
                step("renamed")
                FileOutputStream(target.peaks).use { it.write(meter.take()) }
                val events = Journal.read(target.journal)
                target.done.writeAtomically(
                    meta.toJson().put("file", file.name).put("frames", pcm.frames).put("sha256", hash).put("bytes", file.length())
                        .put("recovered", recovered)
                        .put("markers", markers(events, target.readNotes()))
                        .put("spans", JSONArray(events.filter { it.type != "mark" }.map { JSONObject().put("e", it.type).put("frame", it.frame).put("t", it.time) }))
                        .toString(),
                )
                step("described")
                segments.forEach(File::delete)
                Result.Done(file, pcm.frames, recovered)
            }
        } catch (e: java.io.IOException) {
            File(target.dir, "audio.part").delete()
            if (target.dir.usableSpace < profile.finishedBytes(0) + 1024 * 1024) Result.NoSpace else Result.Failed("io")
        } catch (e: IllegalStateException) {
            File(target.dir, "audio.part").delete()
            Result.Failed(e.message ?: "state")
        } catch (e: IllegalArgumentException) {
            File(target.dir, "audio.part").delete()
            Result.Failed("argument")
        }
    }

    /** The markers with the notes on them. A note that was written without a marker is a marker too. */
    private fun markers(events: List<Journal.Event>, notes: Map<Long, String>): JSONArray {
        val marks = events.filter { it.type == "mark" }.map { it.frame to (notes[it.frame] ?: it.json.opt("text")) }
        val alone = notes - marks.mapTo(HashSet()) { it.first }
        return JSONArray((marks + alone.toList()).sortedBy { it.first }.map { (f, t) -> JSONObject().put("frame", f).put("text", t) })
    }

    private fun empty(target: RecordingDir): Result {
        // On a full disk the mark waits for the next time. There is no sound here either way.
        try { target.empty.writeAtomically("") } catch (_: java.io.IOException) {}
        return Result.Empty
    }

}

fun sha256(f: File): String {
    val d = MessageDigest.getInstance("SHA-256")
    val b = ByteArray(1 shl 16)
    FileInputStream(f).use { while (true) { val n = it.read(b); if (n < 0) break; d.update(b, 0, n) } }
    return d.digest().joinToString("") { "%02x".format(it) }
}

object WavEncoder : Encoder {
    override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) = FileOutputStream(out).use { o ->
        o.write(Wav.header(profile.spec, frames * profile.spec.bytesPerFrame))
        val b = ByteArray(1 shl 16)
        var written = 0L
        while (true) {
            val n = pcm.read(b)
            if (n < 0) break
            o.write(b, 0, n)
            written += n
        }
        // After a change of rate the length is known only now.
        if (written != frames * profile.spec.bytesPerFrame) o.channel.write(ByteBuffer.wrap(Wav.header(profile.spec, written)), 0)
        o.fd.sync()
    }

    override fun verify(file: File, frames: Long, profile: Profile): Long {
        val promised = Wav.dataBytes(file)
        check(promised == file.length() - Wav.HEADER) { "wav length" }
        return promised / profile.spec.bytesPerFrame
    }
}
