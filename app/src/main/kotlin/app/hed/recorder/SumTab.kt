package app.hed.recorder

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Claim
import app.hed.audio.Insight
import app.hed.audio.Task
import app.hed.audio.Written
import app.hed.audio.profileName
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.design.Hed
import app.hed.text.Gate
import java.time.LocalDate
import java.time.ZoneId
import app.hed.design.R as D

/** What is still open from the meetings before this one: everything from the last one, and from older ones what the owner accepted. */
fun openBefore(all: List<Recording>, todos: List<Todo>, r: Recording): List<Todo> {
    // The same folder, or the same name without the number or the date in it
    fun series(x: Recording) = x.folder ?: x.title?.replace(Regex("[\\p{Punct}\\d]+"), " ")?.trim()?.takeIf { it.length > 2 }
    val same = series(r) ?: return emptyList()
    val before = all.filter { it.deletedAt == 0L && it.startedAt < r.startedAt && (it.folder == null) == (r.folder == null) && series(it) == same }.sortedByDescending { it.startedAt }
    val last = before.firstOrNull()?.id ?: return emptyList()
    val ids = before.mapTo(HashSet()) { it.id }
    return todos.filter { it.recording in ids && (it.state == Task.State.ACCEPTED || it.state == Task.State.SUGGESTED && it.recording == last) }
}

/** What the computer at home made of the words. Every line says when it was said, and a tap plays it. */
@Composable
fun SumTab(
    r: Recording, all: List<Recording>, todos: List<Todo>, library: Library, actions: Actions, onAsk: () -> Unit, onGo: (Int) -> Unit, onOpen: (Recording, Long) -> Unit, modifier: Modifier,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    // The first value tells apart "still reading" from "there is none".
    val read by produceState<Pair<Boolean, Insight?>>(false to null, r.id, r.stamp) { value = true to library.insight(r.id) }
    val insight = read.second
    val texts by produceState(emptyList<Written>(), r.id, r.stamp) { value = library.written(r.id) }
    LaunchedEffect(actions.jump) { actions.jump?.let { (id, ms) -> actions.jump = null; if (id == r.id) onGo(ms) } }
    val key = Thoughts.SUM + r.id
    val now by Texts.now.collectAsStateWithLifecycle()
    val waiting by Texts.waiting.collectAsStateWithLifecycle()
    val failed by Texts.failed.collectAsStateWithLifecycle()
    val busy = now?.id == key || key in waiting
    val gate = remember(now == null) { Gate(ctx) }
    val before = remember(all, todos, r.id, r.folder, r.title) { openBefore(all, todos, r) }
    val mine = todos.filter { it.recording == r.id && it.state != Task.State.REJECTED }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
        if (gate.active) item { AllowNearby(Modifier.padding(horizontal = 20.dp)) }
        if (before.isNotEmpty()) {
            item { Heading(R.string.sum_before) }
            items(before) { t -> all.find { it.id == t.recording }?.let { from -> TaskLine(t, isolated(ctx.titleOf(from)) + ", " + shortDay(from.startedAt), { onOpen(from, t.atMs.toLong()) }) { actions.mark(t, it) } } }
        }
        if (busy) item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (now?.id == key) Working(now, stringResource(R.string.sum_running_about), R.string.sum_running, R.string.sum_begins)
                else Text(stringResource(R.string.sum_waiting), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (now?.takeIf { it.id == key }?.stopping != true) TextButton({ Texts.cancel(key) }) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
            }
        }
        failed[key]?.takeIf { !busy }?.let { item { Text(stringResource(it), Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) } }
        if (insight == null) {
            if (read.first && !busy) item { NoSum(r, gate, actions) }
        } else {
            insight.gist?.let { item { ClaimLine(it, onGo, FontWeight.Bold) } }
            if (mine.isNotEmpty()) {
                item { Heading(R.string.tasks) }
                items(mine) { t -> TaskLine(t, null, { onGo(t.atMs) }) { actions.mark(t, it) } }
            }
            section(R.string.sum_decisions, insight.decisions, onGo)
            section(R.string.sum_points, insight.points, onGo)
            section(R.string.sum_chapters, insight.chapters, onGo)
            if (insight.topics.isNotEmpty()) item {
                Heading(R.string.sum_topics)
                Text(insight.topics.joinToString(", "), Modifier.padding(horizontal = 20.dp), color = c.soft, style = MaterialTheme.typography.bodyLarge)
            }
            item { Text(stringResource(R.string.sum_warning), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), color = c.soft, style = MaterialTheme.typography.bodySmall) }
        }
        Written.Kind.entries.forEach { k ->
            val key = Thoughts.writeKey(r.id, k)
            val made = texts.find { it.kind == k }
            val writing = now?.id == key
            if (writing || key in waiting || failed[key] != null) item(key) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(writtenName(k)), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    if (writing) Working(now, stringResource(R.string.write_running), R.string.sum_running, R.string.sum_begins) else if (key in waiting) Text(stringResource(R.string.sum_waiting), style = MaterialTheme.typography.bodyLarge)
                    else failed[key]?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
                    if (writing || key in waiting) TextButton({ Texts.cancel(key) }) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
                }
            }
            if (made != null && !writing) item(k.name) {
                val about = made.title.ifEmpty { made.blocks.first().text }
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.write_open), role = Role.Button) { actions.dialog = Ask.Text(r, made) }.defaultMinSize(minHeight = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(painterResource(D.drawable.ic_text), null, tint = c.tape)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(writtenName(k)), style = MaterialTheme.typography.bodyLarge)
                        Text(about, color = c.soft, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                    Icon(painterResource(D.drawable.ic_go), null, tint = c.soft)
                }
            }
        }
        if (r.words > 0 && gate.thinks) item { Below(r, insight, busy, actions, onAsk) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: Int, claims: List<Claim>, onGo: (Int) -> Unit) {
    if (claims.isEmpty()) return
    item { Heading(title) }
    items(claims) { ClaimLine(it, onGo) }
}

@Composable
fun Heading(title: Int) = Text(stringResource(title), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClaimLine(claim: Claim, onGo: (Int) -> Unit, weight: FontWeight? = null) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.play), role = Role.Button) { onGo(claim.at.first()) }.defaultMinSize(minHeight = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(claim.text, Modifier.fillMaxWidth(), fontWeight = weight, style = MaterialTheme.typography.bodyLarge.along(claim.text))
        // The other places where it was said
        if (claim.at.size > 1) FlowRow { claim.at.drop(1).take(4).forEach { ms -> Moment(ms) { onGo(ms) } } }
    }
    Text(clock(claim.at.first() / 1000L), Modifier.padding(top = 3.dp), color = Hed.colors.tape, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
}

/** A time that can be pressed. */
@Composable
fun Moment(ms: Int, onClick: () -> Unit) {
    val at = clock(ms / 1000L)
    val label = stringResource(R.string.play_from, at)
    TextButton(onClick, Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(at, color = Hed.colors.tape, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
    }
}

@Composable
fun shortDay(ms: Long): String = DateUtils.formatDateTime(LocalContext.current, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR)

/** One task. The computer only suggests, and the owner decides. [from]: the recording, where it is not clear from the screen. */
@Composable
fun TaskLine(t: Todo, from: String?, onPlay: () -> Unit, onState: (Task.State) -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val decided = t.state == Task.State.ACCEPTED || t.state == Task.State.DONE
    val done = t.state == Task.State.DONE
    val due = t.due?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val late = due != null && !done && due < LocalDate.now()
    Row(Modifier.fillMaxWidth().padding(start = if (decided) 8.dp else 20.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (decided) {
            val label = stringResource(R.string.task_done, t.text)
            Checkbox(done, { onState(if (it) Task.State.DONE else Task.State.ACCEPTED) }, Modifier.semantics { contentDescription = label })
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(t.text, Modifier.fillMaxWidth(), color = if (done) c.soft else c.ink, textDecoration = if (done) TextDecoration.LineThrough else null, style = MaterialTheme.typography.bodyLarge.along(t.text))
            val day = due?.let { DateUtils.formatDateTime(ctx, it.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR) }
            val about = listOfNotNull(t.who, day?.let { stringResource(if (late) R.string.task_late else R.string.task_due, it) }, from).joinToString(", ") { "\u2068$it\u2069" }
            if (about.isNotEmpty()) Text(about, color = if (late) c.rec else c.soft, style = MaterialTheme.typography.bodyMedium)
            if (t.state == Task.State.SUGGESTED) {
                if (!t.sure) Text(stringResource(R.string.task_unsure), color = c.mark, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val accept = named(stringResource(R.string.task_accept), t.text)
                    val reject = named(stringResource(R.string.task_reject), t.text)
                    FilledTonalButton({ onState(Task.State.ACCEPTED) }, Modifier.defaultMinSize(minHeight = 48.dp).semantics { contentDescription = accept }, shape = Hed.buttonShape) { Text(stringResource(R.string.task_accept), style = MaterialTheme.typography.bodyLarge) }
                    TextButton({ onState(Task.State.REJECTED) }, Modifier.defaultMinSize(minHeight = 48.dp).semantics { contentDescription = reject }) { Text(stringResource(R.string.task_reject), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
        Moment(t.atMs, onPlay)
    }
}

@Composable
private fun NoSum(r: Recording, gate: Gate, actions: Actions) {
    val able = r.words > 0 && gate.thinks
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (r.words == 0) R.string.sum_no_text else if (gate.thinks) R.string.sum_none else if (gate.home == null) R.string.sum_no_home else R.string.sum_no_model),
            color = Hed.colors.soft, style = MaterialTheme.typography.bodyLarge,
        )
        if (able) Button(
            { actions.sum(r.id) }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
        ) { Text(stringResource(R.string.sum_start), style = MaterialTheme.typography.labelLarge) }
        else if (r.words > 0) FilledTonalButton({ actions.dialog = Ask.Speech }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) {
            Text(stringResource(R.string.sum_settings), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** What can be done with a summary, or instead of one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Below(r: Recording, insight: Insight?, busy: Boolean, actions: Actions, onAsk: () -> Unit) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    var open by rememberSaveable { mutableStateOf(false) }
    var write by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        HorizontalDivider(color = Hed.colors.deck)
        FlowRow(Modifier.padding(horizontal = 8.dp)) {
            @Composable
            fun Tool(icon: Int, text: Int, onClick: () -> Unit) = TextButton(onClick, Modifier.defaultMinSize(minHeight = 52.dp)) {
                Icon(painterResource(icon), null, Modifier.padding(end = 8.dp))
                Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
            }
            Tool(D.drawable.ic_search, R.string.ask_here, onAsk)
            if (insight != null) Tool(D.drawable.ic_share, R.string.sum_share) { actions.shareSum(r, insight) }
            Box {
                Tool(D.drawable.ic_edit, R.string.write_make) { write = true }
                DropdownMenu(write, { write = false }) {
                    Written.Kind.entries.forEach { k -> DropdownMenuItem({ Text(stringResource(writtenName(k))) }, { write = false; Texts.write(ctx, r.id, k) }) }
                }
            }
            if (!busy) Box {
                Tool(D.drawable.ic_text, if (insight == null) R.string.sum_kind else R.string.sum_again) { open = true }
                DropdownMenu(open, { open = false }) {
                    listOf("meeting", "lecture", "interview", "note").forEach { k -> DropdownMenuItem({ Text(res.profileName(k)) }, { open = false; actions.sum(r.id, k) }) }
                    DropdownMenuItem({ Text(stringResource(R.string.sum_kind_other)) }, { open = false; actions.sum(r.id, "other") })
                    HorizontalDivider()
                    Templates.all(ctx).forEach { t -> DropdownMenuItem({ Text(t.name) }, { open = false; actions.sum(r.id, Templates.KIND + t.name) }, trailingIcon = { Edit(t) { open = false; actions.dialog = Ask.Template(r.id, t) } }) }
                    DropdownMenuItem({ Text(stringResource(R.string.template_new)) }, { open = false; actions.dialog = Ask.Template(r.id, null) }, leadingIcon = { Icon(painterResource(D.drawable.ic_edit), null) })
                }
            }
        }
    }
}

@Composable
private fun Edit(t: Template, onClick: () -> Unit) = androidx.compose.material3.IconButton(onClick) { Icon(painterResource(D.drawable.ic_edit), stringResource(R.string.template_edit, t.name)) }
