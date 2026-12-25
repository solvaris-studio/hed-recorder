package app.hed.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.text.Gate
import kotlinx.coroutines.delay
import app.hed.design.R as D

/** Questions about one recording, or about all of them when [of] is null. An answer comes with the passage it was taken from, and the passage can be heard here. */
@Composable
fun AskScreen(of: Recording?, all: List<Recording>, playback: Playback, onOpen: (Recording, Long) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val key = of?.id.orEmpty()
    val asked by Thoughts.asked.collectAsStateWithLifecycle()
    val list = asked[key].orEmpty()
    val able = remember { Gate(ctx).thinks }
    val scroll = rememberLazyListState()
    var question by rememberSaveable { mutableStateOf("") }
    var heard by remember { mutableStateOf<Thoughts.Quote?>(null) }
    val waiting = list.lastOrNull()?.let { it.answer == null && it.failed == null } == true
    fun ask(q: String) {
        if (q.isBlank() || waiting) return
        Thoughts.ask(ctx, key, q, all)
        question = ""
    }
    LaunchedEffect(list.size, waiting) { if (list.isNotEmpty()) scroll.animateScrollToItem(list.size - 1) }
    // A passage ends where it ends, and does not run on into the rest of the recording.
    LaunchedEffect(heard, playback.playing) {
        while (playback.playing) {
            val q = heard ?: break
            if (playback.id != q.recording) heard = null else if (playback.positionMs > q.toMs + 400) {
                playback.pause()
                heard = null
            }
            delay(100)
        }
    }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(stringResource(if (of == null) R.string.ask_all else R.string.ask_here), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (of != null) ctx.titleOf(of).let { Text(it, color = c.soft, style = MaterialTheme.typography.bodySmall.named(it), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (list.isNotEmpty() && !waiting) TextButton({ Thoughts.forget(key) }) { Text(stringResource(R.string.clear), style = MaterialTheme.typography.bodyMedium) }
            }
            LazyColumn(Modifier.weight(1f), scroll) {
                if (list.isEmpty()) item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(if (!able) R.string.ask_no_home else if (of == null) R.string.ask_about_all else R.string.ask_about), color = c.soft, style = MaterialTheme.typography.bodyLarge)
                        if (!able) FilledTonalButton(onSettings, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) { Text(stringResource(R.string.sum_settings), style = MaterialTheme.typography.labelLarge) }
                    }
                }
                itemsIndexed(list) { _, a ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        Text(a.question, Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium.along(a.question))
                        val answer = a.answer
                        when {
                            a.failed != null -> Column(Modifier.padding(horizontal = 20.dp)) {
                                Text(stringResource(a.failed), Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                if (!waiting) TextButton({ ask(a.question) }) { Text(stringResource(R.string.ask_again), style = MaterialTheme.typography.bodyLarge) }
                            }
                            answer == null -> Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.ask_waiting), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.tape, trackColor = c.deck)
                                TextButton(Thoughts::stop) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
                            }
                            answer.isEmpty() -> Text(stringResource(if (of == null) R.string.ask_none_all else R.string.ask_none), Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                            else -> {
                                Text(answer, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge.along(answer))
                                a.quotes.forEach { q ->
                                    val r = all.find { it.id == q.recording && it.deletedAt == 0L }
                                    Passage(q, r, of == null, heard == q && playback.playing, {
                                        if (heard == q && playback.playing) playback.pause() else if (r != null) {
                                            heard = q
                                            playback.open(r, ctx.titleOf(r), play = true, q.fromMs.toLong())
                                        }
                                    }) { if (r != null) onOpen(r, q.fromMs.toLong()) }
                                }
                            }
                        }
                    }
                }
            }
            if (remember { Gate(ctx).active }) AllowNearby(Modifier.padding(horizontal = 20.dp))
            if (able || list.isNotEmpty()) OutlinedTextField(
                question, { question = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), placeholder = { Text(stringResource(R.string.ask_hint), color = c.soft) }, maxLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions { ask(question) },
                trailingIcon = { IconButton({ ask(question) }, enabled = question.isNotBlank() && !waiting) { Icon(painterResource(D.drawable.ic_up), stringResource(R.string.ask_send)) } },
            )
        }
    }
}

/** The words themselves. The bar beside them is a piece of the tape they were cut from. */
@Composable
private fun Passage(q: Thoughts.Quote, r: Recording?, tellWhere: Boolean, playing: Boolean, onPlay: () -> Unit, onOpen: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .drawBehind { drawRect(c.tape, Offset(if (rtl) size.width - 3.dp.toPx() else 0f, 0f), Size(3.dp.toPx(), size.height)) }.padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clickable(enabled = r != null, onClickLabel = stringResource(R.string.ask_open), role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 48.dp).padding(vertical = 4.dp)) {
            Text(q.text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.along(q.text))
            val about = listOfNotNull(q.speaker, if (!tellWhere) null else if (r == null) stringResource(R.string.sent_gone) else isolated(ctx.titleOf(r)), if (tellWhere && r != null) shortDay(r.startedAt) else null, clock(q.fromMs / 1000L))
            Text(about.joinToString(", ") { "\u2068$it\u2069" }, color = c.soft, style = MaterialTheme.typography.bodySmall)
        }
        if (r != null) IconButton(onPlay) { Icon(painterResource(if (playing) D.drawable.ic_pause else D.drawable.ic_play), stringResource(if (playing) R.string.pause else R.string.ask_play), tint = c.tape) }
    }
}
