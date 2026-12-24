package app.hed.rules

import app.hed.audio.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** How one step of a rule went. */
enum class State {
    /** Its turn has not come, or it will be tried again. */
    WAITING,
    DONE,
    /** The owner was asked to tap, and has not yet. */
    ASKED,
    SKIPPED, FAILED,
    /** The owner took it back. */
    UNDONE,
}

/** [why]: a word that the screen has a text for. [before]: what was there, to put it back. [tapped]: it happened after a tap, and not by itself. */
data class Went(val step: Step, val state: State = State.WAITING, val why: String? = null, val before: String? = null, val tapped: Boolean = false, val tries: Int = 0)

/** One time that a rule woke up, whether or not anything came of it. [about]: the event, the device or the file. [recording]: what it was about, or what it started. */
data class Entry(
    val id: String, val at: Long, val rule: String, val name: String, val on: On, val about: String = "", val recording: String? = null,
    val misses: List<Miss> = emptyList(), val went: List<Went> = emptyList(), /** The phone was off when its time came. */ val late: Boolean = false,
) {
    val waiting get() = went.any { it.state == State.WAITING }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("at", at).put("rule", rule).put("name", name).put("on", on.name).put("about", about).put("recording", recording).put("late", late)
        .put("misses", JSONArray(misses.map { it.name }))
        .put("went", JSONArray(went.map { w -> JSONObject().put("step", w.step.toJson()).put("state", w.state.name).put("why", w.why).put("before", w.before).put("tapped", w.tapped).put("tries", w.tries) }))

    companion object {
        private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k)
        fun parse(o: JSONObject): Entry? = runCatching {
            Entry(
                o.getString("id"), o.getLong("at"), o.getString("rule"), o.getString("name"), On.valueOf(o.getString("on")), o.getString("about"), o.text("recording"),
                o.getJSONArray("misses").let { a -> (0 until a.length()).map { Miss.valueOf(a.getString(it)) } },
                o.getJSONArray("went").let { a ->
                    (0 until a.length()).map { i ->
                        a.getJSONObject(i).let { Went(Rule.step(it.getJSONObject("step")), State.valueOf(it.getString("state")), it.text("why"), it.text("before"), it.getBoolean("tapped"), it.getInt("tries")) }
                    }
                },
                o.getBoolean("late"),
            )
        }.getOrNull()
    }
}

/** A time that is coming: which rule, when, and for an event what it is called and when it ends. */
data class Due(val rule: String, val at: Long, val about: String = "", val end: Long = 0)

/**
 * The rules, what is coming, and what happened. Files of their own, so a damaged one takes nothing with it.
 * What is not finished stays in the journal as waiting, and is done after a restart.
 */
class Rules(dir: File) {
    private val file = File(dir, "rules.json")
    private val log = File(dir, "rules-log.json")
    private val memory = File(dir, "rules-state.json")

    private fun read(f: File) = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() ?: JSONObject() else JSONObject()
    private fun <T> JSONArray?.items(make: (JSONObject) -> T?): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it)?.let(make) }

    fun all(): List<Rule> = synchronized(lock) { read(file).optJSONArray("rules").items(Rule::parse) }

    /** What is not understood here, because a newer version wrote it, stays in the file. */
    private fun change(id: String, new: Rule?) = synchronized(lock) {
        val o = read(file)
        val old = o.optJSONArray("rules").items { it }
        val at = old.indexOfFirst { it.optString("id") == id }
        val list = if (new == null) old.filterIndexed { i, _ -> i != at } else if (at < 0) old + new.toJson() else old.mapIndexed { i, r -> if (i == at) new.toJson() else r }
        file.writeAtomically(o.put("v", 1).put("rules", JSONArray(list)).toString())
        dues = dues.filter { it.rule != id }
    }

    fun save(r: Rule) = change(r.id, r)
    fun remove(id: String) = change(id, null)

    /** The owner wants recordings to start without a tap. */
    var standing: Boolean
        get() = synchronized(lock) { read(file).optBoolean("standing") }
        set(value) = synchronized(lock) { file.writeAtomically(read(file).put("standing", value).toString()) }

    var dues: List<Due>
        get() = synchronized(lock) { read(memory).optJSONArray("dues").items { Due(it.getString("rule"), it.getLong("at"), it.getString("about"), it.getLong("end")) } }
        set(value) = synchronized(lock) { memory.writeAtomically(read(memory).put("dues", JSONArray(value.map { JSONObject().put("rule", it.rule).put("at", it.at).put("about", it.about).put("end", it.end) })).toString()) }

    /** Up to when the recordings were looked at for a rule. */
    fun looked(rule: String): Long = synchronized(lock) { read(memory).optJSONObject("looked")?.optLong(rule) ?: 0 }
    fun looked(rule: String, at: Long) = synchronized(lock) {
        val o = read(memory)
        memory.writeAtomically(o.put("looked", (o.optJSONObject("looked") ?: JSONObject()).put(rule, at)).toString())
    }

    /** The files that were in a watched folder the last time. Null: it was never looked at. */
    fun seen(rule: String): Set<String>? = synchronized(lock) { read(memory).optJSONObject("seen")?.optJSONArray(rule)?.let { a -> (0 until a.length()).mapTo(HashSet(), a::getString) } }
    fun seen(rule: String, files: Set<String>?) = synchronized(lock) {
        val o = read(memory)
        memory.writeAtomically(o.put("seen", (o.optJSONObject("seen") ?: JSONObject()).put(rule, files?.let(::JSONArray))).toString())
    }

    /** Newest first. */
    fun journal(): List<Entry> = synchronized(lock) { read(log).optJSONArray("log").items(Entry::parse) }

    private fun write(all: List<Entry>) = log.writeAtomically(JSONObject().put("log", JSONArray(all.filterIndexed { i, e -> i < MOST || e.waiting }.map(Entry::toJson))).toString())

    fun add(e: Entry) = synchronized(lock) { write(listOf(e) + journal()) }

    fun update(id: String, change: (Entry) -> Entry): Entry? = synchronized(lock) {
        val all = journal()
        val new = all.firstOrNull { it.id == id }?.let(change) ?: return null
        write(all.map { if (it.id == id) new else it })
        new
    }

    /** One step of one entry. */
    fun update(id: String, what: Do, change: (Went) -> Went) = update(id) { e -> e.copy(went = e.went.map { if (it.step.what == what) change(it) else it }) }

    companion object {
        const val MOST = 500
        private val lock = Any()

        /** The rules for a backup. On another phone they come back switched off, because nothing was allowed there yet. */
        fun forBackup(dir: File): JSONArray? = File(dir, "rules.json").takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()).getJSONArray("rules") }.getOrNull() }?.takeIf { it.length() > 0 }
        fun fromBackup(dir: File, rules: JSONArray) {
            val here = Rules(dir)
            if (here.all().isNotEmpty()) return
            (0 until rules.length()).mapNotNull { Rule.parse(rules.getJSONObject(it)) }.forEach { here.save(it.copy(active = false)) }
        }
    }
}
