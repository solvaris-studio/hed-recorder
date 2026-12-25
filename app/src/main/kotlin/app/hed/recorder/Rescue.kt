package app.hed.recorder

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import app.hed.audio.IRecorder
import app.hed.audio.RecorderService
import app.hed.audio.Store
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The phone was turned off, or the app was updated, in the middle of a recording. Its sound is on the disk, and here it becomes a recording
 * without waiting for the owner to open the app. The recorder does the work and tells the owner, because only it knows what is being recorded now.
 */
class Rescue : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bound: ServiceConnection? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                scope.launch {
                    val store = Store(applicationContext)
                    val left = store.unfinished().map { it.id }
                    // The recorder says when it is done. Waiting for the folders would never end when one could not be saved.
                    val silent = try {
                        val recorder = IRecorder.Stub.asInterface(binder)
                        recorder.rescue()
                        while (recorder.saving()) delay(1_000)
                        false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("HED", "rescue: ${e.javaClass.simpleName}") // it did not answer
                        true
                    }
                    release()
                    jobFinished(params, silent || store.unfinished().any { it.id in left }) // then it is tried again later
                }
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit // Android connects again, and it goes on from there
        }
        bound = c
        return bindService(Intent(this, RecorderService::class.java), c, Context.BIND_AUTO_CREATE)
    }

    @Synchronized private fun release() {
        bound?.let { runCatching { unbindService(it) } }
        bound = null
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        release()
        return true
    }

    companion object {
        private const val ID = 12

        /** The recorder is not running now, whatever it said last. */
        fun woke(ctx: Context) {
            if (RecorderService.running(ctx)) return
            LastState.reset(ctx)
            if (Store(ctx).unfinished().isNotEmpty()) ctx.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(ID, ComponentName(ctx, Rescue::class.java)).setExpedited(true).setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR).build(),
            )
        }
    }
}
