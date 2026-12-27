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
import app.hed.data.Library
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
fun RecordScreen(s: Status, client: RecorderClient, store: Store, /** The app is locked behind this screen: what was said, what it is called and what was written are not shown. */ shut: Boolean, onMinimize: () -> Unit) {
    val tape = rememberTape(s, store)
    val ctx = LocalContext.current
    val can = remember { Pack.LIVE.ready(ctx) }
    var wanted by remember { mutableStateOf(LiveText.on(ctx)) }
    val live = wanted && !shut
    // A button that was put away is only not shown. What records and what is saved does not change with it.
    val buttons by Looks.buttons.collectAsStateWithLifecycle()
    // Which window is open, and for which recording: the one with its name, or a note about a moment of it. It is still open after the screen turned.
    var open by rememberSaveable { mutableStateOf<Pair<String, Long>?>(null) }
    val onNote: ((Long) -> Unit)? = s.id?.takeIf { buttons.note && !shut && tape.notes != null }?.let { id -> { at -> open = id to at; tape.said(null) } }
    val onName: (() -> Unit)? = if (!buttons.name) null else ({ open = s.id?.let { it to NAME } })
    val onWrite: (() -> Unit)? = if (!buttons.note) null else ({ client.place()?.let { onNote?.invoke(it) } })
    val line = @Composable { if (!shut && (onName != null || onWrite != null)) Line(tape, onName, onWrite) }
    val turn: (() -> Unit)? = if (!can || shut || !buttons.live) null else ({ wanted = !wanted; LiveText.turn(ctx, wanted); if (!wanted) LiveText.stop() })
    Box(Modifier.fillMaxSize().background(Hed.colors.background).safeDrawingPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val high = maxHeight
            if (maxWidth > high && high < 520.dp) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1.2f).fillMaxHeight()) {
                        Bar(s, client, live, turn, buttons.microphone, shut, onMinimize)
                        Tape(s, tape, Modifier.weight(1f))
                        if (live) LivePanel(s, store, Modifier.weight(1f)) else Overview(s, tape)
                        Spacer(Modifier.height(12.dp))
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        // Stopping is always in reach. With large text the rest scrolls.
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                            Clock(s, big = false)
                            line()
                            Notice(s, tape, onNote)
                        }
                        Controls(s, client, tape, buttons.marker)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) {
                        Bar(s, client, live, turn, buttons.microphone, shut, onMinimize)
                        Spacer(Modifier.weight(0.25f))
                        Clock(s, big = high > 600.dp)
                        line()
                        Spacer(Modifier.height(if (high > 600.dp && shut) 26.dp else 10.dp))
                        Tape(s, tape, Modifier.weight(if (live) 1f else 2f).heightIn(max = 300.dp))
                        if (high > 560.dp) Overview(s, tape)
                        if (live) LivePanel(s, store, Modifier.weight(1.4f))
                        Notice(s, tape, onNote)
                        Spacer(Modifier.weight(0.35f))
                    }
                    Controls(s, client, tape, buttons.marker)
                }
            }
        }
    }
    val (id, at) = open?.takeIf { !shut && it.first == s.id } ?: return
    val called = tape.called ?: return
    val notes = tape.notes ?: return
    val close = { open = null }
    if (at == NAME) NameSheet(called, client.connected, close) { title, folder ->
        client.name(id, title, folder).also { if (it) tape.called = Called(title, folder, called.given) }
    } else NoteSheet(at, s.rate, notes, tape.moments, client.connected, { open = id to it }, close) { frame, text ->
        client.note(id, frame, text).also { if (it) tape.notes = tape.notes.orEmpty().let { n -> if (text.isEmpty()) n - frame else n + (frame to text) } }
    }
}

private const val NAME = -1L

/** Everything drawn from the files of the running recording. Survives closing and opening the screen. */
private class TapeState {
    val peaks = Peaks()
    val position = mutableFloatStateOf(0f)
    var version by mutableIntStateOf(0)
    var overview by mutableStateOf(IntArray(0))
    /** Markers and notes, in frames and in order. */
    var moments by mutableStateOf(emptyList<Long>())
    var markers by mutableStateOf(emptyList<Int>())
    /** Null until they were read. */
    var called by mutableStateOf<Called?>(null)
    var notes by mutableStateOf<Map<Long, String>?>(null)
    var gaps by mutableStateOf(emptyList<Gap>())
    var message by mutableStateOf<Int?>(null)
        private set
    /** The marker that was added just now. For a while a note can be written on it. */
    var fresh by mutableStateOf<Long?>(null)
        private set

    fun said(text: Int?, marker: Long? = null) {
        message = text
        fresh = marker
    }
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
    LaunchedEffect(id, s.written) {
        withContext(Dispatchers.IO) {
            runCatching { dir.readUser().let { Called(it.title, it.folder, dir.readMeta().title) } }.getOrNull() to dir.readNotes()
        }.let { (called, notes) ->
            if (called != null) state.called = called
            state.notes = notes
        }
    }
    LaunchedEffect(id, s.markers, s.silencedSince, state.notes) {
        val events = withContext(Dispatchers.IO) { Journal.read(dir.journal) }
        fun peak(frame: Long) = (frame * Peaks.PER_SECOND / now.rate).toInt()
        state.moments = (events.filter { it.type == "mark" }.map { it.frame } + state.notes.orEmpty().keys).distinct().sorted()
        state.markers = state.moments.map(::peak)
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
    val times = LocalAccessibilityManager.current
    LaunchedEffect(state.message, state.fresh) {
        if (state.message != null) {
            delay(times?.calculateRecommendedTimeoutMillis(8000, containsIcons = false, containsText = true, containsControls = true) ?: 8000)
            state.said(null)
        }
    }
    return state
}

@Composable
private fun Bar(s: Status, client: RecorderClient, live: Boolean, onLive: (() -> Unit)?, microphone: Boolean, shut: Boolean, onMinimize: () -> Unit) {
    var discarding by rememberSaveable(s.id) { mutableStateOf(false) }
    if (discarding) AlertDialog(
        { discarding = false }, { TextButton({ discarding = false; client.discard() }) { Text(stringResource(R.string.trash_move), color = Hed.colors.rec) } },
        dismissButton = { TextButton({ discarding = false }) { Text(stringResource(R.string.rec_keep)) } },
        title = { Text(stringResource(R.string.rec_cancel_title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.rec_cancel_text, Library.TRASH_DAYS), style = MaterialTheme.typography.bodyLarge) },
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onMinimize) { Icon(painterResource(D.drawable.ic_down), stringResource(R.string.minimize)) }
        Text(
            LocalResources.current.profileName(s.profile), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (onLive != null) IconButton(onLive) { Icon(painterResource(D.drawable.ic_text), stringResource(if (live) R.string.live_hide else R.string.live_show), tint = if (live) Hed.colors.tape else Hed.colors.ink) }
        if (microphone) Microphone(s, client)
        if (!shut) IconButton({ discarding = true }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.rec_cancel), tint = Hed.colors.soft) }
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
            val inUse = s.microphone?.substringAfter(':')?.toIntOrNull()
            audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in microphoneTypes }.distinctBy { it.type to it.productName }.forEach { d ->
                DropdownMenuItem({ Text(res.microphoneName(d.type)) }, { client.setMicrophone(d.id); open = false }, Modifier.semantics { if (d.id == inUse) selected = true })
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

/** What it is called, where it goes, and a way to write something down. */
@Composable
private fun Line(tape: TapeState, onName: (() -> Unit)?, onNote: (() -> Unit)?) {
    val c = Hed.colors
    val called = tape.called
    val notes = tape.notes
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(horizontal = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
        if (called == null || notes == null) return@Row
        // The name goes its own way, and the line the screen's.
        val name = called.name?.let(::isolated) ?: stringResource(R.string.rec_name_add)
        val screen = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
        val text = called.folder?.let { stringResource(R.string.rec_called_in, name, it) } ?: name
        val about = stringResource(R.string.rec_called)
        if (onName != null) TextButton(onName, Modifier.weight(1f, fill = false).semantics { contentDescription = "$about, $text" }) {
            Text(text, color = c.soft, style = MaterialTheme.typography.bodyMedium.copy(textDirection = screen), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val add = stringResource(R.string.rec_note_add)
        val count = if (notes.isEmpty()) null else stringResource(R.string.rec_notes, notes.size)
        if (onNote != null) TextButton(onNote, Modifier.semantics { contentDescription = if (count == null) add else "$add, $count" }) {
            Icon(painterResource(D.drawable.ic_edit), null, Modifier.size(18.dp), tint = c.soft)
            Spacer(Modifier.width(6.dp))
            Text(count ?: stringResource(R.string.rec_note), color = c.soft, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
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
            if (tape.moments.isNotEmpty()) Text(pluralStringResource(R.plurals.markers, tape.moments.size, tape.moments.size), color = c.soft, style = MaterialTheme.typography.bodySmall)
        }
        val total = tape.peaks.size.coerceAtLeast(1).toFloat()
        Strip(tape.overview, 34.dp, markers = tape.markers.map { it / total })
    }
}

@Composable
private fun Notice(s: Status, tape: TapeState, onNote: ((Long) -> Unit)?) {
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
    val fresh = if (onNote == null) null else tape.fresh
    // The button takes the place of the margins, so what is above it does not jump.
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (fresh == null) 20.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f).padding(vertical = if (fresh == null) 16.dp else 5.dp)
                .semantics { if (problem != null || tape.message != null) liveRegion = LiveRegionMode.Polite },
            color = if (problem != null || s.secondsLeft in 1..1800) c.mark else c.soft,
            fontWeight = if (problem != null) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium,
        )
        if (fresh != null) {
            val about = stringResource(R.string.rec_note_on_marker)
            TextButton({ onNote?.invoke(fresh) }, Modifier.defaultMinSize(minHeight = 48.dp).semantics { contentDescription = about }) { Text(stringResource(R.string.rec_note), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun Controls(s: Status, client: RecorderClient, tape: TapeState, marker: Boolean) {
    val paused = s.phase == Status.Phase.PAUSED
    fun mark(backMs: Long, text: Int) {
        val at = client.mark(backMs) ?: return
        tape.said(text, at)
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        SideButton(
            if (paused) D.drawable.ic_resume else D.drawable.ic_pause, stringResource(if (paused) R.string.resume else R.string.pause),
            Modifier.weight(1f),
        ) { if (paused) client.resume() else client.pause() }
        StopButton(Modifier.weight(1.5f)) { client.stop() }
        // Its place stays empty, so that pause and stop are where the finger knows them.
        if (!marker) Spacer(Modifier.weight(1f))
        else SideButton(
            D.drawable.ic_flag, stringResource(R.string.marker), Modifier.weight(1f), longLabel = stringResource(R.string.marker_back),
            onLong = { mark(30_000, R.string.marker_added_back) },
        ) { mark(0, if (s.markers == 0) R.string.marker_added else R.string.rec_marker_added) } // the long press is explained once in a recording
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
