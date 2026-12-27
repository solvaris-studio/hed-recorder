package app.hed.recorder

import android.annotation.SuppressLint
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
import app.hed.text.Ended
import app.hed.text.Engine
import app.hed.text.Gate
import app.hed.text.HomeEngine
import app.hed.text.Line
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
@SuppressLint("StaticFieldLeak") // the only context kept is the application's, which lives as long as the process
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
    const val QUICK = Ended.QUICK
    /** What sort of recording it is, when the owner said so while asking for a summary. */
    private val kinds = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** What the owner asked for, and not only the phone by itself. When it does not work they are told. */
    private val asked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** What was asked for is also on the disk, so it is still there after the app was ended. Null until [open]. */
    @Volatile internal var disk: Line? = null
    private var process: Context? = null
    /** Asked for and not in the line: read from the disk, or until the computer answers, or until Android lets it go on. */
    private val held = mutableListOf<String>()
    /** How often each was begun with nothing to show for it. */
    private val tries = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** How often the computer took each and could not do it. Unlike [tries] it stays from one turn to the next. */
    private val broke = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** After this many it is not sent again by itself. */
    private const val BROKEN = 3
    /** Locked already when they were asked for. */
    private val shut: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** With no news for so long, what was said about the time left is not true any more. */
    private const val STILL = 180_000L

    @Volatile private var cancelled = false
    private val one = Mutex()

    /** Goes up with every question. Asking for what is in the line already changes nothing else. */
    internal val asks = MutableStateFlow(0)

    /** Not what the phone or a rule put in line by itself and nobody asked for: that waits for their own run, which ends when Android says so. */
    fun forOwner(id: String) = id !in alone || id in asked

    /** Somebody waits for a text, in the line or right now. `AutoText` may be the one that has it, and may be stopped and put it back. */
    val wanted get() = waiting.value.any(::forOwner) || now.value?.id?.let { it in asked } == true

    /** Whether there is anything here that can transcribe. */
    fun able(ctx: Context) = Model(ctx).ready || Gate(ctx).active

    fun start(ctx: Context, ids: List<String>) {
        open(ctx)
        line(ids, ids.filter { !it.startsWith(QUICK) && found(ctx, it) == Line.Found.LOCKED })
        if (waiting.value.isNotEmpty()) ctx.startForegroundService(Intent(ctx, app.hed.recorder.JobService::class.java))
    }

    /** [locked]: those of them that are locked now, and are wanted all the same. */
    @Synchronized internal fun line(ids: List<String>, locked: Collection<String> = emptyList()) {
        val all = ids.toSet()
        failed.update { it - all }
        alone -= all // the owner asked, so it is not by itself any more
        asked += ids
        held -= all
        tries.keys -= all
        broke.keys -= all
        shut -= all
        shut += locked
        val on = now.value
        waiting.update { w ->
            // What runs and is letting go is taken again. A message on the screen does not wait behind a long line that came back.
            val (quick, other) = ids.filter { it !in w && (it != on?.id || on.stopping) }.partition { it.startsWith(QUICK) }
            quick + w + other
        }
        save()
        asks.update { it + 1 }
    }

    /** From a notification, and not from the screen. What was locked or thrown away meanwhile is left alone. */
    fun again(ctx: Context, ids: List<String>) {
        News.again(ctx, ids)
        open(ctx)
        line(ids.filter { found(ctx, it) == Line.Found.OPEN })
    }

    /** Summaries, which wait in the same line. */
    fun sum(ctx: Context, id: String, kind: String? = null) {
        open(ctx) // or what was saved would put its own kind over this one later
        if (kind != null) kinds[id] = kind else kinds.remove(id)
        start(ctx, listOf(Thoughts.SUM + id))
    }

    fun write(ctx: Context, id: String, kind: app.hed.audio.Written.Kind) = start(ctx, listOf(Thoughts.writeKey(id, kind)))

    @Synchronized fun cancel(id: String) {
        waiting.update { it - id }
        held -= id
        alone -= id
        asked -= id
        shut -= id
        tries.remove(id)
        broke.remove(id)
        if (now.value?.id == id) {
            cancelled = true
            now.update { it?.copy(stopping = true) }
        }
        save()
    }

    /** Whether somebody still has it, or has something to say about it. Asked in this order, which follows how [work] moves it, so nothing is missed in between. */
    fun holds(id: String) = id in waiting.value || now.value?.id == id || id in quick.value || id in failed.value

    fun forget(id: String) {
        cancel(id)
        quick.update { it - id }
        failed.update { it - id }
        File(id.removePrefix(QUICK)).delete()
    }

    /** The owner cancelled: nothing of it is kept. */
    @Synchronized fun cancelAll() {
        waiting.value = emptyList()
        held.clear()
        alone.clear()
        asked.clear()
        shut.clear()
        tries.clear()
        broke.clear()
        cancelled = true
        now.update { it?.copy(stopping = true) }
        save()
    }

    /** Android's time for today is over. Nothing goes on now, and what was asked for is kept until the app is opened. Returns it. */
    @Synchronized fun pause(): List<String> {
        val kept = (listOfNotNull(now.value?.id) + waiting.value).distinct().filter { it in asked && !it.startsWith(QUICK) }
        held += kept.filter { it !in held }
        waiting.value = emptyList()
        alone.clear()
        asked.retainAll(held.toSet())
        cancelled = true
        now.update { it?.copy(stopping = true) }
        save()
        return kept
    }

    // What is saved

    /** Reads what was asked for and not done when the app was last ended. Before anything is added, or the next saving would forget it. */
    fun open(ctx: Context) {
        val often = synchronized(this) {
            if (disk != null) return
            process = ctx.applicationContext
            restore(Line(File(ctx.noBackupFilesDir, "line.json"))) { found(ctx, it) }
        }
        if (often.isNotEmpty()) News.tell(ctx, often, News.Why.UNKNOWN)
    }

    /** What was saved is kept aside until [resume]. Returns what was begun too often: only "try again" begins that. */
    @Synchronized internal fun restore(from: Line, found: (String) -> Line.Found): List<String> {
        val (back, often) = Line.sort(from.read()) { found(it.key) }
        for (i in back) {
            if (i.key !in held) held += i.key
            asked += i.key
            tries[i.key] = i.tries
            broke[i.key] = i.broke
            if (i.locked) shut += i.key
        }
        for (i in back + often) if (i.key.startsWith(Thoughts.SUM)) i.kind?.let { kinds[Thoughts.recording(i.key)] = it }
        failed.update { f -> f + often.associate { it.key to problem(it.key, News.Why.UNKNOWN) } }
        disk = from
        save()
        return often.map { it.key }
    }

    /** As it is now. What cannot be read counts as gone. */
    private fun found(ctx: Context, key: String) = runCatching {
        val d = Library.get(ctx).store.dir(Thoughts.recording(key))
        val user = d.readUser()
        if (!d.isFinished || user.deletedAt != 0L) Line.Found.GONE else if (user.locked) Line.Found.LOCKED else Line.Found.OPEN
    }.getOrDefault(Line.Found.GONE)

    /** What was asked for: the one that runs, those in the line and those kept aside. */
    @Synchronized private fun save() {
        val to = disk ?: return
        // The line is looked at first. What leaves it meanwhile is already the one that runs. One that was put aside stays in its place.
        val all = waiting.value.let { w -> listOfNotNull(now.value?.id?.takeIf { it !in held }) + w + held }
        val items = all.distinct().filter { it in asked && !it.startsWith(QUICK) }
            .map { Line.Item(it, if (it.startsWith(Thoughts.SUM)) kinds[Thoughts.recording(it)] else null, it in shut, tries[it] ?: 0, broke[it] ?: 0) }
        // A full disk must not end the app.
        runCatching {
            to.write(items)
            if (items.isNotEmpty()) process?.let(LineJob::schedule)
        }.onFailure { Log.w("HED", "line: ${it.javaClass.simpleName}") }
    }

    /**
     * Takes back into the line what was kept aside and can be done now. True when something that was asked for waits there.
     * It asks whether the computer answers, so not on the main thread.
     */
    fun resume(ctx: Context): Boolean {
        open(ctx)
        if (synchronized(this) { held.isNotEmpty() }) {
            val gate = Gate(ctx)
            val home = gate.active && runCatching { gate.hello() }.isSuccess
            val moved = back(Model(ctx).ready, home) { found(ctx, it) }
            if (moved.isNotEmpty()) News.again(ctx, moved)
        }
        return waiting.value.any { it in asked }
    }

    /** [phone]: there is a model here. [home]: the computer answers, and only it makes summaries and the other texts. Returns what went back into the line. */
    @Synchronized internal fun back(phone: Boolean, home: Boolean, found: (String) -> Line.Found): List<String> {
        val moved = mutableListOf<String>()
        for (key in held.toList()) {
            val f = found(key)
            if (f == Line.Found.GONE || f == Line.Found.LOCKED && key !in shut) {
                held -= key // thrown away or locked since it was asked for
                asked -= key
                shut -= key
                tries.remove(key)
                broke.remove(key)
            } else if (home || phone && !key.startsWith(Thoughts.SUM) && !key.startsWith(Thoughts.WRITE)) {
                val on = now.value
                // The one that runs and goes on stays where it is: [ended] says where it goes, and that may be back here.
                if (key == on?.id && !on.stopping) continue
                held -= key
                // A rule, or the phone by itself, may have put it in the line meanwhile. Once is enough.
                if (key !in waiting.value) moved += key
            }
        }
        alone -= moved.toSet()
        failed.update { it - moved.toSet() }
        waiting.update { it + moved }
        save()
        return moved
    }

    /** Asked for when Android lets nothing begin: it is kept, and begins when the app is opened. */
    fun aside(ctx: Context, ids: List<String>) {
        open(ctx)
        keep(ids.filter { found(ctx, it) == Line.Found.OPEN })
    }

    @Synchronized internal fun keep(ids: List<String>) {
        asked += ids
        held += ids.filter { it !in held && it !in waiting.value }
        tries.keys -= ids.toSet()
        broke.keys -= ids.toSet()
        failed.update { it - ids.toSet() }
        save()
    }

    /** Kept aside: [resume] takes it up, and whoever works by itself leaves it alone. */
    @Synchronized fun kept(id: String) = id in held

    /** Something that was asked for is not done: it runs, waits or is kept aside. */
    @Synchronized fun left() = held.isNotEmpty() || (listOfNotNull(now.value?.id) + waiting.value).any { it in asked && !it.startsWith(QUICK) }

    /** Counted and written down before the work, so that one that ends the app is not begun for ever. */
    @Synchronized internal fun begun(id: String) {
        if (id !in asked) return
        tries.merge(id, 1, Int::plus)
        save()
    }

    /** Some of it was heard and kept, so it goes on from there, and it is not this one that ends the app. */
    @Synchronized internal fun heard(id: String) {
        if (tries.remove(id) != null) save()
    }

    /** The computer at home did not answer, or could not do it now, so what was asked for is kept until it answers. A phone that it no longer knows will not be answered. */
    internal fun later(e: Exception) = News.Why.of(e).let { it != null && it != News.Why.STRANGER }

    /** How the turn of something that failed ended. */
    internal fun failure(e: Exception) = if (!later(e)) End.FAILED else if (News.Why.of(e) == News.Why.HOME_FAILED) End.BROKE else End.AWAY

    /** How the turn of something in the line ended. [AWAY]: the computer did not do it, see [later]. [BROKE]: it tried, and could not. [STOPPED]: before it was done. */
    internal enum class End { DONE, FAILED, AWAY, BROKE, STOPPED }
    internal enum class Next { GONE, ASIDE, FIRST }

    /**
     * Where something goes after its turn. What nobody asked for, or what the owner cancelled, is gone. [aside]: it was put aside while it ran,
     * as the end of Android's time does. [stopped]: whoever worked on it was ended, and whoever works next takes it first.
     */
    internal fun next(end: End, asked: Boolean, aside: Boolean, stopped: Boolean) = when {
        !asked -> Next.GONE
        end == End.AWAY -> Next.ASIDE
        end != End.STOPPED -> Next.GONE
        aside -> Next.ASIDE
        stopped -> Next.FIRST
        else -> Next.GONE
    }

    @Synchronized internal fun ended(id: String, end: End, stopped: Boolean) {
        tries.remove(id)
        // What the computer cannot do may never work, so it is kept for it only a few times.
        val how = if (end != End.BROKE) end else if ((broke.merge(id, 1, Int::plus) ?: 1) < BROKEN) End.AWAY else End.FAILED
        when (next(how, id in asked, id in held, stopped)) {
            Next.GONE -> held -= id
            Next.ASIDE -> if (id !in held) held += id
            Next.FIRST -> waiting.update { listOf(id) + (it - id) }
        }
        if (id !in waiting.value && id !in held) {
            asked -= id
            shut -= id
            broke.remove(id)
        }
        save()
    }

    /** The summary that follows a transcription by itself. When Android's time ran out meanwhile it waits with the others, and after Cancel there is none. */
    @Synchronized internal fun follow(id: String) {
        val sum = Thoughts.SUM + id
        if (cancelled) {
            if (id !in asked) return
            asked += sum
            if (sum !in held) held += sum
        } else {
            if (sum !in waiting.value) {
                alone += sum
                waiting.update { it + sum }
            }
            if (id in asked) asked += sum
        }
    }

    /** What to show in the place where [key] would have been. */
    fun problem(key: String, why: News.Why) = if (why != News.Why.UNKNOWN) why.text else if (key.startsWith(Thoughts.WRITE)) R.string.write_failed else if (key.startsWith(Thoughts.SUM)) R.string.sum_failed else R.string.text_failed

    /** What the phone put in the line by itself. When its turn comes it is left alone if it was locked or thrown away meanwhile. */
    val alone: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Works until nothing waits that it [takes]. The model stays in memory between one recording and the next, and leaves it at the end. */
    suspend fun work(ctx: Context, stopped: () -> Boolean = { false }, takes: (String) -> Boolean = { true }, report: (Float) -> Unit) = one.withLock {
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
            val show = paced(pace)
            return transcribe(f, terms, draft, cancelled) { p ->
                // The computer at home keeps nothing on the way, so there it says nothing about the next time.
                if (draft != null && p > begins) now.value?.id?.let(::heard)
                show(p)
            }.also { if (seconds != null) speeds.learn(known(), pace) }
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
                val id = waiting.value.firstOrNull(takes) ?: break
                cancelled = false
                now.value = Now(id)
                waiting.update { it - id }
                begun(id)
                var end = End.DONE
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
                    if (!d.isFinished || d.isAway) continue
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
                    if (now.value?.home == true && gate.thinks && Thoughts.auto(ctx) && t.words >= Thoughts.ENOUGH) follow(id)
                } catch (_: CancellationException) {
                    end = End.STOPPED // by the owner, or by Android: [ended] tells them apart
                } catch (e: Exception) {
                    end = if (id.startsWith(QUICK)) End.FAILED else failure(e)
                    val why = News.Why.of(e) ?: when (e) {
                        is Model.NoSpace -> News.Why.SPACE
                        is Thoughts.Nothing -> News.Why.NOTHING
                        is PhoneEngine.NoMemory -> News.Why.MEMORY
                        else -> News.Why.UNKNOWN
                    }
                    // The kind of error and the line, never what was said
                    if (why == News.Why.UNKNOWN || why == News.Why.MEMORY || why == News.Why.HOME_FAILED) Log.w("HED", "text: ${e.javaClass.simpleName} ${(e as? Gate.HomeFailed)?.kind ?: e.message?.takeIf { it.startsWith("engine") }} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                    failed.update { it + (id to problem(id, why)) }
                    if (id in asked) News.tell(ctx, listOf(id), why)
                } finally {
                    ended(id, end, stopped())
                }
            }
        } finally {
            still.cancel()
            phone.close()
            now.value = null
        }
    }
}

/** What was asked for and is not done goes on while the phone is charging, also when nobody opens the app after it was ended or the phone restarted. */
class LineJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        scope.launch {
            // Somebody in this process may be on it already.
            if (Texts.now.value == null && Texts.resume(this@LineJob)) Texts.work(this@LineJob, { stopped }, Texts::forOwner) {}
            // What is left is tried again later.
            if (!stopped) jobFinished(params, Texts.left())
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }

    companion object {
        private const val ID = 13

        fun schedule(ctx: Context) {
            val s = ctx.getSystemService(JobScheduler::class.java)
            // Never over one that waits or runs: that would end it.
            if (s.getPendingJob(ID) != null) return
            s.schedule(
                JobInfo.Builder(ID, ComponentName(ctx, LineJob::class.java)).setRequiresCharging(true).setRequiresBatteryNotLow(true).setPersisted(true)
                    // Not at once: whoever asked just now has a service of its own, which shows how far it is.
                    .setMinimumLatency(60_000).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_LINEAR).build(),
            )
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
                Texts.resume(this@AutoText) // what was asked for goes first
                val new = library.store.all().filter { d -> d.isFinished && d.done.lastModified() >= since && runCatching { d.readUser().isOpen }.getOrDefault(false) }
                // Android may stop the work between a transcription at home and its summary, so those are looked for too.
                val phone = Model(this@AutoText).name
                val unread = if (!Gate(this@AutoText).thinks || !Thoughts.auto(this@AutoText)) emptyList() else new.filter { d ->
                    !d.insight.exists() && runCatching { d.readTranscript() }.getOrNull()?.let { it.model != phone && it.words >= Thoughts.ENOUGH } == true
                }
                val missing = new.filter { !it.isAway && !it.transcript.exists() }.map { it.id } + unread.map { Thoughts.SUM + it.id }
                val more = missing.filter { it !in Texts.waiting.value && it != Texts.now.value?.id && it !in Texts.failed.value && !Texts.kept(it) }
                Texts.alone += more
                // The line is changed by other threads too.
                Texts.waiting.update { line -> line + more.filter { it !in line && it != Texts.now.value?.id } }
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
            if (!anew(s.getPendingJob(ID)?.isPersisted)) return
            s.schedule(JobInfo.Builder(ID, ComponentName(ctx, AutoText::class.java)).setRequiresCharging(true).setRequiresBatteryNotLow(true).setPersisted(true).setPeriodic(3_600_000).build())
        }
    }
}
