package app.hed.recorder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.database.SQLException
import android.os.IBinder
import app.hed.audio.Transcript
import app.hed.data.Library
import app.hed.hear.Compare
import app.hed.hear.IMeaning
import app.hed.hear.Meaning
import app.hed.hear.MeaningService
import app.hed.hear.Pack
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Finding what was said by what it means, also when other words were used. All of it on this phone. */
object Meanings {
    class Hit(val recording: String, val paragraph: Int, val score: Float)

    /** How many recordings still have to be read, or zero. */
    val left = MutableStateFlow(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val line = Mutex()
    private var connection: ServiceConnection? = null
    private var remote: IMeaning? = null
    private var rest: Job? = null
    private var reading: Job? = null

    fun ready(ctx: Context) = Pack.MEANING.ready(ctx)

    private fun engine(ctx: Context): IMeaning {
        remote?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        close(ctx)
        val found = CompletableFuture<IBinder>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) { found.complete(service) }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        connection = c
        check(ctx.bindService(Intent(ctx, MeaningService::class.java), c, Context.BIND_AUTO_CREATE))
        return IMeaning.Stub.asInterface(found.get(15, TimeUnit.SECONDS)).also { remote = it }
    }

    private fun close(ctx: Context) {
        connection?.let { runCatching { ctx.unbindService(it) } }
        connection = null
        remote = null
    }

    /** Null when it did not work. The model leaves the memory after half a minute without a question. */
    private suspend fun of(ctx: Context, texts: List<String>, question: Boolean): ByteArray? = withContext(Dispatchers.IO) {
        line.withLock {
            rest?.cancel()
            val r = runCatching { engine(ctx).of(Pack.MEANING.dir(ctx).path, texts.toTypedArray(), question) }.getOrNull()
            rest = scope.launch { delay(30_000); line.withLock { close(ctx) } }
            r
        }
    }

    /** The best places first, one for each recording. */
    suspend fun find(context: Context, library: Library, question: String, among: Set<String>, most: Int): List<Hit> = withContext(Dispatchers.Default) {
        val ctx = context.applicationContext
        if (!ready(ctx)) return@withContext emptyList()
        val q = of(ctx, listOf(question), true) ?: return@withContext emptyList()
        val some = ArrayList<ByteArray>()
        try {
            library.text.meanings(1000) { _, _, v ->
                ensureActive()
                if (v.size == Meaning.SIZE) some += v
            }
            val compare = Compare(q, some)
            val best = HashMap<String, Hit>()
            library.text.meanings { id, paragraph, v ->
                ensureActive() // the next letter was typed, and its search waits for this one
                if (id in among && v.size == Meaning.SIZE) compare.near(v).let { if (it > (best[id]?.score ?: ENOUGH)) best[id] = Hit(id, paragraph, it) }
            }
            val top = best.values.maxOfOrNull { it.score } ?: return@withContext emptyList()
            best.values.filter { it.score > top - SPREAD }.sortedByDescending { it.score }.take(most)
        } catch (e: SQLException) {
            library.damaged(e)
            emptyList()
        }
    }

    /** The model was taken out. What it found goes too, and what was being read stops. */
    fun forget(context: Context) {
        val ctx = context.applicationContext
        scope.launch {
            synchronized(this@Meanings) { reading }?.cancelAndJoin()
            line.withLock { close(ctx) }
            runCatching { Library.get(ctx).text.forgetMeanings() }
        }
    }

    /** Reads whatever was not read yet. Safe to call at any time, and it goes on from where it stopped. */
    fun update(context: Context) {
        val ctx = context.applicationContext
        if (!ready(ctx)) return
        synchronized(this) {
            if (reading?.isActive == true) return
            reading = scope.launch {
                val library = Library.get(ctx)
                try {
                    var tried = emptySet<String>()
                    while (true) {
                        val all = library.text.unread().filter { it.first !in tried }
                        left.value = all.size
                        val (id, stamp) = all.firstOrNull() ?: break
                        tried = tried + id
                        val parts = library.transcript(id)?.let(::parts) ?: continue
                        val rows = ArrayList<Pair<Int, ByteArray>>()
                        for (some in parts.chunked(8)) {
                            val v = of(ctx, some.map { it.second }, false) ?: return@launch
                            // The recording comes first, and the model leaves the memory meanwhile.
                            while (LastState.active(ctx)) delay(5_000)
                            some.forEachIndexed { i, (paragraph, _) -> rows += paragraph to v.copyOfRange(i * Meaning.SIZE, (i + 1) * Meaning.SIZE) }
                        }
                        if (!ready(ctx)) return@launch
                        library.text.read(id, stamp, rows)
                    }
                } catch (e: SQLException) {
                    // The next time goes on from here. A damaged index is built again when the app starts.
                    library.damaged(e)
                } finally {
                    left.value = 0
                }
            }
        }
    }

    /** Short turns go together until they say something, and long ones are divided. Each with the paragraph it begins in. */
    internal fun parts(t: Transcript): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        val words = ArrayList<String>()
        var at = 0
        fun close() {
            if (words.size >= 3) out += at to words.joinToString(" ")
            words.clear()
        }
        t.paragraphs.forEachIndexed { i, p ->
            for (w in p.words) {
                if (w.text.isEmpty()) continue
                if (words.isEmpty()) at = i
                words += w.text
                if (words.size >= 90 || words.size >= 50 && w.endsSentence) close()
            }
            if (words.size >= 15) close()
        }
        close()
        return out
    }

    /** Measured with everyday sentences: what belongs together gets 0.11 to 0.4, and what does not is mostly below. */
    private const val ENOUGH = 0.13f
    private const val SPREAD = 0.12f
}
