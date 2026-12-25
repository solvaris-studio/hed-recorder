package app.hed.recorder

import android.content.Context
import android.os.Bundle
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.edit
import app.hed.audio.Paragraph
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.audio.plain
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.SmartFolder
import app.hed.data.SmartFolders
import app.hed.design.Hed
import app.hed.design.R as D
import app.hed.text.Gate
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which recordings are shown. All of it has to fit. [locked] is the only place where locked recordings are seen. */
data class Filter(val favorites: Boolean = false, val locked: Boolean = false, val folder: String? = null, val tag: String? = null, /** A smart folder, on top of the others. */ val smart: SmartFolder? = null)

enum class Order(val title: Int) {
    NEW(R.string.order_new), OLD(R.string.order_old), LONG(R.string.order_long), BIG(R.string.order_big), NAME(R.string.order_name);

    val byDate get() = this == NEW || this == OLD

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        fun of(ctx: Context) = entries.find { it.name == prefs(ctx).getString("order", null) } ?: NEW
        fun keep(ctx: Context, order: Order) = prefs(ctx).edit { putString("order", order.name) }
    }
}

/** What the list shows. Lives above the screens, so coming back from the player finds the same place. */
class LibraryState(order: Order = Order.NEW, line: Int = 0, offset: Int = 0) {
    val list = LazyListState(line, offset)
    var query by mutableStateOf<String?>(null) // null: the search field is closed
    var filter by mutableStateOf(Filter())
    var order by mutableStateOf(order)
    var selected by mutableStateOf(emptySet<String>())
    /** What was recorded a moment ago, while its name and its folder are offered. */
    var saved by mutableStateOf<String?>(null)

    /** For a screen that Android makes again after it ended the app. The order is a setting, and is read from there. */
    fun toBundle() = Bundle().apply {
        putString("query", query)
        putBoolean("favorites", filter.favorites); putBoolean("locked", filter.locked); putString("folder", filter.folder); putString("tag", filter.tag); putString("smart", filter.smart?.id)
        // Android takes only so much. A selection that large is left behind, and the rest is not.
        if (selected.size <= 2000) putStringArrayList("selected", ArrayList(selected))
        putString("saved", saved)
        putInt("line", list.firstVisibleItemIndex)
        putInt("offset", list.firstVisibleItemScrollOffset)
    }

    companion object {
        fun from(b: Bundle?, order: Order, smart: () -> List<SmartFolder> = { emptyList() }) = if (b == null) LibraryState(order) else LibraryState(order, b.getInt("line"), b.getInt("offset")).apply {
            query = b.getString("query")
            filter = Filter(b.getBoolean("favorites"), b.getBoolean("locked"), b.getString("folder"), b.getString("tag"), b.getString("smart")?.let { id -> smart().firstOrNull { it.id == id } })
            selected = b.getStringArrayList("selected")?.toSet().orEmpty()
            saved = b.getString("saved")
        }
    }
}

/** The list with its day headings, ready to draw. */
class Shown(val lines: List<Any>, val ids: List<String>, val query: String = "", /** The first paragraph in which a searched word was said. */ val said: Map<String, Int> = emptyMap(), val order: Order = Order.NEW)
class Day(val date: LocalDate, val seconds: Long)

private fun fits(r: Recording, f: Filter, today: LocalDate = LocalDate.now()) =
    r.deletedAt == 0L && r.locked == f.locked && (!f.favorites || r.favorite) && (f.folder == null || r.folder == f.folder) && (f.tag == null || f.tag in r.tagList) && f.smart?.fits(r, today, ZoneId.systemDefault()) != false

/** The first line of each month in a list that is ordered by date, and how many recordings the month has. */
internal class Month(val month: YearMonth, val line: Int, val count: Int)

internal fun months(lines: List<Any>): List<Month> {
    val out = ArrayList<Month>()
    lines.forEachIndexed { i, l ->
        if (l is Day) YearMonth.from(l.date).let { m -> if (out.lastOrNull()?.month != m) out += Month(m, i, 0) }
        else out.lastOrNull()?.let { out[out.size - 1] = Month(it.month, it.line, it.count + 1) }
    }
    return out
}

/** Recordings that are about what was searched, in other words. */
private class Near(val query: String, val smart: SmartFolder? = null, val found: List<Pair<Recording, Quote>> = emptyList())

internal fun arrange(all: List<Recording>, query: String?, filter: Filter, text: (Recording) -> String, find: (String) -> Map<String, Int>, order: Order = Order.NEW, name: (Recording) -> String = { it.title.orEmpty() }): Shown {
    fun split(t: String?) = t?.trim()?.lowercase()?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
    val typed = split(query)
    // A smart folder has words of its own, which are looked for exactly like what is typed.
    val words = split(filter.smart?.words) + typed
    val heard = words.map(find)
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val lines = ArrayList<Any>()
    val ids = ArrayList<String>()
    var day: LocalDate? = null
    var seconds = 0L
    var heading = 0
    fun close() {
        day?.let { lines[heading] = Day(it, seconds) }
    }
    val fitting = all.filter { r -> // the newest is first
        fits(r, filter, today) && (words.isEmpty() || text(r).let { t -> words.indices.all { i -> words[i] in t || r.id in heard[i] } })
    }
    val sorted = when (order) {
        Order.NEW -> fitting
        Order.OLD -> fitting.asReversed()
        Order.LONG -> fitting.sortedByDescending { it.keptSeconds }
        Order.BIG -> fitting.sortedByDescending { it.bytes }
        Order.NAME -> { val by = Collator.getInstance(); fitting.map { by.getCollationKey(name(it)) to it }.sortedBy { it.first }.map { it.second } }
    }
    if (!order.byDate) lines.addAll(sorted)
    for (r in sorted) {
        ids += r.id
        if (!order.byDate) continue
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
    }
    close()
    val said = HashMap<String, Int>()
    // Only what was typed is quoted under a recording.
    if (typed.isNotEmpty()) for (id in ids) heard.takeLast(typed.size).firstNotNullOfOrNull { it[id] }?.let { said[id] = it }
    return Shown(lines, ids, query?.trim().orEmpty(), said, order)
}

/** The page of the recordings. */
@Composable
fun ListScreen(
    saving: Boolean, library: Library, all: List<Recording>?, state: LibraryState, /** Null while a recording runs, because the microphone would hear it. */ playback: Playback?, actions: Actions,
    onOpen: (Recording, searched: String?, atMs: Long?) -> Unit, locked: Int, onUnlock: (() -> Unit) -> Unit, onCopies: () -> Unit, onBackup: () -> Unit, onImport: () -> Unit, onAsk: (String?) -> Unit, onGo: (Over) -> Unit,
    /** Recordings whose sound is kept and which are not finished, so they are in no list. */ unsaved: Int, onRetry: () -> Unit,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val store = library.store
    val scope = rememberCoroutineScope()
    var ordering by rememberSaveable { mutableStateOf(false) }
    // null while the first look at the library is still running
    val index = remember(ctx) { SearchIndex(ctx) }
    // "The last N days" of a smart folder moves at midnight.
    var day by remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) { day = LocalDate.now(); onPauseOrDispose {} }
    val shown by produceState<Shown?>(null, all, state.query, state.filter, state.order, day) {
        if (all != null) value = withContext(Dispatchers.Default) {
            val from = System.nanoTime()
            arrange(all, state.query, state.filter, index::text, library::find, state.order, ctx::titleOf).also { if (!state.query.isNullOrBlank()) Log.d("HED", "search among ${all.size}: ${(System.nanoTime() - from) / 1_000_000} ms") }
        }
    }
    // What means the same comes a moment later, under what has the words themselves.
    val near by produceState<Near>(Near(""), shown) {
        val q = shown?.query.orEmpty()
        val smart = state.filter.smart
        if (value.query != q || value.smart != smart) value = Near(q, smart)
        if (q.length < 3 || !Meanings.ready(ctx)) return@produceState
        delay(350)
        val here = shown!!.ids.toSet()
        // What is near in meaning has to be in the smart folder too, with its words.
        val inside = if (smart?.words.isNullOrBlank()) null else withContext(Dispatchers.Default) { arrange(all.orEmpty(), null, state.filter, index::text, library::find).ids.toSet() }
        val others = all.orEmpty().filter { it.id !in here && fits(it, state.filter) && inside?.contains(it.id) != false }.associateBy { it.id }
        value = Near(q, smart, Meanings.find(ctx, library, q, others.keys, 6).mapNotNull { h ->
            library.transcript(h.recording)?.let { t -> beginning(t, h.paragraph) }?.let { quote -> others.getValue(h.recording) to quote }
        })
    }
    // A recording may be locked, moved or deleted, and another filter chosen, before the next answer. Whatever does not belong here now is not shown.
    val alike = remember(near, all, state.filter, shown) {
        if (near.query != shown?.query.orEmpty() || near.smart != state.filter.smart) emptyList() else near.found.mapNotNull { (r, q) -> all?.find { it.id == r.id }?.takeIf { fits(it, state.filter) && it.id !in shown?.ids.orEmpty() }?.let { it to q } }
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
            else TopBar(live, state, { ordering = true }, onImport, onGo) { onAsk(null) }
            // A search that reads like a question can be asked.
            val query = state.query?.trim().orEmpty()
            if (live && ' ' in query && Gate(ctx).thinks) Line(D.drawable.ic_search, stringResource(R.string.ask_this, query)) { onAsk(query) }
            val changed by Backups.changed.collectAsStateWithLifecycle()
            val there by produceState(emptySet<String>(), all, changed) { value = withContext(Dispatchers.IO) { Backups(ctx, store).there() } }
            if (live) Filters(all.orEmpty(), state, locked, onUnlock)
            // Above whatever the list says, so that an empty one never hides it.
            if (unsaved > 0) Line(D.drawable.ic_warn, pluralStringResource(R.plurals.unsaved, unsaved, unsaved), onRetry)
            when {
                list == null -> Box(Modifier.weight(1f)) {
                    val late by produceState(false) { delay(600); value = true }
                    if (late) Text(stringResource(R.string.reading), Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
                }
                !live && !saving && unsaved == 0 -> Empty(Modifier.weight(1f), onCopies, onBackup, onImport)
                list.ids.isEmpty() && alike.isEmpty() && !saving && (live || unsaved == 0) -> Text(
                    stringResource(if (state.query.isNullOrBlank()) R.string.filter_none else R.string.search_none),
                    Modifier.weight(1f).padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge,
                )
                else -> Recordings(list, alike, saving, state, playback, there, library, actions, onOpen, Modifier.weight(1f))
            }
        }
    }
    if (ordering) Ordering(state.order, shown?.takeIf { it.order.byDate }?.lines.orEmpty(), { ordering = false }, {
        Order.keep(ctx, it)
        state.order = it
        scope.launch { state.list.scrollToItem(0) }
    }) { scope.launch { state.list.scrollToItem(it + if (saving) 1 else 0) } }
}

/** The order of the list, and in a long one the way to a month. */
@Composable
private fun Ordering(order: Order, lines: List<Any>, onDone: () -> Unit, onOrder: (Order) -> Unit, onLine: (Int) -> Unit) = Sheet(stringResource(R.string.order), onDone) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Order.entries.forEach { o -> FilterChip(o == order, { onOrder(o); onDone() }, { Text(stringResource(o.title), style = MaterialTheme.typography.bodyLarge) }, Modifier.semantics { role = Role.RadioButton }) }
    }
    val months = remember(lines) { months(lines) }
    if (months.size > 1) {
        Part(R.string.order_month)
        val names = DateTimeFormatter.ofPattern("LLLL yyyy", LocalResources.current.configuration.locales[0])
        months.forEach { m ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onLine(m.line); onDone() }.defaultMinSize(minHeight = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(names.format(m.month), style = MaterialTheme.typography.bodyLarge)
                Text(pluralStringResource(R.plurals.recordings_count, m.count, m.count), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TopBar(live: Boolean, state: LibraryState, onOrder: () -> Unit, onImport: () -> Unit, onGo: (Over) -> Unit, onAsk: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.recordings), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (live) IconButton({ state.query = "" }) { Icon(painterResource(D.drawable.ic_search), stringResource(R.string.search)) }
        if (live) IconButton(onOrder) { Icon(painterResource(D.drawable.ic_sort), stringResource(R.string.order)) }
        Box {
            IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
            DropdownMenu(open, { open = false }) {
                @Composable
                fun Entry(icon: Int, text: Int, onClick: () -> Unit) = DropdownMenuItem({ Text(stringResource(text)) }, { open = false; onClick() }, leadingIcon = { Icon(painterResource(icon), null) })
                if (live) Entry(D.drawable.ic_search, R.string.ask_all, onAsk)
                if (live) Entry(D.drawable.ic_folder, R.string.folders_tags) { onGo(Over.FOLDERS) }
                Entry(D.drawable.ic_import, R.string.import_files, onImport)
                Entry(D.drawable.ic_computer, R.string.transfer_title) { onGo(Over.TRANSFER) }
                Entry(D.drawable.ic_storage, R.string.storage) { onGo(Over.STORAGE) }
                Entry(D.drawable.ic_trash, R.string.trash) { onGo(Over.TRASH) }
            }
        }
    }
}

@Composable
private fun SearchBar(state: LibraryState) {
    val focus = remember { FocusRequester() }
    // Not over what was typed before the screen was turned: the keyboard would cover what was found.
    LaunchedEffect(Unit) { if (state.query.isNullOrEmpty()) focus.requestFocus() }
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
            pluralStringResource(R.plurals.selected, ids.size, ids.size) + ", " + LocalResources.current.duration(chosen.sumOf { it.keptSeconds }), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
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
                DropdownMenuItem({ Text(stringResource(R.string.export)) }, { open = false; actions.export(chosen) }, leadingIcon = { Icon(painterResource(D.drawable.ic_import), null) })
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
internal fun Line(icon: Int, text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = Hed.colors.tape)
    Text(text, color = Hed.colors.tape, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Appears once there is something to choose between. */
@Composable
private fun Filters(all: List<Recording>, state: LibraryState, locked: Int, onUnlock: (() -> Unit) -> Unit) {
    val live = remember(all) { all.filter { it.deletedAt == 0L && !it.locked } }
    val folders = remember(live) { live.mapNotNull { it.folder }.distinct().sorted() }
    val tags = remember(live) { live.flatMap { it.tagList }.distinct().sorted() }
    val favorites = live.any { it.favorite }
    val saved by SmartFolders.of(LocalContext.current.filesDir).all.collectAsStateWithLifecycle()
    val smart = remember(saved) { saved.byName() }
    val f = state.filter
    LaunchedEffect(Guard.recordings) { if (!Guard.recordings && state.filter.locked) { state.filter = Filter(); state.selected = emptySet() } }
    // The last recording of a folder may leave it while the folder is shown.
    LaunchedEffect(folders, tags, favorites, locked, f, smart) {
        // A smart folder that was changed is taken as it is now, and one that was deleted is let go.
        state.filter = Filter(f.favorites && favorites, f.locked && locked > 0, f.folder?.takeIf { f.locked || it in folders }, f.tag?.takeIf { f.locked || it in tags }, f.smart?.let { s -> smart.firstOrNull { it.id == s.id } })
    }
    if (folders.isEmpty() && tags.isEmpty() && !favorites && locked == 0 && smart.isEmpty()) return
    @Composable
    fun Chip(on: Boolean, icon: Int?, text: String, onClick: () -> Unit) = FilterChip(
        on, onClick, { Text(text, style = MaterialTheme.typography.bodyMedium) }, leadingIcon = icon?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } },
    )
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(f == Filter(), null, stringResource(R.string.all)) { state.filter = Filter() }
        if (favorites) Chip(f.favorites, D.drawable.ic_star, stringResource(R.string.favorites)) { state.filter = f.copy(favorites = !f.favorites, locked = false) }
        if (locked > 0) Chip(f.locked, D.drawable.ic_lock, stringResource(R.string.locked)) { if (f.locked) state.filter = Filter() else onUnlock { state.filter = Filter(locked = true) } }
        smart.forEach { s ->
            val on = f.smart?.id == s.id
            Chip(on, D.drawable.ic_search, s.name) { state.filter = if (on) f.copy(smart = null) else f.copy(smart = s, locked = false) }
        }
        folders.forEach { n -> Chip(f.folder == n, D.drawable.ic_folder, n) { state.filter = f.copy(folder = n.takeIf { f.folder != n }, locked = false) } }
        tags.forEach { n -> Chip(f.tag == n, D.drawable.ic_tag, n) { state.filter = f.copy(tag = n.takeIf { f.tag != n }, locked = false) } }
    }
}

@Composable
private fun Empty(modifier: Modifier, onCopies: () -> Unit, onBackup: () -> Unit, onImport: () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.empty_list), Modifier.padding(top = 6.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyLarge)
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

@Composable
private fun Recordings(shown: Shown, near: List<Pair<Recording, Quote>>, saving: Boolean, state: LibraryState, /** Null while a recording runs, because the microphone would hear it. */ playback: Playback?, /** What is backed up as it is now. */ there: Set<String>, library: Library, actions: Actions, onOpen: (Recording, String?, Long?) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val job by Texts.now.collectAsStateWithLifecycle()
    val waiting by Texts.waiting.collectAsStateWithLifecycle()
    val res = LocalResources.current
    val swipes by Looks.swipes.collectAsStateWithLifecycle()
    // In place of playing, one without its sound here offers to bring it back.
    fun play(r: Recording) { if (r.away) actions.bring(listOf(r.id)) else if (playback?.id == r.id) playback.toggle() else playback?.open(r, ctx.titleOf(r), play = true, null) }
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
            if (line is Day) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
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
                    r, quote, text, !shown.order.byDate, playback?.id == r.id && playback.playing, r.id in there, r.id in state.selected, state.selected.isNotEmpty(), if (playback == null) null else ({ play(r) }),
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
                    r, quote, null, true, playback?.id == r.id && playback.playing, r.id in there, r.id in state.selected, state.selected.isNotEmpty(), if (playback == null) null else ({ play(r) }),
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

/** Name and length, and under them when it was, where it belongs and what it already has. */
@Composable
private fun Item(
    r: Recording, quote: Quote?, text: String?, /** No heading above says the day. */ dated: Boolean, playing: Boolean, there: Boolean, chosen: Boolean, selecting: Boolean, onPlay: (() -> Unit)?, onClick: () -> Unit, onLong: () -> Unit, onDo: (Swipe) -> Unit,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val res = LocalResources.current
    val name = r.title ?: res.profileName(r.profile) // the time is in the line below
    val dense = Hed.look.dense
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // What a swipe does is also said by name, for whoever does not see the list.
    val named = listOf(Swipe.FAVORITE to stringResource(if (r.favorite) R.string.favorite_remove else R.string.favorite_add), Swipe.SHARE to stringResource(R.string.share), Swipe.TRASH to stringResource(R.string.trash_move), Swipe.TRANSCRIBE to stringResource(R.string.text_start))
    Row(
        Modifier.fillMaxWidth().background(if (chosen || playing) c.deck else c.background)
            .combinedClickable(onClickLabel = if (selecting) null else stringResource(R.string.open), onLongClickLabel = stringResource(R.string.select_one), onLongClick = onLong, onClick = onClick)
            .semantics {
                if (selecting) selected = chosen else customActions = named.map { (s, name) -> CustomAccessibilityAction(name) { onDo(s); true } }
            }
            .padding(start = 14.dp, end = 20.dp, top = if (dense) 2.dp else 6.dp, bottom = if (dense) 2.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val round = Modifier.size(if (dense) 34.dp else 40.dp).background(if (chosen) c.tape else if (playing) c.background else c.deck, CircleShape)
        if (selecting) Box(Modifier.size(48.dp), Alignment.Center) {
            Box(round, Alignment.Center) { if (chosen) Icon(painterResource(D.drawable.ic_check), null, Modifier.size(20.dp), tint = c.background) }
        } else IconButton(onPlay ?: {}, enabled = onPlay != null) {
            Box(round, Alignment.Center) {
                // With the time, so that two recordings without a name do not sound alike.
                val spoken = remember(r, ctx, res) { ctx.titleOf(r) }
                Icon(
                    painterResource(if (r.away) D.drawable.ic_restore else if (playing) D.drawable.ic_pause else D.drawable.ic_play),
                    stringResource(if (r.away) R.string.away_bring_item else if (playing) R.string.item_pause else R.string.item_play, spoken),
                    Modifier.size(20.dp), tint = if (onPlay == null) c.soft else c.tape,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(name, Modifier.weight(1f), color = c.ink, style = MaterialTheme.typography.titleMedium.named(name), maxLines = if (LocalDensity.current.fontScale >= 1.5f) 2 else 1, overflow = TextOverflow.Ellipsis)
                Text(clock(r.keptSeconds), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val note = listOfNotNull(
                    remember(r.startedAt, ctx, dated) { if (dated) ctx.shortDateOf(r) else ctx.timeOf(r) }, text,
                    if (r.recovered) stringResource(R.string.item_recovered) else null,
                    if (r.edited) stringResource(R.string.item_edited) else null,
                    r.folder,
                    r.tagList.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    if (r.markers > 0) pluralStringResource(R.plurals.markers, r.markers, r.markers) else null,
                ).joinToString(", ") { "\u2068$it\u2069" } // each part keeps its own direction, the line follows the screen
                val direction = if (rtl) TextDirection.Rtl else TextDirection.Ltr
                Text(note, Modifier.weight(1f), color = if (text != null) c.tape else c.soft, style = MaterialTheme.typography.bodyMedium.copy(textDirection = direction), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r.favorite) Sign(D.drawable.ic_star_on, R.string.favorites, c.mark)
                if (r.locked) Sign(D.drawable.ic_lock, R.string.locked_one)
                if (r.words > 0) Sign(D.drawable.ic_text, R.string.item_text)
                if (r.away) Sign(D.drawable.ic_cloud, R.string.away_mark) else if (there) Sign(D.drawable.ic_backup, R.string.item_backed)
            }
            r.gist?.takeIf { quote == null && !dense }?.let { Text(it, color = c.soft, style = MaterialTheme.typography.bodyMedium.along(it), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (quote != null) Text(quote.text(c.mark), Modifier.padding(top = 3.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium.along(quote.before + quote.hit + quote.after), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Sign(icon: Int, text: Int, tint: Color = Hed.colors.soft) = Icon(painterResource(icon), stringResource(text), Modifier.size(16.dp), tint = tint)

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
