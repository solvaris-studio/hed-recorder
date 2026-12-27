package app.hed.recorder

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.hed.audio.Store
import app.hed.backup.Backups
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** A periodic job is set when there is none, or when a restart would forget the one there is, as with the one 0.12.0 set. */
internal fun anew(persisted: Boolean?) = persisted != true

/** Every hour, and soon after a recording: whatever is new goes to the places the owner chose. When nothing is new nothing is asked and nothing is sent. */
class AutoBackup : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** For each job its own, because it may begin again while the one before is still letting go. */
    private val stops = ConcurrentHashMap<Int, AtomicBoolean>()

    override fun onStartJob(params: JobParameters): Boolean {
        val stopped = AtomicBoolean().also { stops[params.jobId] = it }
        val asked = params.jobId == SOON
        if (asked) rounds.begin()
        scope.launch {
            try {
                val b = Backups(applicationContext, Store(applicationContext))
                if (b.due()) b.run(null, stopped::get) {}
            } catch (_: CancellationException) {
            }
            if (!stopped.get()) {
                val missed = asked && rounds.end()
                jobFinished(params, false)
                // What came while this one ran may have come after it looked.
                if (missed) soon(applicationContext)
            }
        }
        return true
    }

    /** What arrived stays there, and the next time goes on from it. */
    override fun onStopJob(params: JobParameters): Boolean {
        stops[params.jobId]?.set(true)
        if (params.jobId == SOON) rounds.end() // Android starts it again, and it looks at everything anew
        return true
    }

    companion object {
        private const val HOURLY = 5
        private const val SOON = 6
        private val rounds = Rounds()
        /** It stays also when the phone is turned off and on again. */
        private fun job(ctx: Context, id: Int, b: Backups) = JobInfo.Builder(id, ComponentName(ctx, AutoBackup::class.java)).setRequiresCharging(b.charging).setRequiresBatteryNotLow(true).setPersisted(true)

        fun schedule(ctx: Context, again: Boolean = false) {
            val s = ctx.getSystemService(JobScheduler::class.java)
            val b = Backups(ctx, Store(ctx))
            if (!b.somewhere) {
                s.cancel(HOURLY)
                return s.cancel(SOON)
            }
            if (again || anew(s.getPendingJob(HOURLY)?.isPersisted)) s.schedule(job(ctx, HOURLY, b).setPeriodic(3_600_000).build())
        }

        /** A minute later, so a new name is part of it. */
        fun soon(ctx: Context) {
            val b = Backups(ctx, Store(ctx))
            if (b.somewhere) rounds.ask { ctx.getSystemService(JobScheduler::class.java).schedule(job(ctx, SOON, b).setMinimumLatency(60_000).build()) }
        }
    }
}
