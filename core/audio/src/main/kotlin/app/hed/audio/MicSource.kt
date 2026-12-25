package app.hed.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import java.util.concurrent.Executors

@SuppressLint("MissingPermission")
class MicSource internal constructor(ctx: Context, profile: Profile, @Volatile private var chosen: Port?, private val events: SourceEvents) : PcmSource {
    /** Zero leaves the choice to the system, and so does an input that is not there. */
    constructor(ctx: Context, profile: Profile, deviceId: Int, events: SourceEvents) : this(ctx, profile, port(ctx, deviceId), events)

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "hed-mic-events") }
    // One for the whole process, so that the request for a Bluetooth link is one too, whoever made it.
    private val audio = ctx.applicationContext.getSystemService(AudioManager::class.java)
    private val record: AudioRecord
    private var closed = false // guarded by ROUTE
    @Volatile private var silenced = false

    val microphone: AudioDeviceInfo? get() = record.routedDevice

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            configs.firstOrNull { it.clientAudioSessionId == record.audioSessionId }?.let {
                events.onSilenced(it.isClientSilenced)
                // A call takes the Bluetooth link for itself. Once it is over the link is asked for again.
                if (silenced && !it.isClientSilenced && chosen?.let { c -> isBluetooth(c.type) } == true) again()
                silenced = it.isClientSilenced
            }
        }
    }

    /** Android moved the call's sound elsewhere, or back. The recording is asked to take the chosen input again. */
    private val moved = AudioManager.OnCommunicationDeviceChangedListener {
        synchronized(ROUTE) { if (!closed) runCatching { record.setPreferredDevice(find()) } }
    }

    init {
        val spec = profile.spec
        val mask = if (spec.channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val input = when (profile.input) {
            Input.MIC -> MediaRecorder.AudioSource.MIC
            Input.VOICE -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            Input.UNPROCESSED ->
                if (audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") MediaRecorder.AudioSource.UNPROCESSED
                else MediaRecorder.AudioSource.MIC
        }
        val min = AudioRecord.getMinBufferSize(spec.rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0) { "format" }
        record = AudioRecord.Builder().setAudioSource(input).setContext(ctx)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(spec.rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, spec.bytesPerSecond * 2)).build()
        try {
            runCatching { audio.addOnCommunicationDeviceChangedListener(executor, moved) }
            if (chosen != null) use()
            record.registerAudioRecordingCallback(executor, callback)
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "not recording" }
            // An older Android may start happily and deliver only zeros, so ask right away and do not wait for a change.
            silenced = record.activeRecordingConfiguration?.isClientSilenced == true
            events.onSilenced(silenced)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /** Moves to another microphone without a gap where the system allows it. Null returns the choice to the system. */
    internal fun reroute(choice: Port?) {
        chosen = choice
        use()
    }

    /**
     * The link dropped, or something else took it. Asked anew, because Android may leave alone a request that it still holds.
     * False when the chosen input is not there, so there is nothing to ask for.
     */
    internal fun again(): Boolean {
        synchronized(ROUTE) {
            if (closed || runCatching { find() }.getOrNull() == null) return false
            unask()
            use()
            return true
        }
    }

    /** The chosen input, as it is connected now. */
    private fun find(): AudioDeviceInfo? {
        val choice = chosen ?: return null
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val found = pick(choice, inputs.map(::portOf)) ?: return null
        return inputs.firstOrNull { it.id == found.id }
    }

    /** A Bluetooth microphone needs the voice link open. Whatever goes wrong with that, the recording goes on with what Android gives. */
    private fun use() {
        synchronized(ROUTE) {
            if (closed) return
            val device = runCatching { find() }.getOrNull()
            if (device != null && isBluetooth(device.type)) ask(device) else unask()
            runCatching { record.setPreferredDevice(device) }
        }
    }

    private fun ask(input: AudioDeviceInfo) {
        runCatching {
            val sinks = audio.availableCommunicationDevices
            val found = sink(portOf(input), sinks.map(::portOf)) ?: return
            val device = sinks.firstOrNull { it.id == found.id } ?: return
            owner = this
            audio.setCommunicationDevice(device)
        }
    }

    /** Gives the link back, if it is still this source that asked for it: a newer one may have asked since. */
    private fun unask() {
        synchronized(ROUTE) {
            if (owner !== this) return
            owner = null
            runCatching { audio.clearCommunicationDevice() }
        }
    }

    override fun read(buffer: ByteArray): Int = record.read(buffer, 0, buffer.size)

    override fun close() {
        synchronized(ROUTE) {
            closed = true
            unask()
        }
        runCatching { audio.removeOnCommunicationDeviceChangedListener(moved) }
        runCatching { record.unregisterAudioRecordingCallback(callback) }
        record.release()
        executor.shutdown()
    }

    internal companion object {
        private val ROUTE = Any()
        private var owner: MicSource? = null // guarded by ROUTE

        private fun portOf(d: AudioDeviceInfo) = Port(d.type, d.address, d.productName?.toString().orEmpty(), d.id)

        /** What the input with this number is, so that it is known again when it connects under another one. */
        fun port(ctx: Context, deviceId: Int): Port? = if (deviceId == 0) null else runCatching {
            ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId }?.let(::portOf)
        }.getOrNull()
    }
}
