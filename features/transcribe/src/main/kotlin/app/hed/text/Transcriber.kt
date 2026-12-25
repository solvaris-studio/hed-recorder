package app.hed.text

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.util.Log
import app.hed.audio.Closed
import app.hed.audio.ResampledSamples
import app.hed.audio.Term
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.audio.openSound
import app.hed.audio.save
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** A sound file in, words with times out. [draft] keeps what is ready, so work that was stopped goes on from the same place. */
interface Engine : AutoCloseable {
    val name: String
    /** Where in the progress the listening itself begins. What comes before it goes at another speed. */
    val begins: Float
    fun transcribe(sound: File, terms: List<Term>, draft: File?, cancelled: () -> Boolean, progress: (Float) -> Unit): Transcript
    override fun close() {}
}

/** The engine is given up only when it dies three times with nothing done between. */
internal class Falls {
    private var row = 0
    fun fell() = ++row > 2
    fun went() { row = 0 }
}

/** The model on the phone itself. Nothing leaves it. */
class PhoneEngine(private val ctx: Context) : Engine {
    private val model = Model(ctx)
    override val name get() = model.name
    override val begins = 0.04f

    /** Android took the memory of the engine again and again. */
    class NoMemory(why: Exception) : IOException("engine died", why)

    private var connection: ServiceConnection? = null
    private var remote: IEngine? = null

    private fun engine(): IEngine {
        remote?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        close()
        val found = CompletableFuture<IBinder>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) { found.complete(service) }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        connection = c
        check(ctx.bindService(Intent(ctx, EngineService::class.java), c, Context.BIND_AUTO_CREATE))
        val e = IEngine.Stub.asInterface(found.get(20, TimeUnit.SECONDS))
        val bad = e.load(model.file.path, model.voice().path, threads())
        if (bad.isNotEmpty()) throw IOException("engine: $bad")
        remote = e
        return e
    }

    override fun close() {
        remote = null
        connection?.let { runCatching { ctx.unbindService(it) } }
        connection = null
    }

    override fun transcribe(sound: File, terms: List<Term>, draft: File?, cancelled: () -> Boolean, progress: (Float) -> Unit): Transcript {
        val began = System.currentTimeMillis()
        // Not in the cache: a phone that is low on room empties the caches, also in the middle of a long recording.
        val room = File(ctx.noBackupFilesDir, "text").apply { mkdirs() }
        val pcm = File(room, "sound.pcm")
        try {
            decode(sound, pcm, cancelled) { progress(it * begins) }
            val ready = System.currentTimeMillis()
            val total = (pcm.length() / 2).toInt()
            val hint = hint(terms)
            val so = draft?.let(::read)?.takeIf { it.model == name && it.total == total } ?: Draft(name, total)
            val falls = Falls()
            while (so.next < total) {
                if (cancelled()) throw CancellationException() // also where nobody speaks, and no piece asks
                try {
                    val e = engine()
                    val p = e.plan(pcm.path, so.next)
                    // The sound cannot be read any more. To ask again would only go round for ever.
                    if (p[0] <= so.next) throw IOException("engine: plan")
                    val speech = p[1]
                    for (i in 2 + 2 * speech until p.size step 2) {
                        if (cancelled()) throw CancellationException()
                        if (p[i] < so.done) continue // before the stop
                        val stop = whenever(cancelled) { runCatching { e.stop() } } // a piece may take half a minute
                        val b = try { e.words(pcm.path, p[i], p[i + 1], hint) } finally { stop() }
                        if (b == null) { if (cancelled()) throw CancellationException() else throw IOException("engine: words") }
                        val text = b.getByteArray("text")!!.toString(Charsets.UTF_8).split('\n')
                        val times = b.getIntArray("times")!!
                        val sure = b.getFloatArray("sure")!!
                        so.words += Transcript.withoutLoops(sure.indices.map { Word(text[it], times[2 * it], times[2 * it + 1], sure[it]) })
                        so.done = p[i + 1]
                        falls.went()
                        draft?.save(write(so))
                        progress(begins + (1 - begins) * so.done / total)
                    }
                    for (i in 2 until 2 + 2 * speech step 2) so.speech += p[i] / 16..p[i + 1] / 16
                    so.next = p[0]
                    falls.went() // a stretch where nobody speaks is progress too
                    draft?.save(write(so))
                } catch (e: DeadObjectException) {
                    // Android took the engine's memory. What was ready is kept, and it starts again, unless it gets nowhere.
                    if (falls.fell()) throw NoMemory(e)
                    remote = null
                }
            }
            Log.i("HED", "transcribed ${total / 16000} s in ${(System.currentTimeMillis() - ready) / 1000} s, decoding ${(ready - began) / 1000} s")
            return Transcript.of(name, System.currentTimeMillis(), Term.apply(terms, so.words), so.speech)
        } finally {
            pcm.delete()
        }
    }

    private class Draft(val model: String, val total: Int, var next: Int = 0, var done: Int = 0, val words: MutableList<Word> = mutableListOf(), val speech: MutableList<IntRange> = mutableListOf())

    private fun write(d: Draft): String = JSONObject().put("model", d.model).put("total", d.total).put("next", d.next).put("done", d.done)
        .put("text", JSONArray(d.words.map { it.text })).put("times", JSONArray(d.words.flatMap { listOf(it.from, it.to, (it.sure * 100).toInt()) }))
        .put("speech", JSONArray(d.speech.flatMap { listOf(it.first, it.last) })).toString()

    private fun read(f: File): Draft? = if (!f.exists()) null else runCatching {
        val o = JSONObject(Closed.text(f))
        val text = o.getJSONArray("text")
        val t = o.getJSONArray("times")
        val s = o.getJSONArray("speech")
        Draft(
            o.getString("model"), o.getInt("total"), o.getInt("next"), o.getInt("done"),
            (0 until text.length()).mapTo(mutableListOf()) { Word(text.getString(it), t.getInt(3 * it), t.getInt(3 * it + 1), t.getInt(3 * it + 2) / 100f) },
            (0 until s.length() step 2).mapTo(mutableListOf()) { s.getInt(it)..s.getInt(it + 1) },
        )
    }.getOrNull()

    private fun decode(sound: File, out: File, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        openSound(sound).use { source ->
            val s = if (source.spec.rate == RATE) source else ResampledSamples(source, RATE)
            val channels = s.spec.channels
            val frames = ShortArray(4096 * channels)
            val b = ByteArray(4096 * 2)
            var made = 0L
            FileOutputStream(out).use { o ->
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = s.read(frames, 4096)
                    if (n < 0) break
                    for (i in 0 until n) {
                        var sum = 0
                        for (c in 0 until channels) sum += frames[i * channels + c]
                        val v = sum / channels
                        b[2 * i] = v.toByte()
                        b[2 * i + 1] = (v shr 8).toByte()
                    }
                    o.write(b, 0, n * 2)
                    made += n
                    if (made % (RATE * 30L) < 4096) {
                        if (out.usableSpace < 200L shl 20) throw Model.NoSpace()
                        progress(1 - 1 / (1 + made / (RATE * 600f))) // the length is not known, so it slows down towards the end
                    }
                }
            }
        }
    }

    companion object {
        const val RATE = 16_000

        /** Half of what the model reads before it listens is kept free, and the newest names are at the end. */
        fun hint(terms: List<Term>): String {
            var room = 280
            val names = terms.asReversed().takeWhile { room -= it.term.length + 2; room >= 0 }.asReversed()
            // As a sentence in Hebrew. A bare name, above all in English, pulled whole sentences the wrong way.
            return if (names.isEmpty()) "" else names.joinToString(", ", "שמות ומונחים: ", ".") { it.term }
        }

        /** The strong cores only. Together with the weak ones everybody waits for the slowest. */
        fun threads(): Int {
            val all = Runtime.getRuntime().availableProcessors()
            fun each(file: String) = (0 until all).mapNotNull { runCatching { File("/sys/devices/system/cpu/cpu$it/$file").readText().trim().toInt() }.getOrNull() }
            return threads(all, each("cpu_capacity"), each("cpufreq/cpuinfo_max_freq"))
        }

        /**
         * [powers] is how much each core gets done, as the phone itself tells. A weak core does less than half of what the best one does.
         * The [speeds] are for phones that do not tell. They say less: some processors have only strong cores, at two speeds.
         */
        internal fun threads(all: Int, powers: List<Int>, speeds: List<Int>): Int {
            val strong = when {
                powers.size == all -> powers.count { it * 2 >= powers.max() }
                speeds.size == all -> speeds.count { it > speeds.min() }
                else -> 0
            }
            return (if (strong >= 2) strong else all / 2).coerceIn(2, 6)
        }
    }
}
