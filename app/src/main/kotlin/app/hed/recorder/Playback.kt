package app.hed.recorder

import android.content.ComponentName
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.hed.data.Recording
import com.google.common.util.concurrent.ListenableFuture

/** The screens' side of the player. The service is started only when something is played. */
class Playback(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("player", Context.MODE_PRIVATE)
    private var controller: MediaController? = null
    private var connecting: ListenableFuture<MediaController>? = null
    private val waiting = mutableListOf<(MediaController) -> Unit>()
    private var last = 0L
    private var item: MediaItem? = null
    private var hidden = emptySet<String>()

    var id by mutableStateOf<String?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf<String?>(null)
        private set
    var speed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
        private set
    var skipSilence by mutableStateOf(prefs.getBoolean("skipSilence", false))
        private set
    /** Seconds, of the buttons that go back and forward. */
    var skip by mutableIntStateOf(prefs.getInt("skip", 10))
        private set
    var loop by mutableStateOf(Tuning.loop.value)
        private set

    init {
        Tuning.skipSilence.value = skipSilence
        Tuning.skip.value = skip
        Tuning.offered = ctx.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(20_000, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
    }

    val positionMs get() = controller?.takeIf { it.currentMediaItem != null }?.currentPosition ?: last

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = read(player)
        override fun onPlayerError(error: PlaybackException) {
            failed = id
        }
    }

    private fun read(p: Player) {
        playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
        p.currentMediaItem?.let {
            id = it.mediaId
            title = it.mediaMetadata.title?.toString().orEmpty()
            item = it
        }
        leaveHidden()
    }

    /** Locked recordings that are not open now. One that plays goes on, and once it stops it does not wait behind a button that anyone can press. */
    fun hide(ids: Set<String>) {
        hidden = ids
        if (controller == null && PlayerService.running) run { } else leaveHidden() // only the service knows whether it plays
    }

    private fun leaveHidden() {
        if (id != null && id in hidden && !playing) close()
    }

    private fun run(block: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let { return block(it) }
        waiting += block
        if (connecting != null) return
        val f = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlayerService::class.java))).buildAsync()
        connecting = f
        f.addListener({
            if (connecting !== f) return@addListener // left the screen meanwhile
            connecting = null
            val blocks = waiting.toList()
            waiting.clear()
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            c.addListener(listener)
            controller = c
            read(c)
            blocks.forEach { it(c) }
        }, ctx.mainExecutor)
    }

    /** When the app comes back while something is playing. */
    fun attach() {
        if (PlayerService.running) run { }
    }

    fun detach() {
        last = positionMs
        connecting?.let { MediaController.releaseFuture(it) }
        connecting = null
        waiting.clear()
        controller?.release()
        controller = null
        playing = false
    }

    /** From [atMs], or from where the owner stopped listening. */
    fun open(r: Recording, title: String, play: Boolean, atMs: Long? = null) {
        // Its sound is only in a backup. There is nothing to load.
        if (r.away) {
            if (id == r.id) close()
            return
        }
        if (id == r.id && failed == null) {
            if (atMs != null) {
                Tuning.jumped(positionMs, atMs)
                seek(atMs)
            }
            if (play) play()
            return
        }
        changeLoop(null)
        Tuning.trail.value = null
        failed = null
        id = r.id
        // The notification of the player is seen by everybody.
        val shown = ctx.getString(if (r.locked) R.string.locked_one else R.string.app_name).takeIf { r.locked || Guard.wanted(ctx) } ?: title
        this.title = shown
        last = atMs ?: if (r.positionMs < r.seconds * 1000 - 3_000) r.positionMs else 0
        val m = MediaItem.Builder().setMediaId(r.id).setMediaMetadata(MediaMetadata.Builder().setTitle(shown).setArtist(ctx.getString(R.string.app_name)).build()).build()
        item = m
        run { load(it, m, play) }
    }

    private fun load(c: MediaController, m: MediaItem, play: Boolean) {
        c.setMediaItem(m, last)
        c.setPlaybackSpeed(speed)
        c.prepare()
        if (play) c.play()
    }

    private fun play() = run { c ->
        val m = item
        if (c.currentMediaItem == null && m != null) return@run load(c, m, true)
        if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
        c.play()
    }

    fun toggle() = if (playing) pause() else play()

    fun pause() {
        controller?.pause()
    }

    fun seek(ms: Long) {
        last = ms.coerceAtLeast(0)
        controller?.takeIf { it.currentMediaItem != null }?.seekTo(last)
    }

    fun close() {
        changeLoop(null)
        Tuning.trail.value = null
        if (PlayerService.running) run { it.stop(); it.clearMediaItems() }
        id = null
        item = null
        playing = false
    }

    fun changeSpeed(v: Float) {
        speed = v
        prefs.edit { putFloat("speed", v) }
        controller?.setPlaybackSpeed(v)
    }

    fun changeSkipSilence(v: Boolean) {
        skipSilence = v
        prefs.edit { putBoolean("skipSilence", v) }
        Tuning.skipSilence.value = v
    }

    fun changeSkip(v: Int) {
        skip = v
        prefs.edit { putInt("skip", v) }
        Tuning.skip.value = v
    }

    fun changeLoop(v: Tuning.Loop?) {
        loop = v
        Tuning.loop.value = v
    }
}
