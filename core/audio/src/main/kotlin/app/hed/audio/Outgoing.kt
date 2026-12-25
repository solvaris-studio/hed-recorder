package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/**
 * One recording as it may leave the phone, from [Making.outgoing]. With nothing hidden the sound goes as it is, with everything that was made of it,
 * and also the parts that were cut. Hidden parts never go: then the sound is made anew with a tone in their place, without the summary and the written texts.
 * [fits] says whether there is room for so many bytes. [render] makes the sound with only those edits, hands it over, and removes it.
 */
class Outgoing internal constructor(
    private val s: Snapshot, val name: String, val fileName: String, private val instead: String, private val fits: (Long) -> Boolean,
    private val render: (Edits, () -> Boolean, (Float) -> Unit, (File, Render.Made) -> Unit) -> Unit,
) {
    /** Of the recording on the phone. What is sent has another one when it was made anew. */
    val id = s.d.id
    val container = s.info.meta.profile.container
    /** What was cut is inside the file all the same. */
    val cut = s.user.edits.removed(s.info.frames).isNotEmpty()
    val hidden = !s.hides.isEmpty
    private val made = FileChoice(container).of(s.info.meta.profile.spec)
    private val asItIs by lazy { s.describe(instead).toString().toByteArray() }

    /** How many bytes [write] writes. Null when that is known only once the sound was made. */
    val size: Long? get() = if (hidden) null else Embedded.size(asItIs, s.peaks, s.sound.length(), container)

    /** Whether there is room to make it. */
    val hasRoom: Boolean get() = !hidden || fits(made.finishedBytes((s.info.seconds + 1) * made.spec.rate) * 2)

    /** It was locked, thrown away or edited since. Nothing of it was written. */
    class Changed : IOException("changed")

    /** [cancelled] also stops the making of the sound. [out] stays open. */
    fun write(out: OutputStream, cancelled: () -> Boolean, progress: (Float) -> Unit = {}) {
        if (!hidden) {
            val json = asItIs
            val all = size!!
            var sent = 0L
            still()
            Embedded.write(json, s.peaks, s.sound, container, Stopping(out, cancelled) { sent += it; progress(sent.toFloat() / all) })
        } else render(s.hides, cancelled, progress) { file, sound ->
            val profile = made.copy(id = s.info.meta.profile.id, input = s.info.meta.profile.input)
            val info = Info(s.info.meta.copy(profile = profile), "audio.${container.extension}", sound.frames, sha256(file), file.length(), s.info.recovered, emptyList())
            val json = s.describe(instead, info).toString().toByteArray()
            still()
            Embedded.write(json, sound.peaks, file, container, Stopping(out, cancelled))
        }
    }

    /** Looked at once more, just before the first byte. Only the listening position may have moved. */
    private fun still() {
        val now = runCatching { s.d.readUser() }.getOrNull()
        if (s.d.isShut || !s.sound.isFile || now?.copy(positionMs = 0) != s.user.copy(positionMs = 0)) throw Changed()
    }

    private class Stopping(private val out: OutputStream, private val cancelled: () -> Boolean, private val wrote: (Int) -> Unit = {}) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (cancelled()) throw CancellationException()
            out.write(b, off, len)
            wrote(len)
        }
        override fun flush() = out.flush()
    }
}

/** What is read of a recording that is about to leave, once: what is checked, what is told and what is sent all come from this. */
internal class Snapshot private constructor(val d: RecordingDir, val info: Info, val user: UserMeta, private val spans: JSONArray) {
    val sound = File(d.dir, info.file)
    val hides = Edits(user.edits.ops.filter { it.type == Op.Type.HIDE })
    // A damaged text is left out, and never keeps the sound from going.
    private val transcript by lazy { runCatching { d.readTranscript() }.getOrNull() }
    private val insight by lazy { runCatching { d.readInsight() }.getOrNull() }
    private val written by lazy { runCatching { d.readWritten() }.getOrDefault(emptyList()) }
    val peaks by lazy { runCatching { d.readPeaks() }.getOrDefault(ByteArray(0)) }

    /** What it is called for others. Never by what was said in it. */
    fun name(kind: String) = user.title ?: info.meta.title ?: kind

    /**
     * The description that leaves, built anew from what was read. Nothing is copied over, because the files also keep what the owner replaced or deleted.
     * [sent] is the sound it goes with, another one than [info] when something is hidden.
     */
    fun describe(instead: String, sent: Info = info): JSONObject {
        val anew = !hides.isEmpty
        val was = info.meta.profile.spec.rate
        val now = sent.meta.profile.spec.rate
        // Places are in samples, and stay at the same time also when there are more or fewer of them in a second.
        fun at(frame: Long) = if (now == was) frame else frame.coerceIn(0, info.frames) * now / was
        val gone = hides.hidden(info.frames)
        val markers = (user.markers ?: info.markers).filter { m -> gone.none { m.frame >= it.from && m.frame < it.to } }.map { it.copy(frame = at(it.frame)) }
        val edits = Edits(user.edits.without(Op.Type.HIDE).ops.map { it.copy(from = at(it.from), to = at(it.to)) })
        val mine = UserMeta(user.title ?: info.meta.title, user.folder, user.tags, user.favorite, markers = markers, edits = edits)
        val o = recording(sent.copy(meta = sent.meta.copy(title = null), markers = emptyList()), spans(spans, ::at))
            .put("id", if (anew) madeId(d.id, info.sha256, user.edits) else d.id)
            .put("user", mine.toJson())
        transcript?.let { t ->
            val told = if (!anew) t else t.edited(hides, info.frames, was, instead).let { e -> e.copy(names = e.names.filterKeys { it in e.speakers }) }
            o.put("transcript", told.toJson())
        }
        // What was written about all of it may tell what is hidden, and nobody can say where.
        if (!anew) {
            // Without the tasks that were refused, which no screen shows and no other way out sends.
            insight?.let { i -> o.put("insight", i.copy(tasks = i.tasks.filter { it.state != Task.State.REJECTED }).toJson()) }
            if (written.isNotEmpty()) o.put("written", Written.toJson(written))
        }
        return o
    }

    companion object {
        /** Null when it may not leave the phone: not whole, its sound not here, locked, or in the trash. An unlocked session changes nothing here. */
        fun of(d: RecordingDir): Snapshot? = runCatching {
            // The mark of a locked one is written before anything of it is closed.
            if (!d.isFinished || d.isShut) return null
            val user = d.readUser()
            if (!user.isOpen || user.shut != null) return null
            val done = JSONObject(d.done.readText())
            if (done.has("closed")) return null
            val s = Snapshot(d, Info.parse(done.toString()), user, done.optJSONArray("spans") ?: JSONArray())
            s.takeIf { RecordingDir.SOUND.matches(s.info.file) && s.sound.isFile && !Closed.isClosed(s.sound) }
        }.getOrNull()
    }
}

/** The recording's own part of a description, from parsed values only. */
internal fun recording(info: Info, spans: JSONArray): JSONObject = info.meta.toJson()
    .put("file", info.file).put("frames", info.frames).put("sha256", info.sha256).put("bytes", info.bytes).put("recovered", info.recovered)
    .put("markers", JSONArray(info.markers.map { JSONObject().put("frame", it.frame).put("text", it.text) }))
    .put("spans", spans)

/** What the recorder saw happen: a kind, a place and a time. [at] says where that place is in the sound that goes with it. */
internal fun spans(a: JSONArray?, at: (Long) -> Long = { it }): JSONArray = JSONArray(
    (0 until (a?.length() ?: 0)).mapNotNull { i ->
        runCatching { a!!.getJSONObject(i).let { JSONObject().put("e", it.getString("e")).put("frame", at(it.getLong("frame"))).put("t", it.getLong("t")) } }.getOrNull()
    },
)

/**
 * The id of one whose sound was made anew: never that of the original, and the same for the same edits, so that taking it in twice is noticed.
 * Not from the new sound, which may carry the time it was made. The number is at least 1000, which the recorder never gets to.
 */
internal fun madeId(id: String, sha256: String, edits: Edits): String {
    val of = sha256 + edits.ops.joinToString("") { ";${it.type.name},${it.from},${it.to},${it.value}" }
    val n = MessageDigest.getInstance("SHA-256").digest(of.toByteArray()).take(4).fold(0L) { n, b -> n * 256 + (b.toInt() and 0xFF) }
    return "${id.take(15)}-${1000 + n}"
}
