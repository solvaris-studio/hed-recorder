package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TreeMap

/**
 * The name, the folder and the notes that the owner gives while it records.
 * Only the recorder's process writes them, and only until the recording is finished. From then on user.json belongs to the app.
 * The notes are not in the journal, because the thread that hears writes there too, and must not wait for them.
 * What the disk refuses stays here, and goes with the next change or at the end. No error here reaches the recording.
 */
class Notes(private val target: RecordingDir, private val put: (File, String) -> Unit = { f, s -> f.writeAtomically(s) }) {
    private var user: UserMeta? = null
    private val texts = TreeMap<Long, String>()
    private var userWaits = false
    private var textsWait = false

    /** Whatever a rule decided besides the name and the folder stays. Returns whether it is on the disk. */
    @Synchronized
    fun name(title: String?, folder: String?): Boolean {
        user = (user ?: runCatching { target.readUser() }.getOrDefault(UserMeta())).copy(title = tidy(title), folder = tidy(folder))
        userWaits = true
        return write()
    }

    /** [frame] is the moment it is about. An empty text takes the note away, and a marker that is there stays. */
    @Synchronized
    fun note(frame: Long, text: String?): Boolean {
        val t = tidy(text)
        if (t == null) texts.remove(frame) else texts[frame] = t
        textsWait = true
        return write()
    }

    /** Tries again whatever was refused. Returns whether everything is on the disk. */
    @Synchronized
    fun write(): Boolean {
        if (userWaits) userWaits = !kept(target.user, user!!.toJson())
        if (textsWait) textsWait = !kept(target.notes, JSONObject().put("v", 1).put("notes", JSONArray(texts.map { (f, t) -> JSONObject().put("frame", f).put("text", t) })))
        return !userWaits && !textsWait
    }

    private fun kept(f: File, o: JSONObject) = try {
        put(f, o.toString())
        true
    } catch (_: Exception) {
        false
    }

    private fun tidy(s: String?) = s?.trim()?.ifEmpty { null }
}
