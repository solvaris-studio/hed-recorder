package app.hed.rules

import android.bluetooth.BluetoothDevice
import app.hed.audio.Container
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

/** [why]: a word that the screen has a text for. [before]: what was there, to put it back. [tapped]: it happened after a tap, and not by itself. [refused]: how often the computer was full or busy, and [refusedAt] when last. */
data class Went(
    val step: Step, val state: State = State.WAITING, val why: String? = null, val before: String? = null, val tapped: Boolean = false, val tries: Int = 0,
    val refused: Int = 0, val refusedAt: Long = 0,
) {
    /** The computer says that it is full or busy only after all of the recording was sent to it, so it is sent again less and less often. */
    fun due(now: Long) = Tried(refused, refusedAt).due(now)
}

/** One time that a rule woke up, whether or not anything came of it. [about]: the event, the device or the file. [recording]: what it was about, or what it started. */
data class Entry(
    val id: String, val at: Long, val rule: String, val name: String, val on: On, val about: String = "", val recording: String? = null,
    val misses: List<Miss> = emptyList(), val went: List<Went> = emptyList(), /** The phone was off when its time came. */ val late: Boolean = false,
) {
    val waiting get() = went.any { it.state == State.WAITING }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("at", at).put("rule", rule).put("name", name).put("on", on.name).put("about", about).put("recording", recording).put("late", late)
        .put("misses", JSONArray(misses.map { it.name }))
        .put("went", JSONArray(went.map { w -> JSONObject().put("step", w.step.toJson()).put("state", w.state.name).put("why", w.why).put("before", w.before).put("tapped", w.tapped).put("tries", w.tries).put("refused", w.refused).put("refusedAt", w.refusedAt) }))

    companion object {
        private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k)
        fun parse(o: JSONObject): Entry? = runCatching {
            Entry(
                o.getString("id"), o.getLong("at"), o.getString("rule"), o.getString("name"), On.valueOf(o.getString("on")), o.getString("about"), o.text("recording"),
                o.getJSONArray("misses").let { a -> (0 until a.length()).map { Miss.valueOf(a.getString(it)) } },
                o.getJSONArray("went").let { a ->
                    (0 until a.length()).map { i ->
                        a.getJSONObject(i).let { Went(Rule.step(it.getJSONObject("step")), State.valueOf(it.getString("state")), it.text("why"), it.text("before"), it.getBoolean("tapped"), it.getInt("tries"), it.optInt("refused"), it.optLong("refusedAt")) }
                    }
                },
                o.getBoolean("late"),
            )
        }.getOrNull()
    }
}

/** What is made of the words or of the summary waits while they are still coming. The rest goes on, and a backup takes what there is, and again later. */
fun Entry.holds(step: Step): Boolean {
    val needs = when (step.what) {
        Do.SUMMARIZE, Do.SHARE -> true
        Do.EXPORT -> Container.entries.none { it.name == step.more } // the sound needs no words
        Do.HOOK -> step.number == 1
        else -> false
    }
    return needs && went.any { it.state == State.WAITING && it.step.what < step.what && (it.step.what == Do.TRANSCRIBE || it.step.what == Do.SUMMARIZE) }
}

/**
 * Whether a step that did not work is tried again. [away]: the computer at home could not take it. That is waited for by the age of
 * the entry, because a few tries can pass within the hour. Everything else gets six tries.
 */
fun Entry.tryAgain(away: Boolean, tries: Int, now: Long) = if (away) now - at < 3 * 86_400_000L else tries < 6

/** Only a whole list with something in it says what is gone: a card that is out, or a service that is still loading, shows less than there is. */
fun stillSeen(seen: Set<String>, here: Set<String>, whole: Boolean): Set<String> = if (whole && here.isNotEmpty()) seen.filterTo(HashSet()) { it in here } else seen

/** A file of a watched folder that could not be taken: how many times it was tried, and when last. */
data class Tried(val times: Int = 0, val at: Long = 0) {
    /** Longer each time: after one hour, two, four, and at most 32. */
    fun due(now: Long) = times == 0 || now - at >= (3_600_000L shl minOf(times - 1, 5))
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
    fun remove(id: String) {
        change(id, null)
        seen(id, null)
    }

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
        if (files == null) o.optJSONObject("tried")?.remove(rule) // the folder is looked at as if for the first time
        memory.writeAtomically(o.put("seen", (o.optJSONObject("seen") ?: JSONObject()).put(rule, files?.let(::JSONArray))).toString())
    }

    /** The tries that did not take a file of a watched folder. Null forgets them. */
    fun tried(rule: String, key: String): Tried = synchronized(lock) {
        read(memory).optJSONObject("tried")?.optJSONObject(rule)?.optJSONArray(key)?.let { Tried(it.getInt(0), it.getLong(1)) } ?: Tried()
    }
    fun tried(rule: String, key: String, t: Tried?) = synchronized(lock) {
        val o = read(memory)
        val all = o.optJSONObject("tried") ?: JSONObject()
        val mine = all.optJSONObject(rule) ?: JSONObject()
        mine.put(key, t?.let { JSONArray().put(it.times).put(it.at) })
        memory.writeAtomically(o.put("tried", all.put(rule, mine)).toString())
    }

    /**
     * Whether what Android says about one link is news about the device itself. A device with both kinds of Bluetooth reports each link by itself.
     * The classic link (1, and also 0, where Android does not say) speaks for the device. The low energy one speaks only while no classic link is known
     * to be up, and not right after one. What was written before the phone started ([since]) is not known any more, and what is not known is news,
     * so that it never silences a rule. [listed]: the device is still among the places that sound can go to.
     */
    fun link(address: String, transport: Int, up: Boolean, now: Long, since: Long, listed: Boolean = false): Boolean = synchronized(lock) {
        // Sound still goes to it, so it did not leave, whichever link dropped. Nothing is noted, as if nothing was heard.
        if (!up && listed) return@synchronized false
        val o = read(memory)
        val links = o.optJSONObject("links") ?: JSONObject()
        val was = links.optJSONObject(address) ?: JSONObject()
        fun known(key: String) = was.optLong(key, -1).takeIf { it in since..now }
        val classic = known("classicAt")
        val same = known("toldAt")?.takeIf { was.optBoolean("told") == up } // when this very news was the last one
        val low = transport == BluetoothDevice.TRANSPORT_LE
        val news = when {
            same != null && now - same < AGAIN -> false
            !low -> true
            classic == null -> true
            // Once the classic link was told as gone, the other one going later is the same departure.
            else -> !was.optBoolean("classic") && now - classic >= AGAIN && (up || same == null)
        }
        if (!low) was.put("classic", up).put("classicAt", now)
        if (news) was.put("told", up).put("toldAt", now)
        if (!low || news) memory.writeAtomically(o.put("links", links.put(address, was)).toString())
        news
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
        /** The same news about a device so soon is one thing told twice. */
        private const val AGAIN = 10_000L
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
