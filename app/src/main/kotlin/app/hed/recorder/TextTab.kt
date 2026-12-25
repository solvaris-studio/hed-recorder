package app.hed.recorder

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Edits
import app.hed.audio.Op
import app.hed.audio.Paragraph
import app.hed.audio.Span
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.audio.plain
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.text.Gate
import kotlinx.coroutines.launch
import app.hed.design.R as D

/** Below this the engine was guessing, and the word gets a dotted line. */
private const val UNSURE = 0.6f

/** Words the owner chose, all in one paragraph. */
private data class Chosen(val paragraph: Int, val first: Int, val last: Int)

/** The chosen words while the screen is turned. A place that the transcript does not have is let go. */
private fun chosenSaver(t: Transcript) = listSaver<Chosen?, Int>(
    { c -> c?.let { listOf(it.paragraph, it.first, it.last) }.orEmpty() },
    { (p, first, last) -> Chosen(p, first, last).takeIf { first <= last && t.paragraphs.getOrNull(p)?.words?.indices.let { words -> words != null && first in words && last in words } } },
)

/** Words that are searched for, in the order they were said. */
class Found(t: Transcript, query: String) {
    val places: List<Triple<Int, Int, Int>> = plain(query).trim().split(' ').filter { it.isNotEmpty() }.let { q ->
        if (q.isEmpty() || q.size == 1 && q[0].length < 2) return@let emptyList()
        t.paragraphs.flatMapIndexed { p, para ->
            val here = para.words.map { plain(it.text).trim() }
            here.indices.filter { i -> i + q.size <= here.size && q.indices.all { k -> if (k == 0) q[0] in here[i] else if (k == q.size - 1) here[i + k].startsWith(q[k]) else here[i + k] == q[k] } }
                .map { Triple(p, it, it + q.size - 1) }
        }
    }
}

/** What was said, following the sound. A tap on a word goes there, a long press chooses it. */
@Composable
fun TextTab(
    r: Recording, t: Transcript, edits: Edits, frames: Long, playing: Boolean, ms: () -> Float, find: String?, onFind: (String?) -> Unit, actions: Actions, onGo: (Int) -> Unit, onHear: (Int, Int) -> Unit, modifier: Modifier,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    var chosen by rememberSaveable(t.madeAt, stateSaver = chosenSaver(t)) { mutableStateOf<Chosen?>(null) }
    var fixing by rememberSaveable(t.madeAt, stateSaver = chosenSaver(t)) { mutableStateOf<Chosen?>(null) }
    val removed = remember(edits, frames) { edits.removed(frames) }
    val rate = r.rate
    fun gone(w: Word): Boolean = ((w.from + w.to).toLong() * rate / 2000).let { m -> removed.any { m >= it.from && m < it.to } }
    val hidden = remember(edits, frames) { edits.hidden(frames) }
    fun veiled(w: Word): Boolean = ((w.from + w.to).toLong() * rate / 2000).let { m -> hidden.any { m >= it.from && m < it.to } }
    val shown = remember(t) { t.paragraphs.indices.filter { i -> t.paragraphs[i].words.any { it.text.isNotEmpty() } } }
    // The paragraph and the word the head is on. Read here only, so that nothing else is drawn again with every frame.
    val now by remember(t) {
        derivedStateOf {
            val at = ms().toInt()
            val p = t.paragraphs.indexOfLast { it.from <= at }
            if (p < 0) null else p to t.paragraphs[p].words.indexOfLast { it.from <= at }.let { if (at < t.paragraphs[p].words[it].to + 400) it else -1 }
        }
    }
    val found = remember(t, find) { find?.let { Found(t, it) } }
    var hit by remember(find) { mutableIntStateOf(0) }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) touched = System.currentTimeMillis() }
    LaunchedEffect(now?.first, playing) {
        val i = shown.indexOf(now?.first ?: return@LaunchedEffect)
        // Whoever scrolled to read something else is left there for a while.
        if (i < 0 || !playing || chosen != null || System.currentTimeMillis() - touched < 6000) return@LaunchedEffect
        val seen = list.layoutInfo.visibleItemsInfo.find { it.index == i }
        if (seen == null || seen.offset < 0 || seen.offset + seen.size > list.layoutInfo.viewportEndOffset) {
            list.animateScrollToItem(i)
            touched = 0
        }
    }
    LaunchedEffect(found, hit) { found?.places?.getOrNull(hit)?.let { (p, _, _) -> list.scrollToItem(shown.indexOf(p).coerceAtLeast(0)); touched = System.currentTimeMillis() } }

    Column(modifier) {
        if (find != null) FindBar(find, onFind, found?.places?.size ?: 0, hit) { step ->
            val n = found?.places?.size ?: 0
            if (n > 0) {
                hit = (hit + step + n) % n
                found!!.places[hit].let { (p, i, _) -> onGo(t.paragraphs[p].words[i].from) }
            }
        }
        val told = remember { ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
        var hint by remember { mutableStateOf(!told.getBoolean("textHint", false)) }
        if (hint) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.text_hint), Modifier.weight(1f), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            IconButton({ hint = false; told.edit().putBoolean("textHint", true).apply() }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.done)) }
        }
        GuessLine(r, t, actions, onHear)
        LazyColumn(Modifier.weight(1f), list) {
            itemsIndexed(shown, key = { _, p -> p }) { i, p ->
                val para = t.paragraphs[p]
                val speaker = para.speaker
                if (speaker != null && (i == 0 || t.paragraphs[shown[i - 1]].speaker != speaker)) SpeakerLine(t, speaker) { actions.dialog = Ask.Speaker(r, t, edits, frames, p) }
                val here = now?.takeIf { it.first == p }
                val sel = chosen?.takeIf { it.paragraph == p }
                ParagraphLine(
                    para, here != null, here?.second ?: -1, sel?.let { it.first..it.last }, found?.places?.filter { it.first == p }.orEmpty().flatMap { it.second..it.third }.toSet(), ::gone, ::veiled,
                    onWord = { i ->
                        val s = chosen
                        when {
                            s == null -> onGo(para.words[i].from)
                            s.paragraph != p -> chosen = Chosen(p, i, i)
                            i in s.first..s.last && s.first == s.last -> chosen = null
                            i in s.first..s.last -> chosen = Chosen(p, i, i)
                            else -> chosen = Chosen(p, minOf(i, s.first), maxOf(i, s.last))
                        }
                    },
                    onChoose = { i -> chosen = Chosen(p, i, i) }, onChooseAll = { chosen = Chosen(p, 0, para.words.lastIndex) },
                )
            }
        }
        chosen?.let { s ->
            val words = t.paragraphs[s.paragraph].words.subList(s.first, s.last + 1)
            ChosenBar(r, words, edits, words.all(::gone), words.all(::veiled), actions, { chosen = null }, onSpeaker = { chosen = null; actions.dialog = Ask.Speaker(r, t, edits, frames, s.paragraph) }.takeIf { t.paragraphs[s.paragraph].speaker != null }) { fixing = s }
        }
    }
    fixing?.let { s ->
        val heard = t.paragraphs[s.paragraph].words.subList(s.first, s.last + 1).filter { it.text.isNotEmpty() }.joinToString(" ") { it.text }
        val others = remember(t, s) { t.places(heard).size - 1 }
        FixDialog(heard, others, !r.locked, { fixing = null }) { text, everywhere, learn ->
            fixing = null
            chosen = null
            actions.fix(r.id, t, s.paragraph, s.first, s.last, text, everywhere, learn)
        }
    }
}

@Composable
private fun ParagraphLine(
    p: Paragraph, current: Boolean, word: Int, chosen: IntRange?, hits: Set<Int>, gone: (Word) -> Boolean, veiled: (Word) -> Boolean, onWord: (Int) -> Unit, onChoose: (Int) -> Unit, onChooseAll: () -> Unit,
) {
    val c = Hed.colors
    // Where each word is in the text. Words the owner took out have no place.
    val spans = remember(p) {
        var at = 0
        p.words.map { w -> if (w.text.isEmpty()) IntRange.EMPTY else (at until at + w.text.length).also { at += w.text.length + 1 } }
    }
    val text = remember(p, word, chosen, hits, c, gone(p.words.first()), p.words.count(gone), veiled(p.words.first()), p.words.count(veiled)) {
        AnnotatedString(p.text, buildList {
            p.words.forEachIndexed { i, w ->
                val s = spans[i]
                if (s.isEmpty()) return@forEachIndexed
                val style = when {
                    chosen != null && i in chosen -> SpanStyle(background = c.mark, color = c.background)
                    i == word -> SpanStyle(background = c.tape, color = c.background)
                    gone(w) -> SpanStyle(color = c.soft, textDecoration = TextDecoration.LineThrough)
                    veiled(w) -> SpanStyle(background = c.ink, color = c.background) // the owner still reads it
                    i in hits -> SpanStyle(fontWeight = FontWeight.Bold, color = c.mark)
                    else -> null
                }
                // The space between two chosen words is chosen too.
                if (style != null) add(AnnotatedString.Range(style, s.first, if (chosen != null && i in chosen && i < chosen.last && s.last + 2 <= p.text.length) s.last + 2 else s.last + 1))
            }
        })
    }
    var layout by remember(p) { mutableStateOf<TextLayoutResult?>(null) }
    val tap by rememberUpdatedState(onWord)
    val hold by rememberUpdatedState(onChoose)
    fun at(o: Offset): Int? {
        val l = layout ?: return null
        val offset = l.getOffsetForPosition(o)
        return spans.indices.filter { !spans[it].isEmpty() }.minByOrNull { i -> if (offset in spans[i].first..spans[i].last + 1) 0 else minOf(kotlin.math.abs(offset - spans[i].first), kotlin.math.abs(offset - spans[i].last)) }
    }
    val play = stringResource(R.string.play_from_here)
    val edit = stringResource(R.string.text_choose)
    // What the lines and the colors show, in words.
    val state = listOfNotNull(
        if (p.words.any(gone)) stringResource(R.string.para_cut) else null,
        if (p.words.any(veiled)) stringResource(R.string.para_hidden) else null,
        if (p.words.any { it.sure < UNSURE && !it.fixed && it.text.isNotEmpty() }) stringResource(R.string.para_unsure) else null,
    ).joinToString(", ")
    Row(Modifier.fillMaxWidth().background(if (current) c.deck else c.background).padding(horizontal = 20.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // In a box of its own, so that a paragraph in the other language still has the time beside it.
        Box(Modifier.weight(1f)) {
            Text(
                text,
                Modifier.fillMaxWidth().pointerInput(p) { detectTapGestures(onLongPress = { o -> at(o)?.let { hold(it) } }) { o -> at(o)?.let { tap(it) } } }
                    .semantics {
                        onClick(play) { tap(0); true }
                        customActions = listOf(CustomAccessibilityAction(edit) { onChooseAll(); true })
                        if (state.isNotEmpty()) stateDescription = state
                    }
                    .drawBehind {
                        val l = layout ?: return@drawBehind
                        val dots = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.5.dp.toPx()))
                        p.words.forEachIndexed { i, w ->
                            val s = spans[i]
                            if (w.sure >= UNSURE || w.fixed || s.isEmpty() || s.last >= l.layoutInput.text.length) return@forEachIndexed
                            val a = l.getBoundingBox(s.first)
                            val b = l.getBoundingBox(s.last)
                            if (a.top != b.top) return@forEachIndexed // a word broken between two lines
                            val y = l.getLineBaseline(l.getLineForOffset(s.first)) + 5.dp.toPx()
                            drawLine(c.mark, Offset(minOf(a.left, b.left), y), Offset(maxOf(a.right, b.right), y), 2.dp.toPx(), pathEffect = dots)
                        }
                    },
                color = c.ink, style = MaterialTheme.typography.bodyLarge.along(p.text), onTextLayout = { layout = it },
            )
        }
        Text(clock(p.from / 1000L), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodySmall))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChosenBar(r: Recording, words: List<Word>, edits: Edits, gone: Boolean, veiled: Boolean, actions: Actions, onDone: () -> Unit, onSpeaker: (() -> Unit)?, onFix: () -> Unit) {
    val c = Hed.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val text = words.filter { it.text.isNotEmpty() }.joinToString(" ") { it.text }
    val from = words.first().from.toLong() * r.rate / 1000
    val to = words.last().to.toLong() * r.rate / 1000
    // It appears when words are chosen, and is announced as a part of the screen of its own.
    val pane = stringResource(R.string.text_chosen_pane)
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 12.dp, end = 4.dp).semantics { paneTitle = pane }, verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f)) {
            @Composable
            fun Tool(name: Int, onClick: () -> Unit) = TextButton(onClick, Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(name), style = MaterialTheme.typography.bodyLarge) }
            Tool(R.string.text_fix, onFix)
            if (!gone) Tool(R.string.text_cut) { onDone(); actions.edits(r.id) { it + Op(Op.Type.CUT, from, to) } }
            else if (edits.ops.none { it.type == Op.Type.KEEP && (from < it.from || to > it.to) }) Tool(R.string.text_uncut) { onDone(); actions.edits(r.id) { uncut(it, Span(from, to)) } }
            if (!gone) Tool(R.string.share) { onDone(); actions.quote(r.id, from, to) }
            if (!gone) Tool(if (veiled) R.string.unhide else R.string.hide) { onDone(); actions.hide(r, listOf(words.first().from to words.last().to), !veiled) }
            if (onSpeaker != null) Tool(R.string.speaker_who, onSpeaker)
            Tool(R.string.copy) { onDone(); scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text))) } }
        }
        IconButton(onDone) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.select_clear)) }
    }
}

/** Brings a stretch back into the sound. What was cut around it stays cut. */
fun uncut(edits: Edits, span: Span): Edits = Edits(edits.ops.flatMap { o ->
    if (o.type != Op.Type.CUT || o.to <= span.from || o.from >= span.to) listOf(o)
    else listOf(o.copy(to = span.from), o.copy(from = span.to)).filter { it.to > it.from }
})

@Composable
private fun FindBar(query: String, onFind: (String?) -> Unit, count: Int, hit: Int, onStep: (Int) -> Unit) {
    val c = Hed.colors
    val focus = remember { FocusRequester() }
    // Coming from the search in the library, the word is already there and the keyboard would only hide the text.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            query, onFind, Modifier.weight(1f).focusRequester(focus), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = { Text(stringResource(R.string.find_hint), color = c.soft, maxLines = 1) },
            suffix = { if (query.isNotBlank()) Text(if (count == 0) stringResource(R.string.find_none) else stringResource(R.string.find_count, hit + 1, count), Modifier.padding(start = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyMedium) },
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, unfocusedIndicatorColor = c.deck),
        )
        IconButton({ onStep(-1) }, enabled = count > 1) { Icon(painterResource(D.drawable.ic_up), stringResource(R.string.find_back)) }
        IconButton({ onStep(1) }, enabled = count > 0) { Icon(painterResource(D.drawable.ic_down), stringResource(R.string.find_next)) }
        IconButton({ onFind(null) }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.find_close)) }
    }
}

@Composable
private fun FixDialog(heard: String, others: Int, learns: Boolean, onClose: () -> Unit, onSave: (String, everywhere: Boolean, learn: Boolean) -> Unit) {
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(heard, TextRange(0, heard.length))) }
    var everywhere by rememberSaveable { mutableStateOf(false) }
    var learn by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val short = learns && heard.count { it == ' ' } < 4 && plain(heard).length >= 4
    AlertDialog(
        onClose, { TextButton({ onSave(value.text, everywhere, learn && value.text.isNotBlank()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.text_fix), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(stringResource(R.string.text_said)) }, textStyle = MaterialTheme.typography.bodyLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default), maxLines = 6,
                )
                if (others > 0) Check(everywhere, pluralStringResource(R.plurals.text_fix_others, others, others)) { everywhere = it }
                if (short) Check(learn, stringResource(R.string.text_fix_learn)) { learn = it }
            }
        },
    )
}

@Composable
private fun Check(on: Boolean, text: String, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).defaultMinSize(minHeight = 52.dp).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Checkbox(on, null)
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

/** The first half minute of speech takes a while, and until it is ready there is no number to show. */
@Composable
fun Working(now: Texts.Now?, about: String, running: Int = R.string.text_running, begins: Int = R.string.text_begins) {
    val c = Hed.colors
    val progress = now?.progress
    val stopping = now?.stopping == true
    val known = progress != null && progress > 0.05f && !stopping
    Text(if (stopping) stringResource(R.string.text_stopping) else if (known) stringResource(running, (progress * 100).toInt()) else stringResource(begins), Modifier.semantics { heading() }, color = c.ink, style = MaterialTheme.typography.titleMedium)
    if (known) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = c.tape, trackColor = c.deck) else LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.tape, trackColor = c.deck)
    if (stopping) return
    now?.left?.takeIf { known }?.let { Text(LocalResources.current.left(it), color = c.ink, style = MaterialTheme.typography.bodyLarge) }
    if (now != null) Text(stringResource(if (now.home) R.string.text_at_home else R.string.text_on_phone), color = c.ink, style = MaterialTheme.typography.bodyMedium)
    Text(about, color = c.soft, style = MaterialTheme.typography.bodyMedium)
}

/** No transcript yet: what can be done about it, or how far it is. */
@Composable
fun NoText(r: Recording, stopped: Boolean, actions: Actions, modifier: Modifier) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val now by Texts.now.collectAsStateWithLifecycle()
    val waiting by Texts.waiting.collectAsStateWithLifecycle()
    val failed by Texts.failed.collectAsStateWithLifecycle()
    val home = remember(now == null) { Gate(ctx).active }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val running = now?.takeIf { it.id == r.id }
        if (running != null || r.id in waiting) {
            if (running != null) Working(running, stringResource(R.string.text_running_about)) else {
                Text(stringResource(R.string.text_waiting), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.text_running_about), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            }
            if (running?.stopping != true) TextButton({ Texts.cancel(r.id) }) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
            return@Column
        }
        failed[r.id]?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
        Text(stringResource(if (stopped) R.string.text_stopped else if (home) R.string.text_none_home else R.string.text_none), color = c.soft, style = MaterialTheme.typography.bodyLarge)
        if (home) AllowNearby()
        Button(
            { actions.transcribe(listOf(r.id)) }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(c.tape, c.background),
        ) { Text(stringResource(if (stopped) R.string.text_continue else if (home) R.string.text_start_home else R.string.text_start), style = MaterialTheme.typography.labelLarge) }
    }
}
