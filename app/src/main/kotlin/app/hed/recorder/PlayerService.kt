package app.hed.recorder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingSimpleBasePlayer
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
import app.hed.audio.Claim
import app.hed.audio.Edits
import app.hed.audio.FadedSamples
import app.hed.audio.Leveler
import app.hed.audio.Marker
import app.hed.audio.Span
import app.hed.data.Library
import app.hed.design.Stop
import app.hed.design.Trail
import app.hed.design.after
import app.hed.design.around
import app.hed.design.together
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player does beyond the standard commands. The screens and the service share a process. */
object Tuning {
    data class Loop(val fromMs: Long, val toMs: Long?)

    val skipSilence = MutableStateFlow(false)
    val loop = MutableStateFlow<Loop?>(null)
    /** How many seconds back and forward go. */
    val skip = MutableStateFlow(10)

    /** Where next and previous go in the recording [id]. */
    class Way(val id: String, val stops: List<Stop>)

    val way = MutableStateFlow<Way?>(null)

    /** The way back after a long jump, for a while. */
    val trail = MutableStateFlow<Trail?>(null)
    /** How long it is offered. The phone asks for more for whoever needs the time. */
    var offered = 20_000L
    fun jumped(from: Long, to: Long) {
        trail.value = trail.value.after(from, to, SystemClock.elapsedRealtime(), offered)
    }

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

/** The markers and the chapters, as places to jump between. */
fun stopsOf(markers: List<Marker>, chapters: List<Claim>, edits: Edits, frames: Long, rate: Int): List<Stop> = together(
    markers.map { Stop(it.frame * 1000 / rate, it.text) }, chapters.map { Stop(it.at.first().toLong(), it.text) },
    edits.removed(frames).map { it.from * 1000 / rate until it.to * 1000 / rate }, frames * 1000 / rate,
)

/** How long after the start of a stop "previous" still means the one before it. At a high speed the same moment is a longer way. */
fun graceMs(speed: Float) = (3_000 * maxOf(speed, 1f)).toLong()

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
        // The buttons of the notification, the headphones and the car. Next is there only when there is a marker or a chapter to go to.
        val buttons = object : ForwardingSimpleBasePlayer(player) {
            private val id get() = player.currentMediaItem?.mediaId
            private val stops get() = Tuning.way.value?.takeIf { it.id == id }?.stops.orEmpty()

            init {
                scope.launch { Tuning.way.collect { invalidateState() } }
            }

            override fun getState(): State {
                val s = super.getState()
                return if (stops.isEmpty()) s else s.buildUpon().setAvailableCommands(s.availableCommands.buildUpon().add(Player.COMMAND_SEEK_TO_NEXT).build()).build()
            }

            override fun handleSeek(index: Int, ms: Long, command: Int): ListenableFuture<*> {
                val at = player.currentPosition
                val around = stops.around(at, graceMs(player.playbackParameters.speed))
                val to = when (command) {
                    Player.COMMAND_SEEK_BACK -> Tuning.step(id, at, -player.seekBackIncrement)
                    Player.COMMAND_SEEK_FORWARD -> Tuning.step(id, at, player.seekForwardIncrement)
                    Player.COMMAND_SEEK_TO_PREVIOUS -> (around.previous?.ms ?: 0).also { Tuning.jumped(at, it) }
                    Player.COMMAND_SEEK_TO_NEXT -> around.next?.ms?.also { Tuning.jumped(at, it) }
                    else -> return super.handleSeek(index, ms, command)
                }
                // Until the file is ready its length is not known.
                if (to != null) player.seekTo(to.coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
                return Futures.immediateVoidFuture()
            }
        }
        session = MediaSession.Builder(this, buttons)
            .setSessionActivity(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setCallback(object : MediaSession.Callback {
                // The screens send only the id. The file is found here.
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> =
                    // Other apps that see the notification may press its buttons. What plays is chosen only here.
                    if (controller.packageName != packageName) Futures.immediateFailedFuture(SecurityException()) else disk.submit<List<MediaItem>> {
                        items.filter { !library.store.dir(it.mediaId).isAway }.map { item ->
                            val d = library.store.dir(item.mediaId)
                            val info = d.readInfo()
                            val user = d.readUser()
                            val rate = info.meta.profile.spec.rate
                            Tuning.edited.value = Tuning.Edited(d.id, user.edits, info.frames, rate)
                            Tuning.way.value = Tuning.Way(d.id, stopsOf(user.markers ?: info.markers, runCatching { d.readInsight() }.getOrNull()?.chapters.orEmpty(), user.edits, info.frames, rate))
                            item.buildUpon().setUri(Uri.fromFile(java.io.File(d.dir, info.file))).build()
                        }
                    }
            }).build()
        scope.launch { Tuning.skipSilence.collect { player.skipSilenceEnabled = it } }
        scope.launch { Tuning.skip.collect { player.setSeekBackIncrementMs(it * 1000L); player.setSeekForwardIncrementMs(it * 1000L) } }
        scope.launch {
            Tuning.loop.collect { loop ->
                turn?.cancel()
                val to = loop?.toMs
                turn = if (to == null) null else player.createMessage { _, _ -> player.seekTo(loop.fromMs) }
                    .setLooper(mainLooper).setPosition(to).setDeleteAfterDelivery(false).send()
            }
        }
        scope.launch {
            // collectLatest: a fade goes on for as long as its recording is loaded, and the next one ends it.
            Tuning.edited.collectLatest { e ->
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
        keep.launch {
            // Only the place in the recording. Where it cannot be written, as on a full phone, playing goes on without it.
            try {
                library.position(id, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HED", "position: ${e.javaClass.simpleName}")
            }
        }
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
