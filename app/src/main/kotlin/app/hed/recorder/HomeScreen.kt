package app.hed.recorder

import android.text.format.DateUtils
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Paragraph
import app.hed.audio.Profile
import app.hed.audio.Status
import app.hed.audio.Store
import app.hed.audio.Task
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.audio.plain
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.design.Hed
import app.hed.design.R as D
import app.hed.design.ScaledStrip
import app.hed.text.Gate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Filter {
    data object All : Filter
    data object Favorites : Filter
    /** The only place where locked recordings are seen. */
    data object Locked : Filter
    data class Folder(val name: String) : Filter
    data class Tag(val name: String) : Filter
}

/** What the list shows. Lives above the screens, so coming back from the player finds the same place. */
class LibraryState {
    val list = LazyListState()
    var query by mutableStateOf<String?>(null) // null: the search field is closed
    var filter by mutableStateOf<Filter>(Filter.All)
    var selected by mutableStateOf(emptySet<String>())
}

/** The list with its day headings, ready to draw. */
class Shown(val lines: List<Any>, val ids: List<String>, val query: String = "", /** The first paragraph in which a searched word was said. */ val said: Map<String, Int> = emptyMap())
class Day(val date: LocalDate, val seconds: Long)

private fun fits(r: Recording, filter: Filter) = r.deletedAt == 0L && r.locked == (filter == Filter.Locked) && when (filter) {
    Filter.All, Filter.Locked -> true
    Filter.Favorites -> r.favorite
    is Filter.Folder -> r.folder == filter.name
    is Filter.Tag -> filter.name in r.tagList
}

/** Recordings that are about what was searched, in other words. */
private class Near(val query: String, val found: List<Pair<Recording, Quote>> = emptyList())

internal fun arrange(all: List<Recording>, query: String?, filter: Filter, index: SearchIndex, find: (String) -> Map<String, Int>): Shown {
    val words = query?.trim()?.lowercase()?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
    val heard = words.map(find)
    val zone = ZoneId.systemDefault()
    val lines = ArrayList<Any>()
    val ids = ArrayList<String>()
    var day: LocalDate? = null
    var seconds = 0L
    var heading = 0
    fun close() {
        day?.let { lines[heading] = Day(it, seconds) }
    }
    for (r in all) {
        if (!fits(r, filter)) continue
        if (words.isNotEmpty()) {
            val t = index.text(r)
            if (words.indices.any { i -> words[i] !in t && r.id !in heard[i] }) continue
        }
        val d = Instant.ofEpochMilli(r.startedAt).atZone(zone).toLocalDate()
        if (d != day) {
            close()
            day = d
            seconds = 0
            heading = lines.size
            lines += d
        }
        seconds += r.keptSeconds
        lines += r
        ids += r.id
    }
    close()
    val said = HashMap<String, Int>()
    if (words.isNotEmpty()) for (id in ids) heard.firstNotNullOfOrNull { it[id] }?.let { said[id] = it }
    return Shown(lines, ids, query?.trim().orEmpty(), said)
}

@Composable
fun HomeScreen(
    s: Status, connected: Boolean, library: Library, denied: Boolean, all: List<Recording>?, state: LibraryState, playback: Playback, actions: Actions,
    onOpen: (Recording, searched: String?, atMs: Long?) -> Unit, onRecord: (String) -> Unit, onOpenRecording: () -> Unit, onSettings: () -> Unit, onTrash: () -> Unit, onCopies: () -> Unit, onBackup: () -> Unit, onRules: () -> Unit, onOptions: () -> Unit, locked: Int, onUnlock: (() -> Unit) -> Unit,
    onImport: () -> Unit, onUnlisten: () -> Unit, todos: List<Todo>, onTasks: () -> Unit, onAsk: (String?) -> Unit,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val store = library.store
    val active = s.phase == Status.Phase.RECORDING || s.phase == Status.Phase.PAUSED
    var profile by rememberSaveable { mutableStateOf(store.lastProfile) }
    var checking by rememberSaveable { mutableStateOf(false) }
    // null while the first look at the library is still running
    val index = remember(ctx) { SearchIndex(ctx) }
    val shown by produceState<Shown?>(null, all, state.query, state.filter) {
        if (all != null) value = withContext(Dispatchers.Default) {
            val from = System.nanoTime()
            arrange(all, state.query, state.filter, index, library::find).also { if (!state.query.isNullOrBlank()) Log.d("HED", "search among ${all.size}: ${(System.nanoTime() - from) / 1_000_000} ms") }
        }
    }
    // What means the same comes a moment later, under what has the words themselves.
    val near by produceState<Near>(Near(""), shown) {
        val q = shown?.query.orEmpty()
        if (value.query != q) value = Near(q)
        if (q.length < 3 || !Meanings.ready(ctx)) return@produceState
        delay(350)
        val here = shown!!.ids.toSet()
        val others = all.orEmpty().filter { it.id !in here && fits(it, state.filter) }.associateBy { it.id }
        value = Near(q, Meanings.find(ctx, library, q, others.keys, 6).mapNotNull { h ->
            library.transcript(h.recording)?.let { t -> beginning(t, h.paragraph) }?.let { quote -> others.getValue(h.recording) to quote }
        })
    }
    // A recording may be locked, moved or deleted, and another filter chosen, before the next answer. Whatever does not belong here now is not shown.
    val alike = remember(near, all, state.filter, shown) {
        if (near.query != shown?.query.orEmpty()) emptyList() else near.found.mapNotNull { (r, q) -> all?.find { it.id == r.id }?.takeIf { fits(it, state.filter) && it.id !in shown?.ids.orEmpty() }?.let { it to q } }
    }
    LaunchedEffect(all, state.query == null) { if (all != null && state.query != null) withContext(Dispatchers.Default) { all.forEach { ensureActive(); index.text(it) } } }
    val selection = state.selected.isNotEmpty()
    BackHandler(state.query != null) { state.query = null }
    BackHandler(selection) { state.selected = emptySet() }

    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).weight(1f)) {
            val list = shown
            val live = all?.any { it.deletedAt == 0L } == true || locked > 0
            if (selection) SelectionBar(all.orEmpty().filter { it.id in state.selected }, state, list, actions)
            else if (state.query != null) SearchBar(state)
            else TopBar(active || s.phase == Status.Phase.READY, live, state, { playback.pause(); checking = true }, onTrash, onOptions, onRules, onImport, onTasks, { onAsk(null) }) { actions.dialog = Ask.Back }
            // A search that reads like a question can be asked.
            val query = state.query?.trim().orEmpty()
            if (live && ' ' in query && Gate(ctx).thinks) Line(D.drawable.ic_search, stringResource(R.string.ask_this, query)) { onAsk(query) }
            // The end of the day: what was said today that somebody has to do.
            val fresh = remember(todos, all) { val today = all.orEmpty().filter { it.deletedAt == 0L && it.day() == LocalDate.now() }.mapTo(HashSet()) { it.id }; todos.count { it.recording in today && it.state == Task.State.SUGGESTED } }
            if (fresh > 0 && !selection && state.query == null) Line(D.drawable.ic_check, pluralStringResource(R.plurals.tasks_today, fresh, fresh), onTasks)
            // A backup that stopped working is worse than none, because nobody looks after it.
            val changed by Backups.changed.collectAsStateWithLifecycle()
            val trouble by produceState<Backups.Trouble?>(null, all, changed) { value = withContext(Dispatchers.IO) { Backups(ctx, store).trouble() } }
            if (trouble != null && !selection && state.query == null) Line(D.drawable.ic_warn, stringResource(when (trouble) { Backups.Trouble.LATE -> R.string.backup_late; Backups.Trouble.KEY -> R.string.backup_key_lost; else -> R.string.backup_nowhere }), onBackup)
            if (live) {
                Filters(all.orEmpty(), state, locked, onUnlock)
                Scale()
            }
            Problem(s, denied, onSettings)
            when {
                list == null -> Box(Modifier.weight(1f)) {
                    val late by produceState(false) { delay(600); value = true }
                    if (late) Text(stringResource(R.string.reading), Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
                }
                !live && s.phase != Status.Phase.SAVING -> Empty(Modifier.weight(1f), onCopies, onBackup, onImport)
                list.ids.isEmpty() && alike.isEmpty() && s.phase != Status.Phase.SAVING -> Text(
                    stringResource(if (state.query.isNullOrBlank()) R.string.filter_none else R.string.search_none),
                    Modifier.weight(1f).padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge,
                )
                else -> Recordings(list, alike, s.phase == Status.Phase.SAVING, state, playback, library, actions, onOpen, Modifier.weight(1f))
            }
            if (!selection) {
                if (active) Running(s, onOpenRecording) else {
                    if (playback.id != null) NowPlaying(playback, all?.find { it.id == playback.id }?.let { LocalContext.current.titleOf(it) } ?: playback.title) { all?.find { it.id == playback.id }?.let { onOpen(it, null, null) } }
                    val ready = s.phase == Status.Phase.READY
                    if (ready) Listening(s, onUnlisten)
                    Start(if (ready) s.profile else profile, { profile = it; store.lastProfile = it }, enabled = connected, back = if (ready) s.frames / s.rate else null) { playback.pause(); onRecord(profile) }
                }
            }
        }
    }
    if (checking) ReadinessSheet(store.profile(profile), store) { checking = false }
}

@Composable
private fun TopBar(busy: Boolean, live: Boolean, state: LibraryState, onCheck: () -> Unit, onTrash: () -> Unit, onOptions: () -> Unit, onRules: () -> Unit, onImport: () -> Unit, onTasks: () -> Unit, onAsk: () -> Unit, onBack: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.recordings), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (live) IconButton({ state.query = "" }) { Icon(painterResource(D.drawable.ic_search), stringResource(R.string.search)) }
        if (!busy) IconButton(onCheck) { Icon(painterResource(D.drawable.ic_ear), stringResource(R.string.check_title)) }
        Box {
            IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
            DropdownMenu(open, { open = false }) {
                if (live) DropdownMenuItem({ Text(stringResource(R.string.tasks)) }, { open = false; onTasks() }, leadingIcon = { Icon(painterResource(D.drawable.ic_check), null) })
                if (live) DropdownMenuItem({ Text(stringResource(R.string.ask_all)) }, { open = false; onAsk() }, leadingIcon = { Icon(painterResource(D.drawable.ic_search), null) })
                if (!busy) DropdownMenuItem({ Text(stringResource(R.string.back_title)) }, { open = false; onBack() }, leadingIcon = { Icon(painterResource(D.drawable.ic_back_10), null) })
                DropdownMenuItem({ Text(stringResource(R.string.import_files)) }, { open = false; onImport() }, leadingIcon = { Icon(painterResource(D.drawable.ic_import), null) })
                DropdownMenuItem({ Text(stringResource(R.string.rules)) }, { open = false; onRules() }, leadingIcon = { Icon(painterResource(D.drawable.ic_rules), null) })
                DropdownMenuItem({ Text(stringResource(R.string.trash)) }, { open = false; onTrash() }, leadingIcon = { Icon(painterResource(D.drawable.ic_trash), null) })
                DropdownMenuItem({ Text(stringResource(R.string.settings)) }, { open = false; onOptions() }, leadingIcon = { Icon(painterResource(D.drawable.ic_settings), null) })
            }
        }
    }
}

@Composable
private fun SearchBar(state: LibraryState) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ state.query = null }) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
        TextField(
            state.query.orEmpty(), { state.query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge, placeholder = { Text(stringResource(R.string.search_hint), color = Hed.colors.soft, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, unfocusedIndicatorColor = Hed.colors.deck,
            ),
        )
        if (!state.query.isNullOrEmpty()) IconButton({ state.query = "" }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.clear)) }
    }
}

@Composable
private fun SelectionBar(chosen: List<Recording>, state: LibraryState, shown: Shown?, actions: Actions) {
    var open by remember { mutableStateOf(false) }
    val ids = chosen.map { it.id }
    val allFavorite = chosen.all { it.favorite }
    fun done() { state.selected = emptySet() }
    Row(Modifier.fillMaxWidth().background(Hed.colors.deck).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(::done) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.cancel)) }
        Text(
            pluralStringResource(R.plurals.selected, ids.size, ids.size), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        IconButton({ actions.favorite(ids, !allFavorite); done() }) {
            Icon(painterResource(if (allFavorite) D.drawable.ic_star_on else D.drawable.ic_star), stringResource(if (allFavorite) R.string.favorite_remove else R.string.favorite_add))
        }
        IconButton({ actions.share(chosen) }) { Icon(painterResource(D.drawable.ic_share), stringResource(R.string.share)) }
        IconButton({ actions.trash(ids); done() }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.trash_move)) }
        Box {
            IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.folder)) }, { open = false; actions.dialog = Ask.Folder(chosen) }, leadingIcon = { Icon(painterResource(D.drawable.ic_folder), null) })
                DropdownMenuItem({ Text(stringResource(R.string.tags)) }, { open = false; actions.dialog = Ask.Tags(chosen) }, leadingIcon = { Icon(painterResource(D.drawable.ic_tag), null) })
                DropdownMenuItem({ Text(stringResource(R.string.export)) }, { open = false; actions.dialog = Ask.Export(chosen) }, leadingIcon = { Icon(painterResource(D.drawable.ic_import), null) })
                if (chosen.any { it.words == 0 }) DropdownMenuItem({ Text(stringResource(R.string.text_start)) }, { open = false; actions.transcribe(chosen.filter { it.words == 0 }.map { it.id }); done() }, leadingIcon = { Icon(painterResource(D.drawable.ic_text), null) })
                if (chosen.any { it.words > 0 }) DropdownMenuItem({ Text(stringResource(R.string.export_text)) }, { open = false; actions.dialog = Ask.ExportText(chosen.filter { it.words > 0 }) }, leadingIcon = { Icon(painterResource(D.drawable.ic_text), null) })
                if (chosen.size > 1) DropdownMenuItem({ Text(stringResource(R.string.join)) }, { open = false; actions.join(chosen); done() }, leadingIcon = { Icon(painterResource(D.drawable.ic_cut), null) })
                if (chosen.all { it.locked }) DropdownMenuItem({ Text(stringResource(R.string.lock_remove)) }, { open = false; actions.lock(ids, false); done() }, leadingIcon = { Icon(painterResource(D.drawable.ic_lock), null) })
                else DropdownMenuItem({ Text(stringResource(R.string.lock)) }, { open = false; actions.dialog = Ask.Lock(chosen); done() }, leadingIcon = { Icon(painterResource(D.drawable.ic_lock), null) })
                DropdownMenuItem({ Text(stringResource(R.string.select_all)) }, { open = false; state.selected = shown?.ids.orEmpty().toSet() }, leadingIcon = { Icon(painterResource(D.drawable.ic_check), null) })
            }
        }
    }
}

/** One thing worth a look, above the list. */
@Composable
private fun Line(icon: Int, text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = Hed.colors.tape)
    Text(text, color = Hed.colors.tape, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Appears once there is something to choose between. */
@Composable
private fun Filters(all: List<Recording>, state: LibraryState, locked: Int, onUnlock: (() -> Unit) -> Unit) {
    val options = remember(all, locked) {
        val live = all.filter { it.deletedAt == 0L && !it.locked }
        buildList {
            if (live.any { it.favorite }) add(Filter.Favorites)
            if (locked > 0) add(Filter.Locked)
            live.mapNotNull { it.folder }.distinct().sorted().forEach { add(Filter.Folder(it)) }
            live.flatMap { it.tagList }.distinct().sorted().forEach { add(Filter.Tag(it)) }
        }
    }
    LaunchedEffect(Guard.recordings) { if (!Guard.recordings && state.filter == Filter.Locked) { state.filter = Filter.All; state.selected = emptySet() } }
    LaunchedEffect(options) { if (state.filter != Filter.All && state.filter !in options) state.filter = Filter.All }
    if (options.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(Filter.All) + options).forEach { f ->
            val (icon, text) = when (f) {
                Filter.All -> null to stringResource(R.string.all)
                Filter.Favorites -> D.drawable.ic_star to stringResource(R.string.favorites)
                Filter.Locked -> D.drawable.ic_lock to stringResource(R.string.locked)
                is Filter.Folder -> D.drawable.ic_folder to f.name
                is Filter.Tag -> D.drawable.ic_tag to f.name
            }
            FilterChip(
                state.filter == f, { if (f == Filter.Locked) onUnlock { state.filter = f } else state.filter = f }, { Text(text, style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = icon?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } },
            )
        }
    }
}

@Composable
private fun Problem(s: Status, denied: Boolean, onSettings: () -> Unit) {
    val text = if (denied) R.string.mic_denied else when (s.problem) {
        "DISK_FULL" -> R.string.problem_full
        "WRITE_FAILED" -> R.string.problem_write
        "NO_SPACE" -> R.string.problem_no_space
        "NOT_ALLOWED" -> R.string.problem_not_allowed
        "SAVE_PENDING" -> R.string.problem_pending
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().background(Hed.colors.deck).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(text), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = Hed.colors.mark, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
        )
        if (denied) TextButton(onSettings) { Text(stringResource(R.string.open_settings)) }
    }
}

@Composable
private fun Empty(modifier: Modifier, onCopies: () -> Unit, onBackup: () -> Unit, onImport: () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.empty_text), Modifier.padding(top = 6.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyLarge)
        TextButton(onCopies, Modifier.padding(top = 10.dp), contentPadding = PaddingValues(0.dp)) {
            Icon(painterResource(D.drawable.ic_restore), null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.restore_title), style = MaterialTheme.typography.bodyLarge)
        }
        TextButton(onBackup, contentPadding = PaddingValues(0.dp)) {
            Icon(painterResource(D.drawable.ic_backup), null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.backup_restore), style = MaterialTheme.typography.bodyLarge)
        }
        TextButton(onImport, contentPadding = PaddingValues(0.dp)) {
            Icon(painterResource(D.drawable.ic_import), null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.import_files), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** An hour takes 60% of the width. Longer ones are drawn at the full width that is left. */
private const val HOUR = 0.6f

@Composable
private fun Scale() = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val c = Hed.colors
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val hour = maxWidth * HOUR
        val labels = listOf(0 to "0", 20 to stringResource(R.string.minutes_mark, 20), 40 to stringResource(R.string.minutes_mark, 40), 60 to stringResource(R.string.hour_mark))
            .filter { it.first % 60 == 0 || LocalDensity.current.fontScale < 1.4f } // large text needs the room
        labels.forEach { (m, text) -> Text(text, Modifier.offset(x = hour * m / 60), color = c.soft, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
    }
    HorizontalDivider(Modifier.padding(top = 6.dp), color = c.deck)
}

@Composable
private fun Recordings(shown: Shown, near: List<Pair<Recording, Quote>>, saving: Boolean, state: LibraryState, playback: Playback, library: Library, actions: Actions, onOpen: (Recording, String?, Long?) -> Unit, modifier: Modifier) {
    val job by Texts.now.collectAsStateWithLifecycle()
    val waiting by Texts.waiting.collectAsStateWithLifecycle()
    val res = LocalResources.current
    val swipes by Looks.swipes.collectAsStateWithLifecycle()
    fun swiped(r: Recording, s: Swipe) = when (s) {
        Swipe.NONE -> {}
        Swipe.TRASH -> actions.trash(listOf(r.id))
        Swipe.FAVORITE -> actions.favorite(listOf(r.id), !r.favorite)
        Swipe.SHARE -> actions.share(listOf(r))
        Swipe.TRANSCRIBE -> actions.transcribe(listOf(r.id))
    }
    LazyColumn(modifier, state.list, contentPadding = PaddingValues(bottom = 12.dp)) {
        if (saving) item(key = "saving") {
            Text(
                stringResource(R.string.saving), Modifier.padding(horizontal = 20.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium,
            )
        }
        items(shown.lines, key = { if (it is Day) it.date.toString() else (it as Recording).id }, contentType = { it is Day }) { line ->
            if (line is Day) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dayName(line.date), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                Text(res.duration(line.seconds), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
            } else {
                val r = line as Recording
                val paragraph = shown.said[r.id]
                val quote by produceState<Quote?>(null, r.id, r.stamp, shown.query, paragraph) { value = if (paragraph == null) null else library.transcript(r.id)?.let { quote(it, paragraph, shown.query) } }
                val progress = job
                val text = if (progress?.id == r.id) (if (progress.progress > 0.05f) stringResource(R.string.text_running, (progress.progress * 100).toInt()) else stringResource(R.string.text_begins)) else if (r.id in waiting) stringResource(R.string.text_waiting) else if (progress?.id == Thoughts.SUM + r.id) stringResource(R.string.sum_begins) else null
                val swiped = { s: Swipe -> swiped(r, s) }
                Swiping(if (state.selected.isEmpty()) swipes else Swipes(Swipe.NONE, Swipe.NONE), swiped) { Item(
                    r, quote, text, playback.id == r.id && playback.playing, r.id in state.selected, state.selected.isNotEmpty(),
                    onClick = {
                        if (state.selected.isEmpty()) onOpen(r, shown.query.takeIf { paragraph != null }, quote?.atMs) else state.selected = if (r.id in state.selected) state.selected - r.id else state.selected + r.id
                    },
                    onLong = { state.selected += r.id }, onDo = swiped,
                ) }
            }
        }
        if (near.isNotEmpty()) {
            item(key = "near") {
                Text(
                    stringResource(R.string.meaning_near), Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 2.dp).semantics { heading() },
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                )
            }
            items(near, key = { "near-" + it.first.id }) { (r, quote) ->
                Item(
                    r, quote, null, playback.id == r.id && playback.playing, r.id in state.selected, state.selected.isNotEmpty(),
                    onClick = { if (state.selected.isEmpty()) onOpen(r, null, quote.atMs) else state.selected = if (r.id in state.selected) state.selected - r.id else state.selected + r.id },
                    onLong = { state.selected += r.id }, onDo = { swiped(r, it) },
                )
            }
        }
    }
}

@Composable
fun dayName(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> DateUtils.formatDateTime(
            LocalContext.current, day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE,
        )
    }
}

@Composable
private fun Item(r: Recording, quote: Quote?, text: String?, playing: Boolean, chosen: Boolean, selecting: Boolean, onClick: () -> Unit, onLong: () -> Unit, onDo: (Swipe) -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val title = remember(r.stamp, r.title) { ctx.titleOf(r) } // a locked one gets its name back without a change in its files
    val dense = Hed.look.dense
    // What a swipe does is also said by name, for whoever does not see the list.
    val named = listOf(Swipe.FAVORITE to stringResource(if (r.favorite) R.string.favorite_remove else R.string.favorite_add), Swipe.SHARE to stringResource(R.string.share), Swipe.TRASH to stringResource(R.string.trash_move), Swipe.TRANSCRIBE to stringResource(R.string.text_start))
    Column(
        Modifier.fillMaxWidth().background(if (chosen || playing) c.deck else c.background)
            .combinedClickable(onClickLabel = if (selecting) null else stringResource(R.string.play), onLongClickLabel = stringResource(R.string.select_one), onLongClick = onLong, onClick = onClick)
            .semantics {
                if (selecting) selected = chosen else customActions = named.map { (s, name) -> CustomAccessibilityAction(name) { onDo(s); true } }
            }
            .padding(horizontal = 20.dp, vertical = if (dense) 5.dp else 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (chosen) Icon(painterResource(D.drawable.ic_check), null, Modifier.padding(end = 6.dp).size(18.dp), tint = c.tape)
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (r.locked) Icon(painterResource(D.drawable.ic_lock), stringResource(R.string.locked_one), Modifier.padding(start = 6.dp).size(16.dp), tint = c.soft)
            if (r.favorite) Icon(painterResource(D.drawable.ic_star_on), stringResource(R.string.favorites), Modifier.padding(start = 6.dp).size(16.dp), tint = c.mark)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.padding(top = if (dense) 2.dp else 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // The time label is outside the strip, so the scale above is a little wider. 0.8 brings both to the same measure.
                ScaledStrip(r.wave, r.keptSeconds / 3600f * HOUR / 0.8f, if (dense) 20.dp else 34.dp, Modifier.weight(1f))
                Text(clock(r.keptSeconds), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodySmall))
            }
        }
        val note = listOfNotNull(
            if (playing) stringResource(R.string.item_playing) else null,
            text,
            if (r.recovered) stringResource(R.string.item_recovered) else null,
            if (r.edited) stringResource(R.string.item_edited) else null,
            r.folder,
            r.tagList.takeIf { it.isNotEmpty() }?.joinToString(", "),
            if (r.markers > 0) pluralStringResource(R.plurals.markers, r.markers, r.markers) else null,
        ).joinToString(", ") { "\u2068$it\u2069" } // each part keeps its own direction, the line follows the screen
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
        if (note.isNotEmpty()) Text(note, color = if (playing) c.tape else c.soft, style = MaterialTheme.typography.bodySmall.copy(textDirection = direction), maxLines = 1, overflow = TextOverflow.Ellipsis)
        r.gist?.takeIf { quote == null }?.let { Text(it, Modifier.padding(top = 3.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium.along(it), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (quote != null) Text(quote.text(c.mark), Modifier.padding(top = 3.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium.along(quote.before + quote.hit + quote.after), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Lets go of a line that was pulled far enough, and it does what the owner chose for that side. */
@Composable
private fun Swiping(swipes: Swipes, onDo: (Swipe) -> Unit, content: @Composable () -> Unit) {
    val c = Hed.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val x = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    val act by rememberUpdatedState(onDo)
    fun side(at: Float) = if (at > 0) swipes.right else swipes.left
    fun far(at: Float) = kotlin.math.abs(at) > width * 0.3f
    Box(
        Modifier.onSizeChanged { width = it.width.coerceAtLeast(1) }.pointerInput(swipes) {
            if (swipes.right == Swipe.NONE && swipes.left == Swipe.NONE) return@pointerInput
            detectHorizontalDragGestures(
                onDragEnd = {
                    val at = x.value
                    if (far(at)) act(side(at))
                    scope.launch { x.animateTo(0f) }
                },
                onDragCancel = { scope.launch { x.animateTo(0f) } },
            ) { change, dx ->
                val next = (x.value + dx).coerceIn(-width * 0.45f, width * 0.45f)
                if (next != 0f && side(next) == Swipe.NONE) return@detectHorizontalDragGestures
                change.consume()
                if (far(next) && !far(x.value)) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                scope.launch { x.snapTo(next) }
            }
        },
    ) {
        val at = x.value
        if (at != 0f) Row(Modifier.matchParentSize().background(if (far(at)) c.tape else c.deck).padding(horizontal = 20.dp), if (at > 0) Arrangement.Absolute.Left else Arrangement.Absolute.Right, Alignment.CenterVertically) {
            val s = side(at)
            Icon(
                painterResource(when (s) { Swipe.TRASH -> D.drawable.ic_trash; Swipe.SHARE -> D.drawable.ic_share; Swipe.TRANSCRIBE -> D.drawable.ic_text; else -> D.drawable.ic_star }),
                stringResource(swipeName(s)), tint = if (far(at)) c.background else c.ink,
            )
        }
        Box(Modifier.absoluteOffset { IntOffset(x.value.roundToInt(), 0) }) { content() }
    }
}

/** The words around what was searched for, and when they were said. */
private class Quote(val before: String, val hit: String, val after: String, val atMs: Long) {
    fun text(color: Color) = buildAnnotatedString {
        append(before)
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(hit) }
        append(after)
    }
}

/** The first words of the place that was found. No word of it was searched, so none is marked. */
private fun beginning(t: Transcript, paragraph: Int): Quote? {
    val words = t.paragraphs.drop(paragraph).take(4).flatMap { it.words }.filter { it.text.isNotEmpty() }
    return if (words.isEmpty()) null else Quote(words.take(16).joinToString(" ") { it.text } + if (words.size > 16) " …" else "", "", "", words.first().from.toLong())
}

private fun quote(t: Transcript, paragraph: Int, query: String): Quote? {
    val words = t.paragraphs.getOrNull(paragraph)?.words?.filter { it.text.isNotEmpty() } ?: return null
    val wanted = plain(query).trim().split(' ')
    // A phrase if it is there, or else any of the words
    val phrase = Found(Transcript("", 0, listOf(Paragraph(words))), query).places.firstOrNull()
    val i = phrase?.second ?: words.indexOfFirst { w -> plain(w.text).let { p -> wanted.any { it.length > 1 && it in p } } }.coerceAtLeast(0)
    val last = phrase?.third ?: i
    val from = maxOf(0, i - 4)
    fun join(l: List<Word>) = l.joinToString(" ") { it.text }
    return Quote((if (from > 0) "… " else "") + join(words.subList(from, i)) + if (i > from) " " else "", join(words.subList(i, last + 1)), " " + join(words.subList(last + 1, minOf(words.size, last + 12))), words[i].from.toLong())
}

@Composable
private fun NowPlaying(playback: Playback, title: String, onOpen: () -> Unit) {
    val c = Hed.colors
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onOpen, Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            Text(
                if (playback.playing) stringResource(R.string.playing_now, title) else title,
                Modifier.fillMaxWidth(), color = c.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(playback::toggle) {
            Icon(painterResource(if (playback.playing) D.drawable.ic_pause else D.drawable.ic_play), stringResource(if (playback.playing) R.string.pause else R.string.play), tint = c.tape)
        }
        IconButton(playback::close) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.done)) }
    }
}

/** The microphone is open, so this stays in sight until it is turned off or a recording starts. */
@Composable
private fun Listening(s: Status, onStop: () -> Unit) {
    val c = Hed.colors
    val res = LocalResources.current
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(D.drawable.ic_ear), null, tint = c.mark)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(R.string.back_listening), color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (s.silencedSince > 0 || s.lostSince > 0) R.string.back_silent else R.string.back_state, res.backLength(s.backSeconds)),
                color = c.soft, style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(onStop) { Text(stringResource(R.string.back_off), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** [back] is how many seconds from before the tap the recording would include. */
@Composable
private fun Start(profile: String, onProfile: (String) -> Unit, enabled: Boolean, back: Long?, onRecord: () -> Unit) {
    val res = LocalResources.current
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onRecord, Modifier.weight(1f).defaultMinSize(minHeight = 64.dp), enabled = enabled, shape = Hed.buttonShape,
            colors = ButtonDefaults.buttonColors(Hed.colors.rec, Hed.colors.onRec, Hed.colors.rec, Hed.colors.onRec),
        ) {
            Icon(painterResource(D.drawable.ic_mic), null)
            Spacer(Modifier.width(10.dp))
            Text(if (back != null) stringResource(R.string.record_back, clock(back)) else stringResource(R.string.record_with, res.profileName(profile)), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
        if (back == null) Box {
            FilledTonalButton({ open = true }, Modifier.defaultMinSize(minHeight = 64.dp), shape = Hed.buttonShape) {
                Icon(painterResource(D.drawable.ic_tune), stringResource(R.string.profile))
            }
            DropdownMenu(open, { open = false }) {
                Profile.all.forEach { p ->
                    DropdownMenuItem(
                        {
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Text(res.profileName(p.id), style = MaterialTheme.typography.titleMedium)
                                Text(res.profileAbout(p.id), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        { onProfile(p.id); open = false },
                        trailingIcon = { if (p.id == profile) Icon(painterResource(D.drawable.ic_check), null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Running(s: Status, onOpen: () -> Unit) {
    val time = clock(s.frames / s.rate)
    val description = stringResource(R.string.back_to_recording)
    Button(
        onOpen, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).defaultMinSize(minHeight = 64.dp).semantics { contentDescription = description },
        shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.deck, Hed.colors.rec),
    ) {
        Text(
            if (s.phase == Status.Phase.PAUSED) stringResource(R.string.paused) + ", " + time else stringResource(R.string.recording_since, time),
            style = Hed.digits.merge(MaterialTheme.typography.labelLarge),
        )
    }
}
