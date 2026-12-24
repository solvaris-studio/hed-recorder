package app.hed.recorder

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Edits
import app.hed.audio.Marker
import app.hed.audio.Transcript
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.audio.Op
import app.hed.design.Hed
import app.hed.design.Peaks
import app.hed.design.PlayTape
import app.hed.design.SeekStrip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import app.hed.design.R as D

/** The number of the summary among the tabs. */
const val SUM_TAB = 2

private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

private fun speedText(v: Float) = (if (v % 1f == 0f) "%.0f" else if (v * 10 % 1f == 0f) "%.1f" else "%.2f").format(Locale.ROOT, v) + "×"

/** Where the head is, in milliseconds. While a finger drags, the finger decides. */
private class Head(private val id: String, private val playback: Playback, private val lengthMs: Long) {
    val ms = mutableFloatStateOf(playback.positionMs.toFloat())
    private var dragging = false
    /** A finger is moving through the recording. */
    var held by mutableStateOf(false)

    fun follow() {
        if (!dragging) ms.floatValue = playback.positionMs.toFloat().coerceIn(0f, lengthMs.toFloat())
    }

    fun drag(byMs: Float) {
        dragging = true
        held = true
        ms.floatValue = (ms.floatValue + byMs).coerceIn(0f, lengthMs.toFloat())
    }

    fun drop() {
        playback.seek(ms.floatValue.toLong())
        dragging = false
        held = false
    }

    fun step(byMs: Long) = go(Tuning.step(id, ms.floatValue.toLong(), byMs))

    fun go(toMs: Long) {
        ms.floatValue = toMs.toFloat().coerceIn(0f, lengthMs.toFloat())
        playback.seek(ms.floatValue.toLong())
        dragging = false
    }
}

/** While a finger moves through the recording: what is being said there. Seen only, because the transcript itself is on the screen for everyone else. */
@Composable
private fun Said(t: Transcript, head: Head, modifier: Modifier) {
    if (!head.held) return
    val c = Hed.colors
    val words = remember(t) { t.paragraphs.flatMap { it.words }.filter { it.text.isNotEmpty() } }
    val here by remember(words, head) {
        derivedStateOf {
            val ms = head.ms.floatValue.toInt()
            val i = words.binarySearchBy(ms) { it.from }.let { if (it < 0) -it - 2 else it }
            if (i < 0 || ms > words[i].to + 1500) -1 else i
        }
    }
    val i = here
    if (i < 0) return
    val before = words.subList(maxOf(0, i - 3), i).joinToString("") { it.text + " " }
    val after = words.subList(i + 1, minOf(words.size, i + 4)).joinToString("") { " " + it.text }
    Text(
        buildAnnotatedString { append(before); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words[i].text) }; append(after) },
        modifier.padding(horizontal = 20.dp, vertical = 8.dp).background(c.ink, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp).clearAndSetSemantics { },
        color = c.background, style = MaterialTheme.typography.bodyMedium.along(before + words[i].text + after), maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun PlayerScreen(
    r: Recording, all: List<Recording>, todos: List<Todo>, playback: Playback, library: Library, actions: Actions, searched: String?, start: Int, onAsk: () -> Unit, onOpen: (Recording, Long) -> Unit, onBack: () -> Unit,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val rate = r.rate
    val length = r.seconds * 1000
    val head = remember(r.id) { Head(r.id, playback, length) }
    val peaks by produceState(Peaks(), r.id) {
        value = withContext(Dispatchers.IO) { Peaks().also { p -> runCatching { library.store.dir(r.id).readPeaks() }.getOrNull()?.let { p.add(it, it.size) } } }
    }
    val markers by produceState(emptyList<Marker>(), r.id, r.stamp) { value = runCatching { library.markers(r.id) }.getOrDefault(emptyList()) }
    val still = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    LaunchedEffect(head, playback.playing, still) {
        while (true) {
            head.follow()
            if (playback.playing && !still) withFrameMillis { } else delay(if (playback.playing) 500 else 100)
        }
    }
    // A light tick under the finger at every marker it passes.
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(head.held, markers) {
        if (!head.held || markers.isEmpty()) return@LaunchedEffect
        val at = markers.map { it.frame * 1000f / rate }
        var last = head.ms.floatValue
        snapshotFlow { head.ms.floatValue }.collect { ms ->
            if (at.any { it > minOf(last, ms) && it <= maxOf(last, ms) }) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            last = ms
        }
    }
    var editing by remember { mutableStateOf<Int?>(null) }
    val loaded by produceState<Pair<Long, Edits>?>(null, r.id, r.stamp) { value = library.edits(r.id) }
    val frames = loaded?.first ?: (r.seconds * rate)
    val edits = loaded?.second ?: Edits()
    val removed = remember(edits, frames) { edits.removed(frames) }
    var tools by rememberSaveable(r.id) { mutableStateOf(false) }
    var selection by remember(r.id) { mutableStateOf<Selection?>(null) }
    val text by produceState<Transcript?>(null, r.id, r.stamp) { value = if (r.words > 0) library.transcript(r.id) else null }
    val stopped by produceState(false, r.id, Texts.now.collectAsStateWithLifecycle().value == null) { value = withContext(Dispatchers.IO) { library.store.dir(r.id).draft.exists() } }
    // Without a transcript the offer to make one comes first, unless there are markers to show.
    var tab by rememberSaveable(r.id, r.words > 0) { mutableIntStateOf(if (start == SUM_TAB) SUM_TAB else if (r.words == 0 && r.markers > 0) 1 else 0) }
    var find by rememberSaveable(r.id) { mutableStateOf(searched) }
    // Three seconds of a voice, and then quiet again.
    var hear by remember(r.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(hear, playback.playing) {
        val end = hear ?: return@LaunchedEffect
        while (playback.playing) {
            if (playback.positionMs >= end) {
                playback.pause()
                hear = null
                break
            }
            delay(50)
        }
    }
    DisposableEffect(r.id) { onDispose(actions::leave) }
    BackHandler(find != null) { find = null }
    val here = { (head.ms.floatValue / 1000 * rate).toLong().coerceIn(0, frames) }
    BackHandler(tools) { tools = false; selection = null }
    val now = { head.ms.floatValue / 1000 * Peaks.PER_SECOND }

    @Composable
    fun Wave(modifier: Modifier) = Column(modifier) {
        val loop = playback.loop
        val span = selection?.span
        val from = if (tools) (span?.from ?: selection?.from)?.let { (it * Peaks.PER_SECOND / rate).toInt() } else loop?.let { (it.fromMs * Peaks.PER_SECOND / 1000).toInt() }
        val to = if (tools) span?.let { (it.to * Peaks.PER_SECOND / rate).toInt() } else loop?.toMs?.let { (it * Peaks.PER_SECOND / 1000).toInt() }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            PlayTape(
                peaks, now, markers.map { (it.frame * Peaks.PER_SECOND / rate).toInt() to it.text },
                from, to,
                // The strip below does the same and speaks for both.
                Modifier.fillMaxSize().clearAndSetSemantics { }, removed.map { (it.from * Peaks.PER_SECOND / rate).toInt() until (it.to * Peaks.PER_SECOND / rate).toInt() },
                onDrag = { head.drag(it / Peaks.PER_SECOND * 1000) }, onDragEnd = head::drop,
            ) { clock(it.toLong()) }
            text?.let { Said(it, head, Modifier.align(Alignment.TopCenter)) }
        }
        val columns = remember(peaks) { if (peaks.size == 0) IntArray(0) else peaks.overview(minOf(150, peaks.size)) }
        val second by remember(head) { derivedStateOf { (head.ms.floatValue / 1000).toLong() } }
        val label = stringResource(R.string.position)
        val value = stringResource(R.string.position_value, clock(second), clock(r.seconds))
        SeekStrip(
            columns, 48.dp, { if (length == 0L) 0f else head.ms.floatValue / length }, markers.map { (it.frame.toFloat() / rate) / r.seconds.coerceAtLeast(1) },
            Modifier.padding(horizontal = 20.dp).padding(top = 6.dp).semantics {
                contentDescription = label
                stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(second.toFloat(), 0f..r.seconds.toFloat().coerceAtLeast(1f))
                setProgress { head.go((it * 1000).toLong()); true }
            },
            removed.map { it.from.toFloat() / frames..it.to.toFloat() / frames }, if (tools) span?.let { it.from.toFloat() / frames..it.to.toFloat() / frames } else null, { head.held = it },
        ) { head.go((it * length).toLong()) }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
                val now = if (!tools) clock(second) else { // tenths, to find the exact place
                    val tenth by remember(head) { derivedStateOf { (head.ms.floatValue / 100).toLong() } }
                    exact(tenth, 10)
                }
                Text(now, color = c.ink, style = Hed.digits.merge(MaterialTheme.typography.titleMedium))
                Text(clock(r.seconds), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
            }
        }
    }

    @Composable
    fun Rest(modifier: Modifier) = Column(modifier) {
        if (playback.failed == r.id) Text(
            stringResource(R.string.item_unplayable), Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
        )
        if (tools) {
            EditTools(edits, frames, rate, selection, { selection = it }, here, { actions.edits(r.id, it) }, { actions.level(r.id) }, { head.go(it * 1000 / rate) }, Modifier.weight(1f))
            Controls(playback, head) { actions.markers(r.id, markers + Marker(here(), null)) }
            return@Column
        }
        if (r.keptSeconds != r.seconds) Text(
            stringResource(R.string.edited_length, clock(r.keptSeconds)), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Tab(tab == 0, stringResource(R.string.text)) { tab = 0 }
            Tab(tab == SUM_TAB, stringResource(R.string.sum)) { tab = SUM_TAB }
            Tab(tab == 1, if (markers.isEmpty()) stringResource(R.string.marker_tab) else stringResource(R.string.marker_tab_count, markers.size)) { tab = 1 }
        }
        if (tab == 0) {
            val t = text
            if (t != null) TextTab(
                r, t, edits, frames, playback.playing, { head.ms.floatValue }, find, { find = it }, actions,
                onGo = { head.go(it.toLong()); playback.open(r, ctx.titleOf(r), play = true) }, onHear = { from, to -> head.go(from.toLong()); playback.open(r, ctx.titleOf(r), play = true); hear = to }, Modifier.weight(1f),
            ) else if (r.words == 0) NoText(r, stopped, actions, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            Controls(playback, head) { actions.markers(r.id, markers + Marker(here(), null)) }
            return@Column
        }
        if (tab == SUM_TAB) {
            SumTab(r, all, todos, library, actions, onAsk, { head.go(it.toLong()); playback.open(r, ctx.titleOf(r), play = true) }, onOpen, Modifier.weight(1f))
            Controls(playback, head) { actions.markers(r.id, markers + Marker(here(), null)) }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(playback.skipSilence, { playback.changeSkipSilence(!playback.skipSilence) }, { Text(stringResource(R.string.skip_silence), style = MaterialTheme.typography.bodyMedium) })
            LoopChip(playback, head, length)
        }
        if (markers.isEmpty()) Text(stringResource(R.string.no_markers), Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 12.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        else LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(markers) { i, m ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.play)) { head.go(m.frame * 1000 / rate); playback.open(r, ctx.titleOf(r), play = true) }
                        .defaultMinSize(minHeight = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(D.drawable.ic_flag), null, Modifier.padding(end = 10.dp).size(20.dp), tint = c.mark)
                    // In a box of its own, so that a note in the other language still starts next to the flag.
                    Box(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(m.text ?: stringResource(R.string.marker), color = if (m.text == null) c.soft else c.ink, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(clock(m.frame / rate), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
                    IconButton({ editing = i }) { Icon(painterResource(D.drawable.ic_edit), stringResource(R.string.marker_edit), tint = c.soft) }
                    IconButton({ actions.markers(r.id, markers - m) }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.marker_delete), tint = c.soft) }
                }
            }
        }
        Controls(playback, head) { actions.markers(r.id, markers + Marker(here(), null)) }
    }

    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        if (tools) EditBar(
            edits, { tools = false; selection = null }, { actions.edits(r.id, edits - edits.ops.last { it.type != Op.Type.HIDE }) },
            onSplit = { actions.split(r, here(), edits) }, onSaveNew = { actions.saveNew(r, edits) }, onExport = { actions.dialog = Ask.Export(listOf(r)) },
            onOriginal = { selection = null; actions.edits(r.id, Edits(edits.ops.filter { it.type == Op.Type.HIDE })) },
        ) else Bar(r, actions, onBack, onFind = if (r.words > 0) ({ tab = 0; find = find ?: "" }) else null) { playback.changeLoop(null); tools = true }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val high = maxHeight
            if (maxWidth > maxHeight && (maxHeight < 520.dp || maxWidth > 840.dp)) Row(Modifier.fillMaxSize()) {
                Wave(Modifier.weight(1.2f).fillMaxHeight())
                Rest(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                // Reading needs the room more than the wave does.
                val share by animateFloatAsState(if (tab == 0 && text != null && !tools || tab == SUM_TAB) 0.28f else 0.42f, label = "wave")
                Wave(Modifier.fillMaxWidth().height(high * share))
                Rest(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
    editing?.let { i ->
        val m = markers.getOrNull(i) ?: return@let
        TextDialog(stringResource(R.string.marker_edit), m.text.orEmpty(), stringResource(R.string.marker_text), { editing = null }) { text ->
            actions.markers(r.id, markers.toMutableList().also { it[i] = m.copy(text = text.trim().ifEmpty { null }) })
        }
    }
}

@Composable
private fun Bar(r: Recording, actions: Actions, onBack: () -> Unit, onFind: (() -> Unit)?, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val ids = listOf(r.id)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
        Column(Modifier.weight(1f).clip(Hed.buttonShape).clickable(onClickLabel = stringResource(R.string.rename)) { actions.dialog = Ask.Rename(r) }.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(ctx.titleOf(r), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ctx.dateOf(r), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onFind != null) IconButton(onFind) { Icon(painterResource(D.drawable.ic_search), stringResource(R.string.find_open)) }
        IconButton({ actions.favorite(ids, !r.favorite) }) {
            Icon(painterResource(if (r.favorite) D.drawable.ic_star_on else D.drawable.ic_star), stringResource(if (r.favorite) R.string.favorite_remove else R.string.favorite_add), tint = if (r.favorite) Hed.colors.mark else Hed.colors.ink)
        }
        Box {
            IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
            DropdownMenu(open, { open = false }) {
                @Composable
                fun Entry(icon: Int, text: Int, onClick: () -> Unit) = DropdownMenuItem({ Text(stringResource(text)) }, { open = false; onClick() }, leadingIcon = { Icon(painterResource(icon), null) })
                Entry(D.drawable.ic_share, R.string.share) { actions.share(listOf(r)) }
                Entry(D.drawable.ic_cut, R.string.edit, onEdit)
                Entry(D.drawable.ic_import, R.string.export) { actions.dialog = Ask.Export(listOf(r)) }
                if (r.words > 0) Entry(D.drawable.ic_text, R.string.export_text) { actions.dialog = Ask.ExportText(listOf(r)) }
                Entry(D.drawable.ic_text, if (r.words > 0) R.string.text_again else R.string.text_start) { actions.transcribe(ids) }
                Entry(D.drawable.ic_edit, R.string.rename) { actions.dialog = Ask.Rename(r) }
                Entry(D.drawable.ic_folder, R.string.folder) { actions.dialog = Ask.Folder(listOf(r)) }
                Entry(D.drawable.ic_tag, R.string.tags) { actions.dialog = Ask.Tags(listOf(r)) }
                if (r.locked) Entry(D.drawable.ic_lock, R.string.lock_remove) { actions.lock(ids, false) } else Entry(D.drawable.ic_lock, R.string.lock) { actions.dialog = Ask.Lock(listOf(r)) }
                Entry(D.drawable.ic_check, R.string.details) { actions.dialog = Ask.Details(r) }
                Entry(D.drawable.ic_trash, R.string.trash_move) { onBack(); actions.trash(ids) }
            }
        }
    }
}

@Composable
private fun Tab(chosen: Boolean, text: String, onClick: () -> Unit) {
    val c = Hed.colors
    Box(
        Modifier.selectable(chosen, role = Role.Tab, onClick = onClick).defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .drawBehind { if (chosen) drawRect(c.tape, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (chosen) c.ink else c.soft, fontWeight = if (chosen) FontWeight.Bold else null, style = MaterialTheme.typography.bodyLarge) }
}

/** First press: from here. Second: up to here. Third: off. */
@Composable
private fun LoopChip(playback: Playback, head: Head, length: Long) {
    val loop = playback.loop
    val text = when {
        loop == null -> R.string.loop_from
        loop.toMs == null -> R.string.loop_to
        else -> R.string.loop_off
    }
    FilterChip(
        loop != null,
        {
            val at = head.ms.floatValue.toLong()
            when {
                loop == null -> playback.changeLoop(Tuning.Loop(at, null))
                loop.toMs != null -> playback.changeLoop(null)
                // Too short to hear, or backwards: start again from here.
                at < loop.fromMs + 300 -> playback.changeLoop(Tuning.Loop(at, null))
                else -> {
                    playback.changeLoop(Tuning.Loop(loop.fromMs, minOf(at, length - 100)))
                    head.go(loop.fromMs)
                }
            }
        },
        { Text(stringResource(text), style = MaterialTheme.typography.bodyMedium) },
    )
}

/** Left to right in every language, like the time axis. */
@Composable
private fun Controls(playback: Playback, head: Head, onMark: () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Side(D.drawable.ic_flag, stringResource(R.string.marker), stringResource(R.string.marker), onMark)
        Side(D.drawable.ic_back_10, "10", stringResource(R.string.back_10)) { head.step(-10_000) }
        Button(
            playback::toggle, Modifier.weight(1.5f).defaultMinSize(minHeight = 72.dp).widthIn(max = 220.dp), shape = Hed.buttonShape,
            colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
        ) {
            Icon(painterResource(if (playback.playing) D.drawable.ic_pause else D.drawable.ic_play), stringResource(if (playback.playing) R.string.pause else R.string.play), Modifier.size(30.dp))
        }
        Side(D.drawable.ic_forward_10, "10", stringResource(R.string.forward_10)) { head.step(10_000) }
        Speed(playback)
    }
}

@Composable
private fun RowScope.Side(icon: Int, text: String, description: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(Hed.buttonShape).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description }
            .defaultMinSize(minHeight = 64.dp).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), null, tint = Hed.colors.ink)
        Text(
            text, Modifier.clearAndSetSemantics { }, color = Hed.colors.ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp),
        )
    }
}

@Composable
private fun RowScope.Speed(playback: Playback) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.speed)
    Box(Modifier.weight(1f)) {
        Box(
            Modifier.fillMaxWidth().clip(Hed.buttonShape).clickable(role = Role.Button) { open = true }.defaultMinSize(minHeight = 64.dp)
                .semantics(mergeDescendants = true) { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { Text(speedText(playback.speed), color = Hed.colors.ink, style = Hed.digits.merge(MaterialTheme.typography.titleMedium), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 17.sp)) }
        DropdownMenu(open, { open = false }) {
            speeds.forEach { v ->
                DropdownMenuItem(
                    { Text(speedText(v), style = Hed.digits.merge(MaterialTheme.typography.bodyLarge)) }, { playback.changeSpeed(v); open = false },
                    trailingIcon = { if (v == playback.speed) Icon(painterResource(D.drawable.ic_check), null) },
                )
            }
        }
    }
}
