package app.hed.recorder

import android.content.res.Resources
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.hed.audio.Keys
import app.hed.audio.AudioSpec
import app.hed.audio.Container
import app.hed.audio.FileChoice
import app.hed.audio.Store
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.text.TextFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.hed.design.R as D

@Composable
fun Dialogs(
    actions: Actions, library: Library, all: List<Recording>, profile: String, onListen: (Int) -> Unit, onExport: (List<Recording>, FileChoice, share: Boolean) -> Unit,
    onExportText: (List<Recording>, TextFormat, times: Boolean, share: Boolean) -> Unit, onPickModel: () -> Unit,
    onFindEarlier: (inFolder: Boolean) -> Unit, onPickFolder: () -> Unit, onPickBackup: () -> Unit, onPickRestore: () -> Unit, found: String?, target: String, onTarget: (String) -> Unit,
    /** Locked recordings that are not open now. */ hidden: Set<String>,
    /** The settings are open behind, and they already show what others go back to. */ inSettings: Boolean,
) {
    val close = { actions.dialog = null }
    val speech = { actions.dialog = if (inSettings) null else Ask.Speech }
    val backup = { actions.dialog = if (inSettings) null else Ask.Backup }
    when (val d = actions.dialog) {
        null -> {}
        is Ask.Rename -> TextDialog(stringResource(R.string.rename), LocalContext.current.titleOf(d.r), stringResource(R.string.name), close) { actions.rename(d.r.id, it) }
        is Ask.Folder -> FolderDialog(d.of, all, close) { name -> actions.folder(d.of.map { it.id }, name) }
        is Ask.Tags -> TagsDialog(d.of, all, close) { add, remove -> actions.tags(d.of.map { it.id }, add, remove) }
        is Ask.Details -> DetailsSheet(d.r, library, close)
        is Ask.Erase -> AlertDialog(
            close, { TextButton({ close(); actions.erase(d.ids) }) { Text(stringResource(R.string.trash_delete), color = Hed.colors.rec) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
            title = { Text(pluralStringResource(R.plurals.delete_title, d.ids.size, d.ids.size), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.delete_text), style = MaterialTheme.typography.bodyLarge) },
        )
        is Ask.Export -> ExportSheet(d.of, library, close) { choice, share -> close(); onExport(d.of, choice, share) }
        is Ask.ExportText -> ExportTextSheet(d.of, close) { format, times, share -> close(); onExportText(d.of, format, times, share) }
        Ask.Speech -> SpeechSheet({ actions.dialog = it }, { close(); onPickModel() }, close)
        is Ask.Pair -> PairSheet(d.with, speech, close)
        Ask.Sent -> SentSheet(all, hidden, speech)
        Ask.Licenses -> LicensesSheet { actions.dialog = null }
        Ask.Dictionary -> DictionarySheet(speech)
        is Ask.Preview -> PreviewSheet(d.of, { close(); actions.send(d.of.uris, d.of.mime, d.of.text) }, close)
        is Ask.Speaker -> SpeakerSheet(d.r, d.shown, d.edits, d.frames, d.paragraph, actions, close)
        is Ask.Template -> {
            val ctx = LocalContext.current
            TemplateDialog(d.old, close, { Templates.save(ctx, d.old, null); close() }) { Templates.save(ctx, d.old, it); close(); actions.sum(d.id, Templates.KIND + it.name) }
        }
        is Ask.Text -> WrittenSheet(d.r, d.written, actions, close)
        Ask.Backup -> BackupSheet({ actions.dialog = it }, onPickBackup, { close(); onPickRestore() }, close)
        is Ask.BackupKey -> BackupKeySheet(d.old, backup, backup)
        is Ask.Restore -> RestoreSheet(d.from, close)
        is Ask.Lock -> {
            val ctx = LocalContext.current
            val backup by produceState<Backed?>(null) {
                value = withContext(Dispatchers.IO) {
                    val b = Backups(ctx, library.store)
                    val places = b.places()
                    if (!b.ready || places.isEmpty()) Backed.NO else if (!b.encrypted) Backed.OPEN else if (places.all { b.state(it).waiting > 0 }) Backed.WAITING else Backed.CLOSED
                }
            }
            LockSheet(d.of.size, Guard.able(ctx), backup, { val ids = d.of.map { it.id }; actions.dialog = when (Keys.state) { Keys.State.NONE -> Ask.LockCode(ids); Keys.State.LOST -> Ask.HaveCode; Keys.State.READY -> null.also { actions.lock(ids, true) } } }, { actions.dialog = Ask.Backup }, { close(); Guard.phoneSettings(ctx) }, close)
        }
        is Ask.LockCode -> LockCodeSheet(d.old, { close(); if (d.then.isNotEmpty()) actions.lock(d.then, true) }, close)
        Ask.HaveCode -> HaveCodeSheet({ close(); actions.scope.launch { library.refresh(); library.show(Guard.recordings) } }, close)
        Ask.Back -> BackSheet(profile, close) { close(); onListen(it) }
        Ask.Copies -> Sheet(stringResource(R.string.copies), close) { CopyPlaces(all, target, onTarget, onPickFolder, onFindEarlier, found) }
    }
}

/** What runs now. Closing the window leaves it running. */
@Composable
fun JobWindow(now: Jobs.Now) {
    if (now.hidden) return
    val progress by animateFloatAsState(now.progress, label = "progress")
    AlertDialog(
        Jobs::hide, { TextButton(Jobs::hide) { Text(stringResource(R.string.job_hide)) } },
        dismissButton = { TextButton(Jobs::cancel) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(Jobs.name(now.job)), style = MaterialTheme.typography.titleLarge) },
        text = { LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = Hed.colors.tape, trackColor = Hed.colors.background) },
    )
}

@Composable
private fun ExportSheet(of: List<Recording>, library: Library, onClose: () -> Unit, onExport: (FileChoice, share: Boolean) -> Unit) = Sheet(
    if (of.size == 1) stringResource(R.string.export) else pluralStringResource(R.plurals.export_many, of.size, of.size), onClose,
) {
    val c = Hed.colors
    val ctx = LocalContext.current
    var choice by remember { mutableStateOf(ExportChoice.get(ctx)) }
    var more by rememberSaveable { mutableStateOf(false) }
    val from by produceState<AudioSpec?>(null) { if (of.size == 1) value = withContext(Dispatchers.IO) { runCatching { library.store.dir(of[0].id).readInfo().meta.profile.spec }.getOrNull() } }
    fun set(f: FileChoice) {
        choice = f
        ExportChoice.set(ctx, f)
    }
    Text(stringResource(if (of.any { it.edited }) R.string.export_edited else R.string.export_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
    FormatChoice(choice.container, FORMATS) { set(choice.copy(container = it, kbps = 0)) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(more, role = Role.Button) { more = it }.defaultMinSize(minHeight = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(D.drawable.ic_tune), null, tint = c.tape)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.sound_more), style = MaterialTheme.typography.bodyLarge)
            if (!more) Text(shortly(choice.of(from ?: AudioSpec(48_000, 1))), color = c.soft, style = MaterialTheme.typography.bodySmall)
        }
        Icon(painterResource(if (more) D.drawable.ic_up else D.drawable.ic_down), null, tint = c.soft)
    }
    if (more) FileQuality(choice, from, of.sumOf { it.keptSeconds }, ::set)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button({ onExport(choice, true) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(c.tape, c.background)) {
            Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
        }
        FilledTonalButton({ onExport(choice, false) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) {
            Text(stringResource(R.string.export_save), style = MaterialTheme.typography.labelLarge)
        }
    }
}

val FORMATS = listOf(Container.M4A, Container.MP3, Container.OGG, Container.FLAC, Container.WAV)

fun Resources.backLength(seconds: Int): String = if (seconds < 60) getString(R.string.seconds, seconds) else getQuantityString(R.plurals.minutes, seconds / 60, seconds / 60)

/** Listening before a recording. Off until the owner turns it on here, every time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackSheet(profile: String, onClose: () -> Unit, onListen: (Int) -> Unit) {
    val c = Hed.colors
    val res = LocalResources.current
    var seconds by rememberSaveable { mutableIntStateOf(120) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(stringResource(R.string.back_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.back_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            listOf(30, 60, 120, 300).forEach { s -> Choice(seconds == s, res.backLength(s)) { seconds = s } }
            Button(
                { onListen(seconds) }, Modifier.fillMaxWidth().padding(top = 16.dp).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape,
                colors = ButtonDefaults.buttonColors(c.tape, c.background),
            ) { Text(stringResource(R.string.back_on, res.profileName(profile)), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
fun TextDialog(title: String, initial: String, label: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = { onClose(); onSave(value.text) }
    AlertDialog(
        onClose, { TextButton(save) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(label) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { save() },
            )
        },
    )
}

@Composable
fun Choice(chosen: Boolean, text: String, about: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onClick).defaultMinSize(minHeight = 52.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(chosen, null)
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FolderDialog(of: List<Recording>, all: List<Recording>, onClose: () -> Unit, onPick: (String?) -> Unit) {
    val folders = remember(all) { all.mapNotNull { it.folder }.distinct().sorted() }
    val same = of.map { it.folder }.distinct().singleOrNull()
    val mixed = of.map { it.folder }.distinct().size > 1
    var name by rememberSaveable { mutableStateOf("") }
    fun pick(f: String?) { onClose(); onPick(f) }
    AlertDialog(
        onClose, { TextButton({ pick(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.folder), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice(!mixed && same == null, stringResource(R.string.folder_none)) { pick(null) }
                folders.forEach { f -> Choice(!mixed && same == f, f) { pick(f) } }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(stringResource(R.string.folder_new)) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { if (name.isNotBlank()) pick(name.trim()) },
                )
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsDialog(of: List<Recording>, all: List<Recording>, onClose: () -> Unit, onSave: (add: Set<String>, remove: Set<String>) -> Unit) {
    val before = remember { of.map { it.tagList.toSet() }.reduceOrNull { a, b -> a intersect b }.orEmpty() }
    var known by remember { mutableStateOf(all.flatMap { it.tagList }.distinct().sorted()) }
    var chosen by remember { mutableStateOf(before) }
    var name by rememberSaveable { mutableStateOf("") }
    fun add() {
        // One line per tag in the index, and a tag cannot hold a line break.
        val t = name.replace('\n', ' ').trim()
        if (t.isEmpty()) return
        if (t !in known) known = known + t
        chosen = chosen + t
        name = ""
    }
    AlertDialog(
        onClose, { TextButton({ add(); onClose(); onSave(chosen - before, before - chosen) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.tags), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    known.forEach { t ->
                        FilterChip(t in chosen, { chosen = if (t in chosen) chosen - t else chosen + t }, { Text(t, style = MaterialTheme.typography.bodyMedium) })
                    }
                }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(stringResource(R.string.tag_new)) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
                    trailingIcon = { if (name.isNotBlank()) IconButton(::add) { Icon(painterResource(D.drawable.ic_check), stringResource(R.string.add)) } },
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsSheet(r: Recording, library: Library, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val details by produceState<Library.Details?>(null, r.stamp) { value = library.details(r.id) }
    val intact by produceState<Boolean?>(null, r.id) { value = library.isIntact(r.id) }
    val sent = remember(r.id) { app.hed.text.Gate(ctx).sent().any { it.what == r.id } }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.details), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(when (intact) { null -> R.string.details_checking; true -> R.string.details_intact; false -> R.string.details_damaged }),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (intact == false) c.rec else c.ink, fontWeight = if (intact == false) FontWeight.Bold else null, style = MaterialTheme.typography.bodyLarge,
            )
            details?.let { d ->
                val copy = d.copy
                if (r.locked && !d.copyExists) Text(stringResource(R.string.details_locked), style = MaterialTheme.typography.bodyLarge) else Text(
                    if (copy != null && d.copyExists) stringResource(R.string.details_copy, place(copy.target)) else stringResource(R.string.details_no_copy),
                    color = if (d.copyExists) c.ink else c.mark, style = MaterialTheme.typography.bodyLarge,
                )
            }
            Text(stringResource(if (sent) R.string.details_sent else R.string.details_private), style = MaterialTheme.typography.bodyLarge)
            if (r.recovered) Text(stringResource(R.string.details_recovered), style = MaterialTheme.typography.bodyLarge)
            if (r.edited) Text(stringResource(R.string.details_edited, clock(r.keptSeconds)), style = MaterialTheme.typography.bodyLarge)
            Text(ctx.dateOf(r) + "\n" + clock(r.seconds) + ", " + android.text.format.Formatter.formatShortFileSize(ctx, r.bytes) + ", " + r.file.substringAfterLast('.').uppercase(),
                color = c.soft, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun place(target: String): String = if (target == Store.COPY_RECORDINGS) stringResource(R.string.copies_recordings) else
    runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(target)).substringAfter(':') }.getOrNull()?.ifEmpty { null } ?: stringResource(R.string.copies_folder)

/** Where the second copy of every recording goes. */
@Composable
fun CopyPlaces(all: List<Recording>, target: String, onTarget: (String) -> Unit, onPickFolder: () -> Unit, onFindEarlier: (Boolean) -> Unit, found: String?) = Column {
    val c = Hed.colors
    val other = target != Store.COPY_RECORDINGS && target != Store.COPY_NONE
    val missing = all.count { it.deletedAt == 0L && !it.copied && !it.locked }
    Text(stringResource(R.string.copies_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
    Choice(target == Store.COPY_RECORDINGS, stringResource(R.string.copies_recordings), "Recordings/Hed") { onTarget(Store.COPY_RECORDINGS) }
    Choice(other, stringResource(R.string.copies_folder), if (other) place(target) else null, onPickFolder)
    Choice(target == Store.COPY_NONE, stringResource(R.string.copies_off), stringResource(R.string.copies_off_about)) { onTarget(Store.COPY_NONE) }
    if (all.isNotEmpty() && target != Store.COPY_NONE) Text(
        if (missing == 0) stringResource(R.string.copies_all) else pluralStringResource(R.plurals.copies_missing, missing, missing),
        Modifier.padding(top = 8.dp), color = if (missing == 0) c.soft else c.mark, style = MaterialTheme.typography.bodyMedium,
    )
    Text(stringResource(R.string.restore_title), Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    TextButton({ onFindEarlier(false) }) { Text(stringResource(R.string.restore_phone), style = MaterialTheme.typography.bodyLarge) }
    TextButton({ onFindEarlier(true) }) { Text(stringResource(R.string.restore_folder), style = MaterialTheme.typography.bodyLarge) }
    if (found != null) Text(found, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
}
