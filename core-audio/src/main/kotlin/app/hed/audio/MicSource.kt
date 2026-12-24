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
class MicSource(ctx: Context, profile: Profile, deviceId: Int, private val events: SourceEvents) : PcmSource {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "hed-mic-events") }
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val record: AudioRecord

    val microphone: AudioDeviceInfo? get() = record.routedDevice

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            configs.firstOrNull { it.clientAudioSessionId == record.audioSessionId }?.let { events.onSilenced(it.isClientSilenced) }
        }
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
            if (deviceId != 0) audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId }?.let(record::setPreferredDevice)
            record.registerAudioRecordingCallback(executor, callback)
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "not recording" }
            // An older Android may start happily and deliver only zeros, so ask right away and do not wait for a change.
            events.onSilenced(record.activeRecordingConfiguration?.isClientSilenced == true)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /** Moves to another microphone without a gap where the system allows it. Zero returns the choice to the system. */
    fun reroute(deviceId: Int) {
        record.setPreferredDevice(audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId })
    }

    override fun read(buffer: ByteArray): Int = record.read(buffer, 0, buffer.size)

    override fun close() {
        runCatching { record.unregisterAudioRecordingCallback(callback) }
        record.release()
        executor.shutdown()
    }
}
