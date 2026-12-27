package app.hed.recorder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.hed.audio.IRecorder
import app.hed.audio.IRecorderCallback
import app.hed.audio.RecorderService
import app.hed.audio.Status

/** The screens' side of the recorder process. When that process dies, Android connects us again by itself. */
class RecorderClient(private val ctx: Context) {
    var status by mutableStateOf(Status())
        private set
    var connected by mutableStateOf(false)
        private set
    /** The recorder already told what it is doing. */
    var known by mutableStateOf(false)
        private set
    private var remote: IRecorder? = null

    /** With the lock of the app on, the notification does not say what is recorded. The recorder's process cannot see that setting change by itself. */
    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val lock = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "appLock") call { showNames(!Guard.wanted(ctx)) } }

    private val callback = object : IRecorderCallback.Stub() {
        override fun onStatus(b: Bundle) {
            val s = Status.from(b)
            ctx.mainExecutor.execute {
                status = s
                known = remote != null
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            remote = IRecorder.Stub.asInterface(binder)
            connected = true
            call {
                showNames(!Guard.wanted(ctx))
                register(callback)
                recover()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            remote = null
            connected = false
            known = false
            status = Status(profile = status.profile)
        }
    }

    fun connect() {
        prefs.registerOnSharedPreferenceChangeListener(lock)
        ctx.bindService(Intent(ctx, RecorderService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun disconnect() {
        prefs.unregisterOnSharedPreferenceChangeListener(lock)
        call { unregister(callback) }
        ctx.unbindService(connection)
        remote = null
        connected = false
        known = false
    }

    fun start(profile: String) {
        ctx.startForegroundService(RecorderService.intent(ctx, RecorderService.START).putExtra(RecorderService.EXTRA_PROFILE, profile)
            .putExtra(RecorderService.EXTRA_ASKED_AT, System.currentTimeMillis()))
    }

    /** Listens without recording, and remembers the last [seconds]. */
    fun listen(profile: String, seconds: Int) {
        ctx.startForegroundService(RecorderService.intent(ctx, RecorderService.READY).putExtra(RecorderService.EXTRA_PROFILE, profile).putExtra(RecorderService.EXTRA_BACK, seconds))
    }

    fun unlisten() {
        ctx.startService(RecorderService.intent(ctx, RecorderService.UNREADY))
    }

    fun pause() = call { pause() }
    fun resume() = call { resume() }
    fun stop() = call { stop() }
    fun discard() = call { discard() }
    /** Returns the frame of the marker, for a note on it. Null: nothing is recorded now. */
    fun mark(backMs: Long): Long? = call { mark(backMs, null) }?.takeIf { it >= 0 }
    /** This moment, for a note that is written in a while. */
    fun place(): Long? = call { place() }?.takeIf { it >= 0 }
    /** While it records only the recorder writes these. False: nobody took it, and it has to be sent again. */
    fun name(id: String, title: String?, folder: String?) = call { name(id, title, folder) } != null
    fun note(id: String, frame: Long, text: String) = call { note(id, frame, text) } != null
    fun setMicrophone(id: Int) = call { setMicrophone(id) }
    fun recover() = call { recover() }
    fun sync(ids: Collection<String>) = call { sync(ids.toTypedArray()) }

    private fun <T> call(block: IRecorder.() -> T): T? = try {
        remote?.block()
    } catch (_: RemoteException) {
        null // The process died this moment. onServiceDisconnected follows, and recovery with it.
    }
}
