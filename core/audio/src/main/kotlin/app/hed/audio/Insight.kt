package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject

/** One thing the computer wrote about a recording. [at] is where it was said, in milliseconds of the original. Without a place there is no claim. */
data class Claim(val text: String, val at: List<Int>) {
    init {
        require(at.isNotEmpty() && text.isNotBlank()) { "a claim without a place" }
    }
}

/** Something to do. It is only a suggestion until the owner says otherwise. [due]: a day, 2026-12-31, or null. [sure]: a second look at the words agreed. */
data class Task(val claim: Claim, val who: String?, val due: String?, val sure: Boolean, val state: State = State.SUGGESTED) {
    enum class State { SUGGESTED, ACCEPTED, DONE, REJECTED }
}

/** Made from the transcript by the computer at home. Kept as insight.json next to the sound. */
data class Insight(
    val model: String, val madeAt: Long, val title: String, /** The whole recording in one sentence. */ val gist: Claim?,
    val points: List<Claim>, val decisions: List<Claim>, val tasks: List<Task>, val chapters: List<Claim>, val topics: List<String>,
) {
    /** What the owner decided about a task stays, when the new text has the same one. What they accepted stays even when it has not. */
    fun carry(old: Insight?): Insight {
        if (old == null) return this
        val left = old.tasks.filter { it.state != Task.State.SUGGESTED }.toMutableList()
        val new = tasks.map { t ->
            val same = left.filter { alike(it.claim, t.claim) }.maxByOrNull { near(it.claim.text, t.claim.text) } ?: return@map t
            left -= same
            if (same.state == Task.State.REJECTED) t.copy(state = same.state) else same
        }
        return copy(tasks = (new + left.filter { it.state != Task.State.REJECTED }).sortedBy { it.claim.at.first() })
    }

    /** By the text and the place, because the numbers change when the recording is summarized again. */
    fun mark(task: Task, state: Task.State): Insight {
        val i = tasks.indexOfFirst { it.claim == task.claim }
        return if (i < 0) this else copy(tasks = tasks.toMutableList().also { it[i] = it[i].copy(state = state) })
    }

    /** Somebody got a name after this was written. "Speaker 1" becomes the name, and "Speaker 12" does not. */
    fun renamed(before: String, name: String): Insight {
        fun s(t: String) = rename(t, before, name)
        fun c(l: List<Claim>) = l.map { it.copy(text = s(it.text)) }
        return copy(title = s(title), gist = gist?.let { it.copy(text = s(it.text)) }, points = c(points), decisions = c(decisions), chapters = c(chapters), topics = topics.map(::s), tasks = tasks.map { it.copy(claim = it.claim.copy(text = s(it.claim.text)), who = it.who?.let(::s)) })
    }

    fun toJson(): JSONObject = JSONObject().put("v", 1).put("model", model).put("madeAt", madeAt).put("title", title).put("gist", gist?.let(::claim))
        .put("points", claims(points)).put("decisions", claims(decisions)).put("chapters", claims(chapters)).put("topics", JSONArray(topics))
        .put("tasks", JSONArray(tasks.map { claim(it.claim).put("who", it.who).put("due", it.due).put("sure", it.sure).put("state", it.state.name.lowercase()) }))

    companion object {
        private fun claim(c: Claim) = JSONObject().put("text", c.text).put("at", JSONArray(c.at))
        private fun claims(l: List<Claim>) = JSONArray(l.map(::claim))
        private fun alike(a: Claim, b: Claim) = a.at.any { x -> b.at.any { kotlin.math.abs(x - it) < 20_000 } } && near(a.text, b.text) >= 0.4

        /** How many of the words two sentences share. */
        private fun near(a: String, b: String): Double {
            val x = plain(a).trim().split(' ').toSet()
            val y = plain(b).trim().split(' ').toSet()
            return (x intersect y).size.toDouble() / minOf(x.size, y.size)
        }

        private fun <T> JSONArray?.all(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { i -> runCatching { read(getJSONObject(i)) }.getOrNull() }
        private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k).trim().ifEmpty { null }
        private fun read(o: JSONObject) = o.getJSONArray("at").let { a -> Claim(o.getString("text"), (0 until a.length()).map(a::getInt)) }

        fun parse(s: String): Insight {
            val o = JSONObject(s)
            val topics = o.optJSONArray("topics") ?: JSONArray()
            return Insight(
                o.getString("model"), o.getLong("madeAt"), o.getString("title"), o.optJSONObject("gist")?.let { runCatching { read(it) }.getOrNull() }, o.optJSONArray("points").all(::read), o.optJSONArray("decisions").all(::read),
                o.optJSONArray("tasks").all { t -> Task(read(t), t.text("who"), t.text("due"), t.optBoolean("sure", true), Task.State.valueOf(t.getString("state").uppercase())) },
                o.optJSONArray("chapters").all(::read), (0 until topics.length()).map(topics::getString),
            )
        }

        /**
         * What the computer answered about [lines]. It names lines, and here they become places in the sound.
         * Whatever names no line that was sent is dropped, whoever answered.
         */
        fun of(answer: JSONObject, lines: List<Said>, model: String, madeAt: Long): Insight {
            fun claim(o: JSONObject): Claim = Claim(clean(o.getString("text"), 400), places(o.getJSONArray("lines"), lines))
            return Insight(
                model, madeAt, clean(answer.getString("title"), 80),
                runCatching { Claim(clean(answer.getString("gist"), 300), places(answer.getJSONArray("gistLines"), lines)) }.getOrNull(),
                answer.optJSONArray("points").all(::claim).sortedBy { it.at.first() }, answer.optJSONArray("decisions").all(::claim).sortedBy { it.at.first() },
                answer.optJSONArray("tasks").all { t ->
                    Task(claim(t), t.text("who")?.let { clean(it, 40) }, t.text("due")?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }, t.optBoolean("sure"))
                }.sortedBy { it.claim.at.first() },
                answer.optJSONArray("chapters").all { c -> Claim(clean(c.getString("title"), 80), listOf(lines[c.getInt("line")].from)) }.distinctBy { it.at },
                answer.optJSONArray("topics")?.let { a -> (0 until a.length()).map { clean(a.getString(it), 40) } }.orEmpty().filter { it.isNotEmpty() }.distinct(),
            )
        }

        fun places(numbers: JSONArray, lines: List<Said>): List<Int> = (0 until numbers.length()).mapNotNull { lines.getOrNull(numbers.getInt(it))?.from }.distinct().sorted()

        /** One line, without signs that could turn the direction of the screen around. */
        fun clean(s: String, most: Int) = s.replace(Regex("[\\p{Cntrl}\\p{Cf}\\s]+"), " ").trim().take(most)
    }
}

/** One sentence as it is sent to be read. [speaker] is the key from the transcript. */
data class Said(val speaker: String?, val text: String, val from: Int, val to: Int)

/** Sentences, or parts of about thirty words where nobody made a stop. Short ones of the same person go together, because every line costs. */
fun Transcript.said(): List<Said> {
    val out = ArrayList<Said>()
    for (p in paragraphs) {
        var open = ArrayList<Word>()
        fun close() {
            if (open.isNotEmpty()) out += Said(p.speaker, open.joinToString(" ") { it.text }, open.first().from, open.last().to)
            open = ArrayList()
        }
        for (w in p.words) {
            if (w.text.isEmpty()) continue
            open += w
            if (w.endsSentence && open.size >= 5 || open.size >= 30) close()
        }
        close()
    }
    return out
}

/** Hebrew puts "to", "and" or "from" in front of a name without a space, and they stay. The end of a longer word is not the name. */
internal fun rename(text: String, before: String, name: String) =
    Regex("(?<![\\p{L}\\d])([ובהלמשכ]{0,3})" + Regex.escape(before) + "(?![\\p{L}\\d])").replace(text) { it.groupValues[1] + name }
