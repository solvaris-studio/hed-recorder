package app.hed.recorder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.hed.audio.Edits
import app.hed.audio.FadedSamples
import app.hed.audio.Leveler
import app.hed.audio.Span
import app.hed.data.Library
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player does beyond the standard commands. The screens and the service share a process. */
object Tuning {
    data class Loop(val fromMs: Long, val toMs: Long?)

    val skipSilence = MutableStateFlow(false)
    val loop = MutableStateFlow<Loop?>(null)

    /** The edits of what is playing, in milliseconds of the original. They are applied while it plays, and the file stays as it is. */
    class Edited(val id: String, private val edits: Edits, private val frames: Long, private val rate: Int) {
        private val lengthMs = frames * 1000 / rate
        private val fadeMs = (edits.fade * 1000).toLong()
        private val keptMs = edits.length(frames) * 1000 / rate
        val removed = edits.removed(frames).map { Span(it.from * 1000 / rate, it.to * 1000 / rate) }
        val gainDb = edits.gainDb
        val fades = fadeMs > 0

        /** Where to go on from here, when here was cut out. */
        fun after(ms: Long): Long? = removed.firstOrNull { ms >= it.from && ms < it.to - 20 }?.to?.coerceAtMost(lengthMs)
        fun step(ms: Long, by: Long) = edits.step(ms * rate / 1000, by * rate / 1000, frames) * 1000 / rate
        fun volume(ms: Long): Float = FadedSamples.gain(ms - removed.sumOf { (minOf(ms, it.to) - it.from).coerceAtLeast(0) }, keptMs, minOf(fadeMs, keptMs / 2)).toFloat()
    }

    val edited = MutableStateFlow<Edited?>(null)

    /** Back and forward count only what was not cut out. */
    fun step(id: String?, ms: Long, by: Long) = edited.value?.takeIf { it.id == id }?.step(ms, by) ?: (ms + by)
}

/** The volume of an edited recording. The same code as in an exported file, so it sounds the same. */
@OptIn(UnstableApi::class)
private class LevelProcessor : BaseAudioProcessor() {
    private var leveler: Leveler? = null
    @Volatile var gainDb = 0.0
        set(value) {
            field = value
            leveler?.gain = 10.0.pow(value / 20)
        }

    override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (format.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(format)
        return format
    }

    override fun onFlush(metadata: AudioProcessor.StreamMetadata) {
        leveler = Leveler(inputAudioFormat.channelCount, inputAudioFormat.sampleRate, gainDb)
    }

    override fun queueInput(input: ByteBuffer) {
        val l = leveler ?: return
        val b = ShortArray(input.remaining() / 2)
        input.asShortBuffer().get(b)
        input.position(input.limit())
        l.add(b, b.size)
        drain(l)
    }

    override fun onQueueEndOfStream() {
        leveler?.let { it.finish(); drain(it) }
    }

    override fun onReset() {
        leveler = null
    }

    private fun drain(l: Leveler) {
        val b = ShortArray(l.available)
        l.take(b)
        val out = replaceOutputBuffer(b.size * 2)
        out.asShortBuffer().put(b)
        out.limit(b.size * 2)
    }
}

/** A mono file may say that its only channel is the center one, as many WAV files do, and Android refuses to play that. The number of channels is enough. */
@OptIn(UnstableApi::class)
private class Unmasked(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun configure(config: AudioSink.AudioSinkConfig) {
        val f = config.format
        super.configure(
            if (f.channelMask == Format.NO_VALUE || f.channelCount > 2) config
            else AudioSink.AudioSinkConfig.Builder(f.buildUpon().setChannelMask(Format.NO_VALUE).build())
                .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride).setOutputChannelMapping(config.outputChannelMapping)
                .setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId).build(),
        )
    }
}

/** Plays on when the screen is off or the app is closed. */
@OptIn(UnstableApi::class)
class PlayerService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var library: Library
    private val scope = MainScope()
    private val disk = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    private var turn: PlayerMessage? = null
    private var jumps = emptyList<PlayerMessage>()
    private val level = LevelProcessor()
    private var saved: Pair<String, Long>? = null
    private var leaving: Work? = null

    override fun onCreate() {
        super.onCreate()
        library = Library.get(this)
        player = ExoPlayer.Builder(this, object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                Unmasked(DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(level)).build())
        })
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory { ClosedSource() })
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) jump()
                if (!isPlaying) {
                    remember(player.currentMediaItem?.mediaId, player.currentPosition)
                    leaveLocked()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) remember(player.currentMediaItem?.mediaId, 0)
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (BuildConfig.DEBUG) Log.d("HEDSEEK", "seek ${new.positionMs}") // for scripts/taps.py
                if (player.isPlaying || player.playWhenReady) jump() // while it stands still the owner may look inside a cut
                if (old.mediaItem?.mediaId != new.mediaItem?.mediaId) remember(old.mediaItem?.mediaId, old.positionMs)
            }

            override fun onPlayerError(error: PlaybackException) = player.clearMediaItems()
        })
        // The buttons of the notification, the headphones and the car
        val buttons = object : ForwardingPlayer(player) {
            override fun seekBack() = step(-seekBackIncrement)
            override fun seekForward() = step(seekForwardIncrement)
            private fun step(by: Long) = seekTo(Tuning.step(currentMediaItem?.mediaId, currentPosition, by).coerceIn(0, duration.coerceAtLeast(0)))
        }
        session = MediaSession.Builder(this, buttons)
            .setSessionActivity(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setCallback(object : MediaSession.Callback {
                // The screens send only the id. The file is found here.
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> =
                    // Other apps that see the notification may press its buttons. What plays is chosen only here.
                    if (controller.packageName != packageName) Futures.immediateFailedFuture(SecurityException()) else disk.submit<List<MediaItem>> {
                        items.map { item ->
                            val d = library.store.dir(item.mediaId)
                            val info = d.readInfo()
                            Tuning.edited.value = Tuning.Edited(d.id, d.readUser().edits, info.frames, info.meta.profile.spec.rate)
                            item.buildUpon().setUri(Uri.fromFile(java.io.File(d.dir, info.file))).build()
                        }
                    }
            }).build()
        scope.launch { Tuning.skipSilence.collect { player.skipSilenceEnabled = it } }
        scope.launch {
            Tuning.loop.collect { loop ->
                turn?.cancel()
                val to = loop?.toMs
                turn = if (to == null) null else player.createMessage { _, _ -> player.seekTo(loop.fromMs) }
                    .setLooper(mainLooper).setPosition(to).setDeleteAfterDelivery(false).send()
            }
        }
        scope.launch {
            Tuning.edited.collect { e ->
                jumps.forEach(PlayerMessage::cancel)
                jumps = e?.removed.orEmpty().map { s -> player.createMessage { _, _ -> jump() }.setLooper(mainLooper).setPosition(s.from).setDeleteAfterDelivery(false).send() }
                level.gainDb = e?.gainDb ?: 0.0
                player.volume = 1f
                if (player.isPlaying) jump()
                while (e?.fades == true) {
                    player.volume = e.volume(player.currentPosition)
                    delay(if (player.isPlaying) 25 else 250)
                }
            }
        }
        scope.launch {
            while (true) {
                delay(15_000)
                if (player.isPlaying) remember(player.currentMediaItem?.mediaId, player.currentPosition)
            }
        }
        instance = this
    }

    /** A locked recording, or any when the whole app is locked, that was stopped from the notification does not stay there for whoever holds the phone. */
    private fun leaveLocked() {
        val id = player.currentMediaItem?.mediaId ?: return
        leaving?.cancel()
        leaving = scope.launch {
            if (!Guard.wanted(this@PlayerService) && !withContext(Dispatchers.IO) { runCatching { library.store.dir(id).readUser().locked }.getOrDefault(false) }) return@launch
            var alone = 0
            while (alone < 60) {
                delay(5_000)
                // At its end the player still "wants to play", and it is as silent as when it was stopped.
                val plays = player.isPlaying || player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
                if (plays || player.currentMediaItem?.mediaId != id) return@launch
                alone = if (Guard.away) alone + 5 else 0
            }
            player.stop()
            player.clearMediaItems()
        }
    }

    private fun jump() {
        val e = Tuning.edited.value ?: return
        if (e.id == player.currentMediaItem?.mediaId) e.after(player.currentPosition)?.let(player::seekTo)
    }

    private fun remember(id: String?, positionMs: Long) {
        if (id == null || saved == id to positionMs) return
        saved = id to positionMs
        keep.launch { library.change(listOf(id)) { it.copy(positionMs = positionMs) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        instance = null
        remember(player.currentMediaItem?.mediaId, player.currentPosition)
        scope.cancel()
        session.release()
        player.release()
        disk.shutdown()
        super.onDestroy()
    }

    companion object {
        private val keep = CoroutineScope(SupervisorJob() + Dispatchers.IO) // outlives the service, so the last position is not lost
        private var instance: PlayerService? = null
        val running get() = instance != null

        /** Our own sound must not get into a recording. */
        fun silence() {
            instance?.player?.pause()
        }
    }
}
