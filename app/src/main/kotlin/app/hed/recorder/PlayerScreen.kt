package app.hed.recorder

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
import app.hed.audio.Claim
import app.hed.audio.Edits
import app.hed.audio.Marker
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.data.replaced
import app.hed.audio.Op
import app.hed.design.Hed
import app.hed.design.Peaks
import app.hed.design.PlayTape
import app.hed.design.SeekStrip
import app.hed.design.Stop
import app.hed.design.around
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.util.Locale
import app.hed.design.R as D

/** The number of the summary among the tabs. */
const val SUM_TAB = 2

private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
private val skips = listOf(5, 10, 15, 30, 60)

private fun speedText(v: Float) = (if (v % 1f == 0f) "%.0f" else if (v * 10 % 1f == 0f) "%.1f" else "%.2f").format(Locale.ROOT, v) + "×"

/** While a finger moves through the recording: what is being said there. Seen only, because the transcript itself is on the screen for everyone else. */
@Composable
private fun Said(t: Transcript, head: Head, modifier: Modifier) {
    val c = Hed.colors
    // Ready before the finger comes, because there are tens of thousands of them in a few hours.
    val words by produceState(emptyList<Word>(), t) { value = withContext(Dispatchers.Default) { t.paragraphs.flatMap { it.words }.filter { it.text.isNotEmpty() } } }
    if (!head.held) return
    val here by remember(words, head) {
        derivedStateOf {
            if (words.isEmpty()) return@derivedStateOf -1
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

/** What is read from the files of a recording, again after each change, and never what was read of the one before it. */
@Composable
private fun <T> reading(r: Recording, first: T, read: suspend (T) -> T): State<T> {
    val state = remember(r.id) { mutableStateOf(first) }
    LaunchedEffect(r.id, r.stamp) { state.value = read(state.value) }
    return state
}

/** The marker whose text is written, while the screen is turned. */
private val MarkerSaver = listSaver<Marker?, Any>({ listOfNotNull(it?.frame, it?.text) }, { Marker(it[0] as Long, it.getOrNull(1) as String?) })

@Composable
fun PlayerScreen(
    r: Recording, all: List<Recording>, todos: List<Todo>, playback: Playback, library: Library, actions: Actions, searched: String?, start: Int, onAsk: () -> Unit, onOpen: (Recording, Long) -> Unit, onBack: () -> Unit,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val rate = r.rate
    val length = r.seconds * 1000
    val head = remember(r.id) { Head(r.id, playback, length) }
    // The wave, and all of it in one line
    val sound by produceState(Peaks() to IntArray(0), r.id) {
        value = withContext(Dispatchers.IO) {
            val p = Peaks()
            runCatching { library.store.dir(r.id).readPeaks() }.getOrNull()?.let { p.add(it, it.size) }
            p to if (p.size == 0) IntArray(0) else p.overview(minOf(150, p.size))
        }
    }
    val marked by reading<List<Marker>?>(r, null) { runCatching { library.markers(r.id) }.getOrDefault(emptyList()) }
    val markers = marked.orEmpty()
    val chapters by reading<List<Claim>?>(r, null) { library.insight(r.id)?.chapters.orEmpty() }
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
    // A finger that rests on the strip hears what is there. Not at every step of it, because in a long file each jump takes time.
    LaunchedEffect(head.pace == null) { if (head.pace != null) snapshotFlow { head.ms.floatValue }.collectLatest { delay(120); head.rest() } }
    var aiming by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(stateSaver = MarkerSaver) { mutableStateOf<Marker?>(null) } // the marker itself: its place in the list may move
    val loaded by reading<Pair<Long, Edits>?>(r, null) { library.edits(r.id) }
    val frames = loaded?.first ?: (r.seconds * rate)
    val edits = loaded?.second ?: Edits()
    val removed = remember(edits, frames) { edits.removed(frames) }
    val stops = remember(markers, chapters, edits, frames) { stopsOf(markers, chapters.orEmpty(), edits, frames, rate) }
    // The buttons of the headphones and of the notification go to the same places.
    LaunchedEffect(stops, marked == null || chapters == null) { if (marked != null && chapters != null) Tuning.way.value = Tuning.Way(r.id, stops) }
    var tools by rememberSaveable(r.id) { mutableStateOf(false) }
    var selection by remember(r.id) { mutableStateOf<Selection?>(null) }
    // While it plays the place is saved again and again, and the stamp changes with it. A long transcript is read again only when its own file changed.
    var written by remember(r.id) { mutableLongStateOf(0) }
    val text by reading<Transcript?>(r, null) { before ->
        val file = withContext(Dispatchers.IO) { library.store.dir(r.id).transcript.lastModified() }
        if (r.words == 0) null else if (before != null && file == written) before else library.transcript(r.id).also { written = file }
    }
    val stopped by produceState(false, r.id, Texts.now.collectAsStateWithLifecycle().value == null) { value = withContext(Dispatchers.IO) { library.store.dir(r.id).draft.exists() } }
    // Without a transcript the offer to make one comes first, unless there are markers to show.
    var tab by rememberSaveable(r.id, r.words > 0) { mutableIntStateOf(if (start == SUM_TAB) SUM_TAB else if (start != News.TEXT && r.words == 0 && r.markers > 0) 1 else 0) }
    var find by rememberSaveable(r.id) { mutableStateOf(searched) }
    // Three seconds of a voice, and then quiet again.
    LaunchedEffect(head.hush, playback.playing) {
        val end = head.hush ?: return@LaunchedEffect
        while (playback.playing) {
            if (playback.positionMs >= end) {
                playback.pause()
                head.hush = null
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

    // The same as numbers for drawing. Made once, and not each second when the clock changes.
    val flags = remember(markers, rate) { markers.map { (it.frame * Peaks.PER_SECOND / rate).toInt() to it.text } }
    val flagsAlong = remember(markers, rate, r.seconds) { markers.map { (it.frame.toFloat() / rate) / r.seconds.coerceAtLeast(1) } }
    val cuts = remember(removed, rate) { removed.map { (it.from * Peaks.PER_SECOND / rate).toInt() until (it.to * Peaks.PER_SECOND / rate).toInt() } }
    val cutsAlong = remember(removed, frames) { removed.map { it.from.toFloat() / frames..it.to.toFloat() / frames } }

    @Composable
    fun Wave(modifier: Modifier) = Column(modifier) {
        val loop = playback.loop
        val span = selection?.span
        val from = if (tools) (span?.from ?: selection?.from)?.let { (it * Peaks.PER_SECOND / rate).toInt() } else loop?.let { (it.fromMs * Peaks.PER_SECOND / 1000).toInt() }
        val to = if (tools) span?.let { (it.to * Peaks.PER_SECOND / rate).toInt() } else loop?.toMs?.let { (it * Peaks.PER_SECOND / 1000).toInt() }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            PlayTape(
                sound.first, now, flags, from, to,
                // The strip below does the same and speaks for both.
                Modifier.fillMaxSize().clearAndSetSemantics { }, cuts,
                onDrag = { head.drag(it / Peaks.PER_SECOND * 1000) }, onDragEnd = head::drop,
            ) { clock(it.toLong()) }
            text?.let { Said(it, head, Modifier.align(Alignment.TopCenter)) }
            Aim(head, r.seconds > 600, Modifier.align(Alignment.BottomCenter))
        }
        val second by remember(head) { derivedStateOf { (head.ms.floatValue / 1000).toLong() } }
        val label = stringResource(R.string.position)
        val value = stringResource(R.string.position_value, clock(second), clock(r.seconds))
        // What the buttons under it do, also from here: a screen reader finds them in the menu of actions.
        val by = playback.skip
        val speed = playback.speed
        val around by remember(stops, head, speed) { derivedStateOf { stops.around(head.ms.floatValue.toLong(), graceMs(speed)) } }
        val (previous, _, next) = around
        val marker = stringResource(R.string.marker)
        val before = previous?.let { stringResource(R.string.stop_previous, it.name ?: marker, clock(it.ms / 1000)) } ?: stringResource(R.string.stop_first)
        val after = next?.let { stringResource(R.string.stop_next, it.name ?: marker, clock(it.ms / 1000)) to it.ms }
        val steps = listOf(pluralStringResource(R.plurals.skip_back, by, by) to -by * 1000L, pluralStringResource(R.plurals.skip_forward, by, by) to by * 1000L) +
            // Finer, to find the exact place of a cut.
            if (!tools) emptyList() else listOf(
                pluralStringResource(R.plurals.skip_back, 1, 1) to -1000L, pluralStringResource(R.plurals.skip_forward, 1, 1) to 1000L,
                stringResource(R.string.seek_back_tenth) to -100L, stringResource(R.string.seek_forward_tenth) to 100L,
            )
        val moves = steps.map { (name, ms) -> CustomAccessibilityAction(name) { head.step(ms); true } } + listOfNotNull(
            CustomAccessibilityAction(before) { head.go(previous?.ms ?: 0); true },
            after?.let { (name, ms) -> CustomAccessibilityAction(name) { head.go(ms); true } },
        )
        SeekStrip(
            sound.second, 48.dp, { if (length == 0L) 0f else head.ms.floatValue / length }, flagsAlong,
            Modifier.padding(horizontal = 20.dp).padding(top = 6.dp).semantics {
                contentDescription = label
                stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(second.toFloat(), 0f..r.seconds.toFloat().coerceAtLeast(1f))
                setProgress { head.go((it * 1000).toLong()); true }
                customActions = moves
            },
            cutsAlong, if (tools) span?.let { it.from.toFloat() / frames..it.to.toFloat() / frames } else null, { at, pace -> head.slide(at * length, pace) }, head::drop,
        ) { head.go((it * length).toLong()) }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Clock(
                    if (!tools) clock(second) else { // tenths, to find the exact place
                        val tenth by remember(head) { derivedStateOf { (head.ms.floatValue / 100).toLong() } }
                        exact(tenth, 10)
                    },
                ) { aiming = true }
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) { WayBack(head) }
                Text(clock(r.seconds), Modifier.clearAndSetSemantics { }, color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
            }
        }
    }

    @Composable
    fun Buttons() {
        if (!r.away) Controls(playback, head, length, stops) {
            val at = here() // of the moment of the press, and not of when it is written
            actions.markers(r.id) { it + Marker(at, null) }
        }
    }

    @Composable
    fun Rest(modifier: Modifier) = Column(modifier) {
        if (playback.failed == r.id) Text(
            stringResource(R.string.item_unplayable), Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
        )
        if (r.away) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.away_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.away_text), Modifier.padding(vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            Button({ actions.bring(listOf(r.id)) }, Modifier.defaultMinSize(minHeight = 48.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(c.tape, c.background)) {
                Text(stringResource(R.string.away_bring), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (tools && !r.away) {
            EditTools(edits, frames, rate, selection, { selection = it }, here, { actions.edits(r.id, it) }, { actions.level(r.id) }, { head.go(it * 1000 / rate) }, Modifier.weight(1f))
            Buttons()
            return@Column
        }
        if (r.keptSeconds != r.seconds) Text(
            stringResource(R.string.edited_length, clock(r.keptSeconds)), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Tab(tab == 0, stringResource(R.string.text)) { tab = 0 }
                Tab(tab == SUM_TAB, stringResource(R.string.sum)) { tab = SUM_TAB }
                Tab(tab == 1, if (markers.isEmpty()) stringResource(R.string.marker_tab) else stringResource(R.string.marker_tab_count, markers.size)) { tab = 1 }
            }
            if (r.words > 0) IconButton({ tab = 0; find = find ?: "" }) { Icon(painterResource(D.drawable.ic_search), stringResource(R.string.find_open)) }
        }
        if (tab == 0) {
            val t = text
            if (t != null) TextTab(
                r, t, edits, frames, playback.playing, { head.ms.floatValue }, find, { find = it }, actions,
                onGo = { head.go(it.toLong()); playback.open(r, ctx.titleOf(r), play = true) }, onHear = { from, to -> head.go(from.toLong()); playback.open(r, ctx.titleOf(r), play = true); head.hush = to }, Modifier.weight(1f),
            ) else if (r.words == 0) NoText(r, stopped, actions, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            Buttons()
            return@Column
        }
        if (tab == SUM_TAB) {
            SumTab(r, all, todos, library, actions, onAsk, { head.go(it.toLong()); playback.open(r, ctx.titleOf(r), play = true) }, onOpen, Modifier.weight(1f))
            Buttons()
            return@Column
        }
        if (markers.isEmpty()) Text(stringResource(R.string.no_markers), Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 12.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        else LazyColumn(Modifier.weight(1f)) {
            items(markers) { m ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.play), role = Role.Button) { head.go(m.frame * 1000 / rate); playback.open(r, ctx.titleOf(r), play = true) }
                        .defaultMinSize(minHeight = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(D.drawable.ic_flag), null, Modifier.padding(end = 10.dp).size(20.dp), tint = c.mark)
                    // In a box of its own, so that a note in the other language still starts next to the flag.
                    Box(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(m.text ?: stringResource(R.string.marker), color = if (m.text == null) c.soft else c.ink, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(clock(m.frame / rate), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
                    // The time too, because markers may well have the same words.
                    val which = listOfNotNull(m.text, clock(m.frame / rate)).joinToString(", ")
                    IconButton({ editing = m }) { Icon(painterResource(D.drawable.ic_edit), named(stringResource(R.string.marker_edit), which), tint = c.soft) }
                    IconButton({ actions.markers(r.id) { it - m } }) { Icon(painterResource(D.drawable.ic_trash), named(stringResource(R.string.marker_delete), which), tint = c.soft) }
                }
            }
        }
        Buttons()
    }

    val needed = stringResource(R.string.away_needed)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        if (tools && !r.away) EditBar(
            edits, { tools = false; selection = null }, { actions.edits(r.id) { e -> e.ops.lastOrNull { it.type != Op.Type.HIDE }?.let { e - it } ?: e } },
            onSplit = { actions.split(r, here()) }, onSaveNew = { actions.saveNew(r) }, onExport = { actions.dialog = Ask.Export(listOf(r)) },
            onOriginal = { selection = null; actions.edits(r.id) { e -> Edits(e.ops.filter { it.type == Op.Type.HIDE }) } },
        ) else Bar(r, actions, onBack) { if (r.away) actions.notice = needed else { playback.changeLoop(null); tools = true } }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > maxHeight && (maxHeight < 520.dp || maxWidth > 840.dp)
            // Reading needs the room more than the wave does.
            // With large letters what is under the wave needs the room even more. Not while cutting, where the wave is the tool.
            val large = LocalDensity.current.fontScale > 1.3f && !tools
            val share by animateFloatAsState(if (large) 0.2f else if (tab == 0 && text != null && !tools || tab == SUM_TAB) 0.28f else 0.42f, label = "wave")
            // Never so low that the wave and the time under it cannot be used.
            val top = if (large) maxOf(maxHeight * share, 150.dp) else maxHeight * share
            // Side by side or one above the other, each is called in one place. So what is open or typed in them is found again after the phone is turned.
            // With no sound here there is no wave to hold and no place to go to in it.
            if (!r.away) Wave(if (wide) Modifier.fillMaxWidth(6f / 11).fillMaxHeight() else Modifier.fillMaxWidth().height(top))
            Rest(if (r.away) Modifier.fillMaxSize() else if (wide) Modifier.align(Alignment.TopEnd).fillMaxWidth(5f / 11).fillMaxHeight() else Modifier.padding(top = top).fillMaxSize())
        }
    }
    if (aiming) TimeSheet(length, { aiming = false }, head::go)
    editing?.let { m ->
        TextDialog(stringResource(R.string.marker_edit), m.text.orEmpty(), stringResource(R.string.marker_text), { editing = null }) { text ->
            actions.markers(r.id) { it.replaced(m, m.copy(text = text.trim().ifEmpty { null })) }
        }
    }
}

@Composable
private fun Bar(r: Recording, actions: Actions, onBack: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    val ids = listOf(r.id)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
        Column(Modifier.weight(1f).clip(Hed.buttonShape).clickable(onClickLabel = stringResource(R.string.rename)) { actions.dialog = Ask.Rename(r) }.padding(horizontal = 6.dp, vertical = 4.dp)) {
            val name = ctx.titleOf(r)
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.named(name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val date = ctx.dateOf(r)
            Text(ctx.shortDateOf(r), Modifier.semantics { contentDescription = date }, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton({ actions.favorite(ids, !r.favorite) }) {
            Icon(painterResource(if (r.favorite) D.drawable.ic_star_on else D.drawable.ic_star), stringResource(if (r.favorite) R.string.favorite_remove else R.string.favorite_add), tint = if (r.favorite) Hed.colors.mark else Hed.colors.ink)
        }
        IconButton({ actions.share(listOf(r)) }) { Icon(painterResource(D.drawable.ic_share), stringResource(R.string.share)) }
        IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
    }
    if (open) Sheet(ctx.titleOf(r), { open = false }, named = true) {
        @Composable
        fun Entry(icon: Int, text: Int, onClick: () -> Unit) = Act(icon, stringResource(text)) { open = false; onClick() }
        Part(R.string.group_export)
        Entry(D.drawable.ic_import, R.string.export) { actions.export(listOf(r)) }
        if (r.words > 0) Entry(D.drawable.ic_text, R.string.export_text) { actions.dialog = Ask.ExportText(listOf(r)) }
        Part(R.string.group_order)
        Entry(D.drawable.ic_edit, R.string.rename) { actions.dialog = Ask.Rename(r) }
        Entry(D.drawable.ic_folder, R.string.folder) { actions.dialog = Ask.Folder(listOf(r)) }
        Entry(D.drawable.ic_tag, R.string.tags) { actions.dialog = Ask.Tags(listOf(r)) }
        if (r.locked) Entry(D.drawable.ic_lock, R.string.lock_remove) { actions.lock(ids, false) } else Entry(D.drawable.ic_lock, R.string.lock) { actions.dialog = Ask.Lock(listOf(r)) }
        Part(R.string.group_work)
        Entry(D.drawable.ic_cut, R.string.edit, onEdit)
        Entry(D.drawable.ic_text, if (r.words > 0) R.string.text_again else R.string.text_start) { actions.transcribe(ids) }
        Entry(D.drawable.ic_info, R.string.details) { actions.dialog = Ask.Details(r) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Hed.colors.deck)
        Act(D.drawable.ic_trash, stringResource(R.string.trash_move), tint = Hed.colors.rec) { open = false; onBack(); actions.trash(ids) }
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
private fun loop(playback: Playback, head: Head, length: Long) {
    val loop = playback.loop
    val at = head.ms.floatValue.toLong()
    when {
        loop == null -> playback.changeLoop(Tuning.Loop(at, null))
        loop.toMs != null -> playback.changeLoop(null)
        // Too short to hear, or backwards: start again from here.
        at < loop.fromMs + 300 -> playback.changeLoop(Tuning.Loop(at, null))
        else -> {
            playback.changeLoop(Tuning.Loop(loop.fromMs, minOf(at, length - 100)))
            head.put(loop.fromMs)
        }
    }
}

/** Left to right in every language, like the time axis. */
@Composable
private fun Controls(playback: Playback, head: Head, length: Long, stops: List<Stop>, onMark: () -> Unit) {
    var speed by rememberSaveable { mutableStateOf(false) }
    var skip by rememberSaveable { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // A loop that was begun ends with a tap here, wherever the owner is in the meantime.
        playback.loop?.let { l -> FilterChip(true, { loop(playback, head, length) }, { Text(stringResource(if (l.toMs == null) R.string.loop_to else R.string.loop_off), style = MaterialTheme.typography.bodyMedium) }) }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            // The beginning alone is not a place to look for.
            if (stops.any { it.ms > 1_000 }) Hops(stops, head, playback.speed)
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                val by = playback.skip
                val choose = stringResource(R.string.skip_choose)
                Side(D.drawable.ic_flag, stringResource(R.string.marker), stringResource(R.string.marker), onClick = onMark)
                Side(D.drawable.ic_back_10, "$by", pluralStringResource(R.plurals.skip_back, by, by), choose, { skip = true }) { head.step(-by * 1000L) }
                Button(
                    playback::toggle, Modifier.weight(1.5f).defaultMinSize(minHeight = 72.dp).widthIn(max = 220.dp), shape = Hed.buttonShape,
                    colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
                ) {
                    Icon(painterResource(if (playback.playing) D.drawable.ic_pause else D.drawable.ic_play), stringResource(if (playback.playing) R.string.pause else R.string.play), Modifier.size(30.dp))
                }
                Side(D.drawable.ic_forward_10, "$by", pluralStringResource(R.plurals.skip_forward, by, by), choose, { skip = true }) { head.step(by * 1000L) }
                Speed(playback) { speed = true }
            }
        }
    }
    @Composable
    fun Skips(onPicked: () -> Unit = {}) = Chips(skips, { it == playback.skip }, { "$it" }, one = stringResource(R.string.skip_title)) { playback.changeSkip(it); onPicked() }
    if (skip) Sheet(stringResource(R.string.skip_title), { skip = false }) { Skips { skip = false } }
    if (speed) Sheet(stringResource(R.string.speed_title), { speed = false }) {
        Chips(speeds, { it == playback.speed }, { speedText(it) }, one = stringResource(R.string.speed)) { playback.changeSpeed(it) }
        Part(R.string.skip_title)
        Skips()
        Option(playback.skipSilence, stringResource(R.string.skip_silence), stringResource(R.string.skip_silence_about)) { playback.changeSkipSilence(it) }
        Act(D.drawable.ic_restore, stringResource(playback.loop.let { if (it == null) R.string.loop_from else if (it.toMs == null) R.string.loop_to else R.string.loop_off }), stringResource(R.string.loop_about)) {
            speed = false
            loop(playback, head, length)
        }
    }
}

@Composable
private fun RowScope.Side(icon: Int, text: String, description: String, longLabel: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(Hed.buttonShape).combinedClickable(role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLong, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description }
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

/** What it plays at now, and the way to everything about how it plays. */
@Composable
private fun RowScope.Speed(playback: Playback, onOpen: () -> Unit) {
    val label = stringResource(R.string.speed_title)
    val now = speedText(playback.speed)
    Box(
        Modifier.weight(1f).clip(Hed.buttonShape).clickable(role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 64.dp).semantics(mergeDescendants = true) { contentDescription = label; stateDescription = now },
        contentAlignment = Alignment.Center,
    ) { Text(now, color = Hed.colors.ink,style = Hed.digits.merge(MaterialTheme.typography.titleMedium), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 17.sp)) }
}
