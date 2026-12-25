package app.hed.data

import app.hed.audio.writeAtomically
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A search that is kept under a name. Which recordings are in it is worked out every time and never kept, so it follows them by itself.
 * A condition that is empty says nothing, and all of those that are set have to hold. What is in the trash or locked is never in it.
 */
data class SmartFolder(
    val id: String, val name: String,
    /** Each one has to be found, like in the search field. */
    val words: String = "",
    /** All of them. */
    val tags: List<String> = emptyList(),
    /** Any of them. */
    val profiles: List<String> = emptyList(),
    val folder: String? = null, val favorite: Boolean = false,
    /** The last so many days, today among them. Zero: it does not matter how long ago. */
    val days: Int = 0,
    /** As [LocalDate.toEpochDay] counts. Both are included and either may be open. They are read only when [days] is zero. */
    val from: Long? = null, val to: Long? = null,
    /** Seconds of what is left after the edits. Zero: no limit. */
    val atLeast: Long = 0, val atMost: Long = 0,
) {
    /** Whether anything is asked for at all. */
    val asks get() = words.isNotBlank() || tags.isNotEmpty() || profiles.isNotEmpty() || folder != null || favorite || days > 0 || from != null || to != null || atLeast > 0 || atMost > 0

    /** Everything but [words], which are looked for in the texts. */
    fun fits(r: Recording, today: LocalDate, zone: ZoneId): Boolean {
        if (r.deletedAt != 0L || r.locked) return false
        if (favorite && !r.favorite || folder != null && r.folder != folder) return false
        if (profiles.isNotEmpty() && r.profile !in profiles || !r.tagList.containsAll(tags)) return false
        if (r.keptSeconds < atLeast || atMost > 0 && r.keptSeconds > atMost) return false
        if (days == 0 && from == null && to == null) return true
        val day = Instant.ofEpochMilli(r.startedAt).atZone(zone).toLocalDate().toEpochDay()
        // The last days have no end, so that a clock that was ahead hides nothing.
        return if (days > 0) day > today.toEpochDay() - days else (from == null || day >= from) && (to == null || day <= to)
    }

    fun uses(what: Named, name: String) = if (what == Named.FOLDER) folder == name else name in tags

    /** The same after a name of a folder or a tag changed. A name that was taken away stays here, and finds nothing until it is there again. */
    fun with(r: Renaming): SmartFolder {
        if (r.from == null || r.to == null) return this
        return if (r.what == Named.TAG) copy(tags = r.names(tags)) else if (folder == r.from) copy(folder = r.to) else this
    }

    /** What is not set is left out. */
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).also { o ->
        if (words.isNotEmpty()) o.put("words", words)
        if (tags.isNotEmpty()) o.put("tags", JSONArray(tags))
        if (profiles.isNotEmpty()) o.put("profiles", JSONArray(profiles))
        if (folder != null) o.put("folder", folder)
        if (favorite) o.put("favorite", true)
        if (days > 0) o.put("days", days)
        if (from != null) o.put("from", from)
        if (to != null) o.put("to", to)
        if (atLeast > 0) o.put("atLeast", atLeast)
        if (atMost > 0) o.put("atMost", atMost)
    }

    companion object {
        /** The years that a date can be chosen from. */
        private val FIRST = LocalDate.of(1900, 1, 1).toEpochDay()
        private val LAST = LocalDate.of(2100, 12, 31).toEpochDay()

        /** Throws without an id or a name. The name is kept as it is, also empty, because what is still being written is kept this way too. */
        fun parse(o: JSONObject) = SmartFolder(
            o.getString("id"), o.getString("name"), o.text("words").orEmpty(), o.list("tags"), o.list("profiles"), o.text("folder"), o.optBoolean("favorite"),
            o.optInt("days").coerceAtLeast(0), o.day("from"), o.day("to"), o.optLong("atLeast").coerceAtLeast(0), o.optLong("atMost").coerceAtLeast(0),
        )

        private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k)
        private fun JSONObject.list(k: String) = if (isNull(k)) emptyList() else getJSONArray(k).let { a -> (0 until a.length()).map(a::getString) }
        private fun JSONObject.day(k: String) = if (isNull(k)) null else getLong(k).coerceIn(FIRST, LAST)
    }
}

/**
 * The smart folders, in a file of their own. What only a newer version understands stays in it.
 * Not a part of [Library], so that a backup reaches them without opening the library.
 */
class SmartFolders internal constructor(private val file: File) {
    private val shown = MutableStateFlow(show(runCatching { read()?.entries() }.getOrNull().orEmpty()))
    /** Those that can be read and have a name, in the order in which they were added. */
    val all = shown.asStateFlow()

    /** A new one, or one that is here as it is now. */
    @Synchronized fun save(f: SmartFolder) {
        require(named(f.name).isNotEmpty())
        change { old ->
            val at = old.indexOfFirst { it.optString("id") == f.id }
            if (at < 0) old + f.toJson() else old.toMutableList().also { it[at] = f.toJson() }
        }
    }

    @Synchronized fun remove(id: String) = change { old -> old.filter { it.optString("id") != id } }

    /** Adds what is not here, told by its id or else by its name. One that is here is replaced only when [over], and none is removed. */
    @Synchronized fun merge(from: List<SmartFolder>, over: Boolean) {
        if (from.isEmpty()) return
        change { old ->
            val now = old.toMutableList()
            for (f in from) {
                val at = now.indexOfFirst { it.optString("id") == f.id }.takeIf { it >= 0 } ?: now.indexOfFirst { it.optString("name") == f.name }
                if (at < 0) now += f.toJson() else if (over) now[at] = f.toJson()
            }
            now
        }
    }

    /** What a backup and a settings file take: every one as it is written here. Null when there is none. */
    @Synchronized fun forBackup(): JSONArray? = runCatching { read()?.entries() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(::JSONArray)

    /** The file as it is. Null when what is in it is not JSON. Throws when it is there and cannot be read. */
    private fun read(): JSONObject? {
        if (!file.exists()) return JSONObject()
        val text = file.readText()
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private fun JSONObject.entries() = optJSONArray("folders")?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()

    private fun show(entries: List<JSONObject>) = parseAll(JSONArray(entries)).distinctBy { it.id }

    /** A file that cannot be read now is not written over: that is thrown to whoever asked for the change. */
    private fun change(edit: (List<JSONObject>) -> List<JSONObject>) {
        val o = read() ?: run {
            // Not JSON at all. It is put aside before the first write, and one that was put aside before stays.
            val aside = File(file.path + ".bad")
            if (!aside.exists() && !file.renameTo(aside)) throw IOException("smart folders")
            JSONObject()
        }
        val new = edit(o.entries())
        file.writeAtomically(o.put("v", 1).put("folders", JSONArray(new)).toString())
        shown.value = show(new)
    }

    companion object {
        private val open = HashMap<File, SmartFolders>()

        /** One for each place in the life of the process, so that no two write over each other. */
        fun of(dir: File): SmartFolders = synchronized(open) { open.getOrPut(dir) { SmartFolders(File(dir, "smart.json")) } }

        /** Those of [a] that can be read and have a name. The others are skipped, and nothing is thrown. */
        fun parseAll(a: JSONArray?): List<SmartFolder> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
            runCatching { SmartFolder.parse(a.getJSONObject(i)) }.getOrNull()?.takeIf { named(it.name).isNotEmpty() }
        }
    }
}
