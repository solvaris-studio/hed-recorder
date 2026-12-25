package app.hed.recorder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Status
import app.hed.audio.Store
import app.hed.design.Hed
import app.hed.hear.IHeard
import app.hed.hear.ILive
import app.hed.hear.LiveService
import app.hed.hear.Pack
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The words of the running recording, while its screen is open. They are not kept: the transcript is made afterwards, and better.
 * The recorder knows nothing about this. Another process reads the files that it writes.
 */
object LiveText {
    data class Now(val id: String, val done: List<String> = emptyList(), val open: String = "", val behind: Int = 0, val begun: Boolean = false, val failed: Boolean = false)

    val now = MutableStateFlow<Now?>(null)
    private val main = Handler(Looper.getMainLooper())
    private var connection: ServiceConnection? = null
    private var app: Context? = null
    private var run: Any? = null // which start the answers have to belong to

    fun on(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("live", true) && Pack.LIVE.ready(ctx)
    fun turn(ctx: Context, on: Boolean) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("live", on).apply()

    /** On the main thread, like everything here. */
    fun start(ctx: Context, id: String, dir: String, rate: Int, channels: Int) {
        main.removeCallbacksAndMessages(null)
        val before = now.value
        if (connection != null && before?.id == id && !before.failed) return // the screen was only turned
        stop()
        val kept = before?.takeIf { it.id == id }?.let { it.done + listOf(it.open).filter(String::isNotEmpty) }.orEmpty()
        now.value = Now(id, kept)
        val mine = Any()
        run = mine
        val to = object : IHeard.Stub() {
            override fun heard(done: String, open: String, behind: Int) {
                main.post { if (run === mine) now.value = Now(id, (kept + done.split('\n').filter { it.isNotEmpty() }).takeLast(40), open, behind, begun = true) }
            }

            override fun failed() {
                main.post {
                    if (run !== mine) return@post
                    stop() // or Android would begin it again
                    now.value = now.value?.copy(failed = true)
                }
            }
        }
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                // What was said just before the screen opened, too. After a break it goes on from now, or the same words would come twice.
                runCatching { ILive.Stub.asInterface(service).start(Pack.LIVE.dir(ctx).path, dir, rate, channels, if (kept.isEmpty()) 15 else 1, to) }.onFailure { to.failed() }
            }

            // Android took its memory. It is not begun again by itself, because the recording needs the phone more.
            override fun onServiceDisconnected(name: ComponentName) = to.failed()
        }
        app = ctx.applicationContext
        connection = c
        if (!app!!.bindService(Intent(app, LiveService::class.java), c, Context.BIND_AUTO_CREATE)) to.failed()
    }

    /** A few seconds later, because the screen may only be turning. */
    fun leave() {
        main.postDelayed(::stop, 3_000)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        connection?.let { runCatching { app?.unbindService(it) } }
        connection = null
        run = null
    }
}

@Composable
fun LivePanel(s: Status, store: Store, modifier: Modifier) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val id = s.id ?: return
    val spec = store.dir(id).let { d -> androidx.compose.runtime.produceState<app.hed.audio.AudioSpec?>(null, id) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { d.readMeta().profile.spec }.getOrNull() } } }.value ?: return
    LifecycleStartEffect(id, spec) {
        LiveText.start(ctx, id, store.dir(id).dir.path, spec.rate, spec.channels)
        onStopOrDispose { LiveText.leave() }
    }
    val live by LiveText.now.collectAsStateWithLifecycle()
    val now = live?.takeIf { it.id == id } ?: return
    val scroll = rememberScrollState()
    LaunchedEffect(now.done.size, now.open.length, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).verticalScroll(scroll)) {
        now.done.forEach { Text(it, Modifier.fillMaxWidth().padding(vertical = 3.dp), color = c.soft, style = MaterialTheme.typography.bodyLarge.along(it)) }
        if (now.open.isNotEmpty()) Text(now.open, Modifier.fillMaxWidth().padding(vertical = 3.dp), color = c.ink, style = MaterialTheme.typography.bodyLarge.along(now.open))
        val note = if (now.failed) R.string.live_failed else if (now.behind > 10) R.string.live_slow else if (!now.begun && now.open.isEmpty()) R.string.live_wait else null
        // Only the failure is read out: the other two come and go, and the microphone is open.
        if (note != null) Text(stringResource(note), Modifier.padding(vertical = 3.dp).semantics { if (now.failed) liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyMedium)
    }
}
