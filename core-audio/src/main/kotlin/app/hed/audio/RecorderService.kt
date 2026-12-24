package app.hed.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.os.RemoteCallbackList
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Owns the recorder. Runs in its own process, so no screen can take it down. */
class RecorderService : Service() {
    private lateinit var store: Store
    private lateinit var work: Handler // all state changes happen on this thread
    private lateinit var saving: Handler // building files may take minutes, so it has its own
    private val callbacks = RemoteCallbackList<IRecorderCallback>()
    private val finalizer = Finalizer(::encoder)

    @Volatile private var recorder: Recorder? = null
    @Volatile private var status = Status()
    @Volatile private var mic: MicSource? = null
    @Volatile private var ready: Ready? = null
    private class Ready(val rewind: Rewind, val profile: Profile)
    /** What the notification says while the app only waits for a rule. Null: it does not wait. */
    @Volatile private var standing: String? = null
    @Volatile private var micId = 0
    private var headset: Headset? = null
    private val busy = HashSet<String>() // being recorded or saved right now
    private lateinit var wake: PowerManager.WakeLock
    private var bound = 0
    private var alerted = 0L
    private var quietTold = false
    private var quietLimitMs = 10 * 60_000L
    /** What the running recording is called, for the notification. */
    @Volatile private var called: String? = null
    /** The setting is in the other process, so until that one speaks names stay out of sight. */
    @Volatile private var namesShown = false
    private lateinit var copies: Copies

    override fun onCreate() {
        store = Store(this)
        copies = Copies(this, store)
        work = Handler(HandlerThread("hed-work").apply { start() }.looper)
        saving = Handler(HandlerThread("hed-save").apply { start() }.looper)
        status = Status(profile = store.lastProfile)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hed:recording")
        wake.setReferenceCounted(false)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(RECORDING, getString(R.string.hed_channel_recording), NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERTS, getString(R.string.hed_channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setSound(null, null) // a sound would end up in the recording
            },
        )
        announce() // a new process does nothing yet, whatever the one before it said last
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // The system killed us and brought the process back. It will not give us the microphone, but the audio is on disk.
            if (store.isListening) {
                store.isListening = false
                alert(getString(R.string.hed_ready_lost), getString(R.string.hed_ready_lost_text), openApp())
            }
            if (store.isStanding) {
                store.isStanding = false
                alert(getString(R.string.hed_standing_lost), getString(R.string.hed_standing_lost_text), openApp(), STANDING_LOST)
            }
            work.post { recover(tell = true) }
            return START_STICKY
        }
        when (intent.action) {
            START -> start(intent)
            READY -> listen(intent)
            UNREADY -> endListening()
            STAND -> stand(intent)
            UNSTAND -> endStanding(intent.getBooleanExtra(EXTRA_QUIET, false))
            STOP -> stopRecording()
            PAUSE -> recorder?.pause()
            RESUME -> recorder?.resume()
            MARK -> recorder?.mark()
        }
        if (recorder == null && status.phase == Status.Phase.IDLE && standing == null) {
            announce() // a button that was pressed after a crash may still show an old state
            stopSelf()
        }
        return START_STICKY
    }

    /** Android demands this call after every startForegroundService, also when there is nothing new to do. */
    private fun foreground(n: Notification) = try {
        startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        true
    } catch (e: SecurityException) {
        false
    } catch (e: IllegalStateException) {
        false
    }

    private fun open(profile: Profile, test: String?, position: LongArray, events: SourceEvents): PcmSource = when (test) {
        "pattern" -> PatternSource(profile.spec, SystemClock::elapsedRealtime, position)
        "file" -> FileSource(profile.spec, File(filesDir, "test.pcm"), SystemClock::elapsedRealtime)
        else -> MicSource(this, profile, micId, events).also { mic = it }
    }

    /** Only the owner turns this on, for a length they chose. It ends when a recording starts, and never comes back by itself. */
    private fun listen(intent: Intent) {
        val seconds = intent.getIntExtra(EXTRA_BACK, 0).coerceIn(30, 300)
        val allowed = foreground(if (recorder != null) ongoing(getString(R.string.hed_recording)) else waiting(seconds))
        if (recorder != null) return
        if (!allowed) {
            publish { copy(problem = "NOT_ALLOWED") }
            return
        }
        ready?.rewind?.close()
        val profile = store.profile(intent.getStringExtra(EXTRA_PROFILE) ?: store.lastProfile)
        micId = intent.getIntExtra(EXTRA_MICROPHONE, micId)
        val test = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_TEST_SOURCE) else null
        val position = longArrayOf(0)
        val r = Ready(Rewind(profile.spec, seconds, { open(profile, test, position, it) }) { work.post { refreshReady() } }, profile)
        ready = r
        wake.acquire()
        r.rewind.start()
        store.isListening = true
        store.lastProfile = profile.id
        publish { Status(Status.Phase.READY, null, profile.id, rate = profile.spec.rate, backSeconds = seconds, lastDone = lastDone, rescued = rescued, revision = revision) }
        work.removeCallbacks(tick)
        work.post(tick)
    }

    /**
     * Android lets nobody open the microphone from the background, unless a service that may use it was already there since the app was open.
     * So this one waits, without opening the microphone, until a rule starts a recording.
     */
    private fun stand(intent: Intent) {
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val busy = recorder != null || ready != null || status.phase == Status.Phase.SAVING
        if (standing == null && !foreground(if (recorder != null) ongoing(getString(R.string.hed_recording)) else if (ready != null) waiting(status.backSeconds) else idle(text))) return
        if (standing != null && !busy) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, idle(text))
        standing = text
        store.isStanding = true
        getSystemService(NotificationManager::class.java).cancel(STANDING_LOST)
    }

    /** [quiet]: the app did it by itself, because no rule needs it now. */
    private fun endStanding(quiet: Boolean) {
        standing = null
        store.isStanding = false
        if (!quiet) sendBroadcast(Intent(STANDING_OFF).setPackage(packageName))
        if (recorder == null && ready == null && status.phase != Status.Phase.SAVING) leave()
    }

    /** Nothing is left to do now: back to waiting for a rule, or away. */
    private fun leave() {
        val text = standing
        if (text != null) return getSystemService(NotificationManager::class.java).notify(NOTIFICATION, idle(text))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun idle(text: String): Notification = Notification.Builder(this, RECORDING).setSmallIcon(R.drawable.ic_hed_wave).setContentTitle(getString(R.string.hed_standing))
        .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).setContentIntent(openApp())
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_hed_stop), getString(R.string.hed_ready_off), command(this, UNSTAND)).build()).build()

    private fun endListening() {
        val r = ready ?: return
        ready = null
        r.rewind.close()
        mic = null
        store.isListening = false
        if (recorder != null) return
        publish { copy(phase = Status.Phase.IDLE, frames = 0, backSeconds = 0, silencedSince = 0, lostSince = 0) }
        wake.release()
        leave()
    }

    private fun refreshReady() {
        val r = ready ?: return
        publish { copy(frames = r.rewind.frames, silencedSince = r.rewind.silencedSince, lostSince = r.rewind.lostSince) }
    }

    private fun waiting(seconds: Int): Notification {
        val length = if (seconds < 60) getString(R.string.hed_seconds, seconds) else if (seconds == 60) getString(R.string.hed_minute) else getString(R.string.hed_minutes, seconds / 60)
        fun action(icon: Int, label: Int, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), command(this, action)).build()
        val text = getString(R.string.hed_ready_text, length)
        return Notification.Builder(this, RECORDING).setSmallIcon(R.drawable.ic_hed_wave).setContentTitle(getString(R.string.hed_ready)).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).setContentIntent(openApp())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(action(R.drawable.ic_hed_record, R.string.hed_ready_record, START)).addAction(action(R.drawable.ic_hed_stop, R.string.hed_ready_off, UNREADY)).build()
    }

    private fun start(intent: Intent) {
        val by = intent.getStringExtra(EXTRA_BY)
        if (by != null) getSystemService(NotificationManager::class.java).cancel(by, ASKED)
        val allowed = foreground(ongoing(getString(R.string.hed_recording)))
        if (recorder != null) return
        if (!allowed) {
            alert(getString(R.string.hed_start_failed), getString(R.string.hed_start_failed_text), openApp())
            publish { copy(problem = "NOT_ALLOWED", by = by) }
            announce()
            return
        }
        val before = ready
        val profile = before?.profile ?: store.profile(intent.getStringExtra(EXTRA_PROFILE) ?: store.lastProfile) // what was already heard decides
        micId = intent.getIntExtra(EXTRA_MICROPHONE, micId)
        // The moment of the tap, when the caller says so. The gap to the first "begin" in the journal is how long starting took.
        val asked = intent.getLongExtra(EXTRA_ASKED_AT, 0)
        val back = before?.rewind?.frames ?: 0
        val now = System.currentTimeMillis().let { if (asked in it - 5_000..it) asked else it } - back * 1000 / profile.spec.rate
        val test = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_TEST_SOURCE) else null
        val position = longArrayOf(0)
        var kept = before?.rewind
        val factory = SourceFactory { events ->
            val k = kept
            kept = null
            k?.take(events) ?: open(profile, test, position, events)
        }
        alerted = 0
        quietTold = false
        quietLimitMs = if (BuildConfig.DEBUG) intent.getLongExtra("quiet_ms", 10 * 60_000L) else 10 * 60_000L
        val target: RecordingDir
        val r = try {
            target = newDir(now)
            synchronized(busy) { busy.add(target.id) }
            called = intent.getStringExtra(EXTRA_TITLE)?.ifBlank { null }
            target.meta.writeAtomically(RecordingDir.Meta(profile, now, TimeZone.getDefault().id, called).toJson().toString())
            val folder = intent.getStringExtra(EXTRA_FOLDER)?.ifBlank { null }
            val tags = intent.getStringArrayExtra(EXTRA_TAGS).orEmpty().toList()
            if (folder != null || tags.isNotEmpty()) target.user.writeAtomically(UserMeta(folder = folder, tags = tags).toJson().toString())
            Recorder(target, profile, factory, listener, prioritize = { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }, reachesBack = before != null)
                .also { if (it.secondsLeft() < 10 + back / profile.spec.rate) throw IOException("full") }
        } catch (e: IOException) {
            alert(getString(R.string.hed_start_failed), getString(R.string.hed_start_full_text), openApp())
            publish { copy(problem = "NO_SPACE", by = by) }
            announce()
            if (ready != null) {
                foreground(waiting(status.backSeconds)) // what is in memory stays there, for when there is room
                return
            }
            leave()
            return
        }
        recorder = r
        ready = null
        store.isListening = false
        wake.acquire()
        r.start()
        if (back > 0) r.note("back", "frames" to back)
        // Only the work thread touches it, so it cannot begin after its recording ended.
        val anywhere = BuildConfig.DEBUG && intent.getBooleanExtra("headset", false)
        if (store.headset) work.post { if (recorder === r) headset = Headset(this, work, anywhere) { recorder?.mark(0, null) }.also { it.start() } }
        buzz(1)
        store.lastProfile = profile.id
        publish { Status(Status.Phase.RECORDING, target.id, profile.id, rate = profile.spec.rate, lastDone = lastDone, rescued = rescued, revision = revision, by = by) }
        work.removeCallbacks(tick)
        work.post(tick)
        work.post { refresh(notify = true) } // the first one was shown before there was anything to stop, to mark or to name
        val often = if (BuildConfig.DEBUG) intent.getLongExtra("notes_ms", 0) else 0L
        if (often > 0) work.post(object : Runnable { // for tests that kill it in the middle of writing
            private var n = 0
            override fun run() {
                if (recorder !== r) return
                n++
                change(target.id) { it.name("name $n", "folder $n") }
                change(target.id) { it.note(r.place(), "note $n") }
                work.postDelayed(this, often)
            }
        })
        // The phone stays awake while it records, so this comes on time. It ends this recording and no other.
        // An event that is over by the time of the tap still gets its minute, because the tap asked for a recording.
        val end = intent.getLongExtra(EXTRA_STOP_AT, 0)
        val limit = if (end > 0) (end - System.currentTimeMillis()).coerceAtLeast(60_000) else intent.getLongExtra(EXTRA_STOP_AFTER, 0)
        if (limit > 0) work.postDelayed({ if (recorder === r) r.stop() }, limit)
    }

    private fun newDir(now: Long): RecordingDir {
        val base = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(now))
        var n = 0
        while (true) {
            val f = File(store.root, if (n == 0) base else "$base-$n")
            if (f.mkdir()) return RecordingDir(f)
            check(++n < 1000) { "cannot create a folder" }
        }
    }

    private fun stopRecording() {
        recorder?.stop()
    }

    private val listener = object : Recorder.Listener {
        override fun onChange() {
            work.post { recorder?.let(::noticeProblems); refresh(notify = true) }
        }

        override fun onEnd(end: Recorder.End) {
            work.post {
                val r = recorder ?: return@post
                recorder = null
                mic = null
                headset?.stop()
                headset = null
                buzz(2)
                val problem = if (end == Recorder.End.STOPPED) null else end.name
                r.notes.write()
                publish { copy(phase = Status.Phase.SAVING, frames = r.writtenFrames, level = 0, problem = problem, silencedSince = 0, lostSince = 0) }
                getSystemService(NotificationManager::class.java).run {
                    cancel(PROBLEM)
                    cancel(QUIET)
                    notify(NOTIFICATION, ongoing(getString(R.string.hed_saving)))
                }
                if (problem != null) {
                    val text = if (end == Recorder.End.DISK_FULL) R.string.hed_disk_full else R.string.hed_write_failed
                    alert(getString(text), getString(R.string.hed_saved_until_here), openApp())
                }
                save(r.target, recovered = false) { result ->
                    val pending = result is Finalizer.Result.NoSpace || result is Finalizer.Result.Failed
                    publish {
                        copy(
                            lastDone = if (result is Finalizer.Result.Done) r.target.id else lastDone,
                            problem = if (pending) "SAVE_PENDING" else this.problem,
                        )
                    }
                    if (pending) alert(getString(R.string.hed_save_pending), getString(R.string.hed_save_pending_text), openApp())
                    // Another recording may have started while this one was being saved.
                    if (recorder == null && ready == null) {
                        publish { copy(phase = Status.Phase.IDLE, id = null) }
                        wake.release()
                        leave()
                    }
                }
            }
        }
    }

    private fun save(target: RecordingDir, recovered: Boolean, then: (Finalizer.Result) -> Unit) = saving.post {
        var result = finalizer.run(target, recovered)
        // The encoder of the system may have died. It is back in a moment, and there is no reason to wait for the next time the app opens.
        if (result is Finalizer.Result.Failed) {
            Log.w("HED", "save, first try: ${result.error}")
            Thread.sleep(500)
            result = finalizer.run(target, recovered)
        }
        if (result is Finalizer.Result.Done) copies.sync(target)
        if (result is Finalizer.Result.Failed) Log.w("HED", "save: ${result.error}") // a fixed word, never content
        synchronized(busy) { busy.remove(target.id) }
        work.post {
            publish { copy(revision = revision + 1) }
            then(result)
        }
    }

    /** Everything that was cut short, by a crash, an empty battery or a full disk, is finished now. */
    private fun recover(tell: Boolean) {
        // Copies that are missing, or older than what the owner changed since.
        saving.post { if (copies.syncAll() > 0) work.post { publish { copy(revision = revision + 1) } } }
        val left = store.unfinished().filter { synchronized(busy) { busy.add(it.id) } }
        if (left.isEmpty()) {
            if (tell && recorder == null && ready == null && standing == null) stopSelf()
            return
        }
        var waiting = left.size
        for (d in left) save(d, recovered = !d.isFinished) { result ->
            if (result is Finalizer.Result.Done && result.recovered) publish { copy(rescued = rescued + 1, lastDone = d.id) }
            if (--waiting == 0 && tell) {
                alert(getString(R.string.hed_interrupted), getString(R.string.hed_interrupted_text), command(this, START))
                if (recorder == null && ready == null && standing == null) stopSelf()
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (recorder != null) refresh(notify = false) else if (ready != null) refreshReady() else return
            work.postDelayed(this, if (bound == 0) 5_000 else if (recorder != null) 200 else 1_000)
        }
    }

    private fun refresh(notify: Boolean) {
        val r = recorder ?: return
        publish {
            copy(
                phase = if (r.paused) Status.Phase.PAUSED else Status.Phase.RECORDING, frames = r.frames, level = r.level, markers = r.markers,
                silencedSince = r.silencedSince, lostSince = r.lostSince, secondsLeft = r.secondsLeft(),
                clipped = r.clippedAtFrame >= 0 && r.frames - r.clippedAtFrame < 2L * rate, microphone = mic?.let { microphoneName(it) },
            )
        }
        val quiet = r.quietFrames * 1000 / r.profile.spec.rate
        if (quiet < quietLimitMs) quietTold = false else if (!quietTold) {
            quietTold = true
            r.note("quiet")
            alert(
                getString(R.string.hed_quiet, quiet / 60_000), getString(R.string.hed_quiet_text), openApp(), QUIET,
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_hed_stop), getString(R.string.hed_stop), command(this, STOP)).build(),
            )
        }
        if (notify) getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION, ongoing(getString(if (r.paused) R.string.hed_paused else R.string.hed_recording)))
    }

    /** On the work thread, where the recording also ends. So it is written before the saving begins or not at all, and never after the app got the files. */
    private fun change(id: String, what: (Notes) -> Boolean) = work.post {
        val r = recorder?.takeIf { it.target.id == id } ?: return@post
        if (what(r.notes)) publish { copy(written = written + 1) }
    }

    private fun microphoneName(m: MicSource): String? = runCatching { m.microphone?.let { "${it.type}:${it.id}" } }.getOrNull()

    /** Say it while it happens, not an hour later. */
    private fun noticeProblems(r: Recorder) {
        val since = maxOf(r.silencedSince, r.lostSince)
        val nm = getSystemService(NotificationManager::class.java)
        if (since == 0L) {
            if (alerted != 0L) nm.cancel(PROBLEM)
            alerted = 0
        } else if (alerted == 0L) {
            alerted = since
            announce() // a rule that started this has to know that nothing is heard
            val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(since))
            if (r.lostSince > 0) alert(getString(R.string.hed_lost, time), getString(R.string.hed_lost_text), openApp())
            else alert(getString(R.string.hed_silenced, time), getString(R.string.hed_silenced_text), openApp())
        }
    }

    /** Tells the widget and the tile. They live in the other process, which may not be running. */
    private fun announce() = sendBroadcast(Intent(STATE_CHANGED).setPackage(packageName).putExtras(status.toBundle()))

    private fun publish(change: Status.() -> Status) = synchronized(callbacks) {
        val before = status.phase
        status = status.change().copy(at = SystemClock.elapsedRealtime())
        if (status.phase != before) announce()
        val b = status.toBundle()
        val n = callbacks.beginBroadcast()
        for (i in 0 until n) runCatching { callbacks.getBroadcastItem(i).onStatus(b) }
        callbacks.finishBroadcast()
    }

    private val binder = object : IRecorder.Stub() {
        override fun status() = status.toBundle()
        override fun register(callback: IRecorderCallback) {
            callbacks.register(callback)
            callback.onStatus(status.toBundle())
        }
        override fun unregister(callback: IRecorderCallback) {
            callbacks.unregister(callback)
        }
        override fun pause() { recorder?.pause() }
        override fun resume() { recorder?.resume() }
        override fun mark(backMs: Long, text: String?) = recorder?.mark(backMs, text) ?: -1L
        override fun place() = recorder?.place() ?: -1L
        override fun name(id: String, title: String?, folder: String?) {
            change(id) { n ->
                n.name(title, folder).also {
                    called = title?.ifBlank { null } ?: runCatching { store.dir(id).readMeta().title }.getOrNull()
                    if (namesShown) refresh(notify = true)
                }
            }
        }
        override fun note(id: String, frame: Long, text: String?) { change(id) { it.note(frame, text) } }
        override fun showNames(on: Boolean) {
            work.post {
                if (namesShown == on) return@post
                namesShown = on
                refresh(notify = true)
            }
        }
        override fun stop() = stopRecording()
        override fun setMicrophone(deviceId: Int) {
            micId = deviceId
            mic?.let { runCatching { it.reroute(deviceId) } }
        }
        override fun recover() { work.post { recover(tell = false) } }
        override fun rescue() { work.post { recover(tell = true) } }
        override fun sync(ids: Array<String>) {
            saving.post { if (ids.map(store::dir).filter { it.isFinished }.count { copies.sync(it) } > 0) work.post { publish { copy(revision = revision + 1) } } }
        }
    }

    override fun onBind(intent: Intent): android.os.IBinder {
        bound++
        work.removeCallbacks(tick)
        work.post(tick)
        return binder
    }

    override fun onRebind(intent: Intent?) {
        bound++
        work.removeCallbacks(tick)
        work.post(tick)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        bound = 0
        return true
    }

    override fun onDestroy() {
        recorder?.stop()
        work.post { headset?.stop() }
        ready?.rewind?.close()
        wake.release()
        work.looper.quitSafely()
        saving.looper.quitSafely()
    }

    private fun buzz(times: Int) {
        val v = getSystemService(Vibrator::class.java)
        if (!v.hasVibrator()) return
        val e = if (times == 1) VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE)
        else VibrationEffect.createWaveform(longArrayOf(0, 35, 90, 35), -1)
        v.vibrate(e)
    }

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun ongoing(text: String): Notification {
        val r = recorder
        val b = Notification.Builder(this, RECORDING).setSmallIcon(R.drawable.ic_hed_wave).setContentTitle(text).setOngoing(true)
            .setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).setContentIntent(openApp())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (r != null) {
            if (!r.paused) b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - r.frames * 1000 / r.profile.spec.rate)
            fun action(icon: Int, label: Int, action: String) =
                b.addAction(Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), command(this, action)).build())
            action(R.drawable.ic_hed_stop, R.string.hed_stop, STOP)
            if (r.paused) action(R.drawable.ic_hed_record, R.string.hed_resume, RESUME) else action(R.drawable.ic_hed_pause, R.string.hed_pause, PAUSE)
            action(R.drawable.ic_hed_flag, R.string.hed_mark, MARK)
        }
        val name = called
        if (r == null || name == null || !namesShown) return b.build()
        // A locked phone that hides what is private shows it without the name.
        // A copy: build() hands out the builder's own notification, and one that is its own public version is copied without end.
        return b.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(b.build().clone()).setContentText(name).build()
    }

    private fun alert(title: String, text: String, tap: PendingIntent?, id: Int = PROBLEM, action: Notification.Action? = null) {
        getSystemService(NotificationManager::class.java).notify(
            id,
            Notification.Builder(this, ALERTS).setSmallIcon(R.drawable.ic_hed_wave).setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(tap).apply { action?.let(::addAction) }.build(),
        )
    }

    companion object {
        const val STATE_CHANGED = "app.hed.STATE_CHANGED"
        /** The owner turned the waiting off in the notification. */
        const val STANDING_OFF = "app.hed.STANDING_OFF"
        const val START = "app.hed.START"
        const val STOP = "app.hed.STOP"
        /** Listen and remember the last while, without recording. */
        const val READY = "app.hed.READY"
        const val UNREADY = "app.hed.UNREADY"
        /** Wait for a rule, without listening. */
        const val STAND = "app.hed.STAND"
        const val UNSTAND = "app.hed.UNSTAND"
        const val PAUSE = "app.hed.PAUSE"
        const val RESUME = "app.hed.RESUME"
        const val MARK = "app.hed.MARK"
        const val EXTRA_PROFILE = "profile"
        const val EXTRA_MICROPHONE = "microphone"
        const val EXTRA_BACK = "back_seconds"
        const val EXTRA_ASKED_AT = "asked_at"
        const val EXTRA_TEXT = "text"
        const val EXTRA_QUIET = "quiet"
        /** What a rule decided about the recording it starts. */
        const val EXTRA_TITLE = "title"
        const val EXTRA_FOLDER = "folder"
        const val EXTRA_TAGS = "tags"
        const val EXTRA_BY = "by"
        const val EXTRA_STOP_AFTER = "stop_after_ms"
        /** The clock time at which it ends, however late it began. */
        const val EXTRA_STOP_AT = "stop_at"
        const val EXTRA_TEST_SOURCE = "test_source"
        private const val RECORDING = "recording"
        private const val ALERTS = "alerts"
        private const val NOTIFICATION = 1
        private const val PROBLEM = 2
        private const val QUIET = 3
        private const val STANDING_LOST = 4
        /** The question of a rule, with the rule's mark as its tag. It goes away when its recording starts. */
        const val ASKED = 20

        fun intent(ctx: Context, action: String): Intent = Intent(ctx, RecorderService::class.java).setAction(action)

        /** Whether the recorder is there at all, doing anything or nothing. */
        @Suppress("DEPRECATION")
        fun running(ctx: Context): Boolean = ctx.getSystemService(android.app.ActivityManager::class.java).getRunningServices(20).any { it.service.className == RecorderService::class.java.name }

        /** Whether it really waits now. The mark on the disk alone may be left from before the phone was turned off. */
        @Suppress("DEPRECATION") // for an app's own services it still works, and nothing took its place
        fun standing(ctx: Context): Boolean = Store(ctx).isStanding &&
            ctx.getSystemService(android.app.ActivityManager::class.java).getRunningServices(20).any { it.service.className == RecorderService::class.java.name && it.foreground }

        /** Starting needs a foreground service, the rest goes to a service that already runs. */
        fun command(ctx: Context, action: String, profile: String? = null): PendingIntent {
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            return if (action == START) PendingIntent.getForegroundService(ctx, (action + profile.orEmpty()).hashCode(), intent(ctx, action).apply { if (profile != null) putExtra(EXTRA_PROFILE, profile) }, flags)
            else PendingIntent.getService(ctx, action.hashCode(), intent(ctx, action), flags)
        }
    }
}
