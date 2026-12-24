package app.hed.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import app.hed.audio.Container
import app.hed.audio.Edits
import app.hed.audio.FileChoice
import app.hed.audio.Making
import app.hed.audio.Op
import app.hed.audio.Render
import app.hed.audio.UserMeta
import app.hed.audio.fileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.hear.Pack
import app.hed.text.Gate
import app.hed.text.Model
import app.hed.text.Project
import app.hed.text.TextFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException
import app.hed.design.R as D

/** Work on whole files. It may take minutes, so it goes on when the app is closed. */
sealed interface Job {
    /** Files as in [choice], for another app, or for [to]: one document, or a folder. */
    class Export(val ids: List<String>, val choice: FileChoice, val to: Uri?, val folder: Boolean = false) : Job
    /** One new recording from these, each with its own edits. */
    class Create(val parts: List<Pair<String, Edits>>, val title: String, val startedAt: Long) : Job
    class Import(val uris: List<Uri>) : Job
    /** Finds out how much louder a recording has to be. */
    class Level(val id: String) : Job
    /** A short sound file of one stretch, with what was said in it. */
    class Quote(val id: String, val from: Long, val to: Long) : Job
    /** Brings the speech model into the app, from a file or from the computer at home. */
    class SpeechModel(val uri: Uri?, /** One of the small ones. A file says by itself what it is. */ val pack: Pack? = null, /** From the project page, and not from the computer at home. */ val web: Boolean = false) : Job
    /** To every place the owner chose. */
    class Backup(val look: app.hed.backup.Backup.Look) : Job
    /** From a folder, or from the computer at home when [from] is null. */
    /** [had] is whether a backup was on when this was asked for: one that was stopped meanwhile stays stopped. */
    class Restore(val from: Uri?, val key: String?, val vault: String?, val had: Boolean) : Job
    /** Transcripts as files, for another app or for [to]. */
    class Text(val ids: List<String>, val format: TextFormat, val times: Boolean, val to: Uri?, val folder: Boolean = false) : Job
}

/** What came out of a job, until the screen has shown it. */
sealed interface Outcome {
    /** [preview]: what others will read and hear, when something in it was hidden. The owner looks at it before it is sent. */
    class Share(val uris: List<Uri>, val mime: String = "audio/*", val text: String? = null, val preview: String? = null, val ids: List<String> = emptyList()) : Outcome
    class Saved(val count: Int) : Outcome
    class Created(val ids: List<String>) : Outcome
    class Imported(val ids: List<String>, val here: List<String>, val noSound: Int, val unreadable: Int) : Outcome
    class Leveled(val id: String, val needed: Boolean) : Outcome
    data object ModelReady : Outcome
    data object PackReady : Outcome
    /** [why]: what each place that did not work said. */
    class BackedUp(/** What stopped it, and whether that was in the Drive. */ val why: List<Pair<String, Boolean>>, /** Recordings that could not be read, and are not in it. */ val damaged: Int = 0, /** The same in words, with the names of the places. */ val said: String? = null) : Outcome
    /** [goesOn]: this phone goes on with that backup from now on. Null when it had one already. */
    class Restored(val what: app.hed.backup.Backup.Restored, val goesOn: Boolean?) : Outcome
    /** Android ended it. What was done so far is kept. */
    data object Stopped : Outcome
    data object NotModel : Outcome
    /** A model waits for a connection that costs nothing. */
    data object NotWifi : Outcome
    /** The project page did not answer. */
    data object NoPage : Outcome
    /** The computer at home did not answer. */
    data object Away : Outcome
    /** Bringing back stopped in the middle, and not because of the computer at home. */
    data object Cut : Outcome
    data object NoSpace : Outcome
    data object Failed : Outcome
}

object Jobs {
    /** The job that runs now: what it is, how much of it is done, and whether its window was closed. */
    data class Now(val job: Job, val progress: Float = 0f, val hidden: Boolean = false)

    val now = MutableStateFlow<Now?>(null)
    val outcomes = MutableStateFlow<List<Outcome>>(emptyList())
    @Volatile var cancelled = false
        private set
    /** Android ended it, and not the owner. */
    @Volatile var timedOut = false
        private set
    internal val queue = Channel<Job>(Channel.UNLIMITED)

    fun start(ctx: Context, job: Job) {
        queue.trySend(job)
        ctx.startForegroundService(Intent(ctx, JobService::class.java))
    }

    fun cancel(byAndroid: Boolean = false) {
        timedOut = byAndroid
        cancelled = true
    }

    internal fun begin(job: Job) {
        cancelled = false
        timedOut = false
        now.value = Now(job)
    }

    fun hide() = now.update { it?.copy(hidden = true) }
    fun shown(o: Outcome) = outcomes.update { it - o }

    fun name(job: Job) = when (job) {
        is Job.Export -> R.string.job_export
        is Job.Create -> R.string.job_create
        is Job.Import -> R.string.job_import
        is Job.Level -> R.string.job_level
        is Job.Quote, is Job.Text -> R.string.job_export
        is Job.SpeechModel -> R.string.job_model
        is Job.Backup -> if (job.look == app.hed.backup.Backup.Look.ALL) R.string.job_check else R.string.job_backup
        is Job.Restore -> R.string.job_restore
    }
}

class JobService : Service() {
    private lateinit var library: Library
    private lateinit var making: Making
    private lateinit var exports: Exports
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var told = 0L

    override fun onCreate() {
        library = Library.get(this)
        making = Making(this, library.store, library.copies)
        exports = Exports(this, making)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.job_channel), NotificationManager.IMPORTANCE_LOW))
        News.channel(this)
        scope.launch {
            making.clean()
            // Files that were lent to other apps yesterday
            exports.root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach(File::deleteRecursively)
            for (job in Jobs.queue) {
                Jobs.begin(job)
                val outcome = try {
                    run(job)
                } catch (_: CancellationException) {
                    if (job is Job.Restore) library.refresh()
                    if (Jobs.timedOut) Outcome.Stopped.also { stopped() } else null
                } catch (_: Making.NoSpace) {
                    Outcome.NoSpace
                } catch (_: Model.NoSpace) {
                    Outcome.NoSpace
                } catch (_: Pack.NoSpace) {
                    Outcome.NoSpace
                } catch (_: Pack.NotPack) {
                    Outcome.NotModel
                } catch (_: Model.NotModel) {
                    Outcome.NotModel
                } catch (_: Gate.NotWifi) {
                    Outcome.NotWifi
                } catch (_: Gate.Away) {
                    if ((job as? Job.SpeechModel)?.web == true) Outcome.NoPage else Outcome.Away
                } catch (_: app.hed.backup.Backup.Lost) {
                    if (job is Job.Restore) library.refresh() // what came before the break is here already
                    if ((job as? Job.Restore)?.from != null) Outcome.Cut else Outcome.Away
                } catch (_: app.hed.backup.Backup.NoRoom) {
                    library.refresh()
                    Outcome.NoSpace
                } catch (e: app.hed.backup.Place.Refused) {
                    Outcome.BackedUp(listOf(e.why.name to ((job as? Job.Restore)?.from == Backups.DRIVE)))
                } catch (e: Exception) {
                    // The kind of error and the line, never a name or a title
                    Log.w("HED", "job ${job.javaClass.simpleName}: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                    Outcome.Failed
                }
                if (outcome !is Outcome.Share) lent?.deleteRecursively() // cancelled, failed, or already saved elsewhere
                lent = null
                Jobs.now.value = null
                if (outcome != null) Jobs.outcomes.update { it + outcome }
                if (outcome is Outcome.Imported || outcome is Outcome.Created) Automation.look(this@JobService)
                withContext(Dispatchers.Main) { rest() }
            }
        }
        scope.launch {
            Texts.waiting.collect { w ->
                if (w.isEmpty()) return@collect
                Texts.work(this@JobService) { report() }
                withContext(Dispatchers.Main) { rest() }
            }
        }
    }

    private fun rest() {
        if (Jobs.now.value == null && Jobs.queue.isEmpty && Texts.idle) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            if (Jobs.now.value != null) Jobs.cancel() else Texts.cancelAll()
        } else {
            val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            val again = intent?.takeIf { it.action == News.AGAIN }?.getStringArrayListExtra(News.KEYS)
            try {
                startForeground(NOTIFICATION, notification(Jobs.now.value), type)
            } catch (e: IllegalStateException) {
                // After the hours of a day only the open app may begin, and this came from a notification.
                if (again == null) throw e
                scope.launch { News.tell(this@JobService, again, News.Why.STOPPED) }
                return START_NOT_STICKY
            }
            // A job that ended before this call has already asked to leave the foreground.
            if (again == null) rest() else scope.launch {
                Texts.again(this@JobService, again)
                withContext(Dispatchers.Main) { rest() }
            }
        }
        return START_NOT_STICKY
    }

    /** Android allows a few hours of this a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Jobs.cancel(byAndroid = true)
        val lost = Texts.cancelAll()
        scope.launch { News.tell(this@JobService, lost, News.Why.STOPPED) }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    /** Nobody may be looking at the app when it happens. */
    private fun stopped() = getSystemService(NotificationManager::class.java).notify(
        STOPPED, Notification.Builder(this, CHANNEL).setSmallIcon(D.drawable.ic_edit).setContentTitle(getString(R.string.job_stopped)).setContentText(getString(R.string.job_stopped_text))
            .setStyle(Notification.BigTextStyle().bigText(getString(R.string.job_stopped_text))).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build(),
    )

    override fun onBind(intent: Intent?) = null

    private fun report(done: Float) {
        Jobs.now.update { it?.copy(progress = done) }
        report()
    }

    private fun report() {
        val t = System.currentTimeMillis()
        if (t - told < 1000) return
        told = t
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(Jobs.now.value))
    }

    /** For the files of the job that runs now. */
    /** What to say about the places that did not work, by name. Null when nothing is known about them. */
    private fun named(b: Backups, failed: List<Pair<app.hed.backup.Place, String>>): String? {
        if (failed.isEmpty()) return null
        val all = b.status().associateBy { it.place.id }
        val of = failed.mapNotNull { (p, why) -> all[p.id]?.let { it to why } }
        if (of.isEmpty()) return null
        if (of.size > 1) return getString(R.string.backup_needs, of.joinToString(", ") { "\u2068${nameOf(it.first)}\u2069" })
        val (s, why) = of.single()
        val reason = app.hed.backup.Place.Why.entries.firstOrNull { it.name == why } ?: return null
        val what = placeProblem(reason, s.place, nameOf(s))
        return if (nameOf(s) in what) what else getString(R.string.backup_needs_one, nameOf(s), what)
    }

    private fun room(): File = File(exports.root, System.nanoTime().toString()).also { it.mkdirs(); lent = it }
    private var lent: File? = null

    private suspend fun run(job: Job): Outcome? {
        val cancelled = { Jobs.cancelled }
        val store = library.store
        when (job) {
            is Job.Export -> {
                val dir = room()
                val files = job.ids.mapIndexed { i, id -> exports.sound(store.dir(id), job.choice, dir, cancelled) { report((i + it) / job.ids.size) } }
                if (job.to == null) return Outcome.Share(files.map { FileProvider.getUriForFile(this, "$packageName.files", it) }, preview = exports.preview(job.ids.map(store::dir)), ids = job.ids)
                exports.save(files, dir, job.to, job.folder, job.choice.container.mime)
                return Outcome.Saved(files.size)
            }
            is Job.Create -> {
                val d = making.recording(job.parts.map { store.dir(it.first) to it.second }, job.title, job.startedAt, cancelled, ::report)
                library.refresh()
                return Outcome.Created(listOf(d.id))
            }
            is Job.Import -> {
                val all = job.uris.mapIndexed { i, uri -> making.import(uri, cancelled) { report((i + it) / job.uris.size) } }
                library.refresh()
                return Outcome.Imported(
                    all.filterIsInstance<Making.Imported.Done>().map { it.id }, all.filterIsInstance<Making.Imported.Here>().map { it.id },
                    all.count { it is Making.Imported.NoSound }, all.count { it is Making.Imported.Unreadable },
                )
            }
            is Job.Quote -> {
                val d = store.dir(job.id)
                val info = d.readInfo()
                val user = d.readUser()
                val name = resources.fileName(store.fileName, info, user, Container.M4A.extension)
                val out = File(room(), name)
                making.export(d, FileChoice(), name.substringBeforeLast('.'), out, cancelled, user.edits + Op(Op.Type.KEEP, job.from, job.to), ::report)
                // The words come from the transcript and not from the screen, because some of them may be hidden from others.
                val said = exports.said(d, user.edits + Op(Op.Type.KEEP, job.from, job.to))
                return Outcome.Share(listOf(FileProvider.getUriForFile(this, "$packageName.files", out)), text = said, preview = said.takeIf { user.edits.hidden(info.frames).any { it.from < job.to && it.to > job.from } }, ids = listOf(job.id))
            }
            is Job.SpeechModel -> {
                val pack = job.pack ?: job.uri?.let { u -> contentResolver.openInputStream(u)?.use(Pack::of) }
                if (pack == null) {
                    if (job.web) Project.File.SPEECH.let { f -> Gate(this).download(f, cancelled) { from, size -> Model(this).import(from, size, f.sha256, cancelled, ::report) } }
                    else if (job.uri == null) Gate(this).model(cancelled, ::report) else Model(this).import(job.uri, cancelled, ::report)
                    return Outcome.ModelReady
                }
                if (job.web) Gate(this).download(Project.File.of(pack.id), cancelled) { from, size -> pack.import(this, from, size, cancelled, ::report) }
                else if (job.uri == null) Gate(this).pack(pack.id) { from, size -> pack.import(this, from, size, cancelled, ::report) } else {
                    val size = contentResolver.openAssetFileDescriptor(job.uri, "r")?.use { it.length } ?: -1
                    contentResolver.openInputStream(job.uri)!!.use { pack.import(this, it, size, cancelled, ::report) }
                }
                Meanings.update(this)
                return Outcome.PackReady
            }
            is Job.Backup -> {
                val b = Backups(this, store)
                val said = b.run(job.look, cancelled, ::report)
                if (said.isEmpty()) return null // every place was turned off meanwhile
                val failed = said.mapNotNull { (p, why) -> why?.let { p to it } }
                return Outcome.BackedUp(failed.map { (p, why) -> why to (p is app.hed.backup.DrivePlace) }, said.filterValues { it == null }.keys.maxOfOrNull { b.state(it).damaged } ?: 0, named(b, failed))
            }
            is Job.Restore -> {
                val b = Backups(this, store)
                val r = try { Bringing.restore(this, b, job, cancelled, ::report) } finally { AutoBackup.schedule(this) }
                library.refresh()
                return Outcome.Restored(r, if (job.had) null else b.ready)
            }
            is Job.Text -> {
                val dir = room()
                val files = job.ids.mapIndexedNotNull { i, id ->
                    exports.text(store.dir(id), job.format, job.times, dir).also {
                        report((i + 1f) / job.ids.size)
                        if (cancelled()) throw CancellationException()
                    }
                }
                if (job.to == null) return Outcome.Share(files.map { FileProvider.getUriForFile(this, "$packageName.files", it) }, job.format.mime, preview = exports.preview(job.ids.map(store::dir)), ids = job.ids)
                exports.save(files, dir, job.to, job.folder, job.format.mime)
                return Outcome.Saved(files.size)
            }
            is Job.Level -> {
                val d = store.dir(job.id)
                val info = d.readInfo()
                val db = Render.loudness(File(d.dir, info.file), d.readUser().edits.kept(info.frames), cancelled, ::report)
                val needed = kotlin.math.abs(db) >= 0.5
                if (needed) library.edit(this, job.id) { it.without(Op.Type.LEVEL) + Op(Op.Type.LEVEL, value = db) }
                return Outcome.Leveled(job.id, needed)
            }
        }
    }

    private fun notification(now: Jobs.Now?): Notification {
        val cancel = PendingIntent.getService(this, 3, Intent(this, JobService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val text = Texts.now.value
        val title = now?.let { Jobs.name(it.job) } ?: if (text?.id?.startsWith(Thoughts.WRITE) == true) R.string.write_running else if (text?.id?.startsWith(Thoughts.SUM) == true) R.string.job_sum else if (text != null) R.string.job_text else R.string.job_channel
        val done = now?.progress ?: text?.progress
        return Notification.Builder(this, CHANNEL).setSmallIcon(D.drawable.ic_edit).setContentTitle(getString(title))
            .setContentText(text?.takeIf { now == null && !it.stopping }?.left?.let(resources::left)).setProgress(100, ((done ?: 0f) * 100).toInt(), done == null).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, D.drawable.ic_close), getString(R.string.cancel), cancel).build()).build()
    }

    private companion object {
        const val CHANNEL = "jobs"
        const val NOTIFICATION = 10
        const val STOPPED = 11
        const val CANCEL = "app.hed.CANCEL_JOB"
    }
}

/** Changes the list of edits, and lets the player hear about it. */
suspend fun Library.edit(ctx: Context, id: String, change: (Edits) -> Edits) {
    change(listOf(id)) { u: UserMeta -> u.copy(edits = change(u.edits)) }
    val (frames, edits) = edits(id) ?: return
    val rate = store.dir(id).readInfo().meta.profile.spec.rate
    if (Tuning.edited.value?.id == id) Tuning.edited.value = Tuning.Edited(id, edits, frames, rate)
}
