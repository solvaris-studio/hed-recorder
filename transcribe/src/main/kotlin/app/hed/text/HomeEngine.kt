package app.hed.text

import android.content.Context
import android.util.Log
import app.hed.audio.AudioSpec
import app.hed.audio.Container
import app.hed.audio.Edits
import app.hed.audio.Input
import app.hed.audio.Profile
import app.hed.audio.Render
import app.hed.audio.Term
import app.hed.audio.Transcript
import app.hed.audio.Turn
import app.hed.audio.Word
import app.hed.audio.countFrames
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * The graphics card of the computer at home. [what] is written down as the thing that was sent.
 * [voices] gets what each speaker sounds like, as numbers. Null, and the computer is not asked for them.
 */
class HomeEngine(private val ctx: Context, private val gate: Gate, private val voices: (() -> ((Map<String, FloatArray>) -> Unit)?) = { null }, private val what: () -> String) : Engine {
    override var name = "home"
        private set
    override val begins = 0.2f

    /** No draft: an hour takes a few minutes, and if the connection breaks it is quicker to begin again. */
    override fun transcribe(sound: File, terms: List<Term>, draft: File?, cancelled: () -> Boolean, progress: (Float) -> Unit): Transcript {
        val began = System.currentTimeMillis()
        name = gate.hello().model // whether it is there at all, before any work is done for it
        val small = File(File(ctx.cacheDir, "text").apply { mkdirs() }, "send.ogg")
        try {
            val send = if (sound.extension in LARGE) small.also { shrink(sound, it, cancelled) { p -> progress(p * 0.1f) } } else sound
            val words = ArrayList<Word>()
            val speech = ArrayList<IntRange>()
            val turns = ArrayList<Turn>()
            val keep = voices()
            var whole = false
            gate.transcribe(what(), send, PhoneEngine.hint(terms), keep != null, cancelled, { progress(0.1f + it * 0.1f) }) { o ->
                o.optJSONArray("speech")?.let { s -> for (i in 0 until s.length()) s.getJSONArray(i).let { speech += it.getInt(0)..it.getInt(1) } }
                o.optJSONArray("words")?.let { read(it, words) }
                o.optJSONArray("turns")?.let { s -> for (i in 0 until s.length()) s.getJSONArray(i).let { turns += Turn(it.getInt(0), it.getInt(1), (it.getInt(2) + 1).toString()) } }
                if (keep != null) o.optJSONArray("voices")?.let { v ->
                    keep((0 until v.length()).associate { i -> (i + 1).toString() to v.getJSONArray(i).let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } } })
                }
                if (o.has("done")) progress(begins + (1 - begins) * o.getDouble("done").toFloat())
                if (o.has("error")) throw IOException("home: ${o.getString("error").take(40)}")
                if (o.optBoolean("end")) whole = true
            }
            if (!whole) throw Gate.Away()
            Log.i("HED", "transcribed at home, ${app.hed.audio.Closed.size(send) / 1024} KB, ${(System.currentTimeMillis() - began) / 1000} s")
            return Transcript.of(name, System.currentTimeMillis(), Term.apply(terms, Transcript.withoutLoops(words)), speech, turns)
        } finally {
            small.delete()
        }
    }

    /** Raw sound is ten times larger than it has to be. One channel of Opus loses nothing that the model hears. */
    private fun shrink(sound: File, out: File, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val profile = Profile(Profile.EDITED, AudioSpec(48_000, 1), Container.OGG, 32_000, Input.MIC)
        val frames = countFrames(sound)
        if (out.absoluteFile.parentFile!!.usableSpace < profile.finishedBytes(frames) * 6 + (200L shl 20)) throw Model.NoSpace()
        Render.run(listOf(Render.Part(sound, frames, Edits())), profile, out, cancelled = cancelled, progress = progress)
    }

    companion object {
        private val LARGE = setOf("wav", "flac")

        /** The times only go forward, whatever arrives. */
        internal fun read(from: JSONArray, to: MutableList<Word>) {
            for (i in 0 until from.length()) {
                val w = from.getJSONArray(i)
                val text = w.getString(0).trim()
                if (text.isEmpty()) continue
                val start = maxOf(w.getInt(1), to.lastOrNull()?.from ?: 0)
                to += Word(text, start, maxOf(w.getInt(2), start), w.getDouble(3).toFloat().coerceIn(0f, 1f))
            }
        }
    }
}
