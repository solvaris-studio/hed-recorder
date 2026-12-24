package app.hed.recorder

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import app.hed.audio.Term
import app.hed.audio.Transcript
import app.hed.data.Library
import app.hed.text.Engine
import app.hed.text.Gate
import app.hed.text.HomeEngine
import app.hed.text.Model
import app.hed.text.Pace
import app.hed.text.PhoneEngine
import app.hed.text.Speeds
import app.hed.text.Terms
import app.hed.text.Voices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.CancellationException

/** Transcriptions and summaries: the one that runs and those that wait. They have a line of their own, so an hour of speech never holds up an export. */
object Texts {
    /** [home]: on the computer at home, and not on the phone. [stopping]: the owner cancelled, and it takes a few seconds to let go. [left]: minutes, or null while nobody can tell. */
    data class Now(val id: String, val progress: Float = 0f, val home: Boolean = false, val stopping: Boolean = false, val left: Int? = null)

    val now = MutableStateFlow<Now?>(null)
    val waiting = MutableStateFlow<List<String>>(emptyList())
    /** What went wrong the last time, as a text to show. */
    val failed = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Ready since the screen last looked. Their copies outside the app still have to be updated. */
    val ready = MutableStateFlow<List<String>>(emptyList())

    /** Texts of messages that do not enter the library. They live only as long as their screen. */
    val quick = MutableStateFlow<Map<String, Transcript>>(emptyMap())
    /** Before the path of a file that is not a recording. */
    const val QUICK = "quick:"
    /** What sort of recording it is, when the owner said so while asking for a summary. */
    private val kinds = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** What the owner asked for, and not only the phone by itself. When it does not work they are told. */
    private val asked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** With no news for so long, what was said about the time left is not true any more. */
    private const val STILL = 180_000L

    @Volatile private var cancelled = false
    private val one = Mutex()
    val idle get() = now.value == null && waiting.value.isEmpty()

    /** Whether there is anything here that can transcribe. */
    fun able(ctx: Context) = Model(ctx).ready || Gate(ctx).active

    fun start(ctx: Context, ids: List<String>) {
        line(ids)
        if (waiting.value.isNotEmpty()) ctx.startForegroundService(Intent(ctx, app.hed.recorder.JobService::class.java))
    }

    private fun line(ids: List<String>) {
        failed.update { it - ids.toSet() }
        alone -= ids.toSet() // the owner asked, so it is not by itself any more
        asked += ids
        waiting.update { w -> w + ids.filter { it !in w && it != now.value?.id } }
    }

    /** From a notification, and not from the screen. What was locked or thrown away meanwhile is left alone. */
    fun again(ctx: Context, ids: List<String>) {
        News.again(ctx, ids)
        line(ids.filter { runCatching { Library.get(ctx).store.dir(Thoughts.recording(it)).let { d -> d.isFinished && d.readUser().isOpen } }.getOrDefault(false) })
    }

    /** Summaries, which wait in the same line. */
    fun sum(ctx: Context, id: String, kind: String? = null) {
        if (kind != null) kinds[id] = kind else kinds.remove(id)
        start(ctx, listOf(Thoughts.SUM + id))
    }

    fun write(ctx: Context, id: String, kind: app.hed.audio.Written.Kind) = start(ctx, listOf(Thoughts.writeKey(id, kind)))

    fun cancel(id: String) {
        waiting.update { it - id }
        alone -= id
        asked -= id
        if (now.value?.id != id) return
        cancelled = true
        now.update { it?.copy(stopping = true) }
    }

    fun forget(id: String) {
        cancel(id)
        quick.update { it - id }
        failed.update { it - id }
        File(id.removePrefix(QUICK)).delete()
    }

    /** Returns what the owner asked for and will not get. */
    fun cancelAll(): List<String> {
        val lost = (listOfNotNull(now.value?.id) + waiting.value).filter { it in asked }
        waiting.value = emptyList()
        alone.clear()
        asked.clear()
        cancelled = true
        now.update { it?.copy(stopping = true) }
        return lost
    }

    /** What to show in the place where [key] would have been. */
    fun problem(key: String, why: News.Why) = if (why != News.Why.UNKNOWN) why.text else if (key.startsWith(Thoughts.WRITE)) R.string.write_failed else if (key.startsWith(Thoughts.SUM)) R.string.sum_failed else R.string.text_failed

    /** What the phone put in the line by itself. When its turn comes it is left alone if it was locked or thrown away meanwhile. */
    val alone: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Works until nothing waits. The model stays in memory between one recording and the next, and leaves it at the end. */
    suspend fun work(ctx: Context, stopped: () -> Boolean = { false }, report: (Float) -> Unit) = one.withLock {
        val gate = Gate(ctx)
        val library = Library.get(ctx)
        val voices = Voices(ctx)
        val home = HomeEngine(ctx, gate, {
            now.value?.id?.takeIf { voices.on && !it.startsWith(QUICK) }?.let { id -> { v: Map<String, FloatArray> -> voices.heard(library.store.dir(id), v) } }
        }) { now.value?.id?.takeIf { !it.startsWith(QUICK) }.orEmpty() }
        val phone = PhoneEngine(ctx)
        val speeds = Speeds(ctx)
        val still = CoroutineScope(Dispatchers.Default).launch {
            now.collectLatest { n ->
                if (n?.left == null) return@collectLatest
                delay(STILL)
                now.update { if (it == n) n.copy(left = null) else it }
                report(n.progress)
            }
        }
        fun paced(pace: Pace) = { p: Float ->
            val left = pace.left(p, SystemClock.elapsedRealtime())
            now.update { it?.copy(progress = p, left = left) }
            report(p)
        }
        /** [seconds]: how long the recording is. Null for a file that nobody measured, and that one teaches nothing about the speed. */
        fun Engine.hear(f: File, terms: List<Term>, draft: File?, seconds: Long?, cancelled: () -> Boolean): Transcript {
            fun known() = (if (this === home) "home " else "phone ") + name
            val pace = Pace(seconds?.toFloat() ?: 1f, begins) { seconds?.let { speeds[known()] } }
            return transcribe(f, terms, draft, cancelled, paced(pace)).also { if (seconds != null) speeds.learn(known(), pace) }
        }
        var away = false
        /** The computer first, because it is quicker. When it cannot, the phone does the same work by itself. */
        fun listen(f: File, draft: File?, seconds: Long?): Transcript {
            val terms = Terms(ctx).all()
            val cancelled = { cancelled || stopped() }
            if (gate.active && !away) try {
                now.update { it?.copy(home = true) }
                return home.hear(f, terms, null, seconds, cancelled)
            } catch (e: Exception) {
                if (e is CancellationException || !Model(ctx).ready) throw e
                away = true // for the rest of this line, so not every recording waits for it
                Log.i("HED", "not at home: ${e.javaClass.simpleName}")
                now.update { it?.copy(home = false, progress = 0f, left = null) }
            }
            return phone.hear(f, terms, draft, seconds, cancelled)
        }
        try {
            while (!stopped()) {
                val id = waiting.value.firstOrNull() ?: break
                cancelled = false
                now.value = Now(id)
                waiting.update { it - id }
                try {
                    if (alone.remove(id) && !runCatching { library.store.dir(Thoughts.recording(id)).readUser().isOpen }.getOrDefault(true)) continue
                    if (id.startsWith(QUICK)) {
                        val f = File(id.removePrefix(QUICK))
                        val t = listen(f, null, null)
                        if (f.exists()) quick.update { it + (id to t) }
                        continue
                    }
                    if (id.startsWith(Thoughts.WRITE)) {
                        val of = Thoughts.recording(id)
                        if (!library.store.dir(of).isFinished) continue
                        now.update { it?.copy(home = true) }
                        Thoughts.write(ctx, gate, of, app.hed.audio.Written.Kind.valueOf(id.removePrefix(Thoughts.WRITE).substringBefore(':')), { cancelled || stopped() }, paced(Pace(1f)))
                        ready.update { it + of }
                        News.tell(ctx, listOf(id))
                        continue
                    }
                    if (id.startsWith(Thoughts.SUM)) {
                        val of = id.removePrefix(Thoughts.SUM)
                        if (!library.store.dir(of).isFinished) continue
                        now.update { it?.copy(home = true) }
                        Thoughts.summarize(ctx, gate, of, kinds[of], { cancelled || stopped() }, paced(Pace(1f)))
                        kinds.remove(of) // not before, because it may be tried again
                        ready.update { it + of }
                        if (library.store.dir(of).insight.exists()) News.tell(ctx, listOf(id))
                        continue
                    }
                    val d = library.store.dir(id)
                    if (!d.isFinished) continue
                    val info = d.readInfo()
                    val t = listen(File(d.dir, info.file), d.draft, info.seconds)
                    library.saveTranscript(id) { t.carry(it) }
                    ready.update { it + id }
                    if (t.words > 0) News.tell(ctx, listOf(id)) else if (id in asked) {
                        failed.update { it + (id to R.string.quick_silent) }
                        News.tell(ctx, listOf(id), News.Why.SILENT)
                    }
                    Automation.look(ctx)
                    Meanings.update(ctx)
                    // After all the transcriptions, so the computer does not change models between one and the next.
                    if (now.value?.home == true && gate.thinks && Thoughts.auto(ctx) && t.words >= Thoughts.ENOUGH) {
                        alone += Thoughts.SUM + id
                        if (id in asked) asked += Thoughts.SUM + id
                        waiting.update { it + (Thoughts.SUM + id) }
                    }
                } catch (_: CancellationException) {
                    // Android ended the work of the night, and this one was asked for: whoever works next goes on with it.
                    if (id in asked && stopped()) waiting.update { listOf(id) + it }
                } catch (e: Exception) {
                    val why = when (e) {
                        is Model.NoSpace -> News.Why.SPACE
                        is Gate.Away -> News.Why.AWAY
                        is Gate.Stranger -> News.Why.STRANGER
                        is Thoughts.Nothing -> News.Why.NOTHING
                        is PhoneEngine.NoMemory -> News.Why.MEMORY
                        else -> News.Why.UNKNOWN
                    }
                    // The kind of error and the line, never what was said
                    if (why == News.Why.UNKNOWN || why == News.Why.MEMORY) Log.w("HED", "text: ${e.javaClass.simpleName} ${e.message?.takeIf { it.startsWith("engine") }} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                    failed.update { it + (id to problem(id, why)) }
                    if (id in asked) News.tell(ctx, listOf(id), why)
                } finally {
                    if (id !in waiting.value) asked -= id
                }
            }
        } finally {
            still.cancel()
            phone.close()
            now.value = null
        }
    }
}

/** New recordings are transcribed by themselves while the phone is charging. Off until the owner turns it on. */
class AutoText : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        scope.launch {
            val library = Library.get(this@AutoText)
            library.refresh()
            val since = since(this@AutoText)
            if (since > 0 && Texts.able(this@AutoText)) {
                val new = library.store.all().filter { d -> d.isFinished && d.done.lastModified() >= since && runCatching { d.readUser().isOpen }.getOrDefault(false) }
                // Android may stop the work between a transcription at home and its summary, so those are looked for too.
                val phone = Model(this@AutoText).name
                val unread = if (!Gate(this@AutoText).thinks || !Thoughts.auto(this@AutoText)) emptyList() else new.filter { d ->
                    !d.insight.exists() && runCatching { d.readTranscript() }.getOrNull()?.let { it.model != phone && it.words >= Thoughts.ENOUGH } == true
                }
                val missing = new.filter { !it.transcript.exists() }.map { it.id } + unread.map { Thoughts.SUM + it.id }
                val more = missing.filter { it !in Texts.waiting.value && it != Texts.now.value?.id && it !in Texts.failed.value }
                Texts.alone += more
                Texts.waiting.value += more
                Texts.work(this@AutoText, { stopped }) {}
            }
            if (!stopped) jobFinished(params, false)
        }
        return true
    }

    /** The time Android gives is over, or the charger was taken out. What is ready is kept, and the rest continues next time. */
    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }

    companion object {
        private const val ID = 4
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        /** When it was turned on. Older recordings are left alone. Zero: off. */
        fun since(ctx: Context) = prefs(ctx).getLong("autoText", 0)

        fun turn(ctx: Context, on: Boolean) {
            prefs(ctx).edit().putLong("autoText", if (on) System.currentTimeMillis() else 0).apply()
            schedule(ctx)
        }

        fun schedule(ctx: Context) {
            val s = ctx.getSystemService(JobScheduler::class.java)
            if (since(ctx) == 0L) return s.cancel(ID)
            if (s.getPendingJob(ID) != null) return
            s.schedule(JobInfo.Builder(ID, ComponentName(ctx, AutoText::class.java)).setRequiresCharging(true).setRequiresBatteryNotLow(true).setPeriodic(3_600_000).build())
        }
    }
}
