package app.hed.data

import app.hed.audio.RecordingDir
import app.hed.audio.UserMeta
import app.hed.audio.writeAtomically
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Collator

/** What a name is of. A recording is in one folder at most, and has any number of tags. */
enum class Named { FOLDER, TAG }

/** The name of a folder or a tag the way it is kept. Lists of names have a line for each. */
fun named(text: String) = text.replace('\n', ' ').trim()

/** Everything with one name. [count] and [seconds] are what the list shows of it. [ids] are also the ones in the trash and the locked ones that are open. */
class Group(val name: String, val count: Int, val seconds: Long, val ids: List<String>)

/** The folders or the tags of [all], by name. [made]: folders that are there also when nothing is in them. */
fun groups(all: List<Recording>, what: Named, made: List<String> = emptyList()): List<Group> {
    val by = made.associateWithTo(HashMap()) { mutableListOf<Recording>() }
    for (r in all) for (name in if (what == Named.FOLDER) listOfNotNull(r.folder) else r.tagList) by.getOrPut(name) { mutableListOf() } += r
    val order = Collator.getInstance()
    return by.map { (name, of) ->
        val seen = of.filter { it.deletedAt == 0L && !it.locked }
        Group(name, seen.size, seen.sumOf { it.keptSeconds }, of.map { it.id })
    }.sortedWith { a, b -> order.compare(a.name, b.name).let { if (it != 0) it else a.name.compareTo(b.name) } }
}

/**
 * A name that changes in many recordings: [from] becomes [to]. Without [to] the name is taken away, and without [from] it is given to those that have none.
 * Doing it again changes nothing more, so what was stopped in the middle is simply done again.
 */
data class Renaming(val what: Named, val from: String?, val to: String?, val ids: List<String>) {
    /** The same change in a list of names: the tags of a recording, the tags that a rule gives, or the folders that were made. */
    fun names(now: List<String>): List<String> = when {
        from == null -> if (to == null || to in now) now else now + to
        from !in now -> now
        else -> now.mapNotNull { if (it == from) to else it }.distinct()
    }

    fun on(u: UserMeta): UserMeta = if (what == Named.TAG) u.copy(tags = names(u.tags)) else if (u.folder == from) u.copy(folder = to) else u

    /** The way back for the recordings that really [changed]. Those that had [both] tags get the old one again and keep the other. */
    fun back(changed: List<String>, both: Set<String>): List<Renaming> =
        (if (what == Named.FOLDER) listOf(Renaming(what, to, from, changed)) else listOf(Renaming(what, to, from, changed - both), Renaming(what, null, from, changed.filter(both::contains)))).filter { it.ids.isNotEmpty() }

    fun toJson(): JSONObject = JSONObject().put("what", what.name).put("from", from).put("to", to).put("ids", JSONArray(ids))

    companion object {
        fun parse(o: JSONObject) = Renaming(
            Named.valueOf(o.getString("what")), if (o.isNull("from")) null else o.getString("from"), if (o.isNull("to")) null else o.getString("to"),
            o.getJSONArray("ids").let { a -> (0 until a.length()).map(a::getString) },
        )
    }
}

/** What is being changed now. While the file is there it was not finished. */
internal class Unfinished(private val file: File) {
    var all: List<Renaming>
        get() = if (!file.exists()) emptyList() else runCatching { JSONArray(file.readText()).let { a -> (0 until a.length()).map { Renaming.parse(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        set(value) = if (value.isEmpty()) { file.delete(); Unit } else file.writeAtomically(JSONArray(value.map(Renaming::toJson)).toString())
}

/**
 * Does [all] in the files, a few recordings at a time, and lets others in between. [put] writes those that changed to the index, and [progress] tells how many were looked at.
 * Returns the way back. What cannot be read is left as it is, and a disk that is full stops everything.
 */
internal suspend fun renameAll(all: List<Renaming>, dir: (String) -> RecordingDir, turn: Mutex, put: suspend (List<RecordingDir>) -> Unit, progress: (Int) -> Unit): List<Renaming> {
    var done = 0
    return all.flatMap { r ->
        val changed = mutableListOf<String>()
        val both = HashSet<String>()
        for (some in r.ids.chunked(50)) {
            turn.withLock {
                put(some.map(dir).filter { d ->
                    // One whose key is not here says nothing about itself, and is kept as it is.
                    val now = (if (d.isFinished) runCatching { d.readUser() }.getOrNull() else null)?.takeIf { it.shut == null } ?: return@filter false
                    val new = r.on(now)
                    if (new == now) return@filter false
                    d.writeUser(new)
                    changed += d.id
                    if (r.from != null && r.to in now.tags) both += d.id
                    true
                })
            }
            done += some.size
            progress(done)
        }
        r.back(changed, both)
    }
}
