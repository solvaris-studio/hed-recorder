package app.hed.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Upsert
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.hed.audio.Away
import app.hed.audio.Closed
import app.hed.audio.Copies
import app.hed.audio.Edits
import app.hed.audio.Info
import app.hed.audio.Insight
import app.hed.audio.Marker
import app.hed.audio.Recorder
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.Task
import app.hed.audio.Transcript
import app.hed.audio.Written
import app.hed.audio.UserMeta
import app.hed.audio.Keys
import app.hed.audio.halfMade
import app.hed.audio.plain
import app.hed.audio.save
import app.hed.audio.writeAtomically
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** One line in the list. Everything here can be rebuilt from the recording's folder. */
@Entity(tableName = "recording")
class Recording(
    @PrimaryKey val id: String,
    val profile: String,
    val title: String?,
    val startedAt: Long,
    /** Of the original. */
    val seconds: Long,
    /** What is left of it after the owner's edits. */
    val keptSeconds: Long,
    val edited: Boolean,
    /** Samples a second. Places in the recording are counted in them. */
    val rate: Int,
    val file: String,
    val bytes: Long,
    val recovered: Boolean,
    val folder: String?,
    /** Separated by line breaks. */
    val tags: String,
    val favorite: Boolean,
    val locked: Boolean,
    val deletedAt: Long,
    val positionMs: Long,
    val markers: Int,
    val copied: Boolean,
    /** How many words the transcript has. Zero when there is none. */
    val words: Int,
    /** The summary in one sentence. */
    val gist: String?,
    /** The wave, small enough to draw at once: one byte per column. */
    val wave: ByteArray,
    /** Newest change among the files this was read from. */
    val stamp: Long,
    /** The sound was removed from the phone to make room, and is only in a backup. */
    val away: Boolean = false,
) {
    val tagList get() = if (tags.isEmpty()) emptyList() else tags.split('\n')
}

/** One task from one recording, for the list of all of them. The truth is in insight.json. */
@Entity(tableName = "todo", primaryKeys = ["recording", "no"])
data class Todo(val recording: String, val no: Int, val text: String, val atMs: Int, val who: String?, val due: String?, val sure: Boolean, val state: Task.State)

class Stamp(val id: String, val stamp: Long)

/** What one folder says. */
class Read(val recording: Recording, val todos: List<Todo>)

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recording ORDER BY startedAt DESC")
    fun all(): Flow<List<Recording>>

    @Query("SELECT id FROM recording WHERE locked")
    suspend fun locked(): List<String>

    @Query("SELECT id, stamp FROM recording")
    suspend fun stamps(): List<Stamp>

    @Query("SELECT todo.* FROM todo JOIN recording ON recording.id = todo.recording WHERE recording.deletedAt = 0 ORDER BY recording.startedAt DESC, todo.no")
    fun todos(): Flow<List<Todo>>

    /** Of a locked one the index keeps no place. */
    @Query("UPDATE recording SET positionMs = :ms WHERE id = :id AND NOT locked")
    suspend fun putPosition(id: String, ms: Long)

    @Upsert
    suspend fun putRecordings(rows: List<Recording>)

    @Insert
    suspend fun putTodos(rows: List<Todo>)

    @Query("DELETE FROM recording WHERE id IN (:ids)")
    suspend fun forgetRecordings(ids: List<String>)

    @Query("DELETE FROM todo WHERE recording IN (:ids)")
    suspend fun forgetTodos(ids: List<String>)

    @Transaction
    suspend fun put(rows: List<Read>) {
        putRecordings(rows.map { it.recording })
        forgetTodos(rows.map { it.recording.id })
        putTodos(rows.flatMap { it.todos })
    }

    @Transaction
    suspend fun forget(ids: List<String>) {
        forgetTodos(ids)
        forgetRecordings(ids)
    }
}

@Database(entities = [Recording::class, Todo::class], version = 7, exportSchema = false)
abstract class Index : RoomDatabase() {
    abstract fun recordings(): RecordingDao
}

/** The library. The folders on disk are the truth, the database only makes them quick to list. */
class Library private constructor(private val ctx: Context) {
    /** The index is damaged. The recordings are not in it, so nothing is lost: it is deleted the next time the app starts, before it is opened, and built again. */
    val broken = MutableStateFlow(false)
    private val mark = File(ctx.filesDir, BROKEN)

    init {
        if (mark.exists()) {
            listOf("index.db", "text.db").forEach { dropFile(ctx.getDatabasePath(it)) }
            mark.delete()
        }
    }

    /** True when [e] says that the file itself is damaged, and not for example that the disk is full. */
    fun damaged(e: Throwable): Boolean {
        val is_ = generateSequence(e) { it.cause }.any { x -> DAMAGED.any { it in x.message.orEmpty() } }
        if (is_ && !broken.value) {
            Log.w("HED", "the index is damaged")
            runCatching { mark.writeText("") } // on a full disk it is found again the next time
            broken.value = true
        }
        return is_
    }

    val store = Store(ctx)
    val copies = Copies(ctx, store)
    private val index = Room.databaseBuilder<Index>(ctx, "index.db").setDriver(BundledSQLiteDriver())
        .fallbackToDestructiveMigration(dropAllTables = true) // it is rebuilt from the folders
        .build()
    private val dao = index.recordings()
    private val scan = Mutex()
    /** Given back only to move to the trash, to erase and to bring the list up to date. */
    private val reserve = Reserve(File(ctx.filesDir, "reserve"))
    /** Finds recordings by what was said in them. */
    val text = TextIndex(ctx)

    /** What the locked recordings are called and what is in them, only while the owner has them open. It is never on the disk. */
    private val seen = MutableStateFlow<Map<String, Seen>>(emptyMap())
    @Volatile private var showing = false
    private class Seen(val recording: Recording, val said: List<String>)

    val recordings: Flow<List<Recording>> = dao.all().kept().combine(seen) { all, open ->
        if (open.isEmpty()) all else all.map { r -> open[r.id]?.recording ?: r }
    }.flowOn(Dispatchers.IO)
    /** The newest recording first. */
    val todos: Flow<List<Todo>> = dao.todos().kept().flowOn(Dispatchers.IO)

    /** On a full phone the database may not answer for a moment, so it is asked again. A damaged one is noted and gives nothing more. */
    private fun <T> Flow<T>.kept(): Flow<T> = retryWhen { e, n -> noRoom(e) && n < 5 && run { delay(1_000); true } }
        .catch { if (!damaged(it) && !noRoom(it)) throw it }

    /** Reads only folders that changed since the last time. False when the phone is too full for the list to be brought up to date. */
    suspend fun refresh(): Boolean {
        val done = try {
            reserve.room { read() }
            true
        } catch (e: Exception) {
            if (noRoom(e)) false else if (damaged(e)) true else throw e
        }
        finishRenaming()
        if (done) withContext(Dispatchers.IO) { reserve.keep() }
        return done
    }

    private suspend fun read() = withContext(Dispatchers.IO) {
        scan.withLock {
            val known = dao.stamps().associate { it.id to it.stamp }
            val here = store.root.list().orEmpty().sortedDescending() // the newest first, because thousands of them take a while when the index is new
            val changed = mutableListOf<Read>()
            val indexed = text.stamps()
            val said = mutableListOf<Triple<String, Long, Transcript?>>()
            val present = HashSet<String>(here.size * 2)
            val hidden = dao.locked().toHashSet()
            var gone = false // something in the databases must not be there any more
            for (id in here) {
                val d = store.dir(id)
                if (!d.isFinished) continue
                present += id
                // Left by a stop between writing it and removing the sound, or between bringing the sound back and removing it.
                if (d.awayFile.exists() && !d.isAway) d.awayFile.delete()
                val fresh = known[id] != stamp(d)
                // Before anything is read into the databases. A lock that did not work is tried again every time.
                if ((fresh || id in hidden) && runCatching { finish(d) }.getOrDefault(false)) gone = true
                val heard = d.transcript.lastModified()
                val quiet = d.isShut || id in hidden || fresh && runCatching { d.readUser().locked }.getOrDefault(true)
                if (quiet && id in indexed) gone = true
                if (if (quiet) id in indexed else (indexed[id] ?: 0) != heard) {
                    said += Triple(id, heard, if (quiet) null else runCatching { d.readTranscript() }.getOrNull())
                    if (said.size == 100) {
                        text.put(said.toList())
                        said.clear()
                    }
                }
                if (known[id] != stamp(d)) index(d)?.let(changed::add)
                if (changed.size == 100) {
                    dao.put(changed.toList())
                    changed.clear()
                }
            }
            if (changed.isNotEmpty()) dao.put(changed)
            text.put(said + (indexed.keys - present).map { Triple(it, 0L, null) })
            (known.keys - present).chunked(500).forEach { dao.forget(it) }
            if (gone) wipe()
        }
    }

    /** One more while the sound is away, so that its going and its coming back are always seen. */
    private fun stamp(d: RecordingDir) = maxOf(d.done.lastModified(), d.user.lastModified(), d.copy.lastModified(), d.transcript.lastModified(), d.insight.lastModified(), d.written.lastModified(), d.awayFile.lastModified()) + if (d.awayFile.exists()) 1 else 0

    /** A lock or its removal that was stopped in the middle, or a locked recording that came from a backup or from before there was a key. */
    private fun finish(d: RecordingDir): Boolean {
        val locked = d.readUser().locked
        d.sweep()
        if (locked == d.isShut && (!locked || !d.isAjar) || Keys.state != Keys.State.READY || !room(d)) return false
        if (locked) d.shut() else d.unshut()
        return locked
    }

    /** The sound is written a second time before the first one goes. */
    private fun room(d: RecordingDir) = d.dir.usableSpace > d.dir.listFiles().orEmpty().maxOf { it.length() } + Recorder.RESERVE

    /** What goes into the index. Of a locked recording it is only that there is one. */
    private fun index(d: RecordingDir): Read? {
        val r = read(d) ?: return null
        if (!r.recording.locked) return r.also { if (d.id in seen.value) seen.update { it - d.id } }
        if (showing) show(d, r.recording)
        val o = r.recording
        return Read(
            Recording(o.id, o.profile, null, o.startedAt, o.seconds, o.keptSeconds, o.edited, o.rate, o.file, o.bytes, o.recovered, null, "", false, true, o.deletedAt, 0, 0, o.copied, 0, null, ByteArray(0), o.stamp, o.away),
            emptyList(),
        )
    }

    private fun show(d: RecordingDir, r: Recording) {
        val s = Seen(r, runCatching { d.readTranscript() }.getOrNull()?.paragraphs?.map { plain(it.text) }.orEmpty())
        seen.update { it + (d.id to s) }
    }

    /** The owner opened the locked recordings, or closed them. */
    suspend fun show(on: Boolean): Unit = withContext(Dispatchers.IO) {
        scan.withLock {
            showing = on
            if (!on) seen.value = emptyMap()
            else for (id in dao.locked()) store.dir(id).let { d -> read(d)?.let { show(d, it.recording) } }
        }
    }

    /** Which recordings hold [word], and the first paragraph that does. The locked ones only while they are open. */
    fun find(word: String): Map<String, Int> {
        val found = text.find(word)
        val open = seen.value
        val w = plain(word).trim().let { if (it.length == 2) " $it" else it }
        if (open.isEmpty() || w.length < 3) return found
        return found + open.mapNotNull { (id, s) -> s.said.indexOfFirst { w in it }.takeIf { it >= 0 }?.let { id to it } }
    }

    private fun read(d: RecordingDir): Read? = runCatching {
        val stamp = stamp(d)
        val info = d.readInfo()
        val user = d.readUser()
        val insight = runCatching { d.readInsight() }.getOrNull()
        Read(Recording(
            d.id, info.meta.profile.id, user.title ?: info.meta.title ?: insight?.title?.ifEmpty { null }, info.meta.startedAt, info.seconds,
            user.edits.length(info.frames) / info.meta.profile.spec.rate, !user.edits.isEmpty, info.meta.profile.spec.rate, info.file, info.bytes, info.recovered,
            user.folder, user.tags.joinToString("\n"), user.favorite, user.locked, user.deletedAt, user.positionMs, (user.markers ?: info.markers).size,
            copies.read(d) != null, runCatching { d.readTranscript()?.words }.getOrNull() ?: 0, insight?.gist?.text, wave(d, info, user), stamp, d.isAway,
        ), insight?.tasks.orEmpty().mapIndexed { i, t -> Todo(d.id, i, t.claim.text, t.claim.at.first(), t.who, t.due, t.sure, t.state) })
    }.getOrNull()

    /** Averages, because over half a minute the loudest moment is always loud. */
    private fun wave(d: RecordingDir, info: Info, user: UserMeta): ByteArray {
        // Without the key, or damaged, there is no wave. The recording is still in the list.
        val all = runCatching { d.readPeaks() }.getOrDefault(ByteArray(0))
        if (all.isEmpty()) return all
        val rate = info.meta.profile.spec.rate
        val peaks = if (user.edits.removed(info.frames).isEmpty()) all else java.io.ByteArrayOutputStream().also { o ->
            for (s in user.edits.kept(info.frames)) {
                val from = (s.from * 20 / rate).toInt().coerceAtMost(all.size)
                o.write(all, from, (s.to * 20 / rate).toInt().coerceIn(from, all.size) - from)
            }
        }.toByteArray()
        val seconds = peaks.size / 20
        val columns = (seconds / 30).coerceIn(4, 170)
        return ByteArray(columns) { i ->
            val from = (i.toLong() * peaks.size / columns).toInt()
            val to = maxOf(from + 1, ((i + 1L) * peaks.size / columns).toInt()).coerceAtMost(peaks.size)
            var sum = 0L
            for (k in from until to) sum += peaks[k].toInt() and 0xFF
            (if (to > from) sum / (to - from) else 0).toByte()
        }
    }

    fun file(r: Recording) = File(store.dir(r.id).dir, r.file)

    /** One that cannot be written does not stop the others. The first such failure is thrown when they are done. */
    suspend fun change(ids: Collection<String>, edit: (UserMeta) -> UserMeta): Unit = change(ids, { false }, edit)

    /** [skip] is asked while nothing else changes the recording. */
    private suspend fun change(ids: Collection<String>, skip: (RecordingDir) -> Boolean, edit: (UserMeta) -> UserMeta): Unit = withContext(Dispatchers.IO) {
        scan.withLock {
            var failed: IOException? = null
            val written = ids.mapNotNull { id ->
                val d = store.dir(id)
                if (!d.isFinished || skip(d)) return@mapNotNull null
                try {
                    d.writeUser(edit(d.readUser()))
                    d
                } catch (e: IOException) {
                    if (failed == null) failed = e
                    null
                }
            }
            put(written)
            failed?.let { throw it }
        }
    }

    /** The place in the recording, and nothing else of it changed: see [RecordingDir.writePosition]. */
    suspend fun position(id: String, ms: Long): Unit = withContext(Dispatchers.IO) {
        scan.withLock {
            val d = store.dir(id)
            if (d.isFinished) {
                d.writePosition(ms)
                // The whole folder is read again only for a locked one that is open now, whose line is kept in memory.
                if (d.id in seen.value) put(listOf(d)) else dao.putPosition(id, ms)
            }
        }
    }

    // The names of folders and tags

    private val renaming = Mutex()
    private val unfinished = Unfinished(File(ctx.filesDir, "renaming.json"))
    private val made = File(ctx.filesDir, "folders")
    /** Folders that the owner made. A folder is only a name in its recordings, so an empty one is written here, a line for each. */
    val folders = MutableStateFlow(if (made.exists()) runCatching { made.readLines() }.getOrDefault(emptyList()).filter { it.isNotBlank() } else emptyList())

    suspend fun folders(change: (List<String>) -> List<String>): Unit = withContext(Dispatchers.IO) {
        synchronized(made) {
            val new = change(folders.value)
            if (new == folders.value) return@withContext
            made.writeAtomically(new.joinToString("\n"))
            folders.value = new
        }
    }

    /** Changes names in many recordings. If the app is closed in the middle, the rest is done when it opens. [progress]: how many of them were looked at. Returns what puts everything back. */
    suspend fun rename(all: List<Renaming>, progress: (Int) -> Unit = {}): List<Renaming> = withContext(Dispatchers.IO) {
        renaming.withLock {
            renameAll(unfinished.all, store::dir, scan, ::put) {} // before it is written over
            // The names in a locked recording are never open on the disk. If the app is closed in the middle, such a recording keeps the old one.
            val locked = dao.locked().toSet()
            unfinished.all = all.map { it.copy(ids = it.ids - locked) }.filter { it.ids.isNotEmpty() }
            renameAll(all, store::dir, scan, ::put, progress).also { unfinished.all = emptyList() }
        }
    }

    /** What was stopped in the middle. When it does not work now, it is tried the next time. */
    private suspend fun finishRenaming() = withContext(Dispatchers.IO) {
        if (!renaming.tryLock()) return@withContext // it is being done
        try {
            renameAll(unfinished.all, store::dir, scan, ::put) {}
            unfinished.all = emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!damaged(e)) Log.w("HED", "renaming: ${e.javaClass.simpleName}")
        } finally {
            renaming.unlock()
        }
    }

    private suspend fun put(changed: List<RecordingDir>) = dao.put(changed.mapNotNull(::index))

    // Making room on the phone

    /**
     * Removes the sound from the phone, after [a] was read back from a backup. The name, the words, the notes and the markers stay.
     * Null when the recording is not as it was then, and nothing is removed. Otherwise it tells about the copies on the phone that could not be removed.
     */
    suspend fun takeAway(id: String, a: Away): Copies.Left? = withContext(Dispatchers.IO) {
        scan.withLock {
            val d = store.dir(id)
            if (!d.isFinished || d.isShut || d.segments().isNotEmpty()) return@withLock null
            val user = d.readUser()
            if (user.deletedAt > 0 || user.locked) return@withLock null
            val info = d.readInfo()
            val sound = File(d.dir, info.file)
            if (info.sha256 != a.sha256 || info.bytes != a.bytes || !sound.exists() || sound.length() != a.bytes) return@withLock null
            reserve.room { store.markAway(d, a) }
            // A copy on the phone takes the same room. Before it goes, the sound here is read to its end once more, so it goes first.
            val left = try {
                reserve.room { copies.withdrawFromPhone(d) }
            } catch (e: Exception) {
                d.awayFile.delete()
                throw e
            }
            store.dropSound(d)
            put(listOf(d))
            left
        }
    }

    /** The sound is back: the list is brought up to date, and the copy outside the app is made again. */
    suspend fun broughtBack(id: String): Unit = withContext(Dispatchers.IO) {
        val d = store.dir(id)
        if (!d.isFinished) return@withContext
        scan.withLock { put(listOf(d)) }
        if (copies.sync(d)) scan.withLock { put(listOf(d)) }
    }

    // What takes space

    /** It reads thousands of files, so it takes a moment. */
    suspend fun space(): Space = withContext(Dispatchers.IO) {
        measure(ctx.dataDir, ctx.filesDir, store.root, StatFs(store.root.path).availableBytes) { f ->
            val d = store.dir(f.name)
            val sound = f.listFiles().orEmpty().filter { it.name.startsWith("audio.") }.maxOfOrNull { it.length() } ?: 0
            Taken(sizeOf(f), if (copies.read(d)?.target == Store.COPY_RECORDINGS) sound else 0, runCatching { d.readUser().deletedAt > 0 }.getOrDefault(false))
        }
    }

    /** What is left of files that were made to be shared. */
    fun leftovers(): List<File> = idle(File(ctx.cacheDir, "exports"), System.currentTimeMillis())

    /** [refused]: copies outside the app that Android only lets the owner remove. [unreachable]: copies in a place that does not answer now. [damaged]: recordings that keep their copy, because it is better than they are. [open]: hidden, but their files could not be closed. [failed]: the first thing that could not be written, after the others were done. [lost]: copies of erased recordings whose address could not be kept, so nothing will remove them. */
    class Locked(val refused: List<Uri> = emptyList(), val unreachable: Int = 0, val damaged: Int = 0, val open: Int = 0, val failed: Exception? = null, val lost: Int = 0, /** Not locked, because their sound is only in a backup. */ val away: Int = 0)

    suspend fun lock(ids: Collection<String>, on: Boolean): Locked {
        if (!on) return withContext(Dispatchers.IO) {
            scan.withLock {
                val here = ids.map(store::dir).filter { it.isFinished }
                val open = here.count { d -> runCatching { if (d.isShut) { d.sweep(); check(room(d)); d.unshut() } else d.writeUser(d.readUser().copy(locked = false)) }.isFailure }
                dao.put(here.mapNotNull(::index))
                text.put(here.filter { !it.isShut }.map { d -> Triple(d.id, d.transcript.lastModified(), runCatching { d.readTranscript() }.getOrNull()) })
                Locked(open = open)
            }
        }
        // Hidden first. Whatever fails after this, nobody sees it.
        var failed: Exception? = null
        // Sound that is only in a backup cannot be closed there, so such a recording is not called locked.
        val silent = HashSet<String>()
        try {
            change(ids, { d -> d.isAway.also { if (it) silent += d.id } }) { it.copy(locked = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = e // those that were marked are closed all the same
        }
        return withContext(Dispatchers.IO) {
            scan.withLock {
                val here = ids.filter { it !in silent }.map(store::dir).filter { d -> d.isFinished && (failed == null || runCatching { d.readUser().locked }.getOrDefault(false)) }
                val went = here.map { d -> runCatching { copies.withdraw(d) } }
                val open = here.count { d -> runCatching { d.sweep(); check(room(d)); d.shut() }.onFailure { Log.w("HED", "lock: ${it.javaClass.simpleName}") }.isFailure }
                dao.put(here.mapNotNull(::index))
                text.put(here.map { Triple(it.id, it.transcript.lastModified(), null) })
                wipe()
                Locked(went.flatMap { it.getOrNull()?.refused.orEmpty() }, went.sumOf { it.getOrNull()?.unreachable ?: 0 }, went.count { it.isFailure }, open, failed, away = silent.size)
            }
        }
    }

    /** What the databases still hold of a text that was taken out of them. */
    private suspend fun wipe() {
        runCatching { index.useWriterConnection { c -> c.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() }; c.usePrepared("VACUUM") { it.step() }; c.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() } } }.onFailure { Log.w("HED", "wipe: ${it.javaClass.simpleName}") }
        runCatching { text.wipe() }.onFailure { Log.w("HED", "wipe: ${it.javaClass.simpleName}") }
    }

    suspend fun markers(id: String): List<Marker> = withContext(Dispatchers.IO) {
        val d = store.dir(id)
        (d.readUser().markers ?: d.readInfo().markers).sortedBy { it.frame }
    }

    suspend fun transcript(id: String): Transcript? = withContext(Dispatchers.IO) { runCatching { store.dir(id).readTranscript() }.getOrNull() }

    /** A damaged file is as good as none, but an unreadable disk or a missing key is not: then nothing is written over it. */
    private fun <T> orNone(read: () -> T?): T? = runCatching(read).getOrElse { if (it is IOException && it !is Closed.Damaged) throw it else null }

    /** Null when the recording is gone. [change] gets what is there now, so nothing that was saved meanwhile is lost. */
    suspend fun saveTranscript(id: String, change: (Transcript?) -> Transcript): Transcript? = withContext(Dispatchers.IO) {
        scan.withLock {
            val d = store.dir(id)
            if (!d.isFinished) return@withLock null
            val t = change(orNone { d.readTranscript() })
            d.transcript.save(t.toJson().toString())
            d.draft.delete()
            text.put(listOf(Triple(id, d.transcript.lastModified(), t.takeUnless { d.isShut })))
            index(d)?.let { dao.put(listOf(it)) }
            t
        }
    }

    suspend fun insight(id: String): Insight? = withContext(Dispatchers.IO) { runCatching { store.dir(id).readInsight() }.getOrNull() }

    /** Null when the recording is gone, or when there was nothing to change. */
    suspend fun saveInsight(id: String, change: (Insight?) -> Insight?): Insight? = withContext(Dispatchers.IO) {
        scan.withLock {
            val d = store.dir(id)
            if (!d.isFinished) return@withLock null
            val i = change(orNone { d.readInsight() }) ?: return@withLock null
            d.insight.save(i.toJson().toString())
            index(d)?.let { dao.put(listOf(it)) }
            i
        }
    }

    suspend fun written(id: String): List<Written> = withContext(Dispatchers.IO) { runCatching { store.dir(id).readWritten() }.getOrDefault(emptyList()) }

    suspend fun saveWritten(id: String, change: (List<Written>) -> List<Written>): Unit = withContext(Dispatchers.IO) {
        scan.withLock {
            val d = store.dir(id)
            if (!d.isFinished) return@withLock
            d.written.save(Written.toJson(change(orNone { d.readWritten() }.orEmpty())).toString())
            index(d)?.let { dao.put(listOf(it)) }
        }
    }

    /** What the owner decided about one task. */
    suspend fun mark(todo: Todo, state: Task.State) = saveInsight(todo.recording) { i ->
        i?.tasks?.firstOrNull { it.claim.text == todo.text && it.claim.at.first() == todo.atMs }?.let { i.mark(it, state) }
    }

    /** The original length in frames, and what the owner did to it. */
    suspend fun edits(id: String): Pair<Long, Edits>? = withContext(Dispatchers.IO) {
        runCatching { store.dir(id).let { it.readInfo().frames to it.readUser().edits } }.getOrNull()
    }

    /** As [edits], after the changes that are being written now. For what is made from them. */
    suspend fun editsNow(id: String): Pair<Long, Edits>? = withContext(Dispatchers.IO) { scan.withLock { edits(id) } }

    class Details(val info: Info, val copy: Copies.Copy?, val copyExists: Boolean)

    suspend fun details(id: String): Details? = withContext(Dispatchers.IO) {
        runCatching {
            val d = store.dir(id)
            val copy = copies.read(d)
            Details(d.readInfo(), copy, copy != null && copies.exists(Uri.parse(copy.uri)))
        }.getOrNull()
    }

    /** [edit] gets the markers as they are now, so one change made right after another keeps both. */
    suspend fun editMarkers(id: String, edit: (List<Marker>) -> List<Marker>) = change(listOf(id)) { u -> u.withMarkers({ store.dir(id).readInfo().markers }, edit) }

    suspend fun trash(ids: Collection<String>) = System.currentTimeMillis().let { now -> reserve.room { change(ids) { it.copy(deletedAt = now) } } }
    suspend fun untrash(ids: Collection<String>) = change(ids) { it.copy(deletedAt = 0) }

    /** Removes recordings and their copies for good. Tells about copies that are still there. */
    suspend fun erase(ids: Collection<String>): Locked = withContext(Dispatchers.IO) {
        scan.withLock {
            val left = mutableListOf<Copies.Left>()
            var failed: Exception? = null
            var lost = 0
            for (id in ids) {
                try {
                    val d = store.dir(id)
                    if (d.readUser().deletedAt == 0L) continue // only from the trash
                    // A note about a copy to remove later that found no room is written again once the recording has made some.
                    val late = mutableListOf<() -> Unit>()
                    left += reserve.room { copies.erase(d) { write -> try { reserve.room(write) } catch (e: Exception) { late += { reserve.room(write) }; throw e } } }
                    try {
                        eraseFolder(d.dir, late) { reserve.room { store.erase(id) } }
                    } finally {
                        late.forEach { write -> runCatching(write).onFailure { lost++ } }
                    }
                } catch (e: Exception) {
                    if (failed == null) failed = e
                }
            }
            val gone = ids.filter { !store.dir(it).dir.exists() }
            // The folders are the truth, so what the databases miss here is set right by the next reading.
            runCatching { text.put(gone.map { Triple(it, 0L, null) }) }
            runCatching { dao.forget(gone) }
            Locked(left.flatMap { it.refused }, left.sumOf { it.unreachable }, failed = failed, lost = lost)
        }
    }

    /** Erases what was in the trash long enough, and was found so twice, days apart: a wrong clock alone erases nothing. */
    suspend fun eraseOld(now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        // One whose sound is only in a backup waits for the owner: erasing it erases it there too, and nothing would be left.
        val trash = store.root.list().orEmpty().map(store::dir).filter { it.user.exists() && it.isFinished && !it.isAway }
            .associate { d -> d.id to runCatching { d.readUser().deletedAt }.getOrDefault(0L) }
        val sightings = File(ctx.filesDir, "expired.json")
        // Missing or damaged is as none: the waiting starts again.
        val seen = runCatching { JSONObject(sightings.readText()).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrDefault(emptyMap())
        val (due, next) = expired(trash, seen, now)
        if (next != seen) runCatching { sightings.writeAtomically(JSONObject(next).toString()) }
        if (due.isNotEmpty()) erase(due)
        scan.withLock { store.finishErasing() }
    }

    /** Brings back recordings from an earlier installation. Returns how many. */
    suspend fun restore(tree: Uri?): Int = withContext(Dispatchers.IO) {
        val found = if (tree == null) copies.findInRecordings() else copies.findInTree(tree)
        val n = found.count { copies.restore(it, tree?.toString() ?: Store.COPY_RECORDINGS) }
        refresh()
        n
    }

    /** Reads the whole file and compares it with the fingerprint taken when it was made. */
    suspend fun isIntact(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val d = store.dir(id)
            val info = d.readInfo()
            val sha = MessageDigest.getInstance("SHA-256")
            val b = ByteArray(1 shl 16)
            Closed.stream(File(d.dir, info.file)).use { while (true) { val n = it.read(b); if (n < 0) break; sha.update(b, 0, n) } }
            sha.digest().joinToString("") { "%02x".format(it) } == info.sha256
        }.getOrDefault(false)
    }

    companion object {
        const val TRASH_DAYS = 30
        private const val BROKEN = "index-broken"
        /** What SQLite calls a damaged file, and a file that is not a database at all. */
        private val DAMAGED = listOf("Error code: 11,", "Error code: 26,", "malformed", "file is not a database")

        internal fun dropFile(db: File) = listOf("", "-wal", "-shm", "-journal").forEach { File(db.path + it).delete() }

        @Volatile private var instance: Library? = null
        fun get(ctx: Context): Library = instance ?: synchronized(this) { instance ?: Library(ctx.applicationContext.also(::sweepOnce)).also { instance = it } }

        private var swept = false

        /**
         * Once in the life of the app's process, and before anything new is written there: whoever writes into these folders asks for the library first.
         * So the recorder's process may ask for this at any time, and nothing that is being made now is taken.
         */
        @Synchronized
        fun sweepOnce(ctx: Context) {
            if (swept) return
            sweep(ctx.applicationContext)
            swept = true
        }

        /** Work that was on its way to somewhere when Android ended the app. */
        private fun sweep(ctx: Context) {
            halfMade(ctx.noBackupFilesDir, ctx.cacheDir, ctx.filesDir).forEach { it.deleteRecursively() }
            // What was lent to another app. A locked recording is open there.
            File(ctx.cacheDir, "exports").listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }.forEach { it.deleteRecursively() }
        }
    }
}
