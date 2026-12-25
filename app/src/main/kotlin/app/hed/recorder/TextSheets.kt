package app.hed.recorder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.Color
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
import androidx.lifecycle.compose.LifecycleResumeEffect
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, /** Not in screenshots, and not in the list of open apps. */ secret: Boolean = false, /** [title] is the name of a recording. */ named: Boolean = false, content: @Composable () -> Unit) =
    ModalBottomSheet(onClose, properties = ModalBottomSheetProperties(securePolicy = if (secret) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Hed.colors.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.let { if (named) it.named(title) else it })
            content()
        }
    }

@Composable
fun Option(on: Boolean, text: String, about: String?, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).defaultMinSize(minHeight = 56.dp).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (about != null) Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
    }
    Switch(on, null, enabled = enabled)
}

/** One thing to do, in a window that offers several. */
@Composable
fun Act(icon: Int, text: String, about: String? = null, tint: Color = Hed.colors.tape, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 48.dp).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Icon(painterResource(icon), null, tint = tint)
    Column(Modifier.weight(1f)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (about != null) Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ExportTextSheet(of: List<Recording>, onClose: () -> Unit, onExport: (TextFormat, times: Boolean, share: Boolean) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(TextFormat.DOCX) }
    var times by rememberSaveable { mutableStateOf(true) }
    Sheet(if (of.size == 1) stringResource(R.string.export_text) else pluralStringResource(R.plurals.export_text_many, of.size, of.size), onClose) {
        if (of.any { it.edited }) Text(stringResource(R.string.export_text_edited), Modifier.padding(top = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.selectableGroup()) {
            listOf(
                TextFormat.DOCX to R.string.format_docx, TextFormat.PDF to R.string.format_pdf, TextFormat.TXT to R.string.format_txt, TextFormat.MD to R.string.format_md,
                TextFormat.SRT to R.string.format_srt, TextFormat.VTT to R.string.format_vtt, TextFormat.JSON to R.string.format_json,
            ).forEach { (f, about) -> Choice(chosen == f, if (f == TextFormat.MD) "Markdown" else if (f == TextFormat.DOCX) "Word" else f.name, stringResource(about)) { chosen = f } }
        }
        // Subtitles and JSON are made of times. In the others the owner decides.
        if (chosen in setOf(TextFormat.DOCX, TextFormat.PDF, TextFormat.TXT, TextFormat.MD)) Option(times, stringResource(R.string.export_times), null) { times = it }
        TooManyToShare(of.size)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ onExport(chosen, times, true) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), enabled = of.size <= SHARE_AT_MOST, shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background)) {
                Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
            }
            FilledTonalButton({ onExport(chosen, times, false) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) {
                Text(stringResource(R.string.export_save), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun SpeechSheet(onOpen: (Ask) -> Unit, onPickModel: () -> Unit, onClose: () -> Unit) = Sheet(stringResource(R.string.text), onClose) { SpeechPage(onOpen, onPickModel, onClose) }

@Composable
fun Part(title: Int) = Text(stringResource(title), Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
fun Main(text: String, onClick: () -> Unit) = Main(text, true, onClick)

@Composable
fun Main(text: String, enabled: Boolean, onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().padding(vertical = 8.dp).defaultMinSize(minHeight = 56.dp), enabled = enabled, shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
) { Text(text, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelLarge) }

/** Android 17: without this permission nothing at home can be reached. Shows nothing while there is nothing to ask. */
@Composable
internal fun AllowNearby(modifier: Modifier = Modifier, onAllowed: () -> Unit = {}) {
    if (Build.VERSION.SDK_INT < 37) return
    val ctx = LocalContext.current
    // Both are kept through a turn of the screen under Android's window, whose answer then comes before the screen is resumed.
    var missing by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    fun look() {
        val now = !Gate(ctx).nearby()
        if (missing && !now) {
            Texts.failed.update { f -> f.filterValues { it != R.string.place_nearby } }
            onAllowed()
        }
        missing = now
    }
    LifecycleResumeEffect(Unit) {
        look()
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) look() else denied = true }
    if (missing) Column(modifier) {
        Text(stringResource(if (denied) R.string.home_denied else R.string.place_nearby), Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Hed.colors.rec, style = MaterialTheme.typography.bodyMedium)
        Main(stringResource(R.string.fix_nearby)) {
            // Android may not ask again after a refusal, and then only the settings are left.
            if (denied) ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) else ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
}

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
            // A certificate that is not the one in the code means that the code is an old one.
            if (r.isSuccess) onDone() else wrong = when (r.exceptionOrNull()) {
                is Gate.Stranger, is Gate.Untrusted -> R.string.home_old_code
                is Gate.NotAllowed -> R.string.home_denied
                else -> R.string.home_away
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) connect() else wrong = R.string.home_denied }
    Sheet(stringResource(R.string.home_pair, with.name), onClose) {
        Text(stringResource(R.string.home_pair_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.home_pair_where, with.hosts.joinToString(", ")), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        val other = remember { Gate(ctx).home?.takeIf { it.print != with.print } }
        val backups = remember { app.hed.backup.Backups(ctx, Library.get(ctx).store) }
        val stops = remember { other?.name?.takeIf { backups.home } }
        if (stops != null) Text(stringResource(R.string.home_pair_stops, stops), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
        // Sound that left the phone for the computer of now cannot come back once another one took its place.
        val lost = if (other == null) app.hed.backup.Backups.Stranded(0, false) else strandedBy(backups, remember { backups.pairedPlace })
        val warning = if (lost?.count == 0) "" else stranded(lost).trim() + if (lost == null) "" else " " + stringResource(R.string.stranded_old_computer)
        if (warning.isNotEmpty()) Text(warning, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Hed.colors.rec, style = MaterialTheme.typography.bodyMedium)
        wrong?.let { Text(stringResource(it), Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Hed.colors.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 34.dp), color = Hed.colors.tape, trackColor = Hed.colors.deck) else Main(stringResource(R.string.home_connect), enabled = lost != null) {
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
    val listed = remember { Gate(ctx).sent() }
    val sent = listed.take(200)
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    Sheet(stringResource(R.string.sent), onClose) {
        Text(stringResource(R.string.sent_about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        sent.forEach { s ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 8.dp)) {
                val what = if (s.what.isEmpty()) stringResource(if (s.backup) R.string.sent_settings else if (s.text) R.string.sent_question else R.string.sent_message) else all.find { it.id == s.what }?.let { ctx.titleOf(it) } ?: stringResource(if (s.what in hidden) R.string.locked_one else R.string.sent_gone)
                Text(what, style = MaterialTheme.typography.bodyLarge.named(what))
                Text(stringResource(if (s.backup) R.string.sent_line_backup else if (s.text) R.string.sent_line_text else R.string.sent_line, date.format(Date(s.at)), s.to, Formatter.formatShortFileSize(ctx, s.bytes)), color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (listed.size > sent.size) Text(stringResource(R.string.sent_latest), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun DictionarySheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Terms(ctx) }
    var terms by remember { mutableStateOf(store.all()) }
    var name by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (name.isBlank() || !ctx.kept { store.learn("", name) }) return // what was typed stays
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
                IconButton({ ctx.kept { store.save(store.all() - t) }; terms = store.all() }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.dictionary_remove, t.term), tint = Hed.colors.soft) }
            }
        }
    }
}
