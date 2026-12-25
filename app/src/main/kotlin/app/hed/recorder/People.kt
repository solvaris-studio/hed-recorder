package app.hed.recorder

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.hed.audio.Edits
import app.hed.audio.Transcript
import app.hed.audio.rightToLeft
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.text.Voices
import app.hed.design.R as D

@Composable
fun nameOf(t: Transcript, speaker: String): String = t.names[speaker] ?: stringResource(R.string.speaker, speaker)

/** Where somebody else begins to speak. The dot tells people apart at a glance, and the name says who it is. */
@Composable
fun SpeakerLine(t: Transcript, speaker: String, onClick: () -> Unit) {
    val c = Hed.colors
    val dots = listOf(c.tape, c.mark, c.rec, c.soft)
    val i = t.speakers.indexOf(speaker).coerceAtLeast(0)
    Row(
        Modifier.clickable(onClickLabel = stringResource(R.string.speaker_change), role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 48.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Full for the first four, a ring for the next four.
        Canvas(Modifier.size(10.dp)) { if (i / dots.size % 2 == 0) drawCircle(dots[i % dots.size]) else drawCircle(dots[i % dots.size], size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
        Text(nameOf(t, speaker), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Who it is, whether this paragraph is theirs, and whether others hear them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeakerSheet(r: Recording, t: Transcript, edits: Edits, frames: Long, paragraph: Int, actions: Actions, onClose: () -> Unit) {
    val p = t.paragraphs[paragraph]
    val speaker = p.speaker ?: return onClose()
    var name by rememberSaveable { mutableStateOf(t.names[speaker].orEmpty()) }
    val theirs = remember(t, speaker) { t.paragraphs.filter { it.speaker == speaker }.map { it.from to it.to } }
    var hidden by remember(edits, theirs) { edits.hidden(frames).let { h -> theirs.all { (a, b) -> h.any { it.from <= a.toLong() * r.rate / 1000 && it.to >= minOf(b.toLong() * r.rate / 1000, frames) } } }.let(::mutableStateOf) }
    fun save(n: String) {
        onClose()
        actions.name(r.id, t, speaker, n)
    }
    Sheet(stringResource(R.string.speaker_who), onClose) {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(stringResource(R.string.speaker_name)) }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { save(name) },
        )
        val known = (t.names.values + actions.names).distinct().filter { it != t.names[speaker] }.take(8)
        if (known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { known.forEach { n -> FilterChip(name == n, { name = n }, { Text(n, style = MaterialTheme.typography.bodyMedium) }) } }
        Main(stringResource(R.string.speaker_save)) { save(name) }
        Part(R.string.speaker_only_here)
        // A press moves the paragraph at once, so these are things to do and not a choice to make.
        t.speakers.filter { it != speaker }.forEach { s -> Act(D.drawable.ic_go, nameOf(t, s)) { onClose(); actions.place(r.id, t, paragraph, s) } }
        Act(D.drawable.ic_go, stringResource(R.string.speaker_other)) { onClose(); actions.place(r.id, t, paragraph, null) }
        Part(R.string.hide_part)
        Option(hidden, stringResource(R.string.speaker_hide), stringResource(R.string.speaker_hide_about)) { on -> hidden = on; actions.hide(r, theirs, on) }
    }
}

/** "Is this Noa?" Asked once for each person, with a short passage to hear. */
@Composable
fun GuessLine(r: Recording, t: Transcript, actions: Actions, onHear: (Int, Int) -> Unit) {
    val c = Hed.colors
    var asked by remember(r.id, t) { mutableIntStateOf(0) }
    val guess by produceState<Voices.Guess?>(null, r.id, t, asked) { value = actions.guess(r.id, t) }
    val g = guess ?: return
    // Their longest stretch, because in a short one it is hard to tell.
    val p = remember(t, g) { t.paragraphs.filter { it.speaker == g.speaker }.maxByOrNull { it.to - it.from } } ?: return
    Column(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
        Text(stringResource(R.string.guess, nameOf(t, g.speaker), g.name), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun Tool(text: Int, onClick: () -> Unit) = TextButton(onClick, Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) }
            Tool(R.string.guess_hear) { onHear(p.from, minOf(p.to, p.from + 3000)) }
            Tool(R.string.guess_yes) { actions.name(r.id, t, g.speaker, g.name) }
            Tool(R.string.guess_no) { actions.refuse(r.id, g); asked++ }
        }
    }
}

/** What others will read and hear. Nothing leaves before the owner looked at it. */
@Composable
fun PreviewSheet(of: Outcome.Share, onShare: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    val player = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    fun play(uri: Uri) {
        if (playing) {
            player.pause()
            playing = false
            return
        }
        playing = runCatching {
            player.reset()
            player.setDataSource(ctx, uri)
            player.setOnCompletionListener { playing = false }
            player.prepare()
            player.start()
        }.isSuccess
    }
    Sheet(stringResource(R.string.preview), onClose) {
        Text(stringResource(R.string.preview_about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        if (of.mime.startsWith("audio")) of.uris.forEachIndexed { i, uri ->
            FilledTonalButton({ play(uri) }, Modifier.fillMaxWidth().padding(vertical = 4.dp).defaultMinSize(minHeight = 52.dp), shape = Hed.buttonShape) {
                Icon(painterResource(if (playing) D.drawable.ic_pause else D.drawable.ic_play), null, Modifier.padding(end = 8.dp))
                Text(if (of.uris.size == 1) stringResource(R.string.preview_hear) else stringResource(R.string.preview_hear_one, i + 1), style = MaterialTheme.typography.bodyLarge)
            }
        }
        of.preview.orEmpty().split("\n\n").filter { it.isNotBlank() }.forEach { p ->
            Text(p, Modifier.fillMaxWidth().padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge.copy(textDirection = if (rightToLeft(p)) androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr))
        }
        Main(stringResource(R.string.share), onShare)
        TextButton(onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
fun TemplateDialog(old: Template?, onClose: () -> Unit, onDelete: () -> Unit, onSave: (Template) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var wish by rememberSaveable { mutableStateOf(old?.wish.orEmpty()) }
    AlertDialog(
        onClose, { TextButton({ onSave(Template(name.trim(), wish.trim())) }, enabled = name.isNotBlank() && wish.isNotBlank()) { Text(stringResource(R.string.template_use)) } },
        dismissButton = {
            if (old != null) TextButton(onDelete) { Text(stringResource(R.string.template_delete), color = Hed.colors.rec) }
            TextButton(onClose) { Text(stringResource(R.string.cancel)) }
        },
        title = { Text(stringResource(R.string.template), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(wish, { wish = it.take(500) }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(stringResource(R.string.template_wish)) }, minLines = 3, maxLines = 8, textStyle = MaterialTheme.typography.bodyLarge)
            }
        },
    )
}
