package app.hed.text

import android.content.Context
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.Transcript
import app.hed.audio.save
import app.hed.audio.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

/**
 * Remembers what the people the owner named sound like, as 256 numbers each. Off until the owner turns it on.
 * It stays in this app on this phone: not in the copies and not in exports. It goes into a backup only if the owner asked for that apart. Turning it off deletes all of it here.
 */
class Voices(private val ctx: Context) {
    data class Guess(val speaker: String, val name: String)

    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val known = File(ctx.filesDir, "voices.json")
    val on get() = prefs.getBoolean("voices", false)

    fun turn(on: Boolean, store: Store) = synchronized(lock) {
        prefs.edit().putBoolean("voices", on).apply()
        if (!on) {
            known.delete()
            store.all().forEach { file(it).delete() }
        }
    }

    private fun file(d: RecordingDir) = File(d.dir, "voices.json")
    private fun read(f: File) = runCatching { JSONObject(app.hed.audio.Closed.text(f)) }.getOrNull()

    /** How each speaker of one recording sounded. */
    fun heard(d: RecordingDir, voices: Map<String, FloatArray>) = synchronized(lock) {
        if (on && d.isFinished) file(d).save(JSONObject().put("voices", JSONObject(voices.mapValues { JSONArray(it.value.map(Float::toDouble)) })).put("no", JSONArray()).toString())
    }

    /** The owner said who it is, or that it is not who they said [before]. The more recordings, the closer the average is to the person. */
    fun learn(d: RecordingDir, speaker: String, before: String?, name: String) = synchronized(lock) {
        // Who speaks in a locked recording is not written where everybody can read it.
        if (!on || d.readUser().locked) return@synchronized
        known.writeAtomically(learned(read(known) ?: JSONObject(), d.id, before, name, read(file(d))?.getJSONObject("voices")?.optJSONArray(speaker)).toString())
    }

    /** What the app did not get to when it was closed in the middle of erasing or locking. */
    fun tidy(store: Store) = synchronized(lock) {
        val all = read(known) ?: return@synchronized
        val gone = store.erased
        val ids = all.keys().asSequence().flatMapTo(HashSet()) { all.getJSONObject(it).keys().asSequence() }
        val drop = ids.filter { id -> store.dir(id).let { d -> if (d.isFinished) runCatching { d.readUser().locked }.getOrDefault(false) else id in gone } }
        if (drop.isNotEmpty()) forget(drop)
    }

    /** These were locked, or erased. */
    fun forget(ids: Collection<String>) = synchronized(lock) {
        val all = read(known) ?: return@synchronized
        for (n in all.keys().asSequence().toList()) all.getJSONObject(n).let { o -> ids.forEach(o::remove); if (o.length() == 0) all.remove(n) }
        known.writeAtomically(all.toString())
    }

    /** Somebody without a name who sounds like somebody with one. One question at a time, and never the same one again. */
    fun guess(d: RecordingDir, t: Transcript): Guess? = synchronized(lock) {
        if (!on) return null
        val here = read(file(d)) ?: return null
        val people = read(known)?.let { all -> all.keys().asSequence().associateWith { n -> all.getJSONObject(n).let { o -> average(o.keys().asSequence().map { floats(o.getJSONArray(it)) }.toList()) } } } ?: return null
        val no = here.getJSONArray("no").let { a -> (0 until a.length()).map(a::getString) }
        val voices = here.getJSONObject("voices")
        for (s in t.speakers) {
            if (s in t.names) continue
            val v = voices.optJSONArray(s)?.let(::floats) ?: continue
            val (name, far) = people.filterKeys { it !in t.names.values && "$s $it" !in no }.mapValues { apart(v, it.value) }.minByOrNull { it.value } ?: continue
            if (far < CLOSE) return Guess(s, name)
        }
        null
    }

    fun refuse(d: RecordingDir, g: Guess) = synchronized(lock) {
        read(file(d))?.let { o -> file(d).save(o.put("no", o.getJSONArray("no").put("${g.speaker} ${g.name}")).toString()) }
    }

    private fun floats(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }

    companion object {
        private val lock = Any()
        /** The distance between two people in one recording is above 0.7045. Between two recordings the room changes too, so this is asked and never assumed. */
        const val CLOSE = 0.7f

        /** By recording, so naming somebody twice counts once, and a name that was corrected leaves nothing behind. */
        internal fun learned(all: JSONObject, id: String, before: String?, name: String, voice: JSONArray?): JSONObject {
            if (before != null && before != name) all.optJSONObject(before)?.let { it.remove(id); if (it.length() == 0) all.remove(before) }
            if (name.isNotBlank() && voice != null) all.put(name, (all.optJSONObject(name) ?: JSONObject()).put(id, voice))
            return all
        }

        internal fun average(all: List<FloatArray>): FloatArray = FloatArray(all[0].size) { i -> all.sumOf { it[i].toDouble() }.toFloat() / all.size }
        internal fun apart(a: FloatArray, b: FloatArray): Float {
            fun unit(v: FloatArray): FloatArray = sqrt(v.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f).let { n -> FloatArray(v.size) { v[it] / n } }
            val x = unit(a)
            val y = unit(b)
            return sqrt(x.indices.sumOf { ((x[it] - y[it]) * (x[it] - y[it])).toDouble() }).toFloat()
        }
    }
}
