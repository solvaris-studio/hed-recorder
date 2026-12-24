package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * One folder per recording. The folder is the truth, any database is an index of it.
 *
 *   meta.json       written before the first sample
 *   seg-00000.pcm   raw audio, 30 seconds each
 *   journal.jsonl   pauses, markers, silencing, lost microphone
 *   notes.json      what the owner wrote while it recorded, by the frame it is about
 *   peaks.bin       one byte per 50 ms, for drawing the wave
 *   audio.<ext>     the finished file
 *   recording.json  written last. Its presence means "finished and verified"
 *   user.json       what the owner changed: title, folder, tags, markers. Never touches the files above.
 *                   Until recording.json is there only the recorder writes it, and after that only the app
 *   transcript.json what was said, with the time of every word and the owner's corrections
 *   insight.json    the summary and the tasks, and what the owner decided about them
 *   written.json    the emails, posts and lesson notes that were made from it
 *   copy.json       where the second copy is, and what it was made from
 *   shut            it is locked, and everything that tells what is in it is closed with the owner's key. See [Closed]
 */
class RecordingDir(val dir: File) {
    val id: String get() = dir.name
    val meta get() = File(dir, "meta.json")
    val journal get() = File(dir, "journal.jsonl")
    val notes get() = File(dir, "notes.json")
    val peaks get() = File(dir, "peaks.bin")
    val done get() = File(dir, "recording.json")
    val empty get() = File(dir, "empty")
    val user get() = File(dir, "user.json")
    val copy get() = File(dir, "copy.json")
    val transcript get() = File(dir, "transcript.json")
    val insight get() = File(dir, "insight.json")
    val written get() = File(dir, "written.json")
    /** A transcription that was stopped in the middle, to go on from there. */
    val draft get() = File(dir, "transcript.part")

    /** It was here before, and came back from a copy or from a backup. */
    val restored get() = File(dir, "restored")

    fun segment(index: Int) = File(dir, "seg-%05d.pcm".format(java.util.Locale.ROOT, index))
    fun segments(): List<File> = dir.listFiles { f -> f.name.startsWith("seg-") && f.name.endsWith(".pcm") }.orEmpty().sortedBy { it.name }

    val isFinished get() = done.exists()
    val isEmpty get() = empty.exists()

    /** Without the key it tells everything but the title and the markers. */
    fun readInfo(): Info = Info.parse(JSONObject(done.readText()).let { Closed.unpack(it) ?: it }.toString())
    fun readUser(): UserMeta {
        if (!user.exists()) return UserMeta()
        val o = JSONObject(user.readText())
        val full = Closed.unpack(o) ?: return UserMeta(deletedAt = o.optLong("deletedAt"), locked = true, shut = o.getString("closed"))
        return UserMeta.parse(full.toString()).let { if (o.has("closed")) it.copy(deletedAt = o.optLong("deletedAt")) else it }
    }

    fun writeUser(u: UserMeta) = user.writeAtomically((if (isShut || u.shut != null) shut(u) else u.toJson()).toString())
    private fun shut(u: UserMeta): JSONObject = JSONObject().put("locked", true).put("deletedAt", u.deletedAt).let { o -> if (u.shut != null) o.put("closed", u.shut) else Closed.pack(u.toJson(), o) }

    /** By frame. A damaged file gives nothing, and never keeps the sound from being saved. */
    fun readNotes(): Map<Long, String> = runCatching {
        JSONObject(notes.readText()).getJSONArray("notes").let { a -> (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getLong("frame") to it.getString("text") } } }
    }.getOrDefault(emptyMap())

    fun readTranscript(): Transcript? = if (transcript.exists()) Transcript.parse(Closed.text(transcript)) else null

    fun readInsight(): Insight? = if (insight.exists()) Insight.parse(Closed.text(insight)) else null

    fun readWritten(): List<Written> = if (written.exists()) Written.parse(Closed.text(written)) else emptyList()

    fun readPeaks(): ByteArray = if (peaks.exists()) Closed.bytes(peaks) else ByteArray(0)

    private val mark get() = File(dir, SHUT)
    /** Its files are closed, or are being closed. */
    val isShut get() = mark.exists()

    private fun closing(): List<File> = dir.listFiles().orEmpty().filter { f -> f.isFile && (f.name.startsWith("audio.") || f.name in CLOSING) && !f.name.endsWith(".tmp") }
    private fun halves(): List<Pair<File, (JSONObject) -> JSONObject>> = listOf(
        done to { o -> JSONObject(o.toString()).put("title", null as String?).put("markers", JSONArray()) },
        meta to { o -> JSONObject(o.toString()).put("title", null as String?) },
    )

    /** Whether something in it still has to be closed. */
    val isAjar get() = !isShut || journal.exists() || notes.exists() || segments().isNotEmpty() || leftovers().isNotEmpty() || closing().any { !Closed.isClosed(it) } || halves().any { (f, _) -> f.exists() && !JSONObject(f.readText()).has("closed") } || !JSONObject(user.readText()).has("closed")

    /** Closes everything that tells what is in it. Safe to stop at any moment and to call again. The sound last, because it takes the longest. */
    fun shut() {
        if (Keys.key() == null) throw Keys.Missing()
        sweep()
        // From here on whatever is written here is written closed.
        if (!isShut) mark.writeAtomically("")
        writeUser(readUser().copy(locked = true))
        for ((f, open) in halves()) if (f.exists()) JSONObject(f.readText()).let { o -> if (!o.has("closed")) f.writeAtomically(Closed.pack(o, open(o)).toString()) }
        closing().sortedBy { it.name.startsWith("audio.") }.forEach(Closed::close)
        // The recorder's diary and the notes have the texts of the markers, and the segments have the sound. Everything in them is in the finished recording too.
        if (isFinished) segments().forEach(File::delete)
        if (segments().isEmpty()) {
            journal.delete()
            notes.delete()
        }
        leftovers().forEach(File::delete)
    }

    /** Makes everything readable again. The mark goes last, so whatever stopped in the middle is gone on with. */
    fun unshut() {
        if (!isShut) return
        if (Keys.key() == null) throw Keys.Missing()
        sweep()
        // The sound first: it is the recording, and it also proves that the key is the right one before anything else is given up.
        val (sound, rest) = closing().partition { it.name.startsWith("audio.") }
        sound.forEach { Closed.unclose(it, patch = true) }
        rest.forEach(::uncloseOrLeave)
        for (f in listOf(done, meta)) if (f.exists()) JSONObject(f.readText()).let { o ->
            if (o.has("closed")) f.writeAtomically((Closed.unpack(o) ?: o.also { f.copyTo(aside(f), overwrite = true); it.remove("closed") }).toString())
        }
        val u = readUser()
        if (u.shut != null) user.copyTo(aside(user), overwrite = true)
        user.writeAtomically(u.copy(locked = false).toJson().toString())
        mark.delete()
        closing().forEach(::uncloseOrLeave) // written closed while this was going on
    }

    /** A damaged text or wave is put aside, and does not keep the sound closed. */
    private fun uncloseOrLeave(f: File) = try { Closed.unclose(f) } catch (_: Closed.Damaged) { f.renameTo(aside(f)); Unit }
    private fun aside(f: File) = File(dir, "${f.name}.damaged")

    /** What a stopped [shut] or [unshut] left half written. It may be large, and it may be open. */
    fun sweep() = dir.listFiles().orEmpty().filter { it.name.startsWith("audio.") && it.name.endsWith(".tmp") }.forEach { it.delete() }

    /** Texts that were being written, open, when the app was killed. A new one may still be in somebody's hands, so it waits for the next time. */
    private fun leftovers() = dir.listFiles().orEmpty().filter { it.name.endsWith(".tmp") && System.currentTimeMillis() - it.lastModified() > 60_000 }

    /** Everything needed to rebuild this recording from its copy alone. The listening position is not part of it. */
    fun describe(): JSONObject {
        val info = JSONObject(done.readText()).let { Closed.unpack(it) ?: throw Keys.Missing() }
        return info.put("id", id).put("user", readUser().copy(positionMs = 0, deletedAt = 0).toJson())
            .also { o -> if (transcript.exists()) runCatching { o.put("transcript", JSONObject(Closed.text(transcript))) } }
            .also { o -> if (insight.exists()) runCatching { o.put("insight", JSONObject(Closed.text(insight))) } }
            .also { o -> if (written.exists()) runCatching { o.put("written", JSONObject(Closed.text(written))) } } // damaged text never stops the copy of the sound
    }

    fun readMeta(): Meta = Meta.parse(meta.readText())

    companion object {
        internal const val SHUT = "shut"
        private val CLOSING = setOf("peaks.bin", "transcript.json", "insight.json", "written.json", "transcript.part", "voices.json", "copy.json")
    }

    data class Meta(val profile: Profile, val startedAt: Long, val zone: String, val title: String?) {
        fun toJson(): JSONObject = JSONObject()
            .put("v", 1).put("profile", profile.id).put("startedAt", startedAt).put("zone", zone).put("title", title)
            .put("rate", profile.spec.rate).put("channels", profile.spec.channels)
            .put("container", profile.container.name).put("bitrate", profile.bitrate).put("input", profile.input.name)

        companion object {
            fun parse(s: String): Meta {
                val o = JSONObject(s)
                // Everything needed to rebuild the audio is stored here, so later changes to a profile never matter.
                val profile = Profile(
                    o.getString("profile"), AudioSpec(o.getInt("rate"), o.getInt("channels")),
                    Container.valueOf(o.getString("container")), o.getInt("bitrate"), Input.valueOf(o.getString("input")),
                )
                return Meta(profile, o.getLong("startedAt"), o.getString("zone"), if (o.has("title")) o.getString("title") else null)
            }
        }
    }
}

data class Marker(val frame: Long, val text: String?)

/** What is known about a finished recording. */
data class Info(val meta: RecordingDir.Meta, val file: String, val frames: Long, val sha256: String, val bytes: Long, val recovered: Boolean, val markers: List<Marker>) {
    val seconds get() = frames / meta.profile.spec.rate

    companion object {
        fun parse(s: String): Info {
            val o = JSONObject(s)
            return Info(RecordingDir.Meta.parse(s), o.getString("file"), o.getLong("frames"), o.getString("sha256"), o.getLong("bytes"), o.getBoolean("recovered"), markers(o))
        }
    }
}

private fun markers(o: JSONObject): List<Marker> = o.getJSONArray("markers").let { a ->
    (0 until a.length()).map { i -> a.getJSONObject(i).let { Marker(it.getLong("frame"), if (it.isNull("text")) null else it.getString("text")) } }
}

data class UserMeta(
    val title: String? = null, val folder: String? = null, val tags: List<String> = emptyList(), val favorite: Boolean = false,
    val deletedAt: Long = 0, val positionMs: Long = 0,
    /** null until the owner changes a marker. From then on this list replaces the original one. */
    val markers: List<Marker>? = null,
    val edits: Edits = Edits(),
    /** Seen only after the owner unlocked it, and never copied outside the app. */
    val locked: Boolean = false,
    /** What the owner chose, still closed because the key is not here. Then nothing else here is known, and it is kept as it is. */
    val shut: String? = null,
) {
    /** Neither in the trash nor locked. Whatever works by itself looks only at these. */
    val isOpen get() = deletedAt == 0L && !locked

    fun toJson(): JSONObject = JSONObject().put("title", title).put("folder", folder).put("tags", JSONArray(tags)).put("favorite", favorite)
        .put("deletedAt", deletedAt).put("positionMs", positionMs)
        .also { o -> if (!edits.isEmpty) o.put("edits", edits.toJson()) }
        .also { o -> if (locked) o.put("locked", true) }
        .also { o -> markers?.let { l -> o.put("markers", JSONArray(l.map { JSONObject().put("frame", it.frame).put("text", it.text) })) } }

    companion object {
        fun parse(s: String): UserMeta {
            val o = JSONObject(s)
            fun text(k: String) = if (o.isNull(k)) null else o.getString(k)
            val tags = o.optJSONArray("tags") ?: JSONArray()
            return UserMeta(
                text("title"), text("folder"), (0 until tags.length()).map(tags::getString), o.optBoolean("favorite"),
                o.optLong("deletedAt"), o.optLong("positionMs"), if (o.has("markers")) markers(o) else null,
                Edits.parse(o.optJSONArray("edits")), o.optBoolean("locked"),
            )
        }
    }
}

/** Writes the whole file or nothing: temp file, flush to disk, rename. */
fun File.writeAtomically(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    FileOutputStream(tmp).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }
    tmp.replace(this)
}

/** Atomic rename that is on the disk when it returns, so nothing that depends on it can be deleted too early. */
fun File.replace(target: File) {
    Files.move(toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    // Not every system lets a folder be opened. Android does.
    runCatching { FileChannel.open(target.parentFile!!.toPath(), StandardOpenOption.READ).use { it.force(true) } }
}
