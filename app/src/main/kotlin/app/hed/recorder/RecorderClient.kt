package app.hed.recorder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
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
        ctx.bindService(Intent(ctx, RecorderService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun disconnect() {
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
    fun mark(backMs: Long) = call { mark(backMs, null) }
    fun setMicrophone(id: Int) = call { setMicrophone(id) }
    fun recover() = call { recover() }
    fun sync(ids: Collection<String>) = call { sync(ids.toTypedArray()) }

    private fun call(block: IRecorder.() -> Unit) {
        try {
            remote?.block()
        } catch (_: RemoteException) {
            // The process died this moment. onServiceDisconnected follows, and recovery with it.
        }
    }
}
