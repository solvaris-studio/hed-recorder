package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject

/** Milliseconds from the start of the original recording. A [fixed] word came from the owner, and an empty one is a word they took out. */
data class Word(val text: String, val from: Int, val to: Int, val sure: Float = 1f, val fixed: Boolean = false) {
    val endsSentence get() = text.trimEnd('"', '״', '”').lastOrNull() in setOf('.', '?', '!')
}

/** [speaker]: a key, "1" for whoever spoke first, or null when nobody told them apart. [placed]: the owner said who it is. */
data class Paragraph(val words: List<Word>, val speaker: String? = null, val placed: Boolean = false) {
    val from get() = words.first().from
    val to get() = words.last().to
    val text get() = words.filter { it.text.isNotEmpty() }.joinToString(" ") { it.text }
}

/** Somebody spoke from here to there, in milliseconds. */
data class Turn(val from: Int, val to: Int, val speaker: String)

/** What was said, with the time of every word. Kept as transcript.json next to the sound it belongs to. [names]: what the owner calls the speakers. */
data class Transcript(val model: String, val madeAt: Long, val paragraphs: List<Paragraph>, val names: Map<String, String> = emptyMap()) {
    val words get() = paragraphs.sumOf { it.words.size }
    /** In the order they first spoke. */
    val speakers get() = paragraphs.mapNotNull { it.speaker }.distinct()

    /** For whoever reads it: names instead of keys. [other] is what somebody without a name is called. */
    fun named(other: (String) -> String) = copy(paragraphs = paragraphs.map { p -> p.copy(speaker = p.speaker?.let { names[it] ?: other(it) }) }, names = emptyMap())

    /** Two speakers with one name are one person who was heard as two. An empty name takes it away. */
    fun name(speaker: String, name: String): Transcript {
        val n = name.trim()
        if (n.isEmpty()) return copy(names = names - speaker)
        val same = names.entries.firstOrNull { it.value == n && it.key != speaker }?.key ?: return copy(names = names + (speaker to n))
        return copy(paragraphs = paragraphs.map { if (it.speaker == speaker) it.copy(speaker = same) else it }, names = names - speaker)
    }

    /** Who each speaker of [before] is now, by key. Somebody who got the name of another speaker became that speaker. */
    fun heirs(before: Transcript): Map<String, String> = before.speakers.associateWith { s ->
        if (s in speakers) s else before.paragraphs.indices.firstNotNullOfOrNull { i -> if (before.paragraphs[i].speaker == s) paragraphs.getOrNull(i)?.speaker else null } ?: s
    }

    /** One paragraph belongs to somebody else. Null: to a person who was not told apart yet. */
    fun place(paragraph: Int, speaker: String?): Transcript {
        val key = speaker ?: ((speakers.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1).toString()
        return copy(paragraphs = paragraphs.toMutableList().also { it[paragraph] = it[paragraph].copy(speaker = key, placed = true) })
    }

    /** Who is who does not depend on the numbers, which a new transcription gives anew. It is the person who speaks at the same times. */
    private fun people(old: Transcript): Transcript {
        if (old.names.isEmpty() && old.paragraphs.none { it.placed }) return this
        fun together(a: Paragraph, b: Paragraph) = (minOf(a.to, b.to) - maxOf(a.from, b.from)).coerceAtLeast(0)
        val shared = HashMap<Pair<String, String>, Int>() // old and new
        for (a in old.paragraphs) for (b in paragraphs) if (a.speaker != null && b.speaker != null) shared.merge(a.speaker to b.speaker, together(a, b), Int::plus)
        val now = HashMap<String, String>() // old key to new key
        for ((pair, ms) in shared.entries.sortedByDescending { it.value }) if (ms > 0 && pair.first !in now && pair.second !in now.values) now[pair.first] = pair.second
        // Somebody whom this engine did not tell apart keeps a key of their own.
        var free = (speakers + now.values).mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0
        for (k in old.speakers) if (k !in now) now[k] = (++free).toString()
        val placed = paragraphs.map { p ->
            val was = old.paragraphs.maxByOrNull { together(it, p) }?.takeIf { it.placed && together(it, p) * 2 > p.to - p.from } ?: return@map p
            p.copy(speaker = now[was.speaker], placed = true)
        }
        // Without speakers in the new text the old ones still know.
        val told = if (speakers.isNotEmpty()) placed else placed.map { p -> old.paragraphs.maxByOrNull { together(it, p) }?.takeIf { together(it, p) > 0 }?.let { p.copy(speaker = now[it.speaker], placed = it.placed) } ?: p }
        return copy(paragraphs = told, names = old.names.mapKeys { now.getValue(it.key) }.filterKeys { k -> told.any { it.speaker == k } })
    }

    /** Words [first] to [last] of one paragraph become [text]. When the number of words changes, they share the time. */
    fun fix(paragraph: Int, first: Int, last: Int, text: String): Transcript {
        val p = paragraphs[paragraph]
        val old = p.words.subList(first, last + 1)
        val from = old.first().from
        val to = old.last().to
        val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val new = when {
            parts.isEmpty() -> listOf(Word("", from, to, 1f, true))
            parts.size == old.size -> old.mapIndexed { i, w -> Word(parts[i], w.from, w.to, 1f, true) }
            else -> {
                val total = parts.sumOf { it.length + 1 }
                var before = 0
                parts.map { s ->
                    val a = from + ((to - from).toLong() * before / total).toInt()
                    before += s.length + 1
                    Word(s, a, from + ((to - from).toLong() * before / total).toInt(), 1f, true)
                }
            }
        }
        val words = p.words.subList(0, first) + new + p.words.subList(last + 1, p.words.size)
        return copy(paragraphs = paragraphs.toMutableList().also { it[paragraph] = p.copy(words = words) })
    }

    /** Every place where the same words were heard. */
    fun places(of: String): List<Triple<Int, Int, Int>> {
        val wanted = plain(of).split(' ').filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return emptyList()
        val found = mutableListOf<Triple<Int, Int, Int>>()
        paragraphs.forEachIndexed { p, para ->
            val here = para.words.map { plain(it.text).trim() }
            var i = 0
            while (i + wanted.size <= here.size) {
                if (wanted.indices.all { here[i + it] == wanted[it] }) {
                    found += Triple(p, i, i + wanted.size - 1)
                    i += wanted.size
                } else i++
            }
        }
        return found
    }

    /** What the owner corrected in [old] stays corrected, whichever engine made the new text. */
    fun carry(old: Transcript?): Transcript = if (old == null) this else words(old).people(old)

    private fun words(old: Transcript): Transcript {
        val runs = mutableListOf<MutableList<Word>>()
        for (p in old.paragraphs) {
            var open = false
            for (w in p.words) {
                if (w.fixed && open) runs.last() += w else if (w.fixed) runs += mutableListOf(w)
                open = w.fixed
            }
        }
        if (runs.isEmpty()) return this
        val out = paragraphs.map { it.words.toMutableList() }
        for (run in runs) {
            val from = run.first().from
            val to = run.last().to
            // The paragraph that covers most of it, or the last one that begins before it.
            val p = out.indices.maxByOrNull { i -> out[i].let { w -> if (w.isEmpty()) -1 else (minOf(to, w.last().to) - maxOf(from, w.first().from)) } } ?: continue
            for (w in out) w.removeAll { !it.fixed && (it.from + it.to) / 2 in from..to }
            val at = out[p].indexOfFirst { it.from >= from }.let { if (it < 0) out[p].size else it }
            out[p].addAll(at, run)
        }
        return copy(paragraphs = paragraphs.mapIndexed { i, p -> p.copy(words = out[i]) }.filter { it.words.isNotEmpty() })
    }

    /** Without what the owner cut out. The times stay those of the original. */
    fun kept(edits: Edits, frames: Long, rate: Int): Transcript {
        val gone = edits.removed(frames)
        if (gone.isEmpty()) return this
        return copy(paragraphs = paragraphs.map { p -> p.copy(words = p.words.filter { w -> ((w.from + w.to).toLong() * rate / 2000).let { m -> gone.none { m >= it.from && m < it.to } } }) }.filter { it.words.isNotEmpty() })
    }

    /** Words that are not heard are not read either. [instead] stands for as many of them as there are, and does not tell how many. */
    private fun hidden(edits: Edits, frames: Long, rate: Int, instead: String): Transcript {
        val spans = edits.hidden(frames)
        if (spans.isEmpty()) return this
        fun gone(w: Word) = ((w.from + w.to).toLong() * rate / 2000).let { m -> spans.any { m >= it.from && m < it.to } } // a little around what was chosen is hidden too, and the next word is not
        return copy(paragraphs = paragraphs.map { p ->
            val out = ArrayList<Word>()
            var open = false
            for (w in p.words) {
                if (!gone(w)) out += w else if (open) out[out.size - 1] = out.last().copy(to = w.to) else out += Word(instead, w.from, w.to)
                open = gone(w)
            }
            // Whose words they were is a part of what is hidden.
            p.copy(words = out, speaker = p.speaker.takeIf { p.words.any { !gone(it) } })
        })
    }

    /** Only what is left after the owner's edits, with times in the edited sound. */
    fun edited(edits: Edits, frames: Long, rate: Int, instead: String = "[…]"): Transcript {
        val said = paragraphs.map { p -> p.copy(words = p.words.filter { it.text.isNotEmpty() }) }.filter { it.words.isNotEmpty() }
            .let { copy(paragraphs = it).hidden(edits, frames, rate, instead).paragraphs }
        if (edits.removed(frames).isEmpty()) return copy(paragraphs = said)
        fun place(ms: Int) = edits.place(ms.toLong() * rate / 1000, frames)?.let { (it * 1000 / rate).toInt() }
        return copy(paragraphs = said.mapNotNull { p ->
            p.copy(words = p.words.mapNotNull { w ->
                val middle = place((w.from + w.to) / 2) ?: return@mapNotNull null // cut out, at least most of it
                val from = place(w.from) ?: middle
                w.copy(from = from, to = maxOf(from, place(w.to) ?: middle))
            }).takeIf { it.words.isNotEmpty() }
        })
    }

    fun toJson(): JSONObject = JSONObject().put("v", 1).put("model", model).put("madeAt", madeAt).put("names", JSONObject(names)).put("paragraphs", JSONArray(paragraphs.map { p ->
        JSONObject().put("speaker", p.speaker).also { if (p.placed) it.put("placed", true) }.put("words", JSONArray(p.words.map { it.text })).put("times", JSONArray(p.words.flatMap { listOf(it.from, it.to) }))
            .put("sure", JSONArray(p.words.map { (it.sure * 100).toInt() })).put("fixed", JSONArray(p.words.indices.filter { p.words[it].fixed }))
    }))

    companion object {
        fun parse(s: String): Transcript {
            val o = JSONObject(s)
            val a = o.getJSONArray("paragraphs")
            return Transcript(o.getString("model"), o.getLong("madeAt"), (0 until a.length()).map { i ->
                val p = a.getJSONObject(i)
                val words = p.getJSONArray("words")
                val times = p.getJSONArray("times")
                val sure = p.getJSONArray("sure")
                val fixed = p.getJSONArray("fixed").let { f -> (0 until f.length()).mapTo(HashSet()) { f.getInt(it) } }
                Paragraph((0 until words.length()).map { Word(words.getString(it), times.getInt(2 * it), times.getInt(2 * it + 1), sure.getInt(it) / 100f, it in fixed) }, if (p.isNull("speaker")) null else p.getString("speaker"), p.optBoolean("placed"))
            }.filter { it.words.isNotEmpty() }, o.optJSONObject("names")?.let { n -> n.keys().asSequence().associateWith(n::getString) }.orEmpty())
        }

        /** Who said each word. The words and the turns were found apart, so a change that falls one word away from the end of a sentence moves there. */
        private fun who(words: List<Word>, turns: List<Turn>): List<String?> {
            if (turns.distinctBy { it.speaker }.size < 2) return words.map { null } // one person needs no name
            val who = words.map { w ->
                turns.maxByOrNull { t -> minOf(w.to, t.to) - maxOf(w.from, t.from) }!!.speaker // when nobody overlaps, the nearest
            }.toMutableList()
            for (i in 1 until who.size) {
                if (who[i] == who[i - 1] || words[i - 1].endsSentence) continue
                if (words[i].endsSentence && who.getOrNull(i + 1) == who[i]) who[i] = who[i - 1]
                else if (i >= 2 && words[i - 2].endsSentence && who[i - 2] == who[i - 1]) who[i - 1] = who[i]
            }
            return who
        }

        /** [speech] is where somebody spoke, in milliseconds. It tells how long each word really was, and where a pause is. [turns]: who spoke when, if that is known. */
        fun of(model: String, madeAt: Long, words: List<Word>, speech: List<IntRange>, turns: List<Turn> = emptyList()): Transcript {
            var s = 0
            val real = words.map { w ->
                while (s < speech.size - 1 && speech[s].last <= w.from) s++
                val end = speech.getOrNull(s)?.last ?: w.to
                if (end > w.from) w.copy(to = minOf(w.to, end)) else w
            }
            val who = who(real, turns)
            val paragraphs = mutableListOf<Paragraph>()
            var open = mutableListOf<Word>()
            real.forEachIndexed { i, w ->
                open += w
                val next = real.getOrNull(i + 1)
                val pause = if (next == null) Int.MAX_VALUE else next.from - w.to
                if (pause >= 1500 || who[i] != who.getOrNull(i + 1) || w.endsSentence && (pause >= 700 && open.size >= 12 || open.size >= 45) || open.size >= 110) {
                    paragraphs += Paragraph(open, who[i])
                    open = mutableListOf()
                }
            }
            return Transcript(model, madeAt, paragraphs)
        }

        /** An engine that lost its way says the same thing again and again. Three times is still a person. */
        fun withoutLoops(words: List<Word>): List<Word> {
            val out = ArrayList<Word>()
            for (w in words) {
                out += w
                for (n in 1..8) {
                    val times = if (n == 1) 5 else 4
                    if (out.size < n * times) continue
                    val same = (1 until times).all { k -> (0 until n).all { plain(out[out.size - 1 - it].text) == plain(out[out.size - 1 - it - k * n].text) } }
                    if (same) { repeat(n) { out.removeAt(out.size - 1) }; break }
                }
            }
            return out
        }
    }
}

/**
 * Whether a paragraph runs from right to left. Not by its first letter, as usual: a Hebrew sentence often begins with an English name,
 * and most of its letters may be in English terms. The small words between them tell.
 */
fun rightToLeft(s: String): Boolean {
    var right = 0
    var all = 0
    for (w in s.split(' ', '\n')) {
        val first = w.firstOrNull { it.isLetter() } ?: continue
        all++
        if (first in '\u05D0'..'\u05F2' || first in '\u0620'..'\u06FF') right++
    }
    return right * 3 >= all
}

/** For comparing and searching: lower case, no vowel points, and nothing but letters, digits and single spaces, one at each end. */
fun plain(s: String): String {
    val b = StringBuilder(s.length + 2).append(' ')
    for (c in s) when {
        c in '\u0591'..'\u05C7' && c != '\u05BE' && c != '\u05C0' && c != '\u05C3' -> {}
        c == '"' || c == '\'' || c == '״' || c == '׳' || c == '’' || c == '”' || c == '“' -> {} // ארה״ב and ארהב are the same word
        c.isLetterOrDigit() -> b.append(c.lowercaseChar())
        b.last() != ' ' -> b.append(' ')
    }
    if (b.last() != ' ') b.append(' ')
    return b.toString()
}

/** A name or a term the owner taught, and the ways it was heard wrong. */
data class Term(val term: String, val wrong: List<String> = emptyList()) {
    companion object {
        private const val PREFIXES = "ושהבלכמ"

        fun parse(s: String): List<Term> = JSONArray(s).let { a ->
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Term(o.getString("term"), o.getJSONArray("wrong").let { w -> (0 until w.length()).map(w::getString) }) } }
        }

        fun toJson(l: List<Term>): String = JSONArray(l.map { JSONObject().put("term", it.term).put("wrong", JSONArray(it.wrong)) }).toString()

        /** "קרני" that was heard as "קרן" is corrected also in "וקרן", and keeps its comma. */
        fun apply(terms: List<Term>, words: List<Word>): List<Word> {
            val rules = terms.flatMap { t -> t.wrong.map { plain(it).trim().split(' ') to t.term } }.filter { it.first[0].isNotEmpty() }.sortedByDescending { it.first.size }
            if (rules.isEmpty()) return words
            val heard = words.map { plain(it.text).trim() }
            val out = ArrayList<Word>()
            var i = 0
            next@ while (i < words.size) {
                for ((wrong, term) in rules) {
                    if (i + wrong.size > words.size || (i until i + wrong.size).any { words[it].fixed }) continue
                    if ((1 until wrong.size).any { heard[i + it] != wrong[it] }) continue
                    val prefix = heard[i].removeSuffix(wrong[0])
                    if (heard[i] != prefix + wrong[0] || prefix.length > 2 || prefix.any { it !in PREFIXES } || prefix.isNotEmpty() && wrong[0].length < 3) continue
                    val before = words[i].text.takeWhile { !it.isLetterOrDigit() }
                    val after = words[i + wrong.size - 1].text.takeLastWhile { !it.isLetterOrDigit() }
                    out += Word(before + prefix + term + after, words[i].from, words[i + wrong.size - 1].to, 1f)
                    i += wrong.size
                    continue@next
                }
                out += words[i++]
            }
            return out
        }
    }
}
