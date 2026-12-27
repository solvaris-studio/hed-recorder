package app.hed.recorder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.util.Log
import app.hed.audio.Container
import app.hed.audio.Making
import app.hed.audio.Op
import app.hed.audio.RecorderService
import app.hed.audio.RecordingDir
import app.hed.audio.Render
import app.hed.audio.Status
import app.hed.audio.hasRoom
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.noRoom
import app.hed.rules.Do
import app.hed.rules.Due
import app.hed.rules.Entry
import app.hed.rules.Facts
import app.hed.rules.Miss
import app.hed.rules.On
import app.hed.rules.Phone
import app.hed.rules.Reason
import app.hed.rules.Rule
import app.hed.rules.Rules
import app.hed.rules.Runs
import app.hed.rules.State
import app.hed.rules.Step
import app.hed.rules.Tried
import app.hed.rules.Verdict
import app.hed.rules.Went
import app.hed.rules.fill
import app.hed.rules.holds
import app.hed.rules.stillSeen
import app.hed.rules.tryAgain
import app.hed.rules.verdict
import app.hed.text.Gate
import app.hed.text.TextFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import app.hed.audio.R as A

/** Wakes the rules up, does what they say, and writes down what really happened. */
object Automation {
    /** Goes up whenever a rule or the journal changed. */
    val changed = MutableStateFlow(0)
    private val one = Mutex()

    fun rules(ctx: Context) = Rules(ctx.filesDir)
    private fun touch() = changed.update { it + 1 }

    // How things stand

    private fun Context.may(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** [standing]: null asks whether the app really waits now. */
    fun phone(ctx: Context, standing: Boolean? = null): Phone {
        val gate = Gate(ctx)
        val b = Backups(ctx, Library.get(ctx).store)
        val hooks = gate.hooks()
        val trees = ctx.contentResolver.persistedUriPermissions.filter { it.isReadPermission && it.isWritePermission }.mapTo(HashSet()) { it.uri.toString() }
        return Phone(
            ctx.may(Manifest.permission.RECORD_AUDIO), ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled(), ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
            ctx.may(Manifest.permission.READ_CALENDAR), ctx.may(Manifest.permission.BLUETOOTH_CONNECT), standing ?: RecorderService.standing(ctx),
            Texts.able(ctx), gate.active && gate.thinks, b.somewhere, hooks.mapTo(HashSet()) { it.id }, hooks.filter { it.text }.mapTo(HashSet()) { it.id }, trees::contains,
        )
    }

    private fun facts(ctx: Context, at: Long = System.currentTimeMillis()): Facts {
        val b = ctx.getSystemService(BatteryManager::class.java)
        val c = ctx.getSystemService(ConnectivityManager::class.java)
        val t = LocalTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
        return Facts(b.isCharging, b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), c.getNetworkCapabilities(c.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true, t.hour * 60 + t.minute)
    }

    /** What was said is read only for a rule that asks about it. */
    private fun facts(ctx: Context, d: RecordingDir, r: Rule): Facts {
        val info = d.readInfo()
        val t = if (r.on.on == On.TEXT && (r.only.word.isNotBlank() || r.only.speaker.isNotBlank())) d.readTranscript() else null
        return facts(ctx).copy(seconds = info.seconds, profile = info.meta.profile.id, said = t?.paragraphs?.joinToString(" ") { it.text }, speakers = t?.names?.values?.toList())
    }

    /** What a name may be made of. A rule keeps each word as it was written, so the words of every language of the app are known. */
    private fun values(ctx: Context, at: Long, about: String, profile: String): Map<String, String> {
        val l = ctx.resources.configuration.locales[0]
        val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        val all = listOf(
            Triple(R.string.word_date, "date", DateFormat.getDateInstance(DateFormat.SHORT, l).format(Date(at))), Triple(R.string.word_time, "time", android.text.format.DateFormat.getTimeFormat(ctx).format(Date(at))),
            Triple(R.string.word_day, "day", t.format(DateTimeFormatter.ofPattern("EEEE", l))), Triple(R.string.word_event, "event", about), Triple(R.string.word_kind, "kind", ctx.resources.profileName(profile)),
        )
        // This is on the way to a recording that a rule starts. A language that cannot be read is left out, and never stops it.
        val others = LANGUAGES.flatMap { tag -> runCatching { ctx.speaking(tag).let { there -> all.map { (r, _, v) -> there.getString(r).lowercase() to v } } }.getOrDefault(emptyList()) }
        // The language of the screen and English come last, and so they have the last word.
        return (others + all.flatMap { (r, e, v) -> listOf(ctx.getString(r).lowercase() to v, e to v) }).toMap()
    }

    // What is coming

    private const val HORIZON = 7 * 86_400_000L
    private const val LATE = 15 * 60_000L

    /** The events of the next days, except the ones the owner declined and the ones that take whole days. */
    private fun events(ctx: Context, r: Rule, from: Long): List<Due> {
        if (!ctx.may(Manifest.permission.READ_CALENDAR)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { android.content.ContentUris.appendId(it, from); android.content.ContentUris.appendId(it, from + HORIZON) }.build()
        val out = mutableListOf<Due>()
        ctx.contentResolver.query(
            uri, arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.TITLE, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS),
            null, null, CalendarContract.Instances.BEGIN,
        )?.use {
            while (it.moveToNext()) {
                val title = it.getString(2).orEmpty()
                if (it.getLong(0) <= from || it.getInt(3) != 0 || !it.isNull(4) && it.getInt(4) == CalendarContract.Events.STATUS_CANCELED || it.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                if (r.on.event.isBlank() || app.hed.rules.said(title, r.on.event)) out += Due(r.id, it.getLong(0), title, it.getLong(1))
            }
        }
        return out
    }

    /** The next times of one rule, the nearest first. */
    fun next(ctx: Context, r: Rule, count: Int = 1): List<Due> {
        val now = System.currentTimeMillis()
        return when (r.on.on) {
            On.TIME -> generateSequence(r.on.next(ZonedDateTime.now())) { r.on.next(it) }.take(count).map { Due(r.id, it.toInstant().toEpochMilli()) }.toList()
            On.CALENDAR -> runCatching { events(ctx, r, now) }.getOrDefault(emptyList()).take(count)
            else -> emptyList()
        }
    }

    private fun alarm(ctx: Context) = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, RuleReceiver::class.java).setAction(ALARM), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Does what is due, and sets the clock for what comes after it. It may be called at any time and any number of times. */
    fun pulse(ctx: Context) = synchronized(this) {
        val rules = rules(ctx)
        val now = System.currentTimeMillis()
        val all = rules.all().filter { it.active }
        val due = rules.dues.filter { it.at <= now }
        // Written before anything is done, so that nothing is done twice.
        val coming = all.flatMap { next(ctx, it, 5) }.sortedBy { it.at }.take(50)
        rules.dues = coming
        for (d in due) {
            val r = all.firstOrNull { it.id == d.rule } ?: continue
            if (now - d.at > LATE) {
                rules.add(Entry(newId(), d.at, r.id, r.name, r.on.on, d.about, late = true))
                touch()
            } else fire(ctx, r, d.about, d.end)
        }
        // A recorder that was told to start and never said that it did
        rules.journal().filter { e -> !e.on.about && now - e.at > 60_000 && e.waiting }.forEach { e ->
            rules.update(e.id) { x -> x.copy(went = x.went.map { if (it.state == State.WAITING) it.copy(state = State.FAILED, why = "NO_ANSWER") else it }) }
            touch()
        }
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val first = coming.firstOrNull()?.at
        if (first == null) alarms.cancel(alarm(ctx))
        else if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first, alarm(ctx))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first, alarm(ctx))
        schedule(ctx, all)
        if (RecorderService.standing(ctx)) runCatching { ctx.startService(standing(ctx)) }
        Unit
    }

    private fun newId() = UUID.randomUUID().toString()

    // Waiting in the foreground

    private fun standing(ctx: Context): Intent {
        val rules = rules(ctx)
        val starting = rules.all().filter { it.active && it.step(Do.START) != null }.associateBy { it.id }
        val next = rules.dues.firstOrNull { it.rule in starting }
        val text = if (next == null) ctx.getString(R.string.standing_text) else
            ctx.getString(R.string.standing_next, DateUtils.formatDateTime(ctx, next.at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL), next.about.ifEmpty { nameOf(ctx, starting.getValue(next.rule)) })
        return RecorderService.intent(ctx, RecorderService.STAND).putExtra(RecorderService.EXTRA_TEXT, text)
    }

    /** The app is on the screen, and only now does Android let it begin to wait. */
    fun opened(ctx: Context) {
        val rules = rules(ctx)
        val all = rules.all()
        if (all.isEmpty() && !rules.standing) return
        val want = rules.standing && ctx.may(Manifest.permission.RECORD_AUDIO) && all.any { it.active && it.step(Do.START) != null }
        val is_ = RecorderService.standing(ctx)
        try {
            if (want && !is_) {
                ctx.startForegroundService(standing(ctx))
                ctx.getSystemService(NotificationManager::class.java).cancel(STOPPED)
            } else if (!want && is_) ctx.startService(RecorderService.intent(ctx, RecorderService.UNSTAND).putExtra(RecorderService.EXTRA_QUIET, true))
        } catch (e: IllegalStateException) {
            Log.w("HED", "cannot wait for rules: ${e.javaClass.simpleName}") // the screen closed in between
        }
        pulse(ctx)
        look(ctx)
        touch()
    }

    /** The phone restarted, or the app was updated, and that ends the waiting. Only the owner can begin it again, by opening the app. */
    fun woke(ctx: Context) {
        val rules = rules(ctx)
        if (!rules.standing || RecorderService.standing(ctx) || rules.all().none { it.active && it.step(Do.START) != null }) return
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        channel(ctx).notify(
            STOPPED,
            Notification.Builder(ctx, CHANNEL).setSmallIcon(A.drawable.ic_hed_wave).setContentTitle(ctx.getString(A.string.hed_standing_lost)).setContentText(ctx.getString(A.string.hed_standing_lost_text))
                .setStyle(Notification.BigTextStyle().bigText(ctx.getString(A.string.hed_standing_lost_text))).setAutoCancel(true).setContentIntent(open).build(),
        )
    }

    fun wait(ctx: Context, on: Boolean) {
        rules(ctx).standing = on
        opened(ctx)
    }

    fun save(ctx: Context, r: Rule) {
        val rules = rules(ctx)
        val old = rules.all().firstOrNull { it.id == r.id }
        val fresh = r.active && (old == null || !old.active || old.on != r.on)
        val now = System.currentTimeMillis()
        // Before the rule itself: a write that fails in between must not leave a rule that looks at everything there ever was.
        if (fresh) {
            rules.looked(r.id, now)
            rules.seen(r.id, null)
        }
        // Not the caller's own moment: the page may hold the rule as it was before it was last written.
        rules.save(r.copy(since = if (fresh) now else old?.since ?: r.since))
        opened(ctx)
    }

    fun remove(ctx: Context, r: Rule) {
        rules(ctx).remove(r.id)
        opened(ctx)
    }

    // A rule wakes up

    /** For the rules that wait for a moment and not for a recording. */
    private fun fire(ctx: Context, r: Rule, about: String, end: Long = 0) {
        val rules = rules(ctx)
        val now = System.currentTimeMillis()
        val v = r.verdict(phone(ctx))
        var e = Entry(newId(), now, r.id, nameOf(ctx, r), r.on.on, about, misses = r.only.misses(facts(ctx)), went = r.steps.sortedBy { it.what }.map { Went(it) })
        if (e.misses.isNotEmpty()) e = e.copy(went = emptyList()) else if (v.runs == Runs.NOT) e = e.copy(went = e.went.map { it.copy(state = State.FAILED, why = v.why.first().name) })
        rules.add(e)
        Log.i("HED", "rule ${r.on.on} ${v.runs} ${if (e.misses.isEmpty()) "" else "skipped"}")
        touch()
        if (!e.waiting) return
        fun set(what: Do, state: State, why: String? = null) = rules.update(e.id, what) { it.copy(state = state, why = why) }
        val busy = LastState.active(ctx)
        for (s in e.went.map { it.step }) when (s.what) {
            Do.START, Do.PREPARE -> {
                val with = setOf(s.what, Do.NAME, Do.FOLDER, Do.TAGS)
                fun all(state: State, why: String? = null) = rules.update(e.id) { x -> x.copy(went = x.went.map { if (it.step.what in with) it.copy(state = state, why = why) else it }) }
                if (busy) {
                    all(State.SKIPPED, "BUSY")
                    continue
                }
                val start = starting(ctx, r, s, e, end)
                if (s.what == Do.START && v.runs == Runs.ALONE) try {
                    ctx.startService(start)
                    continue // what came of it is written when the recorder says so
                } catch (x: IllegalStateException) {
                    Log.w("HED", "rule: ${x.javaClass.simpleName}")
                }
                askToRecord(ctx, r, e, start)
                all(State.ASKED)
            }
            Do.STOP -> if (busy) {
                runCatching { ctx.startService(RecorderService.intent(ctx, RecorderService.STOP)) }
                set(Do.STOP, State.DONE)
            } else set(Do.STOP, State.SKIPPED, "IDLE")
            Do.BACKUP -> {
                AutoBackup.soon(ctx)
                set(Do.BACKUP, State.DONE, "QUEUED")
            }
            else -> {}
        }
        // A name without a recording to give it to
        if (r.step(Do.START) == null && r.step(Do.PREPARE) == null) rules.update(e.id) { x -> x.copy(went = x.went.map { if (it.state == State.WAITING) it.copy(state = State.SKIPPED, why = "NOTHING") else it }) }
        touch()
    }

    private fun starting(ctx: Context, r: Rule, s: Step, e: Entry, end: Long): Intent {
        val profile = s.text.ifEmpty { Library.get(ctx).store.lastProfile }
        val event = s.number == Step.EVENT
        return RecorderService.intent(ctx, RecorderService.START).putExtra(RecorderService.EXTRA_PROFILE, profile).putExtra(RecorderService.EXTRA_BY, e.id)
            .putExtra(RecorderService.EXTRA_STOP_AFTER, if (event) 0L else s.number * 60_000L).putExtra(RecorderService.EXTRA_STOP_AT, if (event) end else 0L)
            .putExtra(RecorderService.EXTRA_TITLE, r.step(Do.NAME)?.let { fill(it.text, values(ctx, e.at, e.about, profile)) }).putExtra(RecorderService.EXTRA_FOLDER, r.step(Do.FOLDER)?.text)
            .putExtra(RecorderService.EXTRA_TAGS, r.step(Do.TAGS)?.text?.split('\n')?.filter { it.isNotBlank() }?.toTypedArray())
    }

    private fun channel(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.rules), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(true) })
    }

    private fun askToRecord(ctx: Context, r: Rule, e: Entry, start: Intent) {
        val tap = PendingIntent.getForegroundService(ctx, e.id.hashCode(), start.setData(Uri.parse("hed-rule:${e.id}")), PendingIntent.FLAG_IMMUTABLE)
        channel(ctx).notify(
            e.id, RecorderService.ASKED,
            Notification.Builder(ctx, CHANNEL).setSmallIcon(A.drawable.ic_hed_record).setContentTitle(e.about.ifEmpty { nameOf(ctx, r) }).setContentText(ctx.getString(R.string.rule_tap)).setAutoCancel(true)
                .setTimeoutAfter(3_600_000).setCategory(Notification.CATEGORY_REMINDER).setContentIntent(tap)
                .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, A.drawable.ic_hed_record), ctx.getString(R.string.record), tap).build()).build(),
        )
    }

    /** The rule [by] asked for a recording while there was one. */
    fun refused(ctx: Context, by: String) {
        val mine = setOf(Do.START, Do.PREPARE, Do.NAME, Do.FOLDER, Do.TAGS)
        rules(ctx).update(by) { e ->
            e.copy(went = e.went.map { if (it.step.what in mine && (it.state == State.WAITING || it.state == State.ASKED)) it.copy(state = State.SKIPPED, why = "BUSY") else it })
        }
        touch()
    }

    /** What the recorder says about a recording that a rule started. */
    fun heard(ctx: Context, s: Status) {
        val rules = rules(ctx)
        val by = s.by
        if (by != null) {
            val started = s.phase == Status.Phase.RECORDING
            rules.update(by) { e ->
                e.copy(recording = if (started) s.id else e.recording, went = e.went.map { w ->
                    val mine = w.step.what in setOf(Do.START, Do.PREPARE, Do.NAME, Do.FOLDER, Do.TAGS)
                    val before = w.state == State.WAITING || w.state == State.ASKED
                    when {
                        !mine -> w
                        started && s.silencedSince > 0 && w.step.what in setOf(Do.START, Do.PREPARE) -> w.copy(state = State.DONE, why = "SILENCED")
                        started && before -> w.copy(state = State.DONE, why = null, tapped = w.state == State.ASKED)
                        s.phase == Status.Phase.IDLE && s.problem != null && before -> w.copy(state = State.FAILED, why = s.problem)
                        else -> w
                    }
                })
            }
            touch()
        }
        if (s.phase == Status.Phase.IDLE && s.lastDone != null) look(ctx)
    }

    /** [transport]: which of the two kinds of Bluetooth link it was, or 0 when Android does not say. */
    fun bluetooth(ctx: Context, address: String, leaving: Boolean, transport: Int = 0) {
        val rules = rules(ctx)
        val mine = rules.all().filter { it.on.on == On.BLUETOOTH && it.on.device == address }
        if (mine.isEmpty()) return // nothing is kept about a device that no rule asks about
        val now = System.currentTimeMillis()
        // One link may drop while the other stays. While sound still has a way to the device, it did not leave.
        var listed = leaving && transport != BluetoothDevice.TRANSPORT_BREDR && plays(ctx, address)
        // Android 12 does not say which link it was, so the list is all there is, and it may lag behind: asked once more.
        if (listed && transport == 0) {
            Thread.sleep(3_000)
            listed = plays(ctx, address)
        }
        if (!rules.link(address, transport, !leaving, now, now - SystemClock.elapsedRealtime(), listed)) return
        for (r in mine) if (r.active && r.on.leaving == leaving) fire(ctx, r, r.on.deviceName)
    }

    /** Over the classic link, which is the one that headsets and cars play through. */
    private fun plays(ctx: Context, address: String) = ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .any { (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) && it.address.equals(address, ignoreCase = true) }

    // Rules about recordings

    /** Soon, and also when the app is closed. */
    fun look(ctx: Context) {
        val rules = rules(ctx)
        if (rules.all().none { it.active && it.on.on.about } && rules.journal().none { it.waiting && it.on.about }) return
        rounds.ask { ctx.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(NOW, ComponentName(ctx, RuleJob::class.java)).setExpedited(true).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()) }
    }

    /** The job that [look] asks for. */
    internal val rounds = Rounds()

    private fun schedule(ctx: Context, active: List<Rule>) {
        // A time has its own alarm. When the owner takes that permission back Android forgets the alarm and tells nobody, so it is looked at here too.
        val s = ctx.getSystemService(JobScheduler::class.java)
        val it = ComponentName(ctx, RuleJob::class.java)
        if (active.none { r -> r.on.on.about || r.on.on == On.CALENDAR || r.on.on == On.TIME }) s.cancel(OFTEN) else if (s.getPendingJob(OFTEN) == null) s.schedule(JobInfo.Builder(OFTEN, it).setPeriodic(900_000).build())
        if (active.none { r -> r.on.on == On.CALENDAR }) s.cancel(CALENDAR)
        else if (s.getPendingJob(CALENDAR) == null) s.schedule(
            JobInfo.Builder(CALENDAR, it).addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)).setTriggerContentUpdateDelay(1_000).setTriggerContentMaxDelay(10_000).build(),
        )
    }

    /** One part of the work, so that what it trips on does not stop the others. False: it did not get to its end. */
    private inline fun alone(what: String, run: () -> Unit): Boolean = try {
        run()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("HED", "rules $what: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
        false
    }

    /** Returns whether something is left that is worth trying again. */
    suspend fun work(ctx: Context, stopped: () -> Boolean): Boolean = one.withLock {
        var broke = !alone("pulse") { pulse(ctx) }
        val rules = rules(ctx)
        val library = Library.get(ctx)
        for (r in rules.all().filter { it.active && it.on.on == On.FILE }) if (!stopped() && !alone("files") { files(ctx, library, r, stopped) }) broke = true
        for (r in rules.all().filter { it.active && (it.on.on == On.RECORDED || it.on.on == On.TEXT) }) if (!alone("recordings") { recordings(ctx, library, r) }) broke = true
        for (e in rules.journal().filter { it.waiting && it.on.about }.asReversed()) {
            for (w in e.went) {
                if (stopped()) return true
                if (w.state != State.WAITING || !w.due(System.currentTimeMillis())) continue
                // Read again, because the step before may have changed it.
                val now = rules.journal().firstOrNull { it.id == e.id } ?: break
                if (now.holds(w.step)) continue
                val done = try {
                    step(ctx, library, now, w.step, stopped)
                } catch (x: CancellationException) {
                    if (stopped()) return true
                    w.copy(state = State.FAILED, why = "CANCELLED")
                } catch (x: Exception) {
                    // The kind of error and the line, never what was said or where it was going
                    Log.w("HED", "rule ${w.step.what}: ${x.javaClass.simpleName} ${x.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                    // A computer that could not take it is waited for. One that tried and failed gets the usual few tries.
                    val away = x is Later && x.why != "HOME_FAILED"
                    val refused = x is Later && (x.why == "HOME_FULL" || x.why == "HOME_BUSY")
                    // A full phone does not always come as an IOException, and is tried again like one.
                    val again = (x is IOException || noRoom(x)) && x !is Making.NoSpace && (x !is Gate.Refused || x.code >= 500) && x !is Gate.Blocked && now.tryAgain(away, w.tries, System.currentTimeMillis())
                    w.copy(state = if (again) State.WAITING else State.FAILED, tries = if (away) w.tries else w.tries + 1, refused = if (refused) w.refused + 1 else w.refused, refusedAt = if (refused) System.currentTimeMillis() else w.refusedAt, why = when {
                        x is Later -> x.why
                        x is Making.NoSpace -> "NO_SPACE"
                        x is Gate.Refused -> if (x.code >= 500) "AWAY" else "REFUSED"
                        x is Gate.Blocked -> (if (w.step.number == 1 && Gate(ctx).hooks().any { it.id == w.step.text }) Reason.NO_TEXT_ADDRESS else Reason.NO_ADDRESS).name
                        noRoom(x) -> "NO_SPACE"
                        x is IOException -> "AWAY"
                        else -> "FAILED"
                    })
                }
                rules.update(e.id, w.step.what) { done }
                touch()
            }
        }
        rules.journal().any { it.waiting && it.on.about } || broke
    }

    private fun recordings(ctx: Context, library: Library, r: Rule) {
        val rules = rules(ctx)
        val begun = System.currentTimeMillis()
        // A little before the last time as well. What was already seen is in the journal.
        val from = maxOf(r.since, rules.looked(r.id) - 600_000)
        val known = rules.journal().filter { it.rule == r.id }.mapNotNullTo(HashSet()) { it.recording }
        val new = library.store.all().filter { d ->
            d.isFinished && d.id !in known && runCatching { d.readUser().deletedAt == 0L }.getOrDefault(false) && runCatching {
                // The times of the files first: they cost little, and most recordings are old.
                (if (r.on.on == On.RECORDED) !d.restored.exists() && d.done.lastModified() > from else d.transcript.lastModified() > from) &&
                    d.readUser().isOpen && (r.on.on == On.RECORDED || d.readTranscript()!!.madeAt > from)
            }.getOrDefault(false)
        }
        for (d in new.sortedBy { it.id }) {
            // Only the reading of this one is guarded: anything else that fails leaves them all to be looked at again.
            val facts = try {
                facts(ctx, d, r)
            } catch (e: Exception) {
                if (e is CancellationException || noRoom(e)) throw e
                Log.w("HED", "rule: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                unreadable(ctx, r, d.id, "")
                continue
            }
            add(ctx, library, r, d, "", facts)
        }
        rules.looked(r.id, begun)
    }

    /** A recording that a rule cannot read is said once. */
    private fun unreadable(ctx: Context, r: Rule, recording: String, about: String) {
        rules(ctx).add(Entry(newId(), System.currentTimeMillis(), r.id, nameOf(ctx, r), r.on.on, about, recording, went = r.steps.sortedBy { it.what }.map { Went(it, State.FAILED, "UNREADABLE") }))
        touch()
    }

    private fun add(ctx: Context, library: Library, r: Rule, d: RecordingDir, about: String, facts: Facts = facts(ctx, d, r)) {
        val v = r.verdict(phone(ctx))
        val misses = r.only.misses(facts)
        // What is missing for one step does not stop the others.
        val went = if (misses.isNotEmpty()) emptyList() else r.steps.sortedBy { it.what }.map { Went(it) }
        rules(ctx).add(Entry(newId(), System.currentTimeMillis(), r.id, nameOf(ctx, r), r.on.on, about, d.id, misses, went))
        Log.i("HED", "rule ${r.on.on} ${v.runs} ${if (misses.isEmpty()) "" else "skipped"}")
        touch()
    }

    class Found(val key: String, val uri: Uri, val name: String, val changedAt: Long)

    /** [whole]: the folder's service did not say that it is still loading, or that something went wrong. */
    class Listing(val files: List<Found>, val whole: Boolean)

    /** The sound and video files that are in a folder now. */
    fun inFolder(ctx: Context, tree: Uri): Listing {
        val out = mutableListOf<Found>()
        val c = DocumentsContract.Document.COLUMN_DOCUMENT_ID
        val cursor = ctx.contentResolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
            arrayOf(c, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE), null, null, null,
        ) ?: throw IOException("folder: no answer")
        cursor.use {
            while (it.moveToNext()) {
                val mime = it.getString(2).orEmpty()
                if (mime.startsWith("audio/") || mime.startsWith("video/") || mime == "application/ogg") out += Found("${it.getString(0)}|${it.getLong(4)}", DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), it.getString(1).orEmpty(), it.getLong(3))
            }
            return Listing(out, !it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) && it.extras.getString(DocumentsContract.EXTRA_ERROR) == null)
        }
    }

    private suspend fun files(ctx: Context, library: Library, r: Rule, stopped: () -> Boolean) {
        val rules = rules(ctx)
        val list = runCatching { inFolder(ctx, Uri.parse(r.on.folder)) }.getOrNull() ?: return
        val seen = rules.seen(r.id)
        // What was there before the rule is not new. From a part of the list the rest would look new later.
        if (seen == null) {
            if (list.whole) rules.seen(r.id, list.files.mapTo(HashSet()) { it.key })
            return
        }
        val done = HashSet(seen)
        for (f in list.files) {
            if (stopped()) return
            val now = System.currentTimeMillis()
            // One that changed a moment ago may still be on its way in.
            if (f.key in seen || now - f.changedAt < 30_000) continue
            val before = rules.tried(r.id, f.key)
            if (!before.due(now)) continue
            val size = f.key.substringAfterLast('|').toLongOrNull() ?: 0
            // With no room it is not even begun, and it stays due: asking costs nothing.
            val room = hasRoom(ctx, library.store, size)
            var i = if (!room) null else try {
                Making(ctx, library.store, library.copies).import(f.uri, stopped, byItself = true) {}
            } catch (_: Making.NoSpace) {
                null
            }
            // A full phone does not always say so, and it is not the file's fault.
            if (i == Making.Imported.Unreadable && !hasRoom(ctx, library.store, size)) i = null
            if (i is Making.Imported.Done && !i.back) {
                library.refresh()
                try {
                    add(ctx, library, r, library.store.dir(i.id), f.name)
                } catch (e: Exception) {
                    if (e is CancellationException || noRoom(e)) throw e
                    // The file is in the library by now, and must not be brought in a second time.
                    Log.w("HED", "rule: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
                    unreadable(ctx, r, i.id, f.name)
                }
            } else {
                // Only the sound of one that was here came back. Nothing is done to it anew.
                if (i is Making.Imported.Done) library.broughtBack(i.id)
                if (before.times == 0) rules.add(Entry(newId(), System.currentTimeMillis(), r.id, nameOf(ctx, r), On.FILE, f.name, went = r.steps.map { Went(it, State.FAILED, when (i) { null -> "NO_SPACE"; is Making.Imported.Here, is Making.Imported.Done -> "HERE"; else -> "UNREADABLE" }) }))
            }
            // Not tried again: it is in the library, it has no sound, or it was no good eight times. A full phone does not count.
            if (i is Making.Imported.Done || i is Making.Imported.Here || i == Making.Imported.NoSound || i != null && before.times >= 7) {
                done += f.key
                rules.seen(r.id, done)
                if (before.times > 0) rules.tried(r.id, f.key, null)
            } else rules.tried(r.id, f.key, if (i != null) Tried(before.times + 1, now) else Tried(maxOf(before.times, 1), if (room) now else 0))
        }
        rules.seen(r.id, stillSeen(done, list.files.mapTo(HashSet()) { it.key }, list.whole))
    }

    /** The name that a file from a watched folder came with. The import gives it to the recording, and nobody chose it here. */
    private fun fileOf(e: Entry): String? = if (e.on == On.FILE) e.about.substringBeforeLast('.').trim().take(200).ifEmpty { null } else null

    /** One thing that a rule does to a recording. It returns how that went. */
    private suspend fun step(ctx: Context, library: Library, e: Entry, s: Step, stopped: () -> Boolean): Went {
        val id = e.recording!!
        val d = library.store.dir(id)
        fun went(state: State, why: String? = null, before: String? = null) = Went(s, state, why, before)
        if (!d.isFinished || d.readUser().deletedAt > 0) return went(State.FAILED, "GONE")
        rules(ctx).all().firstOrNull { it.id == e.rule }?.copy(steps = listOf(s))?.verdict(phone(ctx))?.let { v ->
            v.why.firstOrNull { it != Reason.NOTHING }?.takeIf { v.runs == Runs.NOT }?.let { return went(State.FAILED, it.name) }
        }
        val user = d.readUser()
        if (user.locked) return went(State.SKIPPED, "LOCKED")
        // What is made from the sound waits until it is brought back.
        if (d.isAway && (s.what == Do.LEVEL || s.what == Do.SHARE || s.what == Do.TRANSCRIBE && !d.transcript.exists() || s.what == Do.EXPORT && Container.entries.any { it.name == s.more })) return went(State.SKIPPED, "OFFLOADED")
        val exports = Exports(ctx, Making(ctx, library.store, library.copies))
        val hides = user.edits.ops.any { it.type == Op.Type.HIDE }
        suspend fun change(edit: (app.hed.audio.UserMeta) -> app.hed.audio.UserMeta) {
            library.change(listOf(id), edit)
            Texts.ready.update { it + id } // the copy outside the app follows when the app is open
        }
        when (s.what) {
            Do.NAME -> {
                if (user.title != null && user.title != fileOf(e)) return went(State.SKIPPED, "HAS_NAME") // the owner's own words stay
                val info = d.readInfo()
                val name = fill(s.text, values(ctx, info.meta.startedAt, e.about.substringBeforeLast('.'), info.meta.profile.id))
                if (name.isEmpty()) return went(State.SKIPPED, "NOTHING")
                change { it.copy(title = name) }
                return went(State.DONE, before = name)
            }
            Do.FOLDER -> {
                if (user.folder != null) return went(State.SKIPPED, "HAS_FOLDER")
                change { it.copy(folder = s.text) }
                return went(State.DONE, before = s.text)
            }
            Do.TAGS -> {
                val new = s.text.split('\n').filter { it.isNotBlank() } - user.tags.toSet()
                if (new.isEmpty()) return went(State.SKIPPED, "NOTHING")
                change { it.copy(tags = (it.tags + new).distinct()) }
                return went(State.DONE, before = new.joinToString("\n"))
            }
            Do.LEVEL -> {
                val info = d.readInfo()
                val db = Render.loudness(File(d.dir, info.file), user.edits.kept(info.frames), stopped) {}
                if (kotlin.math.abs(db) < 0.5 || user.edits.ops.any { it.type == Op.Type.LEVEL }) return went(State.SKIPPED, "NOTHING")
                library.edit(ctx, id) { it + Op(Op.Type.LEVEL, value = db) }
                return went(State.DONE, before = "level")
            }
            Do.TRANSCRIBE -> {
                if (d.transcript.exists()) return went(State.DONE)
                val why = text(ctx, id, stopped)
                if (d.transcript.exists()) return went(State.DONE)
                if (why != null && why in LATER) throw Later(why)
                return went(State.FAILED, why ?: "FAILED")
            }
            Do.SUMMARIZE -> {
                if (d.insight.exists()) return went(State.DONE)
                if (!d.transcript.exists()) return went(State.FAILED, "NO_TEXT")
                val why = text(ctx, Thoughts.SUM + id, stopped)
                if (d.insight.exists()) return went(State.DONE)
                if (why != null && why in LATER) throw Later(why)
                return went(State.FAILED, why ?: "FAILED")
            }
            Do.EXPORT -> {
                val dir = File(exports.root, System.nanoTime().toString()).apply { mkdirs() }
                val container = Container.entries.firstOrNull { it.name == s.more }
                val format = TextFormat.entries.firstOrNull { it.name == s.more }
                val f = if (container != null) exports.sound(d, app.hed.audio.FileChoice(container), dir, stopped) {} else exports.text(d, format ?: TextFormat.MD, true, dir) ?: return went(State.FAILED, "NO_TEXT")
                exports.save(listOf(f), dir, Uri.parse(s.text), true, container?.mime ?: (format ?: TextFormat.MD).mime)
                return went(State.DONE)
            }
            Do.BACKUP -> {
                AutoBackup.soon(ctx)
                return went(State.DONE, "QUEUED")
            }
            Do.HOOK -> {
                if (s.number == 1 && !d.transcript.exists()) return went(State.FAILED, "NO_TEXT")
                Gate(ctx).tell(s.text, id, message(ctx, d, e, exports, s.number == 1, hides))
                return went(State.DONE)
            }
            Do.SHARE -> {
                val open = Intent(ctx, MainActivity::class.java).setAction(SHARE).setData(Uri.parse("hed-rule:${e.id}")).putExtra("id", id).putExtra("by", e.id)
                channel(ctx).notify(
                    e.id, SHARING,
                    said(ctx).setContentText(if (Guard.wanted(ctx)) null else title(ctx, d)).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(said(ctx).build())
                        .setContentIntent(PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE)).build(),
                )
                News.gone(ctx, listOf(id)) // one notification about this recording is enough
                return went(State.ASKED)
            }
            Do.START, Do.STOP, Do.PREPARE -> return went(State.SKIPPED, "NOTHING")
        }
    }

    /** That a rule has something to share, without what. */
    private fun said(ctx: Context) = Notification.Builder(ctx, CHANNEL).setSmallIcon(A.drawable.ic_hed_wave).setContentTitle(ctx.getString(R.string.rule_share))

    fun title(ctx: Context, d: RecordingDir): String = runCatching { d.readInfo().let { i -> d.readUser().title ?: i.meta.title ?: ctx.resources.profileName(i.meta.profile.id) } }.getOrDefault("")

    /** In the line of all the transcriptions. Returns what went wrong. */
    private suspend fun text(ctx: Context, id: String, stopped: () -> Boolean): String? {
        Texts.open(ctx)
        Texts.failed.update { it - id }
        if (id !in Texts.waiting.value && Texts.now.value?.id != id) Texts.alone += id
        Texts.waiting.update { if (id in it || Texts.now.value?.id == id) it else it + id }
        Texts.work(ctx, stopped) {}
        if (stopped()) throw CancellationException()
        val shown = Texts.failed.value[id] ?: return null
        return when (val why = News.Why.entries.firstOrNull { it.text == shown }) {
            News.Why.SPACE -> "NO_SPACE"
            News.Why.HOME_CHANGED -> "CHANGED"
            News.Why.AWAY, News.Why.STRANGER, News.Why.NEARBY, News.Why.HOME_BUSY, News.Why.HOME_FULL, News.Why.HOME_FAILED -> why.name
            else -> "FAILED"
        }
    }

    /** Why the computer at home did not do it, where it may still do it later. */
    private val LATER = setOf("AWAY", "NEARBY", "CHANGED", "HOME_BUSY", "HOME_FULL", "HOME_FAILED")
    private class Later(val why: String) : IOException("rule: later")

    /** What an approved address is told: about the recording always, what was said only when the owner asked for it, and the sound never. */
    fun message(ctx: Context, d: RecordingDir, e: Entry?, exports: Exports, text: Boolean, hides: Boolean): JSONObject {
        val info = d.readInfo()
        val user = d.readUser()
        val o = JSONObject().put("v", 1).put("event", e?.id).put("rule", e?.name).put(
            "recording",
            JSONObject().put("id", d.id).put("title", title(ctx, d)).put("startedAt", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(info.meta.startedAt).atZone(ZoneId.of(info.meta.zone))))
                .put("seconds", info.seconds).put("kind", info.meta.profile.id).put("folder", user.folder).put("tags", JSONArray(user.tags)),
        )
        if (text) {
            o.put("text", exports.said(d, user.edits))
            // A summary may tell what was hidden.
            if (!hides) runCatching { d.readInsight() }.getOrNull()?.let { i ->
                o.put("summary", JSONObject().put("gist", i.gist?.text).put("points", JSONArray(i.points.map { it.text })).put("decisions", JSONArray(i.decisions.map { it.text })).put("tasks", JSONArray(i.tasks.filter { it.state != app.hed.audio.Task.State.REJECTED }.map { it.claim.text })))
            }
        }
        return o
    }

    /** The same message about a recording that does not exist, to show what an address will get. */
    fun sample(ctx: Context, text: Boolean): JSONObject {
        fun list(s: Int) = JSONArray(listOf(ctx.getString(s)))
        val o = JSONObject().put("v", 1).put("event", "a1b2c3d4").put("rule", ctx.getString(R.string.sample_rule)).put(
            "recording",
            JSONObject().put("id", "20260101-100000").put("title", ctx.getString(R.string.sample_title)).put("startedAt", "2026-01-01T10:00:00+02:00").put("seconds", 1800).put("kind", "meeting").put("folder", ctx.getString(R.string.sample_folder)).put("tags", JSONArray()),
        )
        if (text) o.put("text", ctx.getString(R.string.sample_text)).put("summary", JSONObject().put("gist", ctx.getString(R.string.sample_gist)).put("points", list(R.string.sample_point)).put("decisions", list(R.string.sample_decision)).put("tasks", list(R.string.sample_task)))
        return o
    }

    /** Whether a rule really asked to share this one. Another app may send the same request, and does not know the number of the entry. */
    fun offered(ctx: Context, by: String?, id: String): Boolean =
        rules(ctx).journal().any { e -> e.id == by && e.recording == id && e.went.any { it.step.what == Do.SHARE && (it.state == State.ASKED || it.state == State.DONE) } }

    /** The owner tapped the notification, and the share sheet opens. */
    fun shared(ctx: Context, by: String) {
        rules(ctx).update(by, Do.SHARE) { it.copy(state = State.DONE, tapped = true) }
        touch()
    }

    /** A share that waits in a notification, with the name of the recording, ends when it is locked. */
    fun locked(ctx: Context, ids: Collection<String>) {
        val mine = rules(ctx).journal().filter { it.recording in ids }
        // The name of the file it came from would tell what it is, also after it is erased.
        mine.filter { it.on == On.FILE && it.about.isNotEmpty() }.forEach { e -> rules(ctx).update(e.id) { it.copy(about = "") } }
        mine.filter { it.went.any { w -> w.step.what == Do.SHARE && w.state == State.ASKED } }.forEach { e ->
            channel(ctx).cancel(e.id, SHARING)
            rules(ctx).update(e.id, Do.SHARE) { it.copy(state = State.SKIPPED, why = "LOCKED") }
        }
        touch()
    }

    // Taking back

    private val back = setOf(Do.NAME, Do.FOLDER, Do.TAGS, Do.LEVEL)
    fun canUndo(e: Entry) = e.recording != null && e.went.any { it.state == State.DONE && it.before != null && it.step.what in back }

    /** Only what the rule itself changed, and only where nobody changed it since. */
    suspend fun undo(ctx: Context, e: Entry) {
        val library = Library.get(ctx)
        val id = e.recording ?: return
        for (w in e.went.filter { it.state == State.DONE && it.before != null }) {
            val b = w.before!!
            if (w.step.what == Do.LEVEL) library.edit(ctx, id) { it.without(Op.Type.LEVEL) }
            else library.change(listOf(id)) { u ->
                when (w.step.what) {
                    Do.NAME -> if (u.title == b) u.copy(title = fileOf(e)) else u
                    Do.FOLDER -> if (u.folder == b) u.copy(folder = null) else u
                    Do.TAGS -> u.copy(tags = u.tags - b.split('\n').toSet())
                    else -> u
                }
            }
            rules(ctx).update(e.id, w.step.what) { it.copy(state = State.UNDONE) }
        }
        Texts.ready.update { it + id }
        touch()
    }

    // Trying out

    /** What would happen, and nothing happens. [next]: the coming times. [now]: what is not as it should be at this moment. [on]: the last recordings, or the files that are in the folder, and what stops the rule for each. */
    class Rehearsal(val verdict: Verdict, val next: List<Due>, val now: List<Miss>, val on: List<Triple<String, List<Miss>, String?>>, val files: Int?)

    fun rehearse(ctx: Context, r: Rule): Rehearsal {
        val library = Library.get(ctx)
        val v = r.verdict(phone(ctx, rules(ctx).standing))
        val files = if (r.on.on == On.FILE) runCatching { inFolder(ctx, Uri.parse(r.on.folder)).files.size }.getOrNull() else null
        val on = if (!r.on.on.about) emptyList() else library.store.all().filter { it.isFinished && (r.on.on != On.TEXT || it.transcript.exists()) && runCatching { it.readUser().isOpen }.getOrDefault(false) }.take(8).mapNotNull { d ->
            runCatching {
                val info = d.readInfo()
                Triple(title(ctx, d), r.only.misses(facts(ctx, d, r)), r.step(Do.NAME)?.takeIf { d.readUser().title == null }?.let { fill(it.text, values(ctx, info.meta.startedAt, "", info.meta.profile.id)) })
            }.getOrNull()
        }
        return Rehearsal(v, next(ctx, r, 3), if (r.on.on.about) emptyList() else r.only.misses(facts(ctx)), on, files)
    }

    private const val CHANNEL = "rules"
    const val ALARM = "app.hed.RULE_ALARM"
    const val SHARE = "app.hed.RULE_SHARE"
    private const val SHARING = 21
    private const val STOPPED = 22
    const val NOW = 7
    private const val OFTEN = 8
    private const val CALENDAR = 9
}

/** Everything that wakes the rules from outside. */
class RuleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val later = goAsync()
        line.execute {
            try {
                when (intent.action) {
                    // Also when the app was never opened, as with a recording from the widget or the tile.
                    RecorderService.STATE_CHANGED -> intent.extras?.let {
                        val s = Status.from(it)
                        Automation.heard(app, s)
                        if (s.phase == Status.Phase.IDLE && s.lastDone != null) AutoBackup.soon(app)
                    }
                    RecorderService.REFUSED -> intent.getStringExtra(RecorderService.EXTRA_BY)?.let { Automation.refused(app, it) }
                    RecorderService.STANDING_OFF -> {
                        Automation.rules(app).standing = false
                        Automation.changed.update { it + 1 }
                    }
                    else -> {
                        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                            Rescue.woke(app) // recordings come before everything
                            // Each by itself, so that one that fails does not take the alarms of the rules with it.
                            runCatching { AutoBackup.schedule(app) }.onFailure { Log.w("HED", "boot: ${it.javaClass.simpleName}") }
                            runCatching { AutoText.schedule(app) }.onFailure { Log.w("HED", "boot: ${it.javaClass.simpleName}") }
                            Automation.woke(app)
                            Automation.look(app) // what still waits in the journal
                        }
                        Automation.pulse(app)
                    }
                }
            } catch (e: Exception) {
                Log.w("HED", "rules: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
            } finally {
                later.finish()
            }
        }
    }

    internal companion object {
        /** One after the other, in the order they came. */
        val line: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()
    }
}

/** A device came or went. Apart from [RuleReceiver], because Bluetooth is not the system: its broadcasts reach only a receiver that is open to other apps. */
class BluetoothRules : BroadcastReceiver() {
    @SuppressLint("InlinedApi") // Android 12 does not say which kind of link it was, and then it is 0
    override fun onReceive(ctx: Context, intent: Intent) {
        // Another app can address this receiver by name, so anything but these two is turned away.
        val leaving = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> false
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> true
            else -> return
        }
        val device = androidx.core.content.IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, 0)
        val app = ctx.applicationContext
        val later = goAsync()
        RuleReceiver.line.execute {
            try {
                Automation.bluetooth(app, device.address, leaving, transport)
            } catch (e: Exception) {
                Log.w("HED", "rules: ${e.javaClass.simpleName} ${e.stackTrace.firstOrNull { it.className.startsWith("app.hed") }}")
            } finally {
                later.finish()
            }
        }
    }
}

class RuleJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stops = ConcurrentHashMap<Int, AtomicBoolean>()

    override fun onStartJob(params: JobParameters): Boolean {
        val stopped = AtomicBoolean().also { stops[params.jobId] = it }
        val asked = params.jobId == Automation.NOW
        if (asked) Automation.rounds.begin()
        scope.launch {
            val again = runCatching { Automation.work(applicationContext, stopped::get) }.onFailure { Log.w("HED", "rules: ${it.javaClass.simpleName} ${it.stackTrace.firstOrNull { l -> l.className.startsWith("app.hed") }}") }.getOrDefault(true)
            if (!stopped.get()) {
                val missed = asked && Automation.rounds.end()
                jobFinished(params, again)
                // What came while this one ran may have come after it looked.
                if (missed) runCatching { Automation.look(applicationContext) }.onFailure { Log.w("HED", "rules: ${it.javaClass.simpleName}") }
            }
            // This kind of job wakes up once, and has to be asked for again.
            if (!params.triggeredContentAuthorities.isNullOrEmpty()) runCatching { Automation.pulse(applicationContext) }.onFailure { Log.w("HED", "rules: ${it.javaClass.simpleName}") }
        }
        return true
    }

    /** What is not done is still in the journal. */
    override fun onStopJob(params: JobParameters): Boolean {
        stops[params.jobId]?.set(true)
        if (params.jobId == Automation.NOW) Automation.rounds.end() // Android starts it again, and it does all that waits
        return true
    }
}
