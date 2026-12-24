package app.hed.recorder

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.hed.audio.Closed
import app.hed.audio.Edits
import app.hed.audio.Marker
import app.hed.audio.Op
import app.hed.audio.Span
import app.hed.audio.Task
import app.hed.audio.Transcript
import app.hed.audio.UserMeta
import app.hed.audio.fileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.text.Pairing
import app.hed.text.Terms
import app.hed.text.Voices
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An open question to the owner. */
sealed interface Ask {
    data class Rename(val r: Recording) : Ask
    data class Folder(val of: List<Recording>) : Ask
    data class Tags(val of: List<Recording>) : Ask
    data class Details(val r: Recording) : Ask
    data class Erase(val ids: List<String>) : Ask
    data object Copies : Ask
    data class Export(val of: List<Recording>) : Ask
    data class ExportText(val of: List<Recording>) : Ask
    /** The speech model, the dictionary and when to transcribe. */
    data object Speech : Ask
    data object Dictionary : Ask
    data object Licenses : Ask
    /** Whether to trust the computer whose code was scanned. */
    data class Pair(val with: Pairing) : Ask
    /** What left the phone, and where to. */
    data object Sent : Ask
    data object Back : Ask
    data object Backup : Ask
    data class Lock(val of: List<Recording>) : Ask
    /** The code that opens locked recordings when the phone cannot. [then]: what is locked once there is one. [old]: only shown again. */
    data class LockCode(val then: List<String>, val old: String? = null) : Ask {
        override fun toString() = "LockCode"
    }
    /** The owner types a code they have. */
    data object HaveCode : Ask
    /** The key the owner has, or null for a new one. */
    data class BackupKey(val old: String?) : Ask {
        override fun toString() = "BackupKey"
    }
    /** From a folder, or from the computer at home. */
    data class Restore(val from: Uri?) : Ask
    /** What others will read and hear, before it is sent. */
    data class Preview(val of: Outcome.Share) : Ask
    /** Who says one paragraph. */
    data class Speaker(val r: Recording, val shown: Transcript, val edits: Edits, val frames: Long, val paragraph: Int) : Ask
    /** A summary of [id] in the owner's own words. */
    data class Template(val id: String, val old: app.hed.recorder.Template?) : Ask
    /** An email, a post or lesson notes that were made from [r]. */
    data class Text(val r: Recording, val written: app.hed.audio.Written) : Ask
}

/** The recordings whose names or words are in it. */
fun Ask.about(): List<String> = when (this) {
    is Ask.Rename -> listOf(r.id)
    is Ask.Folder -> of.map { it.id }
    is Ask.Tags -> of.map { it.id }
    is Ask.Details -> listOf(r.id)
    is Ask.Erase -> ids
    is Ask.Export -> of.map { it.id }
    is Ask.ExportText -> of.map { it.id }
    is Ask.Lock -> of.map { it.id }
    is Ask.Preview -> of.ids
    is Ask.Speaker -> listOf(r.id)
    is Ask.Template -> listOf(id)
    is Ask.Text -> listOf(r.id)
    else -> emptyList()
}

/** Everything that changes the library from the screens. */
class Actions(
    private val activity: Activity, private val library: Library, val scope: CoroutineScope,
    private val playback: Playback, private val changed: (Collection<String>) -> Unit,
) {
    var dialog by mutableStateOf<Ask?>(null)
    /** Moved to the trash a moment ago. Shown with a way back. */
    var trashed by mutableStateOf<List<String>>(emptyList())

    /** The task that was just refused, for as long as that can be undone. */
    var refused by mutableStateOf<Todo?>(null)
    /** One line to show at the bottom. */
    var notice by mutableStateOf<String?>(null)

    fun edit(ids: Collection<String>, change: (UserMeta) -> UserMeta) {
        scope.launch {
            library.change(ids, change)
            changed(ids)
        }
    }

    fun rename(id: String, title: String) = edit(listOf(id)) { it.copy(title = title.trim().ifEmpty { null }) }
    fun favorite(ids: List<String>, on: Boolean) = edit(ids) { it.copy(favorite = on) }
    fun folder(ids: List<String>, name: String?) = edit(ids) { it.copy(folder = name) }
    fun tags(ids: List<String>, add: Set<String>, remove: Set<String>) = edit(ids) { it.copy(tags = (it.tags - remove + add).distinct()) }

    fun markers(id: String, markers: List<Marker>) {
        scope.launch {
            library.setMarkers(id, markers)
            changed(listOf(id))
        }
    }

    fun edits(id: String, edits: Edits) {
        scope.launch {
            library.edit(activity, id) { edits }
            changed(listOf(id))
        }
    }

    fun level(id: String) = Jobs.start(activity, Job.Level(id))

    /** Two new recordings. The one they came from stays whole. */
    fun split(r: Recording, at: Long, edits: Edits) {
        val name = activity.titleOf(r)
        val end = Long.MAX_VALUE / 4
        val first = edits + Op(Op.Type.KEEP, 0, at)
        val second = edits + Op(Op.Type.KEEP, at, end)
        if (first.length(r.seconds * r.rate) < r.rate / 2 || second.length(r.seconds * r.rate) < r.rate / 2) {
            notice = activity.getString(R.string.split_edge)
            return
        }
        Jobs.start(activity, Job.Create(listOf(r.id to first), activity.getString(R.string.part_title, name, 1), r.startedAt))
        Jobs.start(activity, Job.Create(listOf(r.id to second), activity.getString(R.string.part_title, name, 2), r.startedAt + at * 1000 / r.rate))
    }

    fun saveNew(r: Recording, edits: Edits) = Jobs.start(activity, Job.Create(listOf(r.id to edits), activity.getString(R.string.edited_title, activity.titleOf(r)), r.startedAt))

    /** In the order they were recorded. */
    fun join(of: List<Recording>) {
        val parts = of.sortedBy { it.startedAt }
        scope.launch {
            Jobs.start(activity, Job.Create(parts.map { it.id to (library.edits(it.id)?.second ?: Edits()) }, activity.getString(R.string.joined_title, activity.titleOf(parts[0])), parts[0].startedAt))
        }
    }

    private val terms = Terms(activity)
    /** Transcripts changed on the screen. Their copies outside are updated once, on the way out. */
    private val unsynced = HashSet<String>()
    /** Waits for the owner to bring the model. */
    var wanted: List<String> = emptyList()

    fun transcribe(ids: List<String>) {
        if (Texts.able(activity)) return Texts.start(activity, ids)
        wanted = ids
        dialog = Ask.Speech
    }

    /** Words of one paragraph become [text], there or in [everywhere] else they were heard, and from now on if [learn]. */
    fun fix(id: String, shown: Transcript, paragraph: Int, first: Int, last: Int, text: String, everywhere: Boolean, learn: Boolean) {
        scope.launch {
            library.saveTranscript(id) { now ->
                val t = checkNotNull(now)
                if (t.madeAt != shown.madeAt) return@saveTranscript t // a new transcription came in while the owner was typing
                val heard = t.paragraphs[paragraph].words.subList(first, last + 1).joinToString(" ") { it.text }
                if (learn && !library.store.dir(id).readUser().locked) terms.learn(heard, text)
                // From the end to the beginning, so the places that are left do not move.
                val places = if (everywhere) t.places(heard) else listOf(Triple(paragraph, first, last))
                places.asReversed().fold(t) { a, (p, i, j) -> a.fix(p, i, j, if (p != paragraph || i != first) dressed(a.paragraphs[p].words.subList(i, j + 1).joinToString(" ") { it.text }, text) else text) }
            }
            unsynced += id
        }
    }

    /** The other places keep their own comma or full stop. */
    private fun dressed(heard: String, text: String): String {
        fun Char.mark() = !isLetterOrDigit()
        return heard.takeWhile { it.mark() } + text.trim { it.mark() } + heard.takeLastWhile { it.mark() }
    }

    fun leave() {
        if (unsynced.isNotEmpty()) changed(unsynced.toList())
        unsynced.clear()
    }

    fun quote(id: String, from: Long, to: Long) = Jobs.start(activity, Job.Quote(id, from, to))

    // Who speaks

    private val voices = Voices(activity)

    private fun people(id: String, shown: Transcript, change: (Transcript) -> Transcript) {
        scope.launch {
            library.saveTranscript(id) { now -> checkNotNull(now).let { if (it.madeAt == shown.madeAt) change(it) else it } }
            unsynced += id
        }
    }

    fun name(id: String, shown: Transcript, speaker: String, name: String) {
        people(id, shown) { it.name(speaker, name) }
        val old = shown.names[speaker]
        val new = name.trim()
        if (new == old) return
        scope.launch {
            // Who speaks in a locked recording is not written where everybody can read it.
            if (!withContext(Dispatchers.IO) { library.store.dir(id).readUser().locked }) remember(new, old.takeIf { shown.names.values.count { it == old } == 1 })
        }
        // The summary was written before anybody had a name.
        val number = activity.getString(R.string.speaker, speaker)
        scope.launch { library.saveInsight(id) { it?.renamed(old ?: number, new.ifEmpty { number }) } }
        scope.launch { if (library.written(id).isNotEmpty()) library.saveWritten(id) { all -> all.map { it.renamed(old ?: number, new.ifEmpty { number }) } } }
        scope.launch(Dispatchers.IO) { voices.learn(library.store.dir(id), speaker, old, new) }
    }

    /** One paragraph was said by somebody else. Null: by a person who was not told apart. */
    fun place(id: String, shown: Transcript, paragraph: Int, speaker: String?) = people(id, shown) { it.place(paragraph, speaker) }

    private val prefs = activity.getSharedPreferences("app", Activity.MODE_PRIVATE)
    /** Names the owner used lately, the last one first. */
    var names by mutableStateOf(prefs.getString("names", null)?.split('\n').orEmpty())
        private set

    /** [wrong]: what the name was before it was corrected. It is not offered again. */
    private fun remember(name: String, wrong: String?) {
        names = (listOf(name.replace('\n', ' ')) + (names - setOfNotNull(wrong))).filter(String::isNotEmpty).distinct().take(12)
        prefs.edit().putString("names", names.joinToString("\n")).apply()
    }

    suspend fun guess(id: String, t: Transcript): Voices.Guess? = withContext(Dispatchers.IO) { runCatching { voices.guess(library.store.dir(id), t) }.getOrNull() }
    fun refuse(id: String, g: Voices.Guess) {
        scope.launch(Dispatchers.IO) { voices.refuse(library.store.dir(id), g) }
    }

    /** Everything one person said gets a tone in whatever is shared, or none of it does. A little is added around, so not even the edge of a word is heard. */
    fun hide(r: Recording, spans: List<Pair<Int, Int>>, on: Boolean) {
        val ops = spans.map { (from, to) -> Span((from - 150L).coerceAtLeast(0) * r.rate / 1000, (to + 150L) * r.rate / 1000) }
        scope.launch {
            library.edit(activity, r.id) { now ->
                val left = Edits(now.ops.filterNot { o -> o.type == Op.Type.HIDE && ops.any { o.from < it.to && o.to > it.from } })
                if (on) ops.fold(left) { e, s -> e + Op(Op.Type.HIDE, s.from, s.to) } else left
            }
            changed(listOf(r.id))
        }
    }

    // Tasks

    fun mark(todo: Todo, state: Task.State) {
        scope.launch {
            library.mark(todo, state)
            changed(listOf(todo.recording))
            if (state == Task.State.REJECTED) refused = todo
        }
    }

    fun sum(id: String, kind: String? = null) = Texts.sum(activity, id, kind)

    /** Without the tasks the owner refused. When something in the recording is hidden the summary is not sent at all, because it may tell what it was. */
    fun shareSum(r: Recording, i: app.hed.audio.Insight) {
        scope.launch {
            if (library.edits(r.id)?.second?.ops?.any { it.type == Op.Type.HIDE } == true) {
                notice = activity.getString(R.string.sum_hidden)
                return@launch
            }
            fun part(title: Int, lines: List<String>) = if (lines.isEmpty()) null else activity.getString(title) + "\n" + lines.joinToString("\n") { "- $it" }
            sendText(
                listOfNotNull(
                    activity.titleOf(r) + "\n" + activity.dateOf(r), i.gist?.text,
                    part(R.string.tasks, i.tasks.filter { it.state != Task.State.REJECTED }.map { t -> listOfNotNull(t.claim.text, t.who, t.due).joinToString(", ") }),
                    part(R.string.sum_decisions, i.decisions.map { it.text }), part(R.string.sum_points, i.points.map { it.text }),
                ).joinToString("\n\n"),
            )
        }
    }

    /** Where the open recording should play from. The screen of the recording takes it. */
    var jump by mutableStateOf<Pair<String, Int>?>(null)
    fun go(id: String, ms: Int) { jump = id to ms }

    fun shareWritten(r: Recording, w: app.hed.audio.Written) {
        unlessHidden(r) {
            activity.startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, w.title)
                    // An email has its title in the subject.
                    .putExtra(Intent.EXTRA_TEXT, if (w.kind == app.hed.audio.Written.Kind.EMAIL) w.plain() else listOf(w.title, w.plain()).filter { it.isNotEmpty() }.joinToString("\n\n")), null,
            ))
        }
    }

    fun copyWritten(r: Recording, w: app.hed.audio.Written) = unlessHidden(r) {
        activity.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("", listOf(w.title, w.plain()).filter { it.isNotEmpty() }.joinToString("\n\n")))
        notice = activity.getString(R.string.write_copied)
    }

    /** What the owner hid in the recording may be told in the text, and nobody can say where. */
    private fun unlessHidden(r: Recording, what: () -> Unit) {
        scope.launch { if (library.edits(r.id)?.second?.ops?.any { it.type == Op.Type.HIDE } == true) notice = activity.getString(R.string.sum_hidden) else what() }
    }

    private fun sendText(text: String) = activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    fun trash(ids: List<String>) {
        if (playback.id in ids) playback.close()
        scope.launch {
            library.trash(ids)
            News.gone(activity.applicationContext, ids)
            trashed = ids
        }
    }

    fun untrash(ids: List<String>) {
        scope.launch {
            library.untrash(ids)
            changed(ids)
        }
    }

    fun erase(ids: List<String>) {
        scope.launch {
            // Also when the screen turns in the middle.
            val left = withContext(NonCancellable + Dispatchers.IO) { library.erase(ids).also { voices.forget(ids.filter { !library.store.dir(it).dir.exists() }) } }
            News.gone(activity.applicationContext, ids)
            unlend()
            if (left.unreachable > 0) notice = activity.getString(R.string.erase_unreachable)
            remove(left.refused)
        }
    }

    /** Files that were made to be shared may be of a recording that is locked or gone now. An app that is reading one already goes on. */
    private suspend fun unlend() = withContext(Dispatchers.IO) { if (Jobs.now.value == null) java.io.File(activity.cacheDir, "exports").deleteRecursively() }

    /** Files from an earlier installation: only the owner can allow this. */
    fun remove(refused: List<Uri>) {
        val files = refused.filter { it.authority == MediaStore.AUTHORITY }
        if (files.isEmpty()) return
        activity.startIntentSender(MediaStore.createDeleteRequest(activity.contentResolver, files).intentSender, null, 0, 0, 0)
        library.copies.asked(files)
    }

    fun lock(ids: List<String>, on: Boolean) {
        if (on) {
            if (playback.id in ids) playback.close()
            Thoughts.hide(ids)
        }
        scope.launch {
            val done = withContext(NonCancellable + Dispatchers.IO) {
                library.lock(ids, on).also {
                    if (on) Voices(activity).forget(ids)
                    if (on) Automation.locked(activity.applicationContext, ids)
                    if (on) News.gone(activity.applicationContext, ids) // a name in a notification
                }
            }
            Backups.changed.value++
            if (on) unlend()
            remove(done.refused)
            changed(ids) // the copy outside comes back, or one that was just being written goes too
            notice = if (done.open > 0) activity.getString(if (on) R.string.lock_still_open else R.string.lock_still_closed) else if (done.damaged > 0) activity.getString(R.string.lock_damaged) else if (done.unreachable > 0) activity.getString(R.string.lock_unreachable) else activity.resources.getQuantityString(if (on) R.plurals.locked_now else R.plurals.unlocked_now, ids.size, ids.size)
        }
    }

    /** Sends the sound only. The title is in the file name, markers and tags stay here. Edited ones are sent as they were edited. */
    fun share(of: List<Recording>) {
        if (of.any { it.edited }) {
            dialog = Ask.Export(of)
            return
        }
        val ids = of.map { it.id }
        scope.launch {
            val uris = withContext(Dispatchers.IO) {
                ids.mapNotNull { id ->
                    runCatching {
                        val d = library.store.dir(id)
                        val info = d.readInfo()
                        var f = File(d.dir, info.file)
                        // Another app cannot read a closed file, so it gets one that is only for this.
                        if (Closed.isClosed(f)) f = File(File(activity.cacheDir, "exports/${System.nanoTime()}").apply { mkdirs() }, info.file).also { to -> Closed.stream(f).use { i -> to.outputStream().use { i.copyTo(it, 1 shl 17) } } }
                        FileProvider.getUriForFile(activity, activity.packageName + ".files", f, activity.resources.fileName(library.store.fileName, info, d.readUser()))
                    }.getOrNull()
                }
            }
            if (uris.isNotEmpty()) send(uris)
        }
    }

    fun send(uris: List<Uri>, mime: String = "audio/*", text: String? = null) {
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
        if (text != null) send.putExtra(Intent.EXTRA_TEXT, text)
        send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        activity.startActivity(Intent.createChooser(send, null))
    }
}
