package app.hed.recorder

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.data.Group
import app.hed.data.Library
import app.hed.data.Named
import app.hed.data.Recording
import app.hed.data.Renaming
import app.hed.data.groups
import app.hed.data.named
import app.hed.design.Hed
import app.hed.rules.Do
import app.hed.rules.Rule
import app.hed.rules.Step
import app.hed.rules.Went
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import app.hed.design.R as D

/** Changes a name in all the recordings that have it. It belongs to the app and not to the page, so closing the page does not stop it. */
internal object Renames {
    data class Now(val done: Int, val of: Int)
    /** What came of the last one, for as long as the page offers to take it back. Without [what] it was not completed. */
    class Last(val what: Renaming? = null, val merged: Boolean = false, val back: suspend () -> Unit = {})

    val now = MutableStateFlow<Now?>(null)
    val last = MutableStateFlow<Last?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(ctx: Context, r: Renaming, merged: Boolean) {
        val app = ctx.applicationContext
        work(r.ids.size) {
            val library = Library.get(app)
            val before = library.folders.value.toSet()
            if (r.what == Named.FOLDER) library.folders(r::names)
            val after = library.folders.value.toSet()
            // The rules first, so that none of them brings the old name back meanwhile.
            val rules = if (r.to == null) emptyList() else follow(app, r)
            val back = change(library, listOf(r))
            Last(r, merged) {
                library.folders { (it - (after - before) + (before - after)).distinct() }
                rules.forEach { it() }
                change(library, back)
            }
        }
    }

    /** A new folder, with nothing in it yet. */
    fun add(ctx: Context, name: String) {
        val library = Library.get(ctx)
        scope.launch {
            try {
                library.folders { it + name }
            } catch (_: IOException) {
                last.value = Last()
            }
        }
    }

    fun undo(l: Last) = work(l.what?.ids.orEmpty().size) {
        l.back()
        null
    }

    private fun work(of: Int, what: suspend () -> Last?) {
        if (!now.compareAndSet(null, Now(0, of))) return
        last.value = null
        scope.launch {
            last.value = try {
                what()
            } catch (e: Exception) {
                Log.w("HED", "renaming: ${e.javaClass.simpleName}")
                Last()
            }
            now.value = null
        }
    }

    private suspend fun change(library: Library, all: List<Renaming>): List<Renaming> {
        if (all.all { it.ids.isEmpty() }) return emptyList()
        val back = library.rename(all) { n -> now.update { it?.copy(done = n) } }
        Texts.ready.update { (it + back.flatMap(Renaming::ids)).distinct() } // the copies outside the app follow
        return back
    }

    private fun Step.with(r: Renaming) = when {
        what == Do.FOLDER && r.what == Named.FOLDER && text == r.from -> copy(text = r.to!!)
        what == Do.TAGS && r.what == Named.TAG -> copy(text = r.names(text.split('\n')).joinToString("\n"))
        else -> this
    }

    /** What is still to be done is done with the new name, and taking back a step looks for what it gave. */
    private fun Went.with(r: Renaming) = copy(step = step.with(r), before = before?.let { step.copy(text = it).with(r).text })

    /** The rules that give the old name give the new one. Returns what puts them back, where nobody changed them since. */
    private fun follow(ctx: Context, r: Renaming): List<() -> Unit> {
        val rules = Automation.rules(ctx)
        val back = mutableListOf<() -> Unit>()
        for (old in rules.all()) {
            val new = old.steps.map { it.with(r) }
            if (new == old.steps) continue
            Automation.save(ctx, old.copy(steps = new))
            back += { rules.all().firstOrNull { it.id == old.id && it.steps == new }?.let { Automation.save(ctx, it.copy(steps = old.steps)) } }
        }
        for (old in rules.journal()) {
            val new = old.went.map { it.with(r) }
            if (new == old.went) continue
            rules.update(old.id) { e -> e.copy(went = e.went.map { it.with(r) }) }
            back += { rules.update(old.id) { e -> e.copy(went = e.went.mapIndexed { i, w -> if (w.step == new[i].step && w.before == new[i].before) w.copy(step = old.went[i].step, before = old.went[i].before) else w }) } }
        }
        return back
    }
}

/** What the page asks about. */
private sealed interface Doing {
    data object New : Doing
    class Name(val what: Named, val of: Group) : Doing
    /** Which one to merge with. */
    class Into(val what: Named, val of: Group) : Doing
    /** [typed]: the owner wrote a name that is taken. */
    class Merge(val what: Named, val of: Group, val to: String, val typed: Boolean) : Doing
    class Remove(val what: Named, val of: Group) : Doing
}

/** All the folders and the tags. [hidden]: how many locked recordings are not in [all], because they are not open now. */
@Composable
fun FoldersScreen(all: List<Recording>, actions: Actions, onOpen: (folder: String?, tag: String?) -> Unit, hidden: Int = 0, /** A recording is running or being saved. A name that changes now would come back with it. */ busy: Boolean = false, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val made by Library.get(ctx).folders.collectAsStateWithLifecycle()
    val now by Renames.now.collectAsStateWithLifecycle()
    val last by Renames.last.collectAsStateWithLifecycle()
    val folders = remember(all, made) { groups(all, Named.FOLDER, made) }
    val tags = remember(all) { groups(all, Named.TAG) }
    var doing by remember { mutableStateOf<Doing?>(null) }
    Page(stringResource(R.string.folders_tags), onBack) {
        now?.takeIf { it.of > 50 }?.let { n ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                LinearProgressIndicator({ n.done.toFloat() / n.of }, Modifier.fillMaxWidth(), color = Hed.colors.tape, trackColor = Hed.colors.deck)
                Text(stringResource(R.string.order_progress, n.done, n.of), Modifier.padding(top = 4.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
            }
        }
        last?.let { Came(it, busy) }
        if (busy) Said(stringResource(R.string.order_busy))
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Heading(R.string.order_folders) }
            if (folders.isEmpty()) item { Said(stringResource(R.string.order_folders_none)) }
            items(folders, { "folder ${it.name}" }) { g -> Name(g, Named.FOLDER, now == null && !busy, folders.size > 1, { onOpen(g.name, null) }) { doing = it } }
            item { Column(Modifier.padding(horizontal = 20.dp)) { Act(D.drawable.ic_folder, stringResource(R.string.folder_new)) { doing = Doing.New } } }
            item { Heading(R.string.tags) }
            if (tags.isEmpty()) item { Said(stringResource(R.string.order_tags_none)) }
            items(tags, { "tag ${it.name}" }) { g -> Name(g, Named.TAG, now == null && !busy, tags.size > 1, { onOpen(null, g.name) }) { doing = it } }
            if (hidden > 0) item { Said(pluralStringResource(R.plurals.order_hidden, hidden, hidden)) }
        }
    }
    val close = { doing = null }
    fun rename(what: Named, of: Group, to: String?, merged: Boolean = false) {
        val here = (if (what == Named.FOLDER) folders else tags).firstOrNull { it.name == of.name } ?: return // another recording may have joined while the question was open
        Renames.start(ctx, Renaming(what, of.name, to, here.ids), merged)
    }
    when (val d = doing) {
        null -> {}
        Doing.New -> {
            val taken = stringResource(R.string.order_taken_folder)
            TextDialog(stringResource(R.string.folder_new), "", stringResource(R.string.name), close) { typed ->
                val name = named(typed)
                if (folders.any { it.name == name }) actions.notice = taken else if (name.isNotEmpty()) Renames.add(ctx, name)
            }
        }
        is Doing.Name -> TextDialog(stringResource(R.string.rename), d.of.name, stringResource(R.string.name), close) { typed ->
            val name = named(typed)
            if (name.isEmpty() || name == d.of.name) return@TextDialog
            if ((if (d.what == Named.FOLDER) folders else tags).any { it.name == name }) doing = Doing.Merge(d.what, d.of, name, typed = true) else rename(d.what, d.of, name)
        }
        is Doing.Into -> AlertDialog(
            close, { TextButton(close) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.order_into_title, d.of.name), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (g in if (d.what == Named.FOLDER) folders else tags) if (g.name != d.of.name) Act(icon(d.what), g.name) { doing = Doing.Merge(d.what, d.of, g.name, typed = false) }
                }
            },
        )
        is Doing.Merge -> {
            val n = d.of.ids.size
            val taken = if (!d.typed) null else stringResource(if (d.what == Named.FOLDER) R.string.order_taken_folder else R.string.order_taken_tag)
            val what = if (n == 0) stringResource(R.string.order_merge_empty, d.of.name) else pluralStringResource(if (d.what == Named.FOLDER) R.plurals.order_merge_folder else R.plurals.order_merge_tag, n, n, d.to, d.of.name)
            Sure(stringResource(R.string.order_merge_title, d.of.name, d.to), listOfNotNull(taken, what, away(d.of), stringResource(R.string.order_can_undo)), R.string.order_merge, close) { rename(d.what, d.of, d.to, merged = true) }
        }
        is Doing.Remove -> {
            val n = d.of.ids.size
            val folder = d.what == Named.FOLDER
            val by by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { Automation.rules(ctx).all().filter { it.gives(d.what, d.of.name) }.map { nameOf(ctx, it) } } }
            Sure(
                stringResource(if (folder) R.string.order_remove_folder else R.string.order_remove_tag, d.of.name),
                listOfNotNull(
                    if (n == 0) null else pluralStringResource(if (folder) R.plurals.order_stay_folder else R.plurals.order_stay_tag, n, n), away(d.of),
                    if (by.isEmpty()) null else pluralStringResource(R.plurals.order_rules, by.size, by.size, if (by.size == 1) by[0] else by.joinToString(", ") { "\u2068$it\u2069" }), stringResource(R.string.order_can_undo),
                ),
                R.string.order_remove, close,
            ) { rename(d.what, d.of, null) }
        }
    }
}

private fun icon(what: Named) = if (what == Named.FOLDER) D.drawable.ic_folder else D.drawable.ic_tag

private fun Rule.gives(what: Named, name: String) = if (what == Named.FOLDER) step(Do.FOLDER)?.text == name else name in step(Do.TAGS)?.text?.split('\n').orEmpty()

/** The number in a question may be larger than the one in the list, so it says why. */
@Composable
private fun away(g: Group): String? = (g.ids.size - g.count).takeIf { it > 0 && g.count > 0 }?.let { pluralStringResource(R.plurals.order_also_away, it, it) }

@Composable
private fun Said(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Sure(title: String, text: List<String>, yes: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onYes() }) { Text(stringResource(yes)) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = { Text(text.joinToString("\n\n"), Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyLarge) },
)

@Composable
private fun Came(l: Renames.Last, busy: Boolean) = Row(
    Modifier.fillMaxWidth().background(Hed.colors.deck).padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
) {
    val what = l.what
    Text(
        when {
            what == null -> stringResource(R.string.order_failed)
            what.to == null -> stringResource(R.string.order_removed, what.from!!)
            else -> stringResource(if (l.merged) R.string.order_merged else R.string.order_renamed, what.from!!, what.to!!)
        },
        Modifier.weight(1f).padding(vertical = 8.dp), color = if (what == null) Hed.colors.mark else Hed.colors.ink, style = MaterialTheme.typography.bodyMedium,
    )
    if (what != null) TextButton({ Renames.undo(l) }, enabled = !busy) { Text(stringResource(R.string.undo)) }
    IconButton({ Renames.last.value = null }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.done)) }
}

@Composable
private fun Name(g: Group, what: Named, free: Boolean, others: Boolean, onOpen: () -> Unit, onDo: (Doing) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(g.count > 0, stringResource(R.string.order_show), onClick = onOpen).defaultMinSize(minHeight = 56.dp).padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val res = LocalResources.current
    var open by remember { mutableStateOf(false) }
    Icon(painterResource(icon(what)), null, tint = Hed.colors.tape)
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        Text(g.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            if (g.count > 0) pluralStringResource(R.plurals.order_count, g.count, g.count, res.duration(g.seconds)) else if (g.ids.isEmpty()) stringResource(R.string.order_empty) else pluralStringResource(R.plurals.order_away, g.ids.size, g.ids.size),
            color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall,
        )
    }
    Box {
        IconButton({ open = true }, enabled = free) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.order_more, g.name)) }
        DropdownMenu(open, { open = false }) {
            @Composable
            fun Entry(icon: Int, text: Int, to: Doing) = DropdownMenuItem({ Text(stringResource(text)) }, { open = false; onDo(to) }, leadingIcon = { Icon(painterResource(icon), null) })
            Entry(D.drawable.ic_edit, R.string.rename, Doing.Name(what, g))
            if (others) Entry(icon(what), R.string.order_into, Doing.Into(what, g))
            Entry(D.drawable.ic_close, R.string.order_remove, Doing.Remove(what, g))
        }
    }
}
