package app.hed.text

import android.app.Service
import android.content.Intent
import android.os.Bundle

/** Ends the piece that is being heard. Every piece begins without it: a stop that stayed would fail every recording that waits. Whoever still wants one says so again, see [whenever]. */
internal class Halt(private val flag: (Boolean) -> Unit) {
    fun stop() = flag(true)
    fun <T> piece(hear: () -> T): T {
        flag(false)
        return hear()
    }
}

/** Runs the model in a process of its own, only while somebody is connected. It never writes to the log: what it hears is private. */
class EngineService : Service() {
    private val halt = Halt { Native.stop(it) } // not Native::stop, so the library is still loaded only when it is first needed
    private val binder = object : IEngine.Stub() {
        override fun load(model: String, vad: String, threads: Int): String = Native.load(model, vad, threads, LIBRARIES)

        override fun plan(pcm: String, from: Int): IntArray = Native.plan(pcm, from)

        override fun words(pcm: String, from: Int, to: Int, hint: String): Bundle? {
            val (text, times, sure) = halt.piece { Native.words(pcm, from, to, hint) } ?: return null
            return Bundle().apply {
                putByteArray("text", text as ByteArray)
                putIntArray("times", times as IntArray)
                putFloatArray("sure", sure as FloatArray)
            }
        }

        override fun stop() = halt.stop()
    }

    override fun onBind(intent: Intent?) = binder

    override fun onUnbind(intent: Intent?): Boolean {
        Native.stop(true)
        // The memory of the model goes back to the phone at once, and not when Android gets to it.
        android.os.Process.killProcess(android.os.Process.myPid())
        return false
    }

    private companion object {
        val LIBRARIES = listOf("armv8.0_1", "armv8.2_1", "armv8.2_2", "armv8.6_1", "armv9.0_1", "armv9.2_1", "armv9.2_2").joinToString(" ") { "libggml-cpu-android_$it.so" }
    }
}
