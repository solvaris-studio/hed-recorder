package app.hed.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * A double press on the button of the headphones while recording, with the phone in the pocket.
 * It is an extra: whatever goes wrong here only turns it off, and the recording goes on.
 * [anywhere] is for tests on an emulator, which has no headphones.
 */
internal class Headset(private val ctx: Context, private val handler: Handler, private val anywhere: Boolean, private val onDouble: () -> Unit) {
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private var session: MediaSession? = null
    private var on = false
    /** Somebody else played while we had the button, and got it. */
    private var other = false
    /** Until then what is heard is our own sound. */
    private var ours = 0L

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
    }

    /** Music that stops gives the button back. Android is a little late to say so itself, so it is looked at twice. */
    private val sounds = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            listen()
            handler.postDelayed(::listen, 700)
        }
    }

    fun start() = safely {
        if (on) return@safely
        on = true
        audio.registerAudioDeviceCallback(devices, handler) // it tells about what is already connected too
        audio.registerAudioPlaybackCallback(sounds, handler)
    }

    fun stop() = safely {
        if (!on) return@safely
        on = false
        audio.unregisterAudioDeviceCallback(devices)
        audio.unregisterAudioPlaybackCallback(sounds)
        release()
    }

    private fun listen() = safely {
        if (!on) return@safely
        if (session == null) return@safely look()
        if (SystemClock.elapsedRealtime() < ours) return@safely
        if (audio.isMusicActive) other = true
        else if (other) {
            other = false
            play(SILENCE)
        }
    }

    private fun headphones() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in types }

    private fun look() = safely {
        if (!on) return@safely
        val out = headphones()
        if (out == null && !anywhere) return@safely release()
        // Whoever listens to music keeps the button.
        if (session != null || audio.isMusicActive) return@safely
        session = MediaSession(ctx, "hed").apply {
            setCallback(
                object : MediaSession.Callback() {
                    // Android turns a double press into "next", and so do most Bluetooth headphones by themselves. One press does nothing.
                    override fun onSkipToNext() = safely {
                        onDouble()
                        play(BEEP)
                    }
                },
                handler,
            )
            setPlaybackState(
                PlaybackState.Builder().setActions(PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY)
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
            )
            isActive = true
        }
        play(SILENCE) // the button goes to the app that played last
    }

    private fun release() {
        session?.release()
        session = null
        other = false
    }

    /** Only into the headphones, because from the speaker it would end up in the recording. */
    private fun play(sound: ShortArray) {
        val out = headphones()
        if (out == null && sound !== SILENCE) return
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 2).build()
        t.write(sound, 0, sound.size)
        if (out != null) t.preferredDevice = out
        ours = SystemClock.elapsedRealtime() + 1_500
        t.play()
        handler.postDelayed(::listen, 1_600)
        handler.postDelayed({ safely { t.release() } }, 1_000)
    }

    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w("HED", "headset: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val RATE = 44_100
        val SILENCE = ShortArray(RATE / 5)
        /** 90 ms, quiet, and without a click at its ends. */
        val BEEP = ShortArray(RATE * 9 / 100).also { b ->
            for (i in b.indices) b[i] = (sin(2 * PI * 1_000 * i / RATE) * sin(PI * i / b.size) * 0.25 * Short.MAX_VALUE).toInt().toShort()
        }
        val types = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
