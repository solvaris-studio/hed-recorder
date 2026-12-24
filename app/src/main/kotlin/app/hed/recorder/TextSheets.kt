package app.hed.recorder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.design.R as D
import app.hed.hear.Pack
import app.hed.text.Gate
import app.hed.text.Model
import app.hed.text.Pairing
import app.hed.text.Project
import app.hed.text.Terms
import app.hed.text.TextFormat
import app.hed.text.Voices
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, /** Not in screenshots, and not in the list of open apps. */ secret: Boolean = false, content: @Composable () -> Unit) =
    ModalBottomSheet(onClose, properties = ModalBottomSheetProperties(securePolicy = if (secret) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Hed.colors.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }

@Composable
fun Option(on: Boolean, text: String, about: String?, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).defaultMinSize(minHeight = 56.dp).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (about != null) Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
    }
    Switch(on, null)
}

@Composable
fun ExportTextSheet(of: List<Recording>, onClose: () -> Unit, onExport: (TextFormat, times: Boolean, share: Boolean) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(TextFormat.DOCX) }
    var times by rememberSaveable { mutableStateOf(true) }
    Sheet(if (of.size == 1) stringResource(R.string.export_text) else pluralStringResource(R.plurals.export_text_many, of.size, of.size), onClose) {
        if (of.any { it.edited }) Text(stringResource(R.string.export_text_edited), Modifier.padding(top = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        listOf(
            TextFormat.DOCX to R.string.format_docx, TextFormat.PDF to R.string.format_pdf, TextFormat.TXT to R.string.format_txt, TextFormat.MD to R.string.format_md,
            TextFormat.SRT to R.string.format_srt, TextFormat.VTT to R.string.format_vtt, TextFormat.JSON to R.string.format_json,
        ).forEach { (f, about) -> Choice(chosen == f, if (f == TextFormat.MD) "Markdown" else if (f == TextFormat.DOCX) "Word" else f.name, stringResource(about)) { chosen = f } }
        // Subtitles and JSON are made of times. In the others the owner decides.
        if (chosen in setOf(TextFormat.DOCX, TextFormat.PDF, TextFormat.TXT, TextFormat.MD)) Option(times, stringResource(R.string.export_times), null) { times = it }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ onExport(chosen, times, true) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background)) {
                Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
            }
            FilledTonalButton({ onExport(chosen, times, false) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) {
                Text(stringResource(R.string.export_save), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun SpeechSheet(onOpen: (Ask) -> Unit, onPickModel: () -> Unit, onClose: () -> Unit) = Sheet(stringResource(R.string.text), onClose) { Speech(onOpen, onPickModel, onClose) }

/** Everything about turning speech into text that is decided once. */
@Composable
fun Speech(onOpen: (Ask) -> Unit, onPickModel: () -> Unit, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val model = remember { Model(ctx) }
    val gate = remember { Gate(ctx) }
    val job by Jobs.now.collectAsStateWithLifecycle()
    val ready = remember(job == null) { model.ready } // it may have come while this page is open
    var auto by remember { mutableStateOf(AutoText.since(ctx) > 0) }
    var home by remember { mutableStateOf(gate.home) }
    var on by remember { mutableStateOf(gate.on) }
    var code by rememberSaveable { mutableStateOf("") }
    val terms = remember { Terms(ctx).all().size }
    val scope = rememberCoroutineScope()
    val voices = remember { Voices(ctx) }
    var known by remember { mutableStateOf(voices.on) }
    var sum by remember { mutableStateOf(Thoughts.auto(ctx)) }
    val sent = remember { gate.sent().size }
    // Whether the computer answers right now. Null while asking.
    val hello by produceState<Result<Gate.Hello>?>(null, home, on) { value = null; if (home != null && on) value = withContext(Dispatchers.IO) { runCatching { gate.hello() } } }
    Column {
        Text(stringResource(if (home != null && on) R.string.speech_about_home else R.string.speech_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        Part(R.string.speech_phone)
        if (ready) {
            Text(stringResource(R.string.model_here, model.name, Formatter.formatShortFileSize(ctx, model.bytes)), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
            TextButton(onPickModel) { Text(stringResource(R.string.model_replace), style = MaterialTheme.typography.bodyLarge) }
        } else {
            Text(stringResource(R.string.model_missing), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
            val there = hello?.getOrNull()?.phoneModel ?: 0
            if (there > 0) Main(stringResource(R.string.model_from_home, Formatter.formatShortFileSize(ctx, there))) { Jobs.start(ctx, Job.SpeechModel(null)); onClose() }
            val web = stringResource(R.string.model_from_web, Formatter.formatShortFileSize(ctx, Project.File.SPEECH.bytes))
            val bring = { Jobs.start(ctx, Job.SpeechModel(null, web = true)); onClose() }
            if (there > 0) TextButton(bring) { Text(web, style = MaterialTheme.typography.bodyLarge) } else Main(web, bring)
            TextButton(onPickModel) { Text(stringResource(R.string.model_pick), style = MaterialTheme.typography.bodyLarge) }
        }
        Part(R.string.speech_home)
        val recognize = @Composable { Option(known, stringResource(R.string.voices), stringResource(R.string.voices_about)) { known = it; scope.launch(Dispatchers.IO) { voices.turn(it, Library.get(ctx).store) } } }
        val with = home
        if (with == null) {
            Text(stringResource(R.string.home_about), Modifier.padding(vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            val pairing = remember(code) { Pairing.parse(code) }
            OutlinedTextField(
                code, { code = it }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(stringResource(R.string.home_code)) }, singleLine = true, isError = code.isNotBlank() && pairing == null,
                supportingText = if (code.isNotBlank() && pairing == null) ({ Text(stringResource(R.string.home_bad_code)) }) else null, textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { pairing?.let { onOpen(Ask.Pair(it)) } },
                trailingIcon = { if (pairing != null) IconButton({ onOpen(Ask.Pair(pairing)) }) { Icon(painterResource(D.drawable.ic_check), stringResource(R.string.home_connect)) } },
            )
            if (known) recognize() // what was learned can always be deleted
        } else {
            val state = when {
                !on -> null
                hello == null -> stringResource(R.string.home_asking)
                hello!!.isSuccess -> stringResource(R.string.home_ready, hello!!.getOrThrow().model)
                hello!!.exceptionOrNull() is Gate.Stranger -> stringResource(R.string.home_stranger)
                else -> stringResource(if (ready) R.string.home_away_phone else R.string.home_away)
            }
            Option(on, stringResource(R.string.home_use, with.name), state) { gate.on = it; on = it }
            val can = hello?.getOrNull()
            if (on && can != null) Text(
                if (can.thinks.isEmpty()) stringResource(R.string.home_no_thinks) else stringResource(R.string.home_thinks, can.thinks), Modifier.padding(vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium,
            )
            if (on && (can?.thinks?.isNotEmpty() ?: gate.thinks)) Option(sum, stringResource(R.string.auto_sum), stringResource(R.string.auto_sum_about)) { Thoughts.auto(ctx, it); sum = it }
            if (known || on && can?.people != false) recognize()
            TextButton({ gate.forget(); home = null }) { Text(stringResource(R.string.home_forget), style = MaterialTheme.typography.bodyLarge) }
        }
        if (sent > 0) TextButton({ onOpen(Ask.Sent) }) { Text(stringResource(R.string.sent), style = MaterialTheme.typography.bodyLarge) }
        Small(Pack.LIVE, R.string.live, R.string.live_about, hello?.getOrNull()?.packs.orEmpty(), onPickModel) {
            var live by remember { mutableStateOf(LiveText.on(ctx)) }
            Option(live, stringResource(R.string.live_show), stringResource(R.string.live_battery)) { live = it; LiveText.turn(ctx, it) }
        }
        Small(Pack.MEANING, R.string.meaning, R.string.meaning_about, hello?.getOrNull()?.packs.orEmpty(), onPickModel) {
            val left by Meanings.left.collectAsStateWithLifecycle()
            if (left > 0) Text(stringResource(R.string.meaning_left, left), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        }
        Part(R.string.speech_more)
        Option(auto, stringResource(R.string.auto_text), stringResource(R.string.auto_text_about)) {
            auto = it
            AutoText.turn(ctx, it)
        }
        TextButton({ onOpen(Ask.Dictionary) }) { Text(if (terms == 0) stringResource(R.string.dictionary) else stringResource(R.string.dictionary_count, terms), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** One of the small models: what it is for, where it comes from, and how to take it out. */
@Composable
private fun Small(pack: Pack, title: Int, about: Int, there: Map<String, Long>, onPick: () -> Unit, whenHere: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val job by Jobs.now.collectAsStateWithLifecycle()
    var removed by remember { mutableIntStateOf(0) }
    Part(title)
    Text(stringResource(about), Modifier.padding(vertical = 4.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
    if (remember(removed, job == null) { pack.ready(ctx) }) {
        whenHere()
        TextButton({
            if (pack == Pack.LIVE) LiveText.stop()
            pack.remove(ctx)
            if (pack == Pack.MEANING) Meanings.forget(ctx)
            removed++
        }) { Text(stringResource(R.string.pack_remove, Formatter.formatShortFileSize(ctx, pack.bytes(ctx))), style = MaterialTheme.typography.bodyLarge) }
    } else {
        there[pack.id]?.let { size -> TextButton({ Jobs.start(ctx, Job.SpeechModel(null, pack)) }) { Text(stringResource(R.string.pack_from_home, Formatter.formatShortFileSize(ctx, size)), style = MaterialTheme.typography.bodyLarge) } }
        TextButton({ Jobs.start(ctx, Job.SpeechModel(null, pack, web = true)) }) { Text(stringResource(R.string.model_from_web, Formatter.formatShortFileSize(ctx, Project.File.of(pack.id).bytes)), style = MaterialTheme.typography.bodyLarge) }
        TextButton(onPick) { Text(stringResource(R.string.pack_pick), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
fun Part(title: Int) = Text(stringResource(title), Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
fun Main(text: String, onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().padding(vertical = 8.dp).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
) { Text(text, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelLarge) }

/** A code was scanned. Nothing is connected before the owner says so, because any page can open such a link. */
@Composable
fun PairSheet(with: Pairing, onDone: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<Int?>(null) }
    fun connect() {
        busy = true
        wrong = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Gate(ctx).pair(with) } }
            busy = false
            if (r.isSuccess) onDone() else wrong = if (r.exceptionOrNull() is Gate.Stranger) R.string.home_old_code else R.string.home_away
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) connect() else wrong = R.string.home_denied }
    Sheet(stringResource(R.string.home_pair, with.name), onClose) {
        Text(stringResource(R.string.home_pair_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.home_pair_where, with.hosts.joinToString(", ")), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        val stops = remember { Gate(ctx).home?.takeIf { it.print != with.print && app.hed.backup.Backups(ctx, Library.get(ctx).store).home }?.name }
        if (stops != null) Text(stringResource(R.string.home_pair_stops, stops), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
        wrong?.let { Text(stringResource(it), Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Hed.colors.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 34.dp), color = Hed.colors.tape, trackColor = Hed.colors.deck) else Main(stringResource(R.string.home_connect)) {
            // Android 17 asks before an app may talk to other devices at home.
            if (Build.VERSION.SDK_INT >= 37 && ctx.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) else connect()
        }
        TextButton(onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** Every time that sound left the phone. */
@Composable
fun SentSheet(all: List<Recording>, hidden: Set<String>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val sent = remember { Gate(ctx).sent().take(200) }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    Sheet(stringResource(R.string.sent), onClose) {
        Text(stringResource(R.string.sent_about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        sent.forEach { s ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 8.dp)) {
                Text(if (s.what.isEmpty()) stringResource(if (s.backup) R.string.sent_settings else if (s.text) R.string.sent_question else R.string.sent_message) else all.find { it.id == s.what }?.let { ctx.titleOf(it) } ?: stringResource(if (s.what in hidden) R.string.locked_one else R.string.sent_gone), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(if (s.backup) R.string.sent_line_backup else if (s.text) R.string.sent_line_text else R.string.sent_line, date.format(Date(s.at)), s.to, Formatter.formatShortFileSize(ctx, s.bytes)), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun DictionarySheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Terms(ctx) }
    var terms by remember { mutableStateOf(store.all()) }
    var name by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (name.isBlank()) return
        store.learn("", name)
        terms = store.all()
        name = ""
    }
    Sheet(stringResource(R.string.dictionary), onClose) {
        Text(stringResource(R.string.dictionary_about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.dictionary_new)) }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
            trailingIcon = { if (name.isNotBlank()) IconButton(::add) { Icon(painterResource(D.drawable.ic_check), stringResource(R.string.add)) } },
        )
        terms.forEach { t ->
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.term, style = MaterialTheme.typography.bodyLarge)
                    if (t.wrong.isNotEmpty()) Text(stringResource(R.string.dictionary_instead, t.wrong.joinToString(", ")), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
                }
                IconButton({ store.save(terms - t); terms = store.all() }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.dictionary_remove, t.term), tint = Hed.colors.soft) }
            }
        }
    }
}
