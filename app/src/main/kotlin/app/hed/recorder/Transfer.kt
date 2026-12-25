package app.hed.recorder

import android.content.Context
import android.util.Log
import app.hed.audio.Making
import app.hed.audio.Recorder
import app.hed.audio.hasRoom
import app.hed.data.Library
import app.hed.text.Gate
import app.hed.text.Item
import app.hed.text.Parcel
import app.hed.text.Serving
import app.hed.text.Shelf
import app.hed.text.Took
import app.hed.text.Words
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one server for a computer that runs, kept while the screen is turned. [TransferScreen] starts it, and it goes with that screen: see MainActivity.
 * Called from the main thread only.
 */
object Transfer {
    /** Turned on only by the test hook of the debug and bench builds: the server then answers this phone itself and nothing else, which `adb forward` reaches. */
    var here = false
    /** The same hook: the app opens on the screen of it the next time it comes to the front. */
    var show = false

    /** [serving] is null while it is made, or when it could not be, and then [wrong] says why. */
    data class Now(val turn: Int, val serving: Serving? = null, val status: Serving.Status = Serving.Status(), val wrong: Int? = null)

    /** Null while there is none. */
    val now = MutableStateFlow<Now?>(null)
    @Volatile private var turn = 0
    private val one = Mutex()
    private val scope = MainScope()

    /** Does nothing while one runs, or while one that stopped still says why. */
    fun start(ctx: Context) {
        if (now.value != null) return
        val mine = ++turn
        now.value = Now(mine)
        val app = ctx.applicationContext
        val words = words(ctx)
        scope.launch {
            // One that was left while it was made is closed before the next one asks for the same port.
            one.withLock {
                if (turn != mine) return@withLock
                val made = withContext(Dispatchers.IO) {
                    runCatching { Gate(app).serve(PhoneShelf(app), words, { s -> now.update { if (it?.turn == mine) it.copy(status = s) else it } }, here) }
                }
                val serving = made.getOrNull()
                val failed = made.exceptionOrNull()
                if (failed != null) Log.w("HED", "transfer: ${failed.javaClass.simpleName}")
                if (turn != mine) serving?.close() else now.update {
                    if (serving != null) it?.copy(serving = serving, status = serving.status)
                    else it?.copy(wrong = when (failed) { is Gate.NoHome -> R.string.transfer_no_home; is Gate.NotAllowed -> R.string.home_denied; else -> R.string.transfer_failed })
                }
            }
        }
    }

    fun stop() {
        turn++
        val serving = now.value?.serving
        now.value = null
        serving?.close()
    }

    fun again(ctx: Context) {
        stop()
        start(ctx)
    }

    /** What the screen says about one that stopped by itself. */
    fun why(stop: Serving.Stop) = when (stop) {
        Serving.Stop.IDLE -> R.string.transfer_idle
        Serving.Stop.TRIES -> R.string.transfer_tries
        Serving.Stop.NETWORK -> R.string.transfer_no_home
        Serving.Stop.FAILED, Serving.Stop.CLOSED -> R.string.transfer_failed
    }

    /** The texts of the page, in the language that the app speaks now. */
    private fun words(ctx: Context): Words {
        val locales = ctx.resources.configuration.locales
        // The first of the owner's languages that the app has, as Android picks the texts.
        val lang = (0 until locales.size()).map { locales[it].language.let { l -> if (l == "iw") "he" else l } }.firstOrNull { it in LANGUAGES } ?: "en"
        fun t(id: Int) = ctx.getString(id)
        return Words(
            lang, lang == "he" || lang == "ar",
            title = t(R.string.web_title), code = t(R.string.web_code), enter = t(R.string.web_enter), wrong = t(R.string.web_wrong), taken = t(R.string.web_taken), empty = t(R.string.web_empty),
            hidden = t(R.string.web_hidden), cuts = t(R.string.web_cuts), download = t(R.string.web_download), zip = t(R.string.web_zip), upload = t(R.string.web_upload), sending = t(R.string.web_sending),
            added = t(R.string.web_added), here = t(R.string.web_here), silent = t(R.string.web_silent), unreadable = t(R.string.web_unreadable), full = t(R.string.web_full), later = t(R.string.web_later),
            stopped = t(R.string.web_stopped),
            lost = t(R.string.web_lost), busy = t(R.string.web_busy),
        )
    }
}

/** The recordings as a computer may see them, and what it sends. Asked from the threads of the server. Nothing here renames or removes a recording. */
private class PhoneShelf(private val ctx: Context) : Shelf {
    // Asked for before anything is received: its one sweep of what was left behind never takes a file that is being written.
    private val library = Library.get(ctx)
    private val store = library.store
    private val making = Making(ctx, store, library.copies)
    private val word = ctx.getString(R.string.hidden_word)

    override fun items(): List<Item> = store.all().mapNotNull { d ->
        // One that cannot be read keeps only itself off the page.
        runCatching {
            making.outgoing(d, word)?.let { o ->
                val info = d.readInfo()
                val seconds = d.readUser().edits.length(info.frames) / info.meta.profile.spec.rate
                info.meta.startedAt to Item(o.id, o.name, ctx.dateOf(info.meta.startedAt) + ", " + clock(seconds), o.cut, o.hidden)
            }
        }.getOrNull()
    }.sortedByDescending { it.first }.map { it.second }

    override fun open(id: String): Parcel? = runCatching {
        val d = store.dir(id)
        making.outgoing(d, word)?.let { o ->
            val known = o.size
            // Of one that is made anew, the size of the original: for the list of what left the phone.
            val bytes = known ?: File(d.dir, d.readInfo().file).length()
            object : Parcel {
                override val name = o.fileName
                override val size = bytes
                override val exact = known != null
                override val fits = o.hasRoom
                override fun write(out: OutputStream, cancelled: () -> Boolean) = o.write(out, cancelled)
            }
        }
    }.getOrNull()

    /** Half of what [hasRoom] would give: a file that comes in takes its own room, and that of the recording made from it. */
    override fun room(): Long {
        val spare = ctx.cacheDir.usableSpace - Recorder.RESERVE - if (store.unfinished().isEmpty()) 0L else 1L shl 30
        return (spare / 2).coerceAtLeast(0)
    }

    override fun take(name: String, changedAt: Long, length: Long, body: InputStream): Took {
        if (!hasRoom(ctx, store, length * 2)) return Took.FULL
        val dir = File(ctx.noBackupFilesDir, "received/${System.nanoTime()}")
        var handed = false
        try {
            check(dir.mkdirs()) { "cannot create a folder" }
            val file = File(dir, "file")
            var got = 0L
            FileOutputStream(file).use { out ->
                val b = ByteArray(1 shl 16)
                var looked = 0L
                while (true) {
                    val n = body.read(b)
                    if (n < 0) break
                    out.write(b, 0, n)
                    got += n
                    // A recording that began meanwhile gets its room first.
                    if (got - looked >= 1 shl 24) {
                        looked = got
                        if (!hasRoom(ctx, store, length - got + length)) return Took.FULL
                    }
                }
                out.fd.sync()
            }
            if (got != length) return Took.UNREADABLE
            val answer = CompletableFuture<Took>()
            // In line with every other job, so it goes on when this screen is left.
            handed = true
            return try {
                Jobs.start(ctx, Job.Received(file, name, changedAt, answer))
                answer.get(60, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                Took.LATER
            } catch (e: IllegalStateException) { // Android did not let the work begin now. It waits in the line.
                Log.w("HED", "transfer: ${e.javaClass.simpleName}")
                Took.LATER
            }
        } finally {
            if (!handed) dir.deleteRecursively() // only what was received here
        }
    }
}
