package app.hed.recorder

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.BatteryManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hed.audio.MicSource
import app.hed.audio.PeakMeter
import app.hed.audio.Profile
import app.hed.audio.Recorder
import app.hed.audio.SourceEvents
import app.hed.audio.Store
import app.hed.design.Hed
import app.hed.design.Peaks
import app.hed.design.Strip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.hed.design.R as D

private sealed interface Step {
    data object Idle : Step
    data object Speak : Step
    data object Listen : Step
    data class Result(val text: Int, val good: Boolean) : Step
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadinessSheet(profile: Profile, store: Store, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Idle) }
    var columns by remember { mutableStateOf(IntArray(0)) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.check_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            val now = step
            val text = when (now) {
                Step.Idle -> R.string.check_intro
                Step.Speak -> R.string.check_speak
                Step.Listen -> R.string.check_listen
                is Step.Result -> now.text
            }
            Strip(if (columns.isEmpty()) IntArray(60) else columns, 56.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (now is Step.Result) Icon(painterResource(if (now.good) D.drawable.ic_check else D.drawable.ic_warn), null, tint = if (now.good) c.tape else c.mark)
                Text(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
            }
            facts(ctx, profile, store).forEach { (line, good) ->
                // A sign beside the color, for whoever does not tell the colors apart or does not see them.
                Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!good) Icon(painterResource(D.drawable.ic_warn), stringResource(R.string.readiness_attention), Modifier.size(18.dp), tint = c.mark)
                    Text(line.format(res), color = if (good) c.soft else c.mark, style = MaterialTheme.typography.bodyMedium)
                }
            }
            val busy = now == Step.Speak || now == Step.Listen
            Button(
                {
                    scope.launch {
                        columns = IntArray(0)
                        step = Step.Speak
                        step = check(ctx, profile, { columns = it }) { step = Step.Listen }
                    }
                },
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), enabled = !busy, shape = Hed.buttonShape,
            ) { Text(stringResource(if (now is Step.Result) R.string.check_again else R.string.check_start), style = MaterialTheme.typography.labelLarge) }
            TextButton(onClose, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text(stringResource(R.string.done)) }
        }
    }
}

private class Line(val format: (android.content.res.Resources) -> String) {
    fun format(res: android.content.res.Resources) = format.invoke(res)
}

private fun facts(ctx: Context, profile: Profile, store: Store): List<Pair<Line, Boolean>> {
    val perSecond = profile.spec.bytesPerSecond + profile.finishedBytes(3600L * profile.spec.rate) / 3600
    val seconds = ((store.root.usableSpace - Recorder.RESERVE) / perSecond).coerceAtLeast(0)
    val battery = ctx.getSystemService(BatteryManager::class.java)
    val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val low = percent < 20 && !battery.isCharging
    return buildList {
        add(Line { it.getString(R.string.check_room, it.duration(seconds)) } to (seconds > 3600))
        add(Line { it.getString(if (battery.isCharging) R.string.check_charging else if (low) R.string.check_battery_low else R.string.check_battery, percent) } to !low)
        if (!ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) add(Line { it.getString(R.string.check_notifications_off) } to false)
    }
}

/** Three seconds in memory only. */
private suspend fun check(ctx: Context, profile: Profile, onWave: (IntArray) -> Unit, onListen: () -> Unit): Step {
    val spec = profile.spec
    val clip = ByteArray(spec.bytesPerSecond * 3)
    val meter = PeakMeter(spec)
    val peaks = Peaks()
    try {
        withContext(Dispatchers.IO) {
            MicSource(ctx, profile, 0, object : SourceEvents { override fun onSilenced(silenced: Boolean) {} }).use { mic ->
                val b = ByteArray(spec.bytesPerSecond / 20)
                var at = 0
                while (at < clip.size) {
                    ensureActive()
                    val n = mic.read(b)
                    check(n > 0) { "read" }
                    val take = minOf(n, clip.size - at)
                    b.copyInto(clip, at, 0, take)
                    at += take
                    meter.add(b, take, at.toLong() / spec.bytesPerFrame)
                    meter.take().let { peaks.add(it, it.size) }
                    val wave = IntArray(60) { peaks.max(it, it + 1) }
                    withContext(Dispatchers.Main) { onWave(wave) }
                }
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        return Step.Result(R.string.check_failed, false)
    }
    val loudest = peaks.max(0, peaks.size)
    if (loudest < 3) return Step.Result(R.string.check_none, false) // below 0.02% of full scale: digital silence
    onListen()
    play(clip, profile)
    return when {
        meter.clippedAt >= 0 -> Step.Result(R.string.check_loud, false)
        loudest < 40 -> Step.Result(R.string.check_quiet, false) // about -32 dB
        else -> Step.Result(R.string.check_good, true)
    }
}

private suspend fun play(clip: ByteArray, profile: Profile) {
    val mask = if (profile.spec.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(profile.spec.rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(clip.size).build()
    try {
        track.write(clip, 0, clip.size)
        track.play()
        delay(3_100)
    } finally {
        track.release()
    }
}
