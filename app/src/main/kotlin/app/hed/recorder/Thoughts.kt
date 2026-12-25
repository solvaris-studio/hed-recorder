package app.hed.recorder

import android.content.Context
import app.hed.audio.Insight
import app.hed.audio.Said
import app.hed.audio.Transcript
import app.hed.audio.Written
import app.hed.audio.rightToLeft
import app.hed.audio.said
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.text.Ended
import app.hed.text.Gate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException

/**
 * What the computer at home makes of the words: summaries, tasks and answers. Only text goes there.
 * What comes back is text to show. Nothing in it can do anything: a task waits for the owner, and an answer without a place in a recording is not shown.
 */
object Thoughts {
    /** Before the name of a recording that waits for its summary, in the same line as the transcriptions. */
    const val SUM = Ended.SUM
    /** Before the kind of text and the name of the recording it is made from. */
    const val WRITE = Ended.WRITE
    fun writeKey(id: String, kind: Written.Kind) = "$WRITE${kind.name}:$id"
    /** The recording that something in the line of texts is about. */
    fun recording(key: String) = Ended.recording(key)
    /** There was nothing to write from. */
    class Nothing : java.io.IOException("write: nothing")

    /** With fewer words there is nothing to summarize, unless the owner asks. */
    const val ENOUGH = 15

    /** The passage an answer comes from. */
    data class Quote(val recording: String, val speaker: String?, val text: String, val fromMs: Int, val toMs: Int)

    /** [answer] is null while waiting, and empty when it was not found. */
    data class Asked(val question: String, val answer: String? = null, val quotes: List<Quote> = emptyList(), val failed: Int? = null, /** The recordings it may tell about. */ val from: Set<String> = emptySet())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    /** Summarize right after a transcription that was made at home. */
    fun auto(ctx: Context) = prefs(ctx).getBoolean("autoSum", true)
    fun auto(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("autoSum", on).apply()

    fun kind(profile: String) = if (profile in setOf("lecture", "note", "interview", "meeting")) profile else "other"

    private fun who(ctx: Context, t: Transcript, speaker: String?) = speaker?.let { t.names[it] ?: ctx.getString(R.string.speaker, it) }.orEmpty()

    /** What the speakers of [t] are called since then, if the owner gave names while the computer was writing. */
    private fun <T> withNames(ctx: Context, d: app.hed.audio.RecordingDir, t: Transcript, made: T, rename: (T, String, String) -> T): T {
        val now = runCatching { d.readTranscript() }.getOrNull()?.takeIf { it.madeAt == t.madeAt } ?: return made
        val new = now.heirs(t).map { (s, heir) -> who(ctx, t, s) to who(ctx, now, heir) }.filter { (a, b) -> a != b }
        // In two steps, because the new name of one may be the old name of another.
        fun mark(i: Int) = ('\uE000' + i).toString()
        val marked = new.foldIndexed(made) { i, w, (a, _) -> rename(w, a, mark(i)) }
        return new.foldIndexed(marked) { i, w, (_, b) -> rename(w, mark(i), b) }
    }
    private fun date(ms: Long, zone: String) = Instant.ofEpochMilli(ms).atZone(runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault())).toLocalDate().toString()

    /** [kind]: what sort of recording it is, when the owner says so. */
    suspend fun summarize(ctx: Context, gate: Gate, id: String, kind: String?, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val library = Library.get(ctx)
        val d = library.store.dir(id)
        val info = d.readInfo()
        // What the owner cut out of the sound is not in the summary either.
        val whole = d.readTranscript() ?: return
        val t = whole.kept(d.readUser().edits, info.frames, info.meta.profile.spec.rate)
        val lines = t.said()
        if (lines.isEmpty()) return
        // The computer writes in Hebrew or in English, whatever the screen speaks, and a speaker without a name is told to it in the same one.
        val language = if (rightToLeft(lines.take(50).joinToString(" ") { it.text })) "he" else "en"
        val there = ctx.speaking(language)
        val sent = JSONArray(lines.map { JSONArray(listOf(who(there, t, it.speaker), it.text)) })
        val own = kind?.takeIf { it.startsWith(Templates.KIND) }?.let { k -> Templates.all(ctx).find { it.name == k.removePrefix(Templates.KIND) } }
        val request = JSONObject().put("do", "sum").put("kind", kind?.takeIf { own == null && !it.startsWith(Templates.KIND) } ?: kind(info.meta.profile.id)).put("wish", own?.wish).put("date", date(info.meta.startedAt, info.meta.zone))
            .put("language", language).put("lines", sent)
        val answer = gate.think(request, mapOf(id to sent.toString().toByteArray().size), cancelled, progress)
        library.saveInsight(id) { withNames(there, d, whole, Insight.of(answer, lines, "home", System.currentTimeMillis()), Insight::renamed).carry(it) }
    }

    /** An email, a post or lesson notes. Nothing is sent with it but the words. */
    suspend fun write(ctx: Context, gate: Gate, id: String, kind: Written.Kind, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val library = Library.get(ctx)
        val d = library.store.dir(id)
        val info = d.readInfo()
        val whole = d.readTranscript() ?: throw Nothing()
        val t = whole.kept(d.readUser().edits, info.frames, info.meta.profile.spec.rate)
        val lines = t.said()
        if (lines.isEmpty()) throw Nothing()
        val language = if (rightToLeft(lines.take(50).joinToString(" ") { it.text })) "he" else "en"
        val there = ctx.speaking(language)
        val sent = JSONArray(lines.map { JSONArray(listOf(who(there, t, it.speaker), it.text)) })
        val request = JSONObject().put("do", "write").put("what", kind.name.lowercase()).put("kind", kind(info.meta.profile.id)).put("date", date(info.meta.startedAt, info.meta.zone))
            .put("language", language).put("lines", sent)
        val answer = gate.think(request, mapOf(id to sent.toString().toByteArray().size), cancelled, progress)
        val made = Written.of(kind, answer, lines, "home", System.currentTimeMillis()) ?: throw Nothing()
        library.saveWritten(id) { all -> all.filter { it.kind != kind } + withNames(there, d, whole, made, Written::renamed) }
    }

    /** The transcript is not what it was when [w] was written. From the background. */
    fun old(d: app.hed.audio.RecordingDir, w: Written): Boolean = w.source.isNotEmpty() && runCatching {
        val info = d.readInfo()
        d.readTranscript()?.kept(d.readUser().edits, info.frames, info.meta.profile.spec.rate)?.said()?.let(Written::source) != w.source
    }.getOrDefault(false)

    // Questions

    /** What was asked since the app was opened, by recording. Empty: about all of them. */
    val asked = MutableStateFlow<Map<String, List<Asked>>>(emptyMap())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var stopped = false
    private val one = kotlinx.coroutines.sync.Mutex()

    fun stop() {
        stopped = true
    }

    /** [of]: one recording, or empty for the whole library. */
    fun ask(ctx: Context, of: String, question: String, all: List<Recording>) {
        val q = question.trim().take(400)
        if (q.isEmpty() || asked.value[of]?.lastOrNull()?.let { it.answer == null && it.failed == null } == true) return
        asked.update { it + (of to it[of].orEmpty() + Asked(q)) }
        scope.launch {
            one.lock()
            stopped = false
            val done = try {
                answer(ctx.applicationContext, of, q, all) { stopped }
            } catch (_: CancellationException) {
                null
            } catch (e: Exception) {
                val home = News.Why.of(e)
                if (home == null) android.util.Log.w("HED", "ask: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                Asked(q, failed = home?.text ?: R.string.ask_failed)
            } finally {
                one.unlock()
            }?.takeIf { of.isNotEmpty() || !Library.get(ctx).let { l -> it.from.any { id -> runCatching { l.store.dir(id).readUser().locked }.getOrDefault(false) } } }
            asked.update { a -> a + (of to a[of].orEmpty().dropLast(1) + listOfNotNull(done)) }
        }
    }

    fun forget(of: String) = asked.update { it - of }

    /** An answer about all the recordings does not tell what is in one that was locked since. */
    fun hide(ids: Collection<String>) = asked.update { a -> a + ("" to a[""].orEmpty().filter { it.from.none(ids::contains) }) }

    private class Line(val id: String, val speaker: String, val said: Said)

    suspend fun answer(ctx: Context, of: String, question: String, all: List<Recording>, cancelled: () -> Boolean): Asked {
        val gate = Gate(ctx)
        val library = Library.get(ctx)
        val language = if (rightToLeft(question)) "he" else "en"
        val there = ctx.speaking(language)
        suspend fun kept(id: String, only: Set<Int>?): Transcript? {
            val (frames, edits) = library.edits(id) ?: return null
            val t = library.transcript(id) ?: return null
            return (if (only == null) t else t.copy(paragraphs = only.mapNotNull(t.paragraphs::getOrNull))).kept(edits, frames, library.store.dir(id).readInfo().meta.profile.spec.rate)
        }
        suspend fun ask(parts: List<Triple<String, Transcript, String?>>): Asked? {
            val lines = ArrayList<Line>()
            val sent = JSONArray()
            val bytes = LinkedHashMap<String, Int>()
            for ((id, t, heading) in parts) t.said().forEachIndexed { i, s ->
                val l = JSONArray(listOfNotNull(who(there, t, s.speaker), s.text, heading.takeIf { i == 0 }))
                sent.put(l)
                bytes.merge(id, l.toString().toByteArray().size, Int::plus)
                // Shown under the answer, and so in the language of the screen.
                lines += Line(id, who(ctx, t, s.speaker), s)
            }
            if (lines.isEmpty()) return null
            val request = JSONObject().put("do", "ask").put("question", question).put("date", LocalDate.now().toString()).put("language", language).put("lines", sent)
            val a = gate.think(request, bytes, cancelled)
            val quotes = a.getJSONArray("lines").let { n -> (0 until n.length()).mapNotNull { lines.getOrNull(n.getInt(it)) } }.distinct()
                .map { Quote(it.id, it.speaker.ifEmpty { null }, it.said.text, it.said.from, it.said.to) }
            // Without a place in a recording it is not an answer, whatever the computer says.
            if (!a.optBoolean("found") || quotes.isEmpty()) return null
            return Insight.clean(a.getString("answer"), 600).ifEmpty { null }?.let { Asked(question, it, quotes, from = bytes.keys.toSet()) }
        }
        val none = Asked(question, "")
        if (of.isNotEmpty()) return kept(of, null)?.let { ask(listOf(Triple(of, it, null))) } ?: none

        // The computer thinks of words to look for, the phone looks for them, and only the passages that were found are sent.
        val words = gate.think(JSONObject().put("do", "words").put("question", question), emptyMap(), cancelled).getJSONArray("words").let { a -> (0 until a.length()).map(a::getString) }
        val live = all.filter { it.deletedAt == 0L && it.words > 0 }.associateBy { it.id }
        val exact = library.text.passages(words + question.split(' ').filter { it.length > 3 }, 60).filter { it.first in live }
        val alike = Meanings.find(ctx, library, question, live.keys, 8).map { it.recording to it.paragraph }
        // Places with the words and places with the meaning, in turns: each finds what the other misses.
        val places = (0 until maxOf(exact.size, alike.size)).flatMap { listOfNotNull(exact.getOrNull(it), alike.getOrNull(it)) }.distinct()
        val sizes = HashMap<String, List<Int>>()
        suspend fun choose(ranges: List<Pair<String, IntRange>>, most: Int): Map<String, Set<Int>> {
            var room = most
            val chosen = LinkedHashMap<String, MutableSet<Int>>()
            for ((id, range) in ranges) {
                val size = sizes.getOrPut(id) { library.transcript(id)?.paragraphs?.map { it.words.size }.orEmpty() }
                val mine = chosen.getOrPut(id) { sortedSetOf() }
                for (p in range.first.coerceAtLeast(0)..range.last.coerceAtMost(size.size - 1)) {
                    if (p in mine) continue
                    if (size[p] > room) return chosen
                    room -= size[p]
                    mine += p
                }
            }
            return chosen
        }
        // The oldest first, so that the last word on a subject is the last one.
        suspend fun ask(chosen: Map<String, Set<Int>>) = ask(chosen.entries.sortedBy { live.getValue(it.key).startedAt }.mapNotNull { (id, only) ->
            val r = live.getValue(id)
            // The computer has to know what each recording is about, or it answers about one with the words of another.
            val heading = listOfNotNull(ctx.titleOf(r), library.insight(id)?.title?.takeIf { it != ctx.titleOf(r) && it.isNotEmpty() }, Instant.ofEpochMilli(r.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()).joinToString(", ")
            kept(id, only)?.let { Triple(id, it, heading) }
        })
        val first = choose(places.map { (id, p) -> id to p - 1..p + 1 }, ROOM)
        ask(first)?.let { return it }
        // The words can miss the sentence, so before saying that it is not there: wider around the same places, then the whole of those recordings, and all of them when they are few.
        val whole = places.map { it.first }.distinct() + live.values.takeIf { l -> l.sumOf { it.words } <= WIDE }.orEmpty().map { it.id }
        val second = choose(places.map { (id, p) -> id to p - 8..p + 8 } + whole.map { it to 0..Int.MAX_VALUE - 1 }, WIDE)
        return (if (second.values.sumOf { it.size } > first.values.sumOf { it.size }) ask(second) else null) ?: none
    }

    /** Words from all the recordings together that are sent with one question. */
    private const val ROOM = 2200
    private const val WIDE = 3 * ROOM
}
