package app.hed.hear

import android.app.Service
import android.content.Intent
import android.os.Process
import app.hed.audio.AudioSpec
import app.hed.audio.RecordingDir
import app.hed.audio.RemixedSamples
import app.hed.audio.ResampledSamples
import java.io.File
import kotlin.concurrent.thread

/** Listens to the recording that is running, only while its screen is open. It writes nothing, not even to the log. */
class LiveService : Service() {
    @Volatile private var stopped = false

    private val binder = object : ILive.Stub() {
        override fun start(models: String, dir: String, rate: Int, channels: Int, seconds: Int, to: IHeard) {
            thread(name = "hed-live") {
                // Behind the recorder and the screen, whatever happens.
                Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 6)
                try {
                    listen(File(models), RecordingDir(File(dir)), AudioSpec(rate, channels), seconds, to)
                } catch (_: Throwable) {
                    if (!stopped) runCatching { to.failed() }
                }
            }
        }
    }

    private fun listen(models: File, d: RecordingDir, spec: AudioSpec, seconds: Int, to: IHeard) = Live(models, 2).use { live ->
        val file = Follow(d, spec) { stopped }
        file.toEnd(seconds.toLong() * spec.rate)
        val mono = if (spec.channels == 1) file else RemixedSamples(file, 1)
        (if (spec.rate == Features.RATE) mono else ResampledSamples(mono, Features.RATE)).use { sound ->
            val part = ShortArray(Features.RATE / 5)
            val x = FloatArray(part.size)
            while (!stopped) {
                val n = sound.read(part, part.size)
                if (n < 0) break
                for (i in 0 until n) x[i] = part[i] / 32768f
                val news = live.add(x, n)
                val behind = (file.ahead() / spec.rate).toInt()
                if (behind > LATE) {
                    // A phone that is too slow shows what is said now, and not what was said a minute ago.
                    live.cut()
                    file.toEnd(2L * spec.rate)
                }
                if (news || behind > LATE) to.heard(live.done.takeLast(30).joinToString("\n"), live.now, behind)
            }
        }
    }

    override fun onBind(intent: Intent?) = binder

    override fun onUnbind(intent: Intent?): Boolean {
        stopped = true
        Process.killProcess(Process.myPid()) // the memory goes back at once
        return false
    }

    private companion object {
        const val LATE = 25
    }
}
