package app.hed.audio

import android.content.ContentResolver
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CancellationException

/** Another app hands us this address. It may not point back into our own storage. */
fun isForeign(ctx: Context, uri: Uri): Boolean =
    uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority?.substringAfterLast('@')?.startsWith(ctx.packageName) == false

/** Whether there is room for [bytes] more. While something records or is being saved, the last gigabyte belongs to it. */
fun hasRoom(ctx: Context, store: Store, bytes: Long): Boolean {
    val left = ctx.cacheDir.usableSpace - bytes - Recorder.RESERVE
    return left >= 0 && (left >= 1L shl 30 || store.unfinished().isEmpty())
}

private fun checkRoom(ctx: Context, store: Store, bytes: Long) {
    if (!hasRoom(ctx, store, bytes)) throw Making.NoSpace()
}

/** Copies a file from another app, as long as there is room for it. [progress] gets the bytes so far. */
fun copyIn(ctx: Context, store: Store, uri: Uri, to: File, cancelled: () -> Boolean, progress: (Long) -> Unit = {}) {
    ctx.contentResolver.openInputStream(uri)!!.use { input ->
        FileOutputStream(to).use { out ->
            val b = ByteArray(1 shl 16)
            var copied = 0L
            while (true) {
                if (cancelled()) throw CancellationException()
                val n = input.read(b)
                if (n < 0) break
                out.write(b, 0, n)
                copied += n
                if (copied and 0xFFFFFF < n) checkRoom(ctx, store, 0)
                progress(copied)
            }
            out.fd.sync()
        }
    }
}

/** New recordings that did not come from the microphone: edits, joins, splits, imported and received files. They appear in the library complete or not at all. */
class Making(private val ctx: Context, private val store: Store, private val copies: Copies) {
    // Not in the cache, which Android empties on a full phone: a recording whose sound went in the middle would be published without it.
    // What a killed process left here is cleared by the library when the next one starts, and only there: later, a job may be writing in it.
    private val room = File(ctx.noBackupFilesDir, "making")

    private fun <T> inRoom(block: (File) -> T): T {
        val tmp = File(room, System.nanoTime().toString()).apply { check(mkdirs()) { "cannot create a folder" } }
        try {
            return block(tmp)
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun publish(tmp: File, meta: RecordingDir.Meta, frames: Long, peaks: ByteArray, user: UserMeta): RecordingDir {
        val d = RecordingDir(tmp)
        val file = File(tmp, "audio.${meta.profile.container.extension}")
        FileOutputStream(d.peaks).use { it.write(peaks); it.fd.sync() }
        d.meta.writeAtomically(meta.toJson().toString())
        d.user.writeAtomically(user.toJson().toString())
        d.done.writeAtomically(
            meta.toJson().put("file", file.name).put("frames", frames).put("sha256", sha256(file)).put("bytes", file.length())
                .put("recovered", false).put("markers", JSONArray()).put("spans", JSONArray()).toString(),
        )
        val base = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        for (n in 0 until 1000) {
            val target = File(store.root, if (n == 0) base else "$base-$n")
            // The recorder makes folders here too, so the name is taken first. Renaming over an empty folder replaces it.
            if (target.mkdir() && tmp.renameTo(target)) return RecordingDir(target)
        }
        throw IOException("cannot create a folder")
    }

    /** One new recording from [parts]. Lossless sources stay lossless. */
    fun recording(parts: List<Pair<RecordingDir, Edits>>, title: String, startedAt: Long, cancelled: () -> Boolean, progress: (Float) -> Unit): RecordingDir = inRoom { tmp ->
        val infos = parts.map { it.first.readInfo() }
        val container = if (infos.all { it.meta.profile.container.lossless }) Container.FLAC else Container.M4A
        val spec = AudioSpec(Render.rate(container, infos.maxOf { it.meta.profile.spec.rate }), infos.maxOf { it.meta.profile.spec.channels }.coerceAtMost(2))
        val profile = Profile(Profile.EDITED, spec, container, if (container == Container.M4A) 128_000 * spec.channels else 0, Input.MIC)
        checkRoom(profile.finishedBytes(parts.indices.sumOf { infos[it].seconds + 1 } * spec.rate))
        val made = Render.run(
            parts.mapIndexed { i, (d, e) -> Render.Part(File(d.dir, infos[i].file), infos[i].frames, e) }, profile,
            File(tmp, "audio.${container.extension}"), null, cancelled, progress,
        )
        val first = parts[0].first.readUser()
        publish(
            tmp, RecordingDir.Meta(profile, startedAt, infos[0].meta.zone, null), made.frames, made.peaks,
            UserMeta(title, first.folder, parts.flatMap { it.first.readUser().tags }.distinct(), markers = carried(parts, infos, spec.rate), locked = parts.any { it.first.readUser().locked }),
        )
    }

    /** One file the way the owner chose, for another app or another place. */
    fun export(d: RecordingDir, choice: FileChoice, title: String, out: File, cancelled: () -> Boolean, edits: Edits = d.readUser().edits, progress: (Float) -> Unit): Render.Made {
        val info = d.readInfo()
        val profile = choice.of(info.meta.profile.spec)
        checkRoom(profile.finishedBytes((info.seconds + 1) * profile.spec.rate) * 2)
        val sound = File(d.dir, info.file)
        // Whoever already set how loud it is, decided.
        val level = choice.level && edits.gainDb == 0.0
        val db = if (level) Render.loudness(sound, edits.kept(info.frames), cancelled) { progress(it * 0.3f) } else 0.0
        val all = if (kotlin.math.abs(db) >= 0.5) edits + Op(Op.Type.LEVEL, value = db) else edits
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(info.meta.startedAt))
        return Render.run(listOf(Render.Part(sound, info.frames, all)), profile, out, Tags(title, date), cancelled) { progress(if (level) 0.3f + it * 0.7f else it) }
    }

    /** [d] as it may leave the phone for another device, or null when it may not. [hiddenWord] stands in the words where something is hidden. */
    fun outgoing(d: RecordingDir, hiddenWord: String): Outgoing? {
        val s = Snapshot.of(d) ?: return null
        val name = s.name(ctx.resources.profileName(s.info.meta.profile.id))
        return Outgoing(s, name, ctx.resources.fileName(store.fileName, s.info, s.user), hiddenWord, { hasRoom(ctx, store, it) }) { edits, cancelled, progress, use ->
            inRoom { tmp ->
                val container = s.info.meta.profile.container
                val out = File(tmp, "audio.${container.extension}")
                use(out, export(d, FileChoice(container), name, out, cancelled, edits, progress))
            }
        }
    }

    private fun checkRoom(bytes: Long) = checkRoom(ctx, store, bytes)

    class NoSpace : IOException("no space")

    sealed interface Imported {
        /** [back]: the recording was here already, without its sound, and that is all that came. Nothing in it is new. */
        data class Done(val id: String, val back: Boolean = false) : Imported
        /** One of our own files, whose recording is still here. */
        data class Here(val id: String) : Imported
        data object NoSound : Imported
        data object Unreadable : Imported
    }

    /** Takes in a file from elsewhere, from its name to its last sample. The file itself is only read. [byItself]: a rule brings it, not the owner. */
    fun import(uri: Uri, cancelled: () -> Boolean, byItself: Boolean = false, progress: (Float) -> Unit): Imported {
        if (!isForeign(ctx, uri)) return Imported.Unreadable
        return taking {
            runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()?.use { ours(FileInputStream(it.fileDescriptor).channel, byItself) }
                ?: inRoom { tmp ->
                    val about = about(uri)
                    foreign(about, tmp, cancelled, progress) { to ->
                        copyIn(ctx, store, uri, to, cancelled) { if (about.size > 0) progress((it.toFloat() / about.size).coerceAtMost(1f) * 0.2f) }
                    }
                }
        }
    }

    /**
     * Takes in a file that another device sent. It is in our own storage already, and may be moved from there: whoever put it there removes what is left.
     * [name] is what it was called there, without the ending, and [changedAt] when it was last changed there. It only adds, as [import] does.
     */
    fun received(file: File, name: String, changedAt: Long, cancelled: () -> Boolean, progress: (Float) -> Unit): Imported = taking {
        FileInputStream(file).use { ours(it.channel) } ?: inRoom { tmp ->
            val now = System.currentTimeMillis()
            val about = About(title(name), file.length(), if (changedAt in 1..now) changedAt else now, duration { setDataSource(file.path) })
            foreign(about, tmp, cancelled, progress) { check(file.renameTo(it)) }
        }
    }

    private fun taking(block: () -> Imported): Imported = try {
        block()
    } catch (e: NoSpace) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The kind of error and the line, never the name of the file
        Log.w("HED", "import: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }} ${e.cause?.javaClass?.simpleName}")
        Imported.Unreadable // the file decides what goes wrong here, so anything may
    }

    /** One of our own files. Null when it is not one, or cannot be taken for one: then it is taken in as any file. */
    private fun ours(ch: FileChannel, byItself: Boolean = false): Imported? {
        val found = runCatching { Embedded.read(ch, INCOMING_MOST) }.getOrNull() ?: return null
        val id = found.json.optString("id")
        val here = store.all().firstOrNull { it.id == id && it.isFinished }
        if (here != null) {
            if (!here.hasSound) checkRoom(ch.size())
            return takenBack(store, ctx.noBackupFilesDir, here, byItself) { Embedded.restore(ch, found, it) }
        }
        val json = incoming(found) ?: return null
        checkRoom(ch.size())
        return if (copies.restore(ch, found, json)) Imported.Done(id) else null
    }

    /** [bring] puts the file at the place it is given, inside [tmp]. */
    private fun foreign(about: About, tmp: File, cancelled: () -> Boolean, progress: (Float) -> Unit, bring: (to: File) -> Unit): Imported {
        val source = File(tmp, "source")
        checkRoom(about.size)
        bring(source)
        // A description it was not taken by stays out, because a copy made of it later would be read by that one, and fail its check.
        val old = runCatching { FileInputStream(source).use { Embedded.read(it.channel, INCOMING_MOST) } }.getOrNull()
        if (old?.last == true) {
            checkRoom(source.length())
            val bare = File(tmp, "bare")
            FileInputStream(source).use { from -> FileOutputStream(bare).use { Embedded.restore(from.channel, old, it) } }
            check(bare.renameTo(source))
        }
        val tracks = tracks(source)
        if (tracks.isEmpty()) return Imported.Unreadable
        val sound = tracks.firstOrNull { it.startsWith("audio/") } ?: return Imported.NoSound
        // With something after the description it cannot be cut off without cutting that too, so the sound is taken out of the file.
        val container = if (old?.last == false) null else asIs(source, sound, tracks)
        val file: File
        if (container != null) {
            file = File(tmp, "audio.${container.extension}")
            check(source.renameTo(file))
        } else if (sound == MediaFormat.MIMETYPE_AUDIO_AAC) {
            file = File(tmp, "audio.m4a")
            pull(source, file, cancelled) // out of a video, without touching the sound
        } else {
            val spec = openSound(source).use { it.spec }
            val to = if (sound == MediaFormat.MIMETYPE_AUDIO_RAW || sound == MediaFormat.MIMETYPE_AUDIO_FLAC) Container.FLAC else Container.M4A
            checkRoom(source.length())
            val made = AudioSpec(Render.rate(to, spec.rate), spec.channels.coerceAtMost(2))
            file = File(tmp, "audio.${to.extension}")
            val profile = Profile(Profile.IMPORTED, made, to, Render.bitrate(to, made), Input.MIC)
            Render.run(listOf(Render.Part(source, Long.MAX_VALUE / 4, Edits())), profile, file, null, cancelled) { }
        }
        source.delete()
        val meter: PeakMeter
        val wave = java.io.ByteArrayOutputStream()
        val spec: AudioSpec
        var frames = 0L
        openSound(file).use { s ->
            spec = s.spec
            meter = PeakMeter(spec)
            val pcm = PcmSamples(s, meter)
            val b = ByteArray(8192 * spec.bytesPerFrame)
            while (true) {
                if (cancelled()) throw CancellationException()
                if (pcm.read(b) < 0) break
                wave.write(meter.take())
                if (about.ms > 0) progress(0.2f + 0.8f * (pcm.frames * 1000f / spec.rate / about.ms).coerceAtMost(1f))
            }
            frames = pcm.frames
        }
        if (frames == 0L) return Imported.NoSound
        val profile = Profile(Profile.IMPORTED, spec, Container.entries.first { it.extension == file.extension }, 0, Input.MIC)
        return Imported.Done(publish(tmp, RecordingDir.Meta(profile, about.time, TimeZone.getDefault().id, null), frames, wave.toByteArray(), UserMeta(about.title)).id)
    }

    /** The format, when the file can stay exactly as it is, or null when the sound has to be taken out of it. */
    private fun asIs(f: File, sound: String, tracks: List<String>): Container? = FileInputStream(f).use { s ->
        val h = s.next(12)
        if (h.size < 12) return null
        fun id(at: Int, n: Int = 4) = String(h, at, n, Charsets.ISO_8859_1)
        when {
            id(4) == "ftyp" -> if (tracks.size == 1 && sound == MediaFormat.MIMETYPE_AUDIO_AAC && Embedded.fits(s.channel)) Container.M4A else null
            id(0) == "RIFF" && id(8) == "WAVE" -> if (Embedded.fits(s.channel)) Container.WAV else null
            id(0) == "fLaC" -> Container.FLAC
            id(0) == "OggS" -> if (tracks.size == 1) Container.OGG else null
            sound == MediaFormat.MIMETYPE_AUDIO_MPEG && (id(0, 3) == "ID3" || h[0].toInt() == -1) -> Container.MP3
            else -> null
        }
    }

    private fun tracks(f: File): List<String> {
        val e = MediaExtractor()
        try {
            e.setDataSource(f.path)
            return (0 until e.trackCount).mapNotNull { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
        } finally {
            e.release()
        }
    }

    private fun pull(from: File, to: File, cancelled: () -> Boolean) {
        val e = MediaExtractor()
        val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            e.setDataSource(from.path)
            val track = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
            e.selectTrack(track)
            val out = m.addTrack(e.getTrackFormat(track))
            m.start()
            val b = ByteBuffer.allocateDirect(1 shl 20)
            val info = MediaCodec.BufferInfo()
            var first = -1L
            while (true) {
                if (cancelled()) throw CancellationException()
                val n = e.readSampleData(b, 0)
                if (n < 0) break
                if (first < 0) first = e.sampleTime
                info.set(0, n, e.sampleTime - first, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                m.writeSampleData(out, b, info)
                e.advance()
            }
            m.stop()
        } finally {
            runCatching { m.release() }
            e.release()
        }
        java.io.RandomAccessFile(to, "rw").use { it.fd.sync() }
    }

    private class About(val title: String?, val size: Long, val time: Long, val ms: Long)

    private fun about(uri: Uri): About {
        var name: String? = null
        var size = 0L
        var time = 0L
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use
                fun at(column: String) = c.getColumnIndex(column).takeIf { it >= 0 && !c.isNull(it) }
                at(OpenableColumns.DISPLAY_NAME)?.let { name = c.getString(it) }
                at(OpenableColumns.SIZE)?.let { size = c.getLong(it) }
                at(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.let { time = c.getLong(it) }
            }
        }
        val ms = duration { setDataSource(ctx, uri) }
        val now = System.currentTimeMillis()
        return About(title(name?.substringBeforeLast('.')), size, if (time in 1..now) time else now, ms)
    }

    private fun title(name: String?) = name?.replace(Regex("\\p{Cntrl}"), " ")?.trim()?.take(200)?.ifEmpty { null }

    /** In milliseconds, or zero when the file does not tell. */
    private fun duration(open: android.media.MediaMetadataRetriever.() -> Unit): Long = runCatching {
        android.media.MediaMetadataRetriever().run {
            try {
                open()
                extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
            } finally {
                release()
            }
        }
    }.getOrNull() ?: 0
}
