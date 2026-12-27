package app.hed.audio

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Finds recordings on disk. Used by both processes, so it only reads files that are written atomically. */
class Store internal constructor(files: File) {
    constructor(ctx: Context) : this(ctx.filesDir.also { Keys.init(ctx) })

    val root = File(files, "recordings").apply { mkdirs() }
    private val prefs = File(files, "recorder.json")
    private val target = File(files, "copy-target") // apart from the other settings, because the other process writes it

    fun dir(id: String) = RecordingDir(File(root, id))
    fun all(): List<RecordingDir> = root.listFiles(File::isDirectory).orEmpty().map(::RecordingDir).sortedByDescending { it.id }
    fun unfinished() = all().filter { !it.isEmpty && (!it.isFinished || it.segments().isNotEmpty()) }

    /** A new folder for a recording that begins at [now]. */
    fun newDir(now: Long): RecordingDir {
        val base = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(now))
        for (n in 0 until 1000) {
            val f = File(root, if (n == 0) base else "$base-$n")
            if (f.mkdir()) return RecordingDir(f)
            if (!f.exists()) break // there is no room for a folder, and another name would not help
        }
        throw IOException("cannot create a folder")
    }

    /** What a start that did not happen left behind. A folder with sound in it stays. */
    fun discard(d: RecordingDir) {
        if (!d.isFinished && d.segments().all { it.length() == 0L }) d.dir.deleteRecursively()
    }

    /** What the owner deleted for good, so that a backup does the same. A recording that is only missing is never in it. */
    private val gone = File(files, "erased")
    val erased: Set<String> get() = if (gone.exists()) synchronized(lock) { gone.readLines() }.filterTo(HashSet()) { it.matches(ID) } else emptySet()
    fun erase(id: String) = synchronized(lock) { gone.appendText("\n$id\n") }

    /**
     * Makes a recording again from everything [RecordingDir.describe] told about it. [sound] writes the sound.
     * False when it is already here, or when anything about it is not as it was. [more] adds what only the caller knows, before it is in the library.
     */
    fun rebuild(cache: File, json: JSONObject, peaks: ByteArray, sound: (OutputStream) -> Unit, more: (RecordingDir) -> Unit = {}): Boolean {
        val id = json.getString("id")
        if (!id.matches(ID)) return false
        val info = Info.parse(json.toString())
        if (!RecordingDir.SOUND.matches(info.file)) return false
        val d = dir(id)
        if (!free(d)) return false
        val tmp = File(cache, "restore-$id").apply { deleteRecursively(); check(mkdirs()) }
        try {
            val made = RecordingDir(tmp)
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(File(tmp, info.file)).use { out ->
                sound(object : OutputStream() {
                    override fun write(b: Int) = error("bytes only")
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        out.write(b, off, len)
                        digest.update(b, off, len)
                    }
                })
                out.fd.sync()
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != info.sha256) return false
            val o = JSONObject(json.toString())
            o.remove("id")
            made.peaks.writeBytes(peaks)
            made.user.writeAtomically(o.remove("user")!!.toString())
            o.optJSONObject("transcript")?.let { made.transcript.writeAtomically(it.toString()) }
            o.optJSONObject("insight")?.let { made.insight.writeAtomically(it.toString()) }
            o.optJSONObject("written")?.let { made.written.writeAtomically(it.toString()) }
            o.remove("transcript")
            o.remove("insight")
            o.remove("written")
            made.meta.writeAtomically(info.meta.toJson().toString())
            made.done.writeAtomically(o.toString())
            more(made)
            made.restored.createNewFile()
            // Looked at again, because a recording may have begun meanwhile.
            if (!free(d)) return false
            d.dir.deleteRecursively()
            if (!tmp.renameTo(d.dir)) return false
            // It is here again, so a backup must not delete it.
            if (id in erased) synchronized(lock) { gone.writeAtomically(gone.readLines().filter { it != id }.joinToString("\n", postfix = "\n")) }
            return true
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Nothing is there, or only what is left of a recording without sound or of one that was erased. A folder that is not finished may be recording right now, or wait to be rescued. */
    private fun free(d: RecordingDir) = !d.dir.exists() || !d.isFinished && d.segments().isEmpty() && (d.isEmpty || d.id in erased)

    /** Written down before the sound goes: what it was, and where it can be brought back from. */
    fun markAway(d: RecordingDir, a: Away) = d.awayFile.writeAtomically(a.toJson().toString())

    /** Takes the sound off the phone, only where [markAway] was done first. Throws when any of it stays. */
    fun dropSound(d: RecordingDir) {
        check(d.awayFile.exists())
        d.sweep()
        d.dir.listFiles().orEmpty().filter { RecordingDir.SOUND.matches(it.name) }.forEach { it.delete() }
        d.dir.flushNames()
        if (d.hasSound) throw IOException("the sound stays")
    }

    /**
     * Puts the sound back into a finished recording that has none, as [sound] writes it. Only the very bytes that it was: false when they are others.
     * It is written aside first, and the mark that it was away goes last, so a stop at any moment loses nothing.
     */
    fun bringBack(cache: File, id: String, sound: (OutputStream) -> Unit): Boolean {
        if (!id.matches(ID)) return false
        val d = dir(id)
        // A locked one is closed on the disk, and open sound is never put into it.
        if (!d.isFinished || d.hasSound || d.isShut) return false
        val info = d.readInfo()
        if (!RecordingDir.SOUND.matches(info.file)) return false
        val tmp = File.createTempFile("restore-$id-", ".sound", cache)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var length = 0L
            FileOutputStream(tmp).use { out ->
                sound(object : OutputStream() {
                    override fun write(b: Int) = error("bytes only")
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        out.write(b, off, len)
                        digest.update(b, off, len)
                        length += len
                    }
                })
                out.fd.sync()
            }
            if (length != info.bytes || digest.digest().joinToString("") { "%02x".format(it) } != info.sha256) return false
            // The thirty days of the trash begin again, before the sound is there: otherwise it would be erased as soon as it came back.
            d.readUser().let { if (it.deletedAt > 0) d.writeUser(it.copy(deletedAt = System.currentTimeMillis())) }
            // Looked at again, because it may have been erased meanwhile.
            if (!d.isFinished || d.hasSound) return false
            tmp.replace(File(d.dir, info.file))
            d.awayFile.delete()
            d.dir.flushNames()
            return true
        } finally {
            tmp.delete()
        }
    }

    /** The app was closed in the middle of erasing. What has an hour behind it is surely not a recording that begins now. */
    fun finishErasing(now: Long = System.currentTimeMillis()) {
        for (id in erased) dir(id).let { if (it.dir.exists() && free(it) && now - it.dir.lastModified() > 3_600_000) it.dir.deleteRecursively() }
    }

    /** Where the second copy goes: [COPY_RECORDINGS], [COPY_NONE], or the address of a folder the owner chose. */
    var copyTarget: String
        get() = runCatching { target.readText() }.getOrDefault(COPY_RECORDINGS)
        set(value) = target.writeAtomically(value)

    /** Exists while the app listens without recording, so that it can say so when Android ends it. */
    private val listening = File(files, "listening")
    var isListening: Boolean
        get() = listening.exists()
        set(value) {
            runCatching { if (value) listening.createNewFile() else listening.delete() }
        }

    /** Exists while the app waits in the foreground, so that a rule may start a recording without a tap. It neither listens nor records. */
    private val standing = File(files, "standing")
    var isStanding: Boolean
        get() = standing.exists()
        set(value) {
            runCatching { if (value) standing.createNewFile() else standing.delete() }
        }

    /** What the name of a file is made of, in this order: name, date, time, kind, folder. */
    private val naming = File(files, "file-name")
    var fileName: List<String>
        get() = runCatching { naming.readText() }.getOrDefault("").split(' ').filter { it in NAME_PARTS }.distinct().ifEmpty { NAME_PARTS.take(3) }
        set(value) = naming.writeAtomically(value.joinToString(" "))

    /** Whether a double press on the headphones leaves a marker. On, until the owner turns it off. */
    private val deaf = File(files, "headset-off")
    var headset: Boolean
        get() = !deaf.exists()
        set(value) {
            runCatching { if (value) deaf.delete() else deaf.createNewFile() }
        }

    /** What the owner changed in the kinds of recordings, by the name of the kind. */
    private val changed = File(files, "profiles.json")
    private fun changes(): JSONObject = runCatching { JSONObject(changed.readText()) }.getOrDefault(JSONObject())

    /** Whatever is wrong with the file, there is something to record with. */
    fun profile(id: String?): Profile {
        val all = changes()
        val p = if (id != null && id.startsWith(Profile.MINE) && all.has(id)) Profile.byId(null).copy(id = id) else Profile.byId(id)
        return runCatching {
            val o = all.optJSONObject(p.id) ?: return p
            Choices.fit(p.copy(spec = AudioSpec(o.getInt("rate"), o.getInt("channels")), container = Container.valueOf(o.getString("container")), bitrate = o.getInt("bitrate"), input = Input.valueOf(o.getString("input"))))
        }.getOrDefault(p)
    }

    fun change(p: Profile): Unit = synchronized(lock) {
        val all = changes()
        if (p == Profile.byId(p.id)) all.remove(p.id) else all.put(
            p.id, JSONObject().put("rate", p.spec.rate).put("channels", p.spec.channels).put("container", p.container.name).put("bitrate", p.bitrate).put("input", p.input.name),
        )
        changed.writeAtomically(all.toString())
    }

    /** The kinds that come with the app, and then the owner's own. */
    fun kinds(): List<Profile> = Profile.all.map { profile(it.id) } + changes().keys().asSequence().filter { it.startsWith(Profile.MINE) }.sorted().map { profile(it) }

    private fun hidden(all: JSONObject): Set<String> = all.optJSONArray("hidden")?.let { a -> (0 until a.length()).mapTo(HashSet()) { a.optString(it) } }.orEmpty()

    /** The kinds that the recording screen offers. Never none. */
    fun shown(): List<Profile> = hidden(changes()).let { out -> kinds().let { all -> all.filter { it.id !in out }.ifEmpty { all } } }

    fun isShown(id: String) = id !in hidden(changes())

    /** False when it is the only one left, which stays. */
    fun show(id: String, on: Boolean): Boolean = synchronized(lock) {
        if (!on && shown().none { it.id != id }) return false
        val all = changes()
        val out = hidden(all).let { if (on) it - id else it + id }
        if (out.isEmpty()) all.remove("hidden") else all.put("hidden", JSONArray(out.sorted()))
        changed.writeAtomically(all.toString())
        if (!on && lastProfile == id) lastProfile = shown().first().id
        true
    }

    /** The new id, or null when the name is empty or taken. Recordings that were made keep the name they were made with. */
    fun renameKind(id: String, name: String): String? = synchronized(lock) {
        val new = Profile.mine(name) ?: return null
        val all = changes()
        val kind = all.optJSONObject(id) ?: return null
        if (all.has(new)) return null
        all.remove(id)
        all.put(new, kind)
        hidden(all).takeIf { id in it }?.let { all.put("hidden", JSONArray((it - id + new).sorted())) }
        changed.writeAtomically(all.toString())
        if (lastProfile == id) lastProfile = new
        new
    }

    /** A new kind begins as a meeting does. The id of the one that was made, or that has this name already. */
    fun addKind(name: String): String? = synchronized(lock) {
        val id = Profile.mine(name) ?: return null
        if (!changes().has(id)) change(Profile.byId(null).copy(id = id))
        id
    }

    /** What was recorded with it stays as it is. */
    fun removeKind(id: String): Unit = synchronized(lock) {
        val all = changes()
        all.remove(id)
        hidden(all).takeIf { id in it }?.let { all.put("hidden", JSONArray(it - id)) }
        changed.writeAtomically(all.toString())
        if (lastProfile == id) lastProfile = shown().first().id
    }

    var profiles: String
        get() = changes().toString()
        set(value) = changed.writeAtomically(JSONObject(value).toString())

    var lastProfile: String
        get() = runCatching { JSONObject(prefs.readText()).getString("profile") }.getOrDefault("meeting")
        set(value) {
            runCatching { prefs.writeAtomically(JSONObject().put("profile", value).toString()) }
        }

    companion object {
        const val COPY_RECORDINGS = "recordings"
        const val COPY_NONE = "none"
        val NAME_PARTS = listOf("name", "date", "time", "kind", "folder")
        private val ID = Regex("[0-9]{8}-[0-9]{6}(-[0-9]+)?")
        private val lock = Any()
    }
}
