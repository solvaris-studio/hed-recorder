package app.hed.recorder

import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hed.audio.Journal
import app.hed.audio.Status
import app.hed.audio.Store
import app.hed.audio.profileName
import app.hed.design.Gap
import app.hed.design.Hed
import app.hed.design.LiveTape
import app.hed.design.Peaks
import app.hed.design.R as D
import app.hed.design.Strip
import app.hed.hear.Pack
import java.io.RandomAccessFile
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun RecordScreen(s: Status, client: RecorderClient, store: Store, /** The app is locked behind this screen: what was said is not shown. */ shut: Boolean, onMinimize: () -> Unit) {
    val tape = rememberTape(s, store)
    val ctx = LocalContext.current
    val can = remember { Pack.LIVE.ready(ctx) }
    var wanted by remember { mutableStateOf(LiveText.on(ctx)) }
    val live = wanted && !shut
    val turn: (() -> Unit)? = if (!can || shut) null else ({ wanted = !wanted; LiveText.turn(ctx, wanted); if (!wanted) LiveText.stop() })
    Box(Modifier.fillMaxSize().background(Hed.colors.background).safeDrawingPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val high = maxHeight
            if (maxWidth > high && high < 520.dp) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1.2f).fillMaxHeight()) {
                        Bar(s, client, live, turn, onMinimize)
                        Tape(s, tape, Modifier.weight(1f))
                        if (live) LivePanel(s, store, Modifier.weight(1f)) else Overview(s, tape)
                        Spacer(Modifier.height(12.dp))
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        // Stopping is always in reach. With large text the rest scrolls.
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                            Clock(s, big = false)
                            Notice(s, tape)
                        }
                        Controls(s, client, tape)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) {
                        Bar(s, client, live, turn, onMinimize)
                        Spacer(Modifier.weight(0.25f))
                        Clock(s, big = high > 600.dp)
                        Spacer(Modifier.height(if (high > 600.dp) 26.dp else 10.dp))
                        Tape(s, tape, Modifier.weight(if (live) 1f else 2f).heightIn(max = 300.dp))
                        if (high > 560.dp) Overview(s, tape)
                        if (live) LivePanel(s, store, Modifier.weight(1.4f))
                        Notice(s, tape)
                        Spacer(Modifier.weight(0.35f))
                    }
                    Controls(s, client, tape)
                }
            }
        }
    }
}

/** Everything drawn from the files of the running recording. Survives closing and opening the screen. */
private class TapeState {
    val peaks = Peaks()
    val position = mutableFloatStateOf(0f)
    var version by mutableIntStateOf(0)
    var overview by mutableStateOf(IntArray(0))
    var markers by mutableStateOf(emptyList<Int>())
    var gaps by mutableStateOf(emptyList<Gap>())
    var message by mutableStateOf<Int?>(null)
}

@Composable
private fun rememberTape(s: Status, store: Store): TapeState {
    val id = s.id ?: return remember { TapeState() }
    val state = remember(id) { TapeState() }
    val dir = remember(id) { store.dir(id) }
    val now by rememberUpdatedState(s)
    val still = Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    LaunchedEffect(id) {
        val buffer = ByteArray(1 shl 16)
        while (true) {
            // Reads what is new. Many hours come in a few steps when the screen opens late.
            val fresh = withContext(Dispatchers.IO) {
                runCatching { RandomAccessFile(dir.peaks, "r").use { it.seek(state.peaks.size.toLong()); it.read(buffer) } }.getOrDefault(-1)
            }
            if (fresh > 0) {
                state.peaks.add(buffer, fresh)
                state.version++
            }
            if (fresh < buffer.size) delay(100)
        }
    }
    LaunchedEffect(id, state.version / 10) {
        if (state.peaks.size > 0) state.overview = state.peaks.overview(minOf(150, state.peaks.size))
    }
    LaunchedEffect(id, s.markers, s.silencedSince) {
        val events = withContext(Dispatchers.IO) { Journal.read(dir.journal) }
        fun peak(frame: Long) = (frame * Peaks.PER_SECOND / now.rate).toInt()
        state.markers = events.filter { it.type == "mark" }.map { peak(it.frame) }
        val gaps = mutableListOf<Gap>()
        for (e in events) when (e.type) {
            "silenced" -> gaps += Gap(peak(e.frame), null)
            "heard" -> gaps.lastOrNull()?.takeIf { it.end == null }?.let { gaps[gaps.size - 1] = it.copy(end = peak(e.frame)) }
        }
        state.gaps = gaps
    }
    LaunchedEffect(id, still) {
        while (true) withFrameMillis {
            val ahead = if (now.phase == Status.Phase.RECORDING && !still && now.lostSince == 0L) (SystemClock.elapsedRealtime() - now.at).coerceIn(0, 400) else 0
            // A little behind the microphone, so that the wave is already on disk when the head reaches it.
            val target = now.frames.toFloat() / now.rate * Peaks.PER_SECOND + ahead * Peaks.PER_SECOND / 1000f - 3
            val p = state.position.floatValue
            // Status updates arrive with small jumps. Glide over them, but do not lag behind a real change.
            state.position.floatValue = if (still || kotlin.math.abs(target - p) > 20) maxOf(target, 0f) else maxOf(p + (target - p) * 0.15f, 0f)
        }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4_000)
            state.message = null
        }
    }
    return state
}

@Composable
private fun Bar(s: Status, client: RecorderClient, live: Boolean, onLive: (() -> Unit)?, onMinimize: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onMinimize) { Icon(painterResource(D.drawable.ic_down), stringResource(R.string.minimize)) }
        Text(
            LocalResources.current.profileName(s.profile), Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (onLive != null) IconButton(onLive) { Icon(painterResource(D.drawable.ic_text), stringResource(if (live) R.string.live_hide else R.string.live_show), tint = if (live) Hed.colors.tape else Hed.colors.ink) }
        Microphone(s, client)
    }
}

@Composable
private fun Microphone(s: Status, client: RecorderClient) {
    var open by remember { mutableStateOf(false) }
    val res = LocalResources.current
    val audio = LocalContext.current.getSystemService(AudioManager::class.java)
    val current = s.microphone?.substringBefore(':')?.toIntOrNull()
    val label = stringResource(R.string.microphone)
    Box {
        TextButton({ open = true }, Modifier.semantics { contentDescription = "$label, ${current?.let(res::microphoneName) ?: ""}" }) {
            Icon(painterResource(D.drawable.ic_mic), null, tint = Hed.colors.ink)
            Spacer(Modifier.width(6.dp))
            Text(current?.let(res::microphoneName) ?: "", color = Hed.colors.ink, style = MaterialTheme.typography.bodyMedium)
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.mic_auto)) }, { client.setMicrophone(0); open = false })
            audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in microphoneTypes }.distinctBy { it.type to it.productName }.forEach { d ->
                DropdownMenuItem({ Text(res.microphoneName(d.type)) }, { client.setMicrophone(d.id); open = false })
            }
        }
    }
}

@Composable
private fun Clock(s: Status, big: Boolean) {
    val c = Hed.colors
    val paused = s.phase == Status.Phase.PAUSED
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).background(if (paused) c.soft else c.rec, CircleShape))
            Text(
                stringResource(if (paused) R.string.paused else if (s.frames == 0L) R.string.starting else R.string.recording),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (paused) c.soft else c.rec, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
            )
        }
        Text(
            clock(s.frames / s.rate), Modifier.fillMaxWidth(), color = c.ink, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
            style = Hed.digits.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.02).sp),
            autoSize = TextAutoSize.StepBased(minFontSize = 32.sp, maxFontSize = if (big) 76.sp else 52.sp),
        )
    }
}

@Composable
private fun Tape(s: Status, tape: TapeState, modifier: Modifier) {
    val description = stringResource(R.string.wave_description)
    LiveTape(
        tape.peaks, { tape.position.floatValue }, tape.markers, tape.gaps,
        modifier.fillMaxWidth().semantics { contentDescription = description },
    ) { clock(it.toLong()) }
}

@Composable
private fun Overview(s: Status, tape: TapeState) {
    val c = Hed.colors
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.whole), color = c.soft, style = MaterialTheme.typography.bodySmall)
            if (s.markers > 0) Text(pluralStringResource(R.plurals.markers, s.markers, s.markers), color = c.soft, style = MaterialTheme.typography.bodySmall)
        }
        val total = tape.peaks.size.coerceAtLeast(1).toFloat()
        Strip(tape.overview, 34.dp, markers = tape.markers.map { it / total })
    }
}

@Composable
private fun Notice(s: Status, tape: TapeState) {
    val c = Hed.colors
    val res = LocalResources.current
    val ctx = LocalContext.current
    fun time(t: Long) = DateFormat.getTimeFormat(ctx).format(Date(t))
    val problem = when {
        s.lostSince > 0 -> res.getString(R.string.lost, time(s.lostSince))
        s.silencedSince > 0 -> res.getString(R.string.silenced, time(s.silencedSince))
        s.clipped -> res.getString(R.string.clipped)
        else -> null
    }
    val text = problem ?: tape.message?.let(res::getString)
        ?: (res.getString(R.string.saved_until_now) + " " + if (s.secondsLeft > 0) res.getString(R.string.room_for, res.duration(s.secondsLeft)) else "")
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)
            .semantics { if (problem != null || tape.message != null) liveRegion = LiveRegionMode.Polite },
        color = if (problem != null || s.secondsLeft in 1..1800) c.mark else c.soft,
        fontWeight = if (problem != null) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Controls(s: Status, client: RecorderClient, tape: TapeState) {
    val paused = s.phase == Status.Phase.PAUSED
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        SideButton(
            if (paused) D.drawable.ic_resume else D.drawable.ic_pause, stringResource(if (paused) R.string.resume else R.string.pause),
            Modifier.weight(1f),
        ) { if (paused) client.resume() else client.pause() }
        StopButton(Modifier.weight(1.5f)) { client.stop() }
        SideButton(
            D.drawable.ic_flag, stringResource(R.string.marker), Modifier.weight(1f), longLabel = stringResource(R.string.marker_back),
            onLong = {
                client.mark(30_000)
                tape.message = R.string.marker_added_back
            },
        ) {
            client.mark(0)
            tape.message = R.string.marker_added
        }
    }
}

@Composable
private fun StopButton(modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick, modifier.defaultMinSize(minHeight = 80.dp), shape = Hed.buttonShape,
        colors = ButtonDefaults.buttonColors(Hed.colors.rec, Hed.colors.onRec), contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Icon(painterResource(D.drawable.ic_stop), null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.stop), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 18.sp))
    }
}

@Composable
private fun SideButton(icon: Int, label: String, modifier: Modifier, longLabel: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        modifier.clip(Hed.buttonShape)
            .combinedClickable(role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLong, onClick = onClick)
            .defaultMinSize(minHeight = 72.dp).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), null, tint = Hed.colors.ink)
        Text(label, color = Hed.colors.ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp))
    }
}
