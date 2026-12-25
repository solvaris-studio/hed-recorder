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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.saveable.Saver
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
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Keys
import app.hed.audio.AudioSpec
import app.hed.audio.Container
import app.hed.audio.FileChoice
import app.hed.audio.Op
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
    actions: Actions, library: Library, all: List<Recording>, profile: String, onListen: (Int) -> Unit, onExport: (List<Recording>, FileChoice, share: Boolean, whole: Boolean) -> Unit,
    onExportText: (List<Recording>, TextFormat, times: Boolean, share: Boolean) -> Unit, onPickModel: () -> Unit,
    onFindEarlier: (inFolder: Boolean) -> Unit, onPickFolder: () -> Unit, onPickRestore: () -> Unit, found: String?, target: String, onTarget: (String) -> Unit,
    /** Locked recordings that are not open now. */ hidden: Set<String>,
    /** The settings are open behind, and they already show what others go back to. */ inSettings: Boolean,
    /** Also the locked ones that are not open, for what is said of every recording. */ every: List<Recording>,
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
        is Ask.Erase -> {
            // Those whose sound was removed from the phone lose it with their backup. Not in a backup from before the one that is on, and not while no place is on: nothing is removed there.
            val ctx = LocalContext.current
            val (now, earlier) = remember(d.ids) { awayOf(ctx, library, d.ids) }
            val on = remember(d.ids) { Backups(ctx, library.store).anyOn }
            val one = d.ids.size == 1
            val gone = (if (now == 0 || !on) "" else "\n\n" + if (one) stringResource(R.string.erase_one_away) else pluralStringResource(R.plurals.erase_away, now, now)) +
                (if (earlier == 0) "" else "\n\n" + if (one) stringResource(R.string.erase_one_earlier) else pluralStringResource(R.plurals.erase_earlier, earlier, earlier))
            val about = listOfNotNull(stringResource(eraseText(d.ids.size)), eraseBackupText(d.ids.size, earlier, on)?.let { stringResource(it) }).joinToString(" ")
            AlertDialog(
                close, { TextButton({ close(); actions.erase(d.ids) }) { Text(stringResource(R.string.trash_delete), color = Hed.colors.rec) } },
                dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
                title = { Text(pluralStringResource(R.plurals.delete_title, d.ids.size, d.ids.size), style = MaterialTheme.typography.titleLarge) },
                text = { Text((if (d.size == null) about else stringResource(R.string.space_empty_text, d.size, about)) + gone, style = MaterialTheme.typography.bodyLarge) },
            )
        }
        is Ask.Trash -> {
            val ctx = LocalContext.current
            val (now, earlier) = remember(d.ids) { awayOf(ctx, library, d.ids) }
            val on = remember(d.ids) { Backups(ctx, library.store).anyOn }
            val said = listOfNotNull(
                if (now == 0) null else pluralStringResource(R.plurals.trash_away_text, now, now) + " " + stringResource(if (on) R.string.trash_away_deletes else R.string.erase_backup_off),
                if (earlier == 0) null else pluralStringResource(R.plurals.erase_earlier, earlier, earlier),
            ).joinToString("\n\n")
            AlertDialog(
                close, { TextButton({ close(); actions.toTrash(d.ids) }) { Text(stringResource(R.string.trash_move), color = Hed.colors.rec) } },
                dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
                title = { Text(stringResource(R.string.trash_away_title), style = MaterialTheme.typography.titleLarge) },
                text = { Text(said, style = MaterialTheme.typography.bodyLarge) },
            )
        }
        is Ask.Export -> ExportSheet(d.of, library, close) { choice, share, whole -> close(); onExport(d.of, choice, share, whole) }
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
        Ask.Backup -> BackupSheet({ actions.dialog = it }, { close(); onPickRestore() }, close)
        is Ask.BackupKey -> BackupKeySheet(d.old, d.draft, backup, backup, d.leaving)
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
        is Ask.LockCode -> LockCodeSheet(d.old, d.draft, { close(); if (d.then.isNotEmpty()) actions.lock(d.then, true) }, close)
        Ask.HaveCode -> HaveCodeSheet({ close(); actions.scope.launch { library.refresh(); library.show(Guard.recordings) } }, close)
        Ask.Back -> BackSheet(profile, close) { close(); onListen(it) }
        Ask.Copies -> Sheet(stringResource(R.string.copies), close) { CopyBlocks(every, target, onTarget, onPickFolder, onFindEarlier, found) }
    }
}

/** What is said before [count] recordings are erased. One has words of its own, not the "one" of a plural: in Russian that is also said of 21. */
internal fun eraseText(count: Int) = if (count == 1) R.string.erase_one_text else R.string.delete_text

/** What is said next about their backup. Nothing when the sound of every one of the [count] is only in an [earlier] backup: deleting here does not touch that one. With no place [on], nothing is deleted from a backup now. */
internal fun eraseBackupText(count: Int, earlier: Int, on: Boolean) =
    if (earlier >= count) null else if (!on) R.string.erase_backup_off else if (count == 1) R.string.erase_one_backup else R.string.delete_backup

/** For a recording with no second copy. None is coming while its sound is not on the phone, so it is not said to be one "yet". */
internal fun noCopyText(away: Boolean) = if (away) R.string.copies_off else R.string.details_no_copy

/** Of the recordings [ids] whose sound is not on the phone: how many have it in the backup of now, and how many only in one from before. */
private fun awayOf(ctx: android.content.Context, library: Library, ids: List<String>): Pair<Int, Int> {
    val away = ids.count { library.store.dir(it).isAway }
    val earlier = if (away == 0) 0 else app.hed.backup.Backups(ctx, library.store).earlier(ids)
    return away - earlier to earlier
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
private fun ExportSheet(of: List<Recording>, library: Library, onClose: () -> Unit, onExport: (FileChoice, share: Boolean, whole: Boolean) -> Unit) = Sheet(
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
    // Everything inside keeps the sound as it is, so there is no format to choose. A locked recording never goes that way.
    // It is only shared, so not more than can be shared at once: the text below then points to Save, which stays.
    val locked = of.any { it.locked }
    val may = !locked && of.size <= SHARE_AT_MOST
    var asked by rememberSaveable { mutableStateOf(false) }
    val whole = asked && may
    Option(whole, stringResource(R.string.export_whole), if (locked) stringResource(R.string.export_whole_locked) else null, enabled = may) { asked = it }
    if (whole) {
        // What the owner cut and hid in them: the one is inside the file, the other is not.
        val inside by produceState(emptySet<Op.Type>()) { value = withContext(Dispatchers.IO) { cutAndHidden(library, of) } }
        @Composable
        fun Told(text: Int) = Text(stringResource(text), Modifier.padding(top = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        Told(R.string.export_whole_about)
        if (Op.Type.HIDE in inside) Told(R.string.export_whole_hidden)
        if (Op.Type.CUT in inside) Told(R.string.export_whole_cuts)
    } else {
        Text(stringResource(if (of.any { it.edited }) R.string.export_edited else R.string.export_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.selectableGroup()) { FormatChoice(choice.container, FORMATS) { set(choice.copy(container = it, kbps = 0)) } }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).clickable(role = Role.Button) { more = !more }
                .semantics { if (more) collapse { more = false; true } else expand { more = true; true } }.defaultMinSize(minHeight = 56.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(D.drawable.ic_tune), null, tint = c.tape)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sound_more), style = MaterialTheme.typography.bodyLarge)
                if (!more) Text(shortly(choice.of(from ?: AudioSpec(48_000, 1))), color = c.soft, style = MaterialTheme.typography.bodySmall)
            }
            Icon(painterResource(if (more) D.drawable.ic_up else D.drawable.ic_down), null, tint = c.soft)
        }
        if (more) FileQuality(choice, from, of.sumOf { it.keptSeconds }, ::set)
    }
    TooManyToShare(of.size)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button({ onExport(choice, true, whole) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), enabled = of.size <= SHARE_AT_MOST, shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(c.tape, c.background)) {
            Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
        }
        if (!whole) FilledTonalButton({ onExport(choice, false, false) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) {
            Text(stringResource(R.string.export_save), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Which of the two, cut and hidden, any of [of] has. */
private fun cutAndHidden(library: Library, of: List<Recording>): Set<Op.Type> = of.filter { it.edited }.flatMapTo(HashSet()) { r ->
    runCatching {
        val d = library.store.dir(r.id)
        val edits = d.readUser().edits
        listOfNotNull(Op.Type.CUT.takeIf { edits.removed(d.readInfo().frames).isNotEmpty() }, Op.Type.HIDE.takeIf { edits.ops.any { it.type == Op.Type.HIDE } })
    }.getOrDefault(emptyList())
}

/** Why the share button is off. */
@Composable
fun TooManyToShare(count: Int) {
    if (count > SHARE_AT_MOST) Text(pluralStringResource(R.plurals.share_most, SHARE_AT_MOST, SHARE_AT_MOST), Modifier.padding(top = 12.dp), color = Hed.colors.mark, style = MaterialTheme.typography.bodyMedium)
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
            Column(Modifier.selectableGroup()) { listOf(30, 60, 120, 300).forEach { s -> Choice(seconds == s, res.backLength(s)) { seconds = s } } }
            Button(
                { onListen(seconds) }, Modifier.fillMaxWidth().padding(top = 16.dp).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape,
                colors = ButtonDefaults.buttonColors(c.tape, c.background),
            ) { Text(stringResource(R.string.back_on, res.profileName(profile)), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
fun TextDialog(title: String, initial: String, label: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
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
    val ctx = LocalContext.current
    val made by Library.get(ctx).folders.collectAsStateWithLifecycle() // also those that are still empty
    val folders = remember(all, made) { (made + all.mapNotNull { it.folder }).distinct().sorted() }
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
                Column(Modifier.selectableGroup()) {
                    Choice(!mixed && same == null, stringResource(R.string.folder_none)) { pick(null) }
                    folders.forEach { f -> Choice(!mixed && same == f, f) { pick(f) } }
                }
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
    var known by rememberSaveable(stateSaver = Saver<List<String>, ArrayList<String>>({ ArrayList(it) }, { it })) { mutableStateOf(all.flatMap { it.tagList }.distinct().sorted()) }
    var chosen by rememberSaveable(stateSaver = Saver<Set<String>, ArrayList<String>>({ ArrayList(it) }, { it.toSet() })) { mutableStateOf(before) }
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
    // What is not here cannot be compared.
    val away = remember(r.id, r.away) { library.store.dir(r.id).readAway() }
    val intact by produceState<Boolean?>(null, r.id, r.away) { value = if (r.away) null else library.isIntact(r.id) }
    val sent = remember(r.id) { app.hed.text.Gate(ctx).sent().any { it.what == r.id } }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.details), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (r.away) {
                Text(stringResource(R.string.details_away), style = MaterialTheme.typography.bodyLarge)
                away?.let { a ->
                    Text(stringResource(R.string.details_away_where, "\u2068${rememberDate().format(java.util.Date(a.at))}\u2069", a.places.joinToString(", ") { "\u2068${it.second}\u2069" }), style = MaterialTheme.typography.bodyLarge)
                }
            } else Text(
                stringResource(when (intact) { null -> R.string.details_checking; true -> R.string.details_intact; false -> R.string.details_damaged }),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (intact == false) c.rec else c.ink, fontWeight = if (intact == false) FontWeight.Bold else null, style = MaterialTheme.typography.bodyLarge,
            )
            details?.let { d ->
                val copy = d.copy
                if (r.locked && !d.copyExists) Text(stringResource(R.string.details_locked), style = MaterialTheme.typography.bodyLarge) else Text(
                    if (copy != null && d.copyExists) stringResource(R.string.details_copy, place(copy.target)) else stringResource(noCopyText(r.away)),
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
