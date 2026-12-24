package app.hed.recorder

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Keys
import app.hed.audio.Store
import app.hed.backup.Backup
import app.hed.backup.Backups
import app.hed.backup.Drive
import app.hed.backup.Place
import app.hed.backup.Vault
import app.hed.design.Hed
import app.hed.text.Gate
import app.hed.text.Voices
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a place said, as a text to show. */
fun backupProblem(why: String, drive: Boolean = false): Int = when (why) {
    Place.Why.FULL.name -> R.string.backup_full
    Place.Why.WIFI.name -> R.string.backup_drive_wifi
    Place.Why.STRANGER.name -> if (drive) R.string.backup_drive_again else R.string.home_stranger
    Place.Why.NO_FOLDER.name -> R.string.backup_no_folder
    "KEY" -> R.string.backup_key_lost
    else -> R.string.backup_away
}

fun folderName(tree: Uri): String? = runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':') }.getOrNull()?.ifEmpty { null }

@Composable
fun BackupSheet(onOpen: (Ask) -> Unit, onPickFolder: () -> Unit, onPickRestore: () -> Unit, onClose: () -> Unit) = Sheet(stringResource(R.string.backup), onClose) { Backup(onOpen, onPickFolder, onPickRestore, onClose) }

/** Where the backup goes and how it is doing. */
@Composable
fun Backup(onOpen: (Ask) -> Unit, onPickFolder: () -> Unit, onPickRestore: () -> Unit, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val b = remember { Backups(ctx, Store(ctx)) }
    val changed by Backups.changed.collectAsStateWithLifecycle()
    var mine by remember { mutableIntStateOf(0) }
    val now = changed + mine // read again after every change
    val paired = remember(now) { Gate(ctx).home }
    var stopping by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    fun change(what: () -> Unit) {
        what()
        AutoBackup.schedule(ctx, again = true)
        mine++
    }
    val scope = rememberCoroutineScope()
    var wrong by remember { mutableStateOf<Int?>(null) }
    var bringing by rememberSaveable { mutableStateOf(false) } // what the question of Google was for
    fun allowed() = if (bringing) {
        if (b.drive) b.agreed() // it may be another account
        onOpen(Ask.Restore(Backups.DRIVE))
    } else {
        change(b::agreed)
        AutoBackup.soon(ctx)
    }
    val ask = askGoogle(b, { wrong = it }, ::allowed)
    fun google(back: Boolean) {
        bringing = back
        wrong = null
        ask()
    }
    fun leave() = scope.launch { if (!withContext(Dispatchers.IO) { b.google.leave() }) wrong = R.string.backup_drive_left }
    Column {
        if (!remember(now) { b.ready }) {
            var closed by remember { mutableStateOf(true) }
            Text(stringResource(R.string.backup_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            Choice(closed, stringResource(R.string.backup_closed), stringResource(R.string.backup_closed_about)) { closed = true }
            Choice(!closed, stringResource(R.string.backup_open), stringResource(R.string.backup_open_about)) { closed = false }
            Main(stringResource(R.string.backup_begin)) { if (closed) onOpen(Ask.BackupKey(null)) else change { b.begin(null) } }
        } else {
            val states by produceState<Map<String, Backups.State>>(emptyMap(), now) { value = withContext(Dispatchers.IO) { b.places().associate { it.id to b.state(it) } } }
            @Composable
            fun Stands(id: String?) {
                val s = states.entries.firstOrNull { (if (it.key.startsWith("home-")) "home" else if (it.key == "drive") "drive" else null) == id }?.value ?: return
                val bad = s.why != null && s.why != "AWAY" && s.why != Place.Why.WIFI.name
                Text(
                    listOfNotNull(
                        s.why?.takeIf { bad || s.waiting > 0 || s.at == 0L }?.let { stringResource(backupProblem(it, id == "drive")) },
                        if (s.waiting > 0) pluralStringResource(R.plurals.backup_waiting, s.waiting, s.waiting) else null,
                        if (s.damaged > 0) pluralStringResource(R.plurals.backup_damaged, s.damaged, s.damaged) else null,
                        if (s.at > 0) stringResource(R.string.backup_last, date.format(Date(s.at))) else null,
                    ).joinToString("\n"),
                    Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = if (bad || s.damaged > 0) c.rec else c.soft, style = MaterialTheme.typography.bodyMedium,
                )
            }
            Part(R.string.backup_where)
            if (paired == null) TextButton({ onOpen(Ask.Speech) }) { Text(stringResource(R.string.backup_connect), style = MaterialTheme.typography.bodyLarge) } else {
                var home by remember(now) { mutableStateOf(b.home) }
                val room by produceState<Long?>(null, now) { value = withContext(Dispatchers.IO) { runCatching { Gate(ctx).hello().backup }.getOrNull() } }
                val about = room?.let { if (it < 0) stringResource(R.string.backup_no_shelf) else stringResource(R.string.backup_room, Formatter.formatShortFileSize(ctx, it)) }
                Option(home, stringResource(R.string.backup_home, paired.name), about) { change { b.home = it }; home = it }
                if (home) Stands("home")
            }
            val folder = remember(now) { b.folder }
            Option(folder != null, stringResource(R.string.backup_folder), folder?.let(::folderName) ?: stringResource(R.string.backup_folder_about)) { if (it) onPickFolder() else change { b.folder = null } }
            if (folder != null) Stands(null)
            val drive = remember(now) { b.drive }
            if (Drive.HERE) Option(drive, stringResource(R.string.backup_drive), stringResource(if (b.encrypted) R.string.backup_drive_closed else R.string.backup_drive_open)) {
                if (it) google(false) else { change { b.drive = false }; leave() }
            }
            if (drive) Stands("drive")
            if (drive && states["drive"]?.why == Place.Why.STRANGER.name) TextButton({ google(false) }) { Text(stringResource(R.string.backup_drive_approve), style = MaterialTheme.typography.bodyLarge) }
            if (remember(now) { b.somewhere }) {
                Main(stringResource(R.string.backup_now)) { Jobs.start(ctx, Job.Backup(Backup.Look.SOME)); onClose() }
                TextButton({ Jobs.start(ctx, Job.Backup(Backup.Look.ALL)); onClose() }) { Text(stringResource(R.string.backup_check), style = MaterialTheme.typography.bodyLarge) }
            } else Text(stringResource(R.string.backup_nowhere), Modifier.padding(vertical = 8.dp), color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            Part(R.string.speech_more)
            var charging by remember { mutableStateOf(b.charging) }
            Option(charging, stringResource(R.string.backup_charging), null) { change { b.charging = it }; charging = it }
            if (remember { Voices(ctx).on }) {
                var voices by remember { mutableStateOf(b.voices) }
                Option(voices, stringResource(R.string.backup_voices), stringResource(if (b.encrypted) R.string.backup_voices_about else R.string.backup_voices_open)) { change { b.voices = it }; voices = it }
            }
            if (b.encrypted) b.key.let { k ->
                if (k == null) Text(stringResource(R.string.backup_key_lost), color = c.rec, style = MaterialTheme.typography.bodyMedium)
                else TextButton({ onOpen(Ask.BackupKey(k)) }) { Text(stringResource(R.string.backup_key_show), style = MaterialTheme.typography.bodyLarge) }
            }
            TextButton({ stopping = true }) { Text(stringResource(R.string.backup_stop), color = c.rec, style = MaterialTheme.typography.bodyLarge) }
        }
        Part(R.string.backup_restore)
        TextButton({ onOpen(if (paired == null) Ask.Speech else Ask.Restore(null)) }) { Text(stringResource(if (paired == null) R.string.backup_restore_connect else R.string.backup_restore_home), style = MaterialTheme.typography.bodyLarge) }
        if (Drive.HERE) TextButton({ google(true) }) { Text(stringResource(R.string.backup_restore_drive), style = MaterialTheme.typography.bodyLarge) }
        TextButton(onPickRestore) { Text(stringResource(R.string.backup_restore_folder), style = MaterialTheme.typography.bodyLarge) }
    }
    wrong?.let { w -> AlertDialog({ wrong = null }, { TextButton({ wrong = null }) { Text(stringResource(R.string.backup_key_close)) } }, text = { Text(stringResource(w), style = MaterialTheme.typography.bodyLarge) }) }
    if (stopping) AlertDialog(
        { stopping = false }, { TextButton({ stopping = false; val had = b.drive; change(b::stop); if (had) leave() }) { Text(stringResource(R.string.backup_stop), color = c.rec) } },
        dismissButton = { TextButton({ stopping = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.backup_stop_title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(if (b.encrypted) R.string.backup_stop_closed else R.string.backup_stop_open), style = MaterialTheme.typography.bodyLarge) },
    )
}

/** Opens the window of Google when it is needed. After a yes, [onAllowed]. */
@Composable
private fun askGoogle(b: Backups, onWrong: (Int) -> Unit, onAllowed: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val asking = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scope.launch { if (withContext(Dispatchers.IO) { b.google.agreed(r.data) }) onAllowed() else onWrong(R.string.backup_drive_no) }
    }
    return {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { b.google.question() } }.onSuccess { q -> if (q == null) onAllowed() else asking.launch(IntentSenderRequest.Builder(q).build()) }
                .onFailure { onWrong(if (it is Drive.NotSetUp) R.string.backup_drive_setup else R.string.backup_away) }
        }
    }
}

/** Eight groups of four letters, always from left to right. */
@Composable
private fun KeyField(name: Int, typed: String, onType: (String) -> Unit, wrong: String?, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        typed, { onType(it.take(80)) }, Modifier.fillMaxWidth().focusRequester(focus).padding(vertical = 8.dp), label = { Text(stringResource(name)) }, isError = wrong != null, supportingText = wrong?.let { { Text(it) } },
        textStyle = Hed.digits.merge(MaterialTheme.typography.titleMedium).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
        // The keyboard is told that it is a password, so it does not learn it.
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onDone() },
    )
}

/** [old] is shown again. Without it a new key is made, and nothing is encrypted with it before the owner has typed it back. */
@Composable
fun BackupKeySheet(old: String?, onDone: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    CodeSheet(R.string.backup_key, R.string.backup_key_about, R.string.backup_key_warning, R.string.backup_key_turn_on, old, onClose) {
        Backups(ctx, Store(ctx)).begin(it)
        Backups.changed.value++
        onDone()
    }
}

/** The code of the locked recordings, before the first one is locked. */
@Composable
fun LockCodeSheet(old: String?, onDone: () -> Unit, onClose: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    CodeSheet(R.string.lock_code, R.string.lock_code_about, if (failed) R.string.lock_code_failed else R.string.lock_code_warning, R.string.lock_code_turn_on, old, onClose) {
        if (runCatching { Keys.set(it) }.getOrDefault(false)) onDone() else failed = true
    }
}

/** For a code that was written down before: on another phone, or before this one lost its key. */
@Composable
fun HaveCodeSheet(onDone: () -> Unit, onClose: () -> Unit) = Sheet(stringResource(R.string.lock_code), onClose, secret = true) {
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<Int?>(null) }
    val lost = remember { Keys.state == Keys.State.LOST }
    val code = Vault.read(typed)
    fun finish() {
        if (code == null) return
        val set = runCatching { Keys.set(code) }
        if (set.getOrDefault(false)) return onDone()
        // This phone locks with another code already. This one still opens what comes back from a backup.
        if (Keys.state == Keys.State.READY && runCatching { Keys.also(code) }.isSuccess) return onDone()
        wrong = if (set.isFailure || !lost) R.string.lock_code_failed else R.string.lock_code_other
    }
    Text(stringResource(if (lost) R.string.lock_code_lost else R.string.lock_code_have_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
    KeyField(R.string.lock_code_field, typed, { typed = it; wrong = null }, wrong?.let { stringResource(it) } ?: if (code == null && typed.count { it.isLetterOrDigit() } >= 32) stringResource(R.string.backup_key_wrong) else null, ::finish)
    if (code != null) Main(stringResource(R.string.lock_code_use), ::finish)
}

@Composable
private fun CodeSheet(title: Int, about: Int, warning: Int, use: Int, old: String?, onClose: () -> Unit, onKey: (String) -> Unit) {
    val ctx = LocalContext.current
    // Not kept when the screen is closed or turned: a new key is made then, and only one that was typed back is ever used.
    val key = remember { old ?: Vault.newKey() }
    var written by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    Sheet(stringResource(title), onClose, secret = true) {
        if (!written) {
            Text(stringResource(about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            SelectionContainer {
                Text(
                    Vault.shown(key).split('-').chunked(4).joinToString("\n") { it.joinToString(" - ") }, Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Hed.colors.deck, Hed.buttonShape).padding(16.dp),
                    style = Hed.digits.merge(MaterialTheme.typography.titleLarge).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Center),
                )
            }
            Text(stringResource(warning), color = Hed.colors.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            TextButton({ copy(ctx, Vault.shown(key)) }) { Text(stringResource(R.string.backup_key_copy), style = MaterialTheme.typography.bodyLarge) }
            if (old == null) Main(stringResource(R.string.backup_key_written)) { written = true } else Main(stringResource(R.string.backup_key_close), onClose)
        } else {
            val read = Vault.read(typed)
            fun finish() {
                if (read != key) return
                onKey(key)
            }
            Text(stringResource(R.string.backup_key_type), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            KeyField(title, typed, { typed = it }, if (typed.count { it.isLetterOrDigit() } >= key.length && read != key) stringResource(R.string.backup_key_wrong) else null, ::finish)
            if (read == key) Main(stringResource(use), ::finish)
            TextButton({ written = false }) { Text(stringResource(R.string.backup_key_again), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

/** Marked as a secret, so the phone does not show it in the clipboard preview. */
private fun copy(ctx: Context, key: String) {
    val clip = ClipData.newPlainText("", key)
    clip.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/** Looks for backups in [from], or on the computer at home. */
@Composable
fun RestoreSheet(from: Uri?, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    var again by remember { mutableIntStateOf(0) }
    val found by produceState<Result<List<Backups.Found>>?>(null, again) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { Backups(ctx, Store(ctx)).let { b -> b.find(b.place(from)) } } }
    }
    var typed by remember { mutableStateOf("") }
    val b = remember { Backups(ctx, Store(ctx)) }
    val scope = rememberCoroutineScope()
    var wrong by remember { mutableStateOf<Int?>(null) }
    val ask = askGoogle(b, { wrong = it }) {
        if (b.drive) b.agreed()
        again++
    }
    fun start(key: String?, vault: String?) {
        Jobs.start(ctx, Job.Restore(from, key, vault))
        onClose()
    }
    Sheet(stringResource(R.string.backup_restore), onClose) {
        val r = found
        val all = r?.getOrNull()
        when {
            r == null -> {
                Text(stringResource(R.string.backup_looking), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp), color = c.tape, trackColor = c.deck)
            }
            all == null -> {
                val why = (r.exceptionOrNull() as? Place.Refused)?.why?.name ?: "AWAY"
                Text(stringResource(backupProblem(why, from == Backups.DRIVE)), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyLarge)
                Main(stringResource(R.string.backup_look_again)) { again++ }
            }
            all.isEmpty() -> Text(stringResource(R.string.backup_none), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
            else -> {
                Text(stringResource(R.string.backup_restore_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                all.filter { !it.encrypted }.forEach { f -> Main(pluralStringResource(R.plurals.backup_restore_open, f.recordings, f.recordings)) { start(null, f.vault) } }
                if (all.any { it.encrypted }) {
                    val key = Vault.read(typed)
                    val which = key?.let { k -> all.find { it.vault == Vault.of(k).id } }
                    val wrong = if (key != null && which == null) R.string.backup_key_other else if (key == null && typed.count { it.isLetterOrDigit() } >= 32) R.string.backup_key_wrong else null
                    fun go() { if (which != null) start(key, null) }
                    Text(stringResource(R.string.backup_restore_key), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    KeyField(R.string.backup_key, typed, { typed = it }, wrong?.let { stringResource(it) }, ::go)
                    if (which != null) Main(pluralStringResource(R.plurals.backup_restore_go, which.recordings, which.recordings), ::go)
                }
            }
        }
        // Google does not ask again by itself, and the backup may be in another account.
        if (from == Backups.DRIVE && b.drive) Text(stringResource(R.string.backup_drive_on), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        else if (from == Backups.DRIVE && r != null) TextButton({
            wrong = null
            scope.launch { if (withContext(Dispatchers.IO) { b.google.leave() }) ask() else wrong = R.string.backup_drive_left }
        }) { Text(stringResource(R.string.backup_drive_other), style = MaterialTheme.typography.bodyLarge) }
        wrong?.let { Text(stringResource(it), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyMedium) }
    }
}
