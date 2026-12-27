package app.hed.audio

import android.annotation.SuppressLint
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
import android.os.Looper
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
import java.util.Date
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

/** Owns the recorder. Runs in its own process, so no screen can take it down. */
class RecorderService : Service() {
    private lateinit var store: Store
    /** All state changes happen on the main thread, so a tap, the end of a recording and the end of a save never cross each other. */
    private lateinit var work: Handler
    private val callbacks = RemoteCallbackList<IRecorderCallback>()
    private val finalizer = Finalizer(::encoder)

    @Volatile private var recorder: Recorder? = null
    @Volatile private var status = Status()
    @Volatile private var mic: MicSource? = null
    @Volatile private var ready: Ready? = null
    private class Ready(val rewind: Rewind, val profile: Profile)
    /** What the notification says while the app only waits for a rule. Null: it does not wait. */
    @Volatile private var standing: String? = null
    /** The input the owner chose. Null leaves it to the system. */
    @Volatile private var chosen: Port? = null
    private var headset: Headset? = null
    private lateinit var wake: PowerManager.WakeLock
    /** Held once for every save and every look for cut recordings. They may outlive the service, and so does this. */
    private lateinit var savingWake: PowerManager.WakeLock
    private var latest = 0 // the number of the newest start, so that stopping does not take one that is still on its way
    private var front = false // it is in the foreground now
    private var destroyed = false
    private var route = RouteWatch()
    private var away = false // the alert about the Bluetooth microphone is up
    private var bound = 0
    private var alerted = 0L
    private var quietTold = false
    private var quietLimitMs = 10 * 60_000L
    private var timed = false // the running recording has a time to stop. Main thread only
    /** Asked for while the recording before it was still closing. It starts once that one has ended. Main thread only. */
    private var queued: Intent? = null
    /** What the running recording is called, for the notification. */
    @Volatile private var called: String? = null
    /** The setting is in the other process, so until that one speaks names stay out of sight. */
    @Volatile private var namesShown = false
    private lateinit var copies: Copies

    override fun onCreate() {
        store = Store(this)
        copies = Copies(this, store)
        work = Handler(Looper.getMainLooper())
        // A save that the service before this one began may still go on.
        status = Status(if (busy.saves(null) + copying.get() > 0) Status.Phase.SAVING else Status.Phase.IDLE, profile = store.lastProfile, unsaved = notSaved.size)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hed:recording")
        wake.setReferenceCounted(false)
        savingWake = saveLock ?: applicationContext.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hed:saving").also { saveLock = it }
        live = this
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
        latest = startId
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
            recover(tell = true)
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
            RESUME -> resumeRecording()
            MARK -> recorder?.mark()
            DISCARD -> discardRecording()
        }
        if (recorder == null && ready == null && standing == null && !stillSaving()) {
            announce() // a button that was pressed after a crash may still show an old state
            stopSelf(latest)
        }
        return START_STICKY
    }

    /** Android demands this call after every startForegroundService, also when there is nothing new to do. */
    private fun foreground(n: Notification) = try {
        startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        front = true
        true
    } catch (e: SecurityException) {
        false
    } catch (e: IllegalStateException) {
        false
    }

    private fun open(profile: Profile, test: String?, position: LongArray, events: SourceEvents): PcmSource = when (test) {
        "pattern" -> PatternSource(profile.spec, SystemClock::elapsedRealtime, position)
        "file" -> FileSource(profile.spec, File(filesDir, "test.pcm"), SystemClock::elapsedRealtime)
        else -> MicSource(this, profile, chosen, events).also { mic = it }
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
        if (intent.hasExtra(EXTRA_MICROPHONE)) choose(intent.getIntExtra(EXTRA_MICROPHONE, 0))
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
        val saves = busy.saves(recorder?.target?.id) + copying.get()
        val occupied = recorder != null || ready != null || saves > 0
        if (standing == null && !foreground(if (recorder != null) ongoing(getString(R.string.hed_recording)) else if (ready != null) waiting(status.backSeconds) else if (saves > 0) ongoing(getString(R.string.hed_saving)) else idle(text))) return
        if (standing != null && !occupied) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, idle(text))
        standing = text
        store.isStanding = true
        getSystemService(NotificationManager::class.java).cancel(STANDING_LOST)
    }

    /** [quiet]: the app did it by itself, because no rule needs it now. */
    private fun endStanding(quiet: Boolean) {
        standing = null
        store.isStanding = false
        if (!quiet) sendBroadcast(Intent(STANDING_OFF).setPackage(packageName))
        settle()
    }

    /** Nothing is left to do now: back to waiting for a rule, or away. */
    private fun leave() {
        val text = standing
        if (text != null) return getSystemService(NotificationManager::class.java).notify(NOTIFICATION, idle(text))
        stopForeground(STOP_FOREGROUND_REMOVE)
        front = false
        stopSelf(latest)
    }

    /** The only way from busy to idle. Whatever ended, something else may still go on, or wait to be saved. */
    private fun settle() {
        if (destroyed) return
        val next = settled(recorder != null, ready != null, busy.saves(null) + copying.get(), standing != null, front)
        if (next == Next.AS_IS) return
        publish { copy(phase = if (next.saving) Status.Phase.SAVING else Status.Phase.IDLE, id = if (next.saving) id else null) }
        if (next == Next.SHOW_SAVING) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, ongoing(getString(R.string.hed_saving)))
        if (next.saving) return
        wake.release()
        leave()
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
        publish { copy(frames = 0, backSeconds = 0, silencedSince = 0, lostSince = 0) }
        settle()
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
        val running = recorder
        if (running != null) {
            val waiting = queued
            when (startWhile(running.stopping, by, status.by, waiting != null, waiting?.getStringExtra(EXTRA_BY))) {
                Again.LATER -> queued = intent
                Again.BUSY -> refuse(by)
                Again.NOTHING -> {}
            }
            return
        }
        if (!allowed) {
            alert(getString(R.string.hed_start_failed), getString(R.string.hed_start_failed_text), openApp())
            publish { copy(problem = "NOT_ALLOWED", by = by) }
            announce()
            return
        }
        val before = ready
        // Making room can take seconds, and the rewind goes on meanwhile. What it heard up to here stays for the recording.
        val tapped = System.currentTimeMillis()
        val reached = before?.rewind?.hold(true)
        makeRoom() // before anything of the rewind is read
        val profile = before?.profile ?: store.profile(intent.getStringExtra(EXTRA_PROFILE) ?: store.lastProfile) // what was already heard decides
        if (intent.hasExtra(EXTRA_MICROPHONE)) choose(intent.getIntExtra(EXTRA_MICROPHONE, 0))
        // The moment of the tap, when the caller says so. The gap to the first "begin" in the journal is how long starting took.
        val asked = intent.getLongExtra(EXTRA_ASKED_AT, 0)
        val back = before?.rewind?.frames ?: 0
        val now = (if (reached == null) System.currentTimeMillis() else tapped).let { if (asked in it - 5_000..it) asked else it } - (reached ?: 0) * 1000 / profile.spec.rate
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
        route = RouteWatch()
        var made: RecordingDir? = null
        val r = try {
            val target = store.newDir(now).also { made = it }
            busy.take(target.id)
            called = intent.getStringExtra(EXTRA_TITLE)?.ifBlank { null }
            target.meta.writeAtomically(RecordingDir.Meta(profile, now, TimeZone.getDefault().id, called).toJson().toString())
            val folder = intent.getStringExtra(EXTRA_FOLDER)?.ifBlank { null }
            val tags = intent.getStringArrayExtra(EXTRA_TAGS).orEmpty().toList()
            if (folder != null || tags.isNotEmpty()) target.user.writeAtomically(UserMeta(folder = folder, tags = tags).toJson().toString())
            val ears = Ears()
            Recorder(target, profile, factory, ears, prioritize = { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }, reachesBack = before != null)
                .also { ears.from = it }
                .also { if (it.secondsLeft() < 10 + back / profile.spec.rate) throw IOException("full") }
        } catch (e: IOException) {
            made?.let {
                store.discard(it) // before it is let go, so that no rescue takes up a folder that never got sound
                busy.release(it.id)
            }
            alert(getString(R.string.hed_start_failed), getString(R.string.hed_start_full_text), openApp())
            publish { copy(problem = "NO_SPACE", by = by) }
            announce()
            if (ready != null) {
                before?.rewind?.hold(false)
                foreground(waiting(status.backSeconds)) // what is in memory stays there, for when there is room
                return
            }
            settle()
            return
        }
        val target = r.target
        recorder = r
        ready = null
        store.isListening = false
        wake.acquire()
        r.start()
        if (back > 0) r.note("back", "frames" to back)
        // Only the main thread touches it, so it cannot begin after its recording ended.
        val anywhere = BuildConfig.DEBUG && intent.getBooleanExtra("headset", false)
        if (store.headset) work.post { if (recorder === r) headset = Headset(this, work, anywhere) { recorder?.mark(0, null) }.also { it.start() } }
        buzz(1)
        store.lastProfile = profile.id
        publish { Status(Status.Phase.RECORDING, target.id, profile.id, rate = profile.spec.rate, lastDone = lastDone, rescued = rescued, revision = revision, by = by) }
        work.removeCallbacks(tick)
        work.post(tick)
        work.post { refresh(notify = true) } // the first one was shown before there was anything to stop, to mark or to name
        val begun = recorder
        work.postDelayed({ if (recorder === begun) refresh(notify = true) }, MISTAKE_SECONDS * 1000L + 500) // cancelling gives its place to marking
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
        // The phone stays awake for a recording that has a time to stop, also in a pause, so this comes on time. It ends this recording and no other.
        // An event that is over by the time of the tap still gets its minute, because the tap asked for a recording.
        val end = intent.getLongExtra(EXTRA_STOP_AT, 0)
        val limit = if (end > 0) (end - System.currentTimeMillis()).coerceAtLeast(60_000) else intent.getLongExtra(EXTRA_STOP_AFTER, 0)
        timed = limit > 0
        if (limit > 0) work.postDelayed({ if (recorder === r) r.stop() }, limit)
    }

    /**
     * What a killed import left behind is cleared when the app starts, and a tap on the widget does not start it in time.
     * So when room is short the app is asked now.
     */
    private fun makeRoom() {
        if (filesDir.usableSpace > Recorder.RESERVE + (1L shl 30)) return // the margin that other work leaves to a recording
        askForRoom()
    }

    /**
     * Asks the app's process to clear what was left behind, and waits until it did. False when there is nothing to ask about.
     * The client is unstable: with a stable one, Android ends this process too if that one dies during the call.
     */
    private fun askForRoom(): Boolean {
        if (!somethingIn(halfMade(noBackupFilesDir, cacheDir, filesDir))) return false
        runCatching { contentResolver.acquireUnstableContentProviderClient("$packageName.leftovers")?.use { it.call("sweep", null, null) } }
            .onFailure { Log.w("HED", "leftovers: ${it.javaClass.simpleName}") }
        return true
    }

    private fun discardRecording() {
        val r = recorder ?: return
        // Written before the stop, so that no copy of it is made, and so that it is in the trash also if the app is ended here.
        runCatching { r.target.writeUser(r.target.readUser().copy(deletedAt = System.currentTimeMillis())) }.onFailure { Log.w("HED", "discard: ${it.javaClass.simpleName}") }
        stopRecording()
    }

    // In a pause the phone may sleep. It is kept awake again before the recorder is told, so that it does not fall asleep before the recorder gets to it.
    private fun stopRecording() {
        val r = recorder ?: return
        queued?.let { // a stop that came after it takes it back
            queued = null
            refuse(it.getStringExtra(EXTRA_BY))
        }
        wake.acquire()
        r.stop()
    }

    /** A rule asked for a recording and gets none, because there is one. It is told so apart from the state, which is that of the other one. */
    private fun refuse(by: String?) {
        if (by != null) sendBroadcast(Intent(REFUSED).setPackage(packageName).putExtra(EXTRA_BY, by))
    }

    private fun resumeRecording() {
        val r = recorder ?: return
        wake.acquire()
        r.resume()
    }

    /** One for each recorder, because one may end after the service already let it go. */
    private inner class Ears : Recorder.Listener {
        lateinit var from: Recorder

        override fun onChange() {
            work.post { recorder?.let(::noticeProblems); refresh(notify = true) }
        }

        override fun onEnd(end: Recorder.End) {
            work.post { ended(from, end) }
        }
    }

    private fun ended(r: Recorder, end: Recorder.End) {
        if (recorder !== r) {
            // The service was closed while it recorded. Its writer is done only now, so only now may a rescue take the folder.
            busy.release(r.target.id)
            live?.settle()
            return
        }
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
            cancel(MICROPHONE)
            notify(NOTIFICATION, ongoing(getString(R.string.hed_saving)))
        }
        away = false
        if (problem != null) {
            val text = if (end == Recorder.End.DISK_FULL) R.string.hed_disk_full else R.string.hed_write_failed
            alert(getString(text), getString(R.string.hed_saved_until_here), openApp(), SAVED_SO_FAR)
        }
        save(r.target, recovered = false) { now, result -> now?.saved(r.target.id, result, cut = problem != null) }
        queued?.let {
            queued = null
            start(it)
        }
    }

    /** The recording that just ended was made into a file, or was not. */
    private fun saved(id: String, result: Finalizer.Result, cut: Boolean) {
        if (result is Finalizer.Result.Done) publish { copy(lastDone = id) }
        if (waits(result)) {
            // It says that the recording is saved until here, and it is not.
            if (cut) getSystemService(NotificationManager::class.java).cancel(SAVED_SO_FAR)
            alert(getString(R.string.hed_save_pending), getString(R.string.hed_save_pending_text), openApp(), UNSAVED)
        }
        settle() // another recording may have started while this one was being saved
    }

    /**
     * Builds the file on its own thread. That goes on also when the service that asked is gone, so [then] gets
     * the one that is there when it ends, or null, and it is called on the main thread.
     * The copy outside the app is made afterwards on another thread, so that no save waits for a copy.
     */
    private fun save(target: RecordingDir, recovered: Boolean, then: (RecorderService?, Finalizer.Result) -> Unit) {
        savingWake.acquire()
        saver.post {
            var result: Finalizer.Result = Finalizer.Result.Failed("unexpected")
            try {
                result = finalizer.run(target, recovered)
                // The encoder of the system may have died. It is back in a moment, and there is no reason to wait for the next time the app opens.
                if (result is Finalizer.Result.Failed) {
                    Log.w("HED", "save, first try: ${result.error}")
                    Thread.sleep(500)
                    result = finalizer.run(target, recovered)
                }
                // A long recording may need more than the margin that [makeRoom] looks at, and what was left behind may be what is in the way.
                if (result is Finalizer.Result.NoSpace && askForRoom()) result = finalizer.run(target, recovered)
                if (result is Finalizer.Result.Failed) Log.w("HED", "save: ${result.error}") // a fixed word, never content
            } finally {
                val last = result
                work.post {
                    busy.release(target.id)
                    val failed = waits(last)
                    // True only when this one was the last that waited.
                    val cleared = if (failed) { notSaved.add(target.id); false } else notSaved.remove(target.id) && notSaved.isEmpty()
                    live?.outcome(failed, cleared)
                    // Counted before [then], so that the service does not take itself for done while the copy is still to be made.
                    if (last is Finalizer.Result.Done) makeCopy(target)
                    then(live, last)
                    savingWake.release()
                }
            }
        }
    }

    /** The copy of a recording that was just saved. The service stays, and the phone stays awake, until it is made. */
    private fun makeCopy(target: RecordingDir) {
        copying.incrementAndGet()
        savingWake.acquire()
        copier.post {
            var wrote = false
            try {
                wrote = copies.sync(target)
            } finally {
                work.post {
                    copying.decrementAndGet()
                    live?.run {
                        if (wrote) publish { copy(revision = revision + 1) }
                        settle()
                    }
                    savingWake.release()
                }
            }
        }
    }

    /** One recording at a time, each queued after the one before it, so that the copy of a new recording does not wait for the whole library. */
    private fun copyRest(rest: Iterator<() -> Boolean>, wrote: Boolean) {
        if (!rest.hasNext()) {
            if (wrote) work.post { live?.publish { copy(revision = revision + 1) } }
            return
        }
        val now = rest.next()() || wrote
        copier.post { copyRest(rest, now) }
    }

    /** What a save means for what the screens say. */
    private fun outcome(failed: Boolean, cleared: Boolean) {
        publish { copy(revision = revision + 1, problem = if (failed) "SAVE_PENDING" else if (cleared && problem == "SAVE_PENDING") null else problem) }
        if (cleared) getSystemService(NotificationManager::class.java).cancel(UNSAVED)
    }

    /** Everything that was cut short, by a crash, an empty battery or a full disk, is finished now. From any thread. */
    private fun recover(tell: Boolean) {
        looking.incrementAndGet()
        savingWake.acquire()
        // Listing a large library takes a while, and a tap on Record must not wait for that.
        saver.post {
            val found = store.unfinished()
            work.post {
                saveCut(found, tell)
                looking.decrementAndGet()
                savingWake.release()
            }
        }
        // Copies that are missing, or older than what the owner changed since.
        copier.post { copyRest(copies.pass().iterator(), false) }
    }

    /** Saves those of [found] that nobody records or saves by now. */
    private fun saveCut(found: List<RecordingDir>, tell: Boolean) {
        val left = found.filter { it.dir.exists() && busy.take(it.id) }
        if (left.isEmpty()) {
            live?.settle()
            takeBackUnsaved()
            return
        }
        val results = ArrayList<Finalizer.Result>(left.size)
        for (d in left) save(d, recovered = !d.isFinished) { now, result ->
            results += result
            if (results.size == left.size) takeBackUnsaved()
            if (now == null) return@save
            if (result is Finalizer.Result.Done && result.recovered) now.publish { copy(rescued = rescued + 1, lastDone = d.id) }
            if (results.size == left.size && tell) now.report(results)
            now.settle()
        }
    }

    /** The notice may be older than this process, which then knows nothing of it. So once a whole look left nothing waiting, it goes. */
    private fun takeBackUnsaved() {
        if (notSaved.isEmpty() && busy.saves(live?.recorder?.target?.id) == 0) getSystemService(NotificationManager::class.java).cancel(UNSAVED)
    }

    /** What the owner hears after a rescue. */
    private fun report(results: List<Finalizer.Result>) {
        val (saved, waiting) = told(results)
        if (saved) alert(getString(R.string.hed_interrupted), getString(R.string.hed_interrupted_text), command(this, START))
        if (waiting) alert(getString(R.string.hed_save_pending), getString(R.string.hed_save_pending_text), openApp(), UNSAVED)
    }

    private fun stillSaving() = looking.get() > 0 || copying.get() > 0 || busy.saves(recorder?.target?.id) > 0

    private val tick = object : Runnable {
        override fun run() {
            val r = recorder
            if (r != null) {
                refresh(notify = false)
                watchRoute(r)
            } else if (ready != null) refreshReady() else return
            work.postDelayed(this, if (bound == 0) 5_000 else if (recorder != null) 200 else 1_000)
        }
    }

    private fun choose(deviceId: Int) {
        chosen = MicSource.port(this, deviceId)
    }

    /**
     * The owner chose a Bluetooth microphone, and the sound comes from somewhere else: say so, and ask for it again.
     * While paused or while nothing is heard there is nothing to compare, and the alert about that is up already.
     */
    private fun watchRoute(r: Recorder) {
        val source = mic ?: return
        val bluetooth = chosen?.let { isBluetooth(it.type) } == true
        val there = runCatching { source.microphone?.type }.getOrNull()?.let(::isBluetooth) == true
        val times = route.tell(bluetooth && !r.paused && r.lostSince == 0L && r.silencedSince == 0L, there, SystemClock.elapsedRealtime())
        if (times > 0) {
            if (!away) {
                away = true
                alert(getString(R.string.hed_bluetooth_away), getString(R.string.hed_bluetooth_away_text), openApp(), MICROPHONE)
            }
            route.retry { source.again() }
        } else if (away && (there || !bluetooth)) {
            away = false
            getSystemService(NotificationManager::class.java).cancel(MICROPHONE)
        }
    }

    private fun refresh(notify: Boolean) {
        val r = recorder ?: return
        if (!keepsAwake(r.paused, timed, r.stopping)) wake.release() else if (!wake.isHeld) wake.acquire() // each acquire is a call into the system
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

    /** On the main thread, where the recording also ends. So it is written before the saving begins or not at all, and never after the app got the files. */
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
    private fun announce() {
        if (!destroyed) sendBroadcast(Intent(STATE_CHANGED).setPackage(packageName).putExtras(status.toBundle()))
    }

    private fun publish(change: Status.() -> Status) = synchronized(callbacks) {
        if (destroyed) return@synchronized // what it knows is old, and another one may be recording by now
        val before = status.phase
        status = status.change().copy(at = SystemClock.elapsedRealtime(), unsaved = notSaved.size)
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
        // These are posted: the lock is released on the main thread, and one taken on this thread could come after that and stay held.
        // The pause is posted too, so that the three keep the order in which they were tapped.
        override fun pause() { work.post { recorder?.pause() } }
        override fun resume() { work.post { resumeRecording() } }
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
        override fun stop() { work.post { stopRecording() } }
        override fun discard() { work.post { discardRecording() } }
        override fun setMicrophone(deviceId: Int) {
            choose(deviceId)
            mic?.let { runCatching { it.reroute(chosen) } }
        }
        override fun recover() { recover(tell = false) }
        override fun rescue() { recover(tell = true) }
        override fun sync(ids: Array<String>) {
            copier.post { if (ids.map(store::dir).filter { it.isFinished }.count { copies.sync(it) } > 0) work.post { publish { copy(revision = revision + 1) } } }
        }
        override fun saving() = stillSaving()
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

    /** What is being saved goes on: see [save]. */
    override fun onDestroy() {
        destroyed = true
        if (live === this) live = null
        recorder?.stop()
        recorder = null // it ends a little later, and [ended] lets its folder go then
        queued = null
        headset?.stop()
        headset = null
        ready?.rewind?.close()
        ready = null
        work.removeCallbacks(tick)
        wake.release()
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
            // A notification shows three buttons. A recording that just began was perhaps begun by mistake, and has nothing to mark yet.
            if (r.frames < MISTAKE_SECONDS.toLong() * r.profile.spec.rate) action(R.drawable.ic_hed_stop, R.string.hed_discard, DISCARD)
            else action(R.drawable.ic_hed_flag, R.string.hed_mark, MARK)
        }
        val name = called
        if (r == null || name == null || !namesShown) return b.build()
        // A locked phone that hides what is private shows it without the name.
        // A copy: build() hands out the builder's own notification, and one that is its own public version is copied without end.
        return b.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(b.build().clone()).setContentText(name).build()
    }

    private fun alert(title: String, text: String, tap: PendingIntent?, id: Int = PROBLEM, action: Notification.Action? = null) {
        if (destroyed) return
        getSystemService(NotificationManager::class.java).notify(
            id,
            Notification.Builder(this, ALERTS).setSmallIcon(R.drawable.ic_hed_wave).setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(tap).apply { action?.let(::addAction) }
                .setOnlyAlertOnce(id == UNSAVED).build(), // a rescue that tries again does not ring again
        )
    }

    companion object {
        const val STATE_CHANGED = "app.hed.STATE_CHANGED"
        /** The owner turned the waiting off in the notification. */
        const val STANDING_OFF = "app.hed.STANDING_OFF"
        /** A rule asked for a recording while there was one. [EXTRA_BY] says which. */
        const val REFUSED = "app.hed.REFUSED"
        const val START = "app.hed.START"
        const val STOP = "app.hed.STOP"
        /** Listen and remember the last while, without recording. */
        const val READY = "app.hed.READY"
        const val UNREADY = "app.hed.UNREADY"
        /** Wait for a rule, without listening. */
        const val STAND = "app.hed.STAND"
        const val UNSTAND = "app.hed.UNSTAND"
        const val PAUSE = "app.hed.PAUSE"
        const val DISCARD = "app.hed.DISCARD"
        private const val MISTAKE_SECONDS = 30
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
        private const val UNSAVED = 5
        /** "Saved until here", apart from the other problems, so that it can be taken back alone. */
        private const val SAVED_SO_FAR = 6
        private const val MICROPHONE = 15
        /** The question of a rule, with the rule's mark as its tag. It goes away when its recording starts. */
        const val ASKED = 20

        // What is being saved belongs to the process: a save goes on after the service is closed, and the next one has to know about it.
        private val busy = Busy()
        private val saver by lazy { Handler(HandlerThread("hed-save").apply { start() }.looper) } // building files may take minutes
        private val copier by lazy { Handler(HandlerThread("hed-copy").apply { start() }.looper) } // every copy is made here, one after another
        /** Copies of just saved recordings that are not made yet. */
        private val copying = AtomicInteger()
        /** Looks for cut recordings that were asked for and did not queue their saves yet. */
        private val looking = AtomicInteger()
        private val notSaved = HashSet<String>() // could not be made into a file. Main thread only
        private var saveLock: PowerManager.WakeLock? = null
        /** The service that is there now, or null. Main thread only. */
        @SuppressLint("StaticFieldLeak") // [onDestroy] takes it back
        private var live: RecorderService? = null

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
