package app.hed.recorder

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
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
import app.hed.backup.Destination
import app.hed.backup.Drive
import app.hed.backup.Dropbox
import app.hed.backup.PRINT
import app.hed.backup.Place
import app.hed.backup.Vault
import app.hed.design.Hed
import app.hed.text.Gate
import app.hed.text.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.hed.design.R as D

/** What stopped a backup, for a line that has no room for the name of the place. [drive]: it was Google Drive. */
fun backupProblem(why: String, drive: Boolean = false): Int = when (Place.Why.entries.firstOrNull { it.name == why }) {
    Place.Why.FULL -> R.string.backup_full
    Place.Why.WIFI -> if (drive) R.string.backup_drive_wifi else R.string.backup_wifi
    Place.Why.STRANGER -> if (drive) R.string.backup_drive_again else R.string.backup_see
    Place.Why.NO_FOLDER -> R.string.backup_no_folder
    Place.Why.KEY -> R.string.backup_key_lost
    null, Place.Why.AWAY, Place.Why.BROKEN, Place.Why.LATER -> R.string.backup_away
    else -> R.string.backup_see
}

fun folderName(tree: Uri): String? = runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':') }.getOrNull()?.ifEmpty { null }

@Composable
fun BackupSheet(onOpen: (Ask) -> Unit, onPickRestore: () -> Unit, onClose: () -> Unit) = Sheet(stringResource(R.string.backup), onClose) { Backup(onOpen, onPickRestore, onClose) }

/** A permission that a service did not take back. Kept here, because the owner may have left the window meanwhile. */
private val untaken = MutableStateFlow<Int?>(null)

/** How the backup is doing, where it goes, where else it could go, and the way back. */
@Composable
fun Backup(onOpen: (Ask) -> Unit, onPickRestore: () -> Unit, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val b = remember { Backups(ctx, Store(ctx)) }
    val changed by Backups.changed.collectAsStateWithLifecycle()
    var mine by remember { mutableIntStateOf(0) }
    val now = changed + mine // read again after every change
    val scope = rememberCoroutineScope()
    fun change(what: () -> Unit) {
        what()
        AutoBackup.schedule(ctx, again = true)
        mine++
    }
    fun run(look: Backup.Look) = Jobs.start(ctx, Job.Backup(look))
    /** What was just added or solved does not wait for the next hour. */
    fun added(what: () -> Unit) {
        change(what)
        AutoBackup.soon(ctx)
    }

    var opened by rememberSaveable { mutableStateOf<String?>(null) } // the window of one place, by its id
    var signing by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf<Sort?>(null) }
    var bringing by rememberSaveable { mutableStateOf(false) } // what the form or the question of Google is for
    var choosing by rememberSaveable { mutableStateOf(false) }
    var encrypting by rememberSaveable { mutableStateOf(false) }
    var mustEncrypt by rememberSaveable { mutableStateOf(false) } // asked for by a place that is someone else's, and not by the owner
    var stopping by rememberSaveable { mutableStateOf(false) }
    var instead by rememberSaveable { mutableStateOf<String?>(null) } // the folder that is chosen again
    var wrong by remember { mutableStateOf<Int?>(null) }
    var risky by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) } // the place that is given up, and what gives it up
    var blocked by rememberSaveable { mutableStateOf<Boolean?>(null) } // another backup was asked for, with a key or without, and sound would be left behind
    var anyway by rememberSaveable { mutableStateOf<Boolean?>(null) } // the owner chose to begin it all the same, and is asked once more

    /** Another computer takes the place of the one that the backup goes to. Asks first when sound would be left with that one only. */
    fun computer() = scope.launch {
        fun go() { added { b.home = true } }
        if (Jobs.now.value?.job is Job.Free) {
            wrong = R.string.stranded_wait
            return@launch
        }
        val old = withContext(Dispatchers.IO) { b.homePlace?.takeIf { b.stranded(it).count > 0 } }
        if (old == null) go() else risky = old to ::go
    }
    /**
     * Another backup begins, next to the one there is. Not while sound that is not on the phone would be left behind in that one,
     * except for [leaving]: recordings whose sound the owner said stays behind.
     */
    fun fresh(encrypted: Boolean, leaving: List<String> = emptyList()) = scope.launch {
        val goes = withContext(Dispatchers.IO) { (b.behind() - leaving.toSet()).isEmpty() && (encrypted || b.begin(null, leaving.toSet())) }
        when {
            !goes -> blocked = encrypted
            encrypted -> onOpen(Ask.BackupKey(null, leaving))
            else -> change {}
        }
    }
    /** Whether the backup of now can be read back. With a lost key it cannot, and only a restore, where the key is typed, can. */
    fun reads() = b.ready && (!b.encrypted || b.key != null)
    /** From the backup there is now, or from one that is restored. */
    fun bring(ids: List<String>) {
        if (reads()) Jobs.start(ctx, Job.Bring(ids)) else choosing = true
    }

    val google = askGoogle(b, { wrong = it }) {
        if (bringing) {
            if (b.drive) b.agreed() // it may be another account
            onOpen(Ask.Restore(Backups.DRIVE))
        } else added(b::agreed)
    }
    val picking = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val old = instead
        instead = null
        if (tree == null) return@rememberLauncherForActivityResult
        val may = runCatching { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        if (may.isFailure) wrong = R.string.backup_no_folder else added { b.add(b.source(tree)).let { if (old != null && old != it.id) b.remove(old) } }
    }
    fun pick(again: String?) {
        instead = again
        if (runCatching { picking.launch(null) }.isFailure) wrong = R.string.backup_no_folder
    }
    val paired = remember(now) { Gate(ctx).home }
    fun choose(sort: Sort, back: Boolean) {
        bringing = back
        when {
            sort.outside && !back && !b.encrypted -> { mustEncrypt = true; encrypting = true }
            sort == Sort.HOME -> if (paired == null) onOpen(Ask.Speech) else if (back) onOpen(Ask.Restore(null)) else computer()
            sort == Sort.FOLDER -> if (back) onPickRestore() else pick(null)
            sort == Sort.DRIVE && back -> google()
            else -> adding = sort
        }
    }
    /** What is there stays there. The service is told that the permission is over, also when this window is closed meanwhile. */
    fun leave(places: List<Destination>, first: () -> Unit) = scope.launch {
        val left = withContext(Dispatchers.IO + NonCancellable) {
            // Read before it is forgotten.
            val boxes = places.filter { it.kind == Dropbox.KIND }.mapNotNull { b.source(it.kind, it.name, it.settings, emptyMap()) }
            withContext(Dispatchers.Main) { change(first) }
            val box = boxes.map { Dropbox(ctx).leave(it, b) }.all { it }
            val drive = places.none { it.kind == Destination.DRIVE } || b.google.leave()
            (if (!box) R.string.place_dropbox_left else if (!drive) R.string.backup_drive_left else null)?.let { untaken.value = it }
        }
    }
    val untook by untaken.collectAsStateWithLifecycle()

    val all by produceState<List<Backups.Status>?>(null, now) { value = withContext(Dispatchers.IO) { b.status() } }
    Column {
        val ready = remember(now) { b.ready }
        if (!ready) Begin({ fresh(true) }, { fresh(false) }) else {
            Standing(all, remember(now) { b.somewhere }, ::run)
            if (!all.isNullOrEmpty()) Block(stringResource(R.string.backup_to)) {
                val date = rememberDate()
                all.orEmpty().forEach { s ->
                    Cell(
                        "\u2068${ctx.nameOf(s)}\u2069", ctx.placeLines(s, date).joinToString("\n"), icon = placeIcon(s.place.kind),
                        end = if (s.wrong) ({ Icon(painterResource(D.drawable.ic_warn), stringResource(R.string.now_backup_wrong), tint = c.rec) }) else null,
                    ) { opened = s.place.id }
                }
            }
            Block(stringResource(R.string.backup_add)) {
                // There is one computer at home and one Google Drive, and any number of all the others.
                for (sort in Sort.here) if (all.orEmpty().none { it.place.on && (sort == Sort.DRIVE && it.place.kind == Destination.DRIVE || sort == Sort.HOME && it.place.kind == Destination.HOME && it.why != Place.Why.OTHER) })
                    Cell(stringResource(sort.title), stringResource(sort.about), icon = sort.icon) { choose(sort, false) }
            }
            How(b, now, ::change, onOpen, { mustEncrypt = false; encrypting = true }) { stopping = true }
        }
        Block(stringResource(R.string.backup_bring)) {
            // A computer that is not the paired one any more cannot be reached. Google Drive is asked first, as when it is added.
            for (s in all.orEmpty().filter { it.place.kind != Destination.HOME || it.place.settings[PRINT] == paired?.print }) Cell(stringResource(R.string.backup_from, ctx.nameOf(s)), icon = placeIcon(s.place.kind)) {
                if (s.place.kind == Destination.DRIVE) choose(Sort.DRIVE, true) else b.source(s.place.id)?.let { onOpen(Ask.Restore(Bringing.address(it))) }
            }
            Cell(stringResource(R.string.backup_from_any), stringResource(R.string.backup_from_any_about), icon = D.drawable.ic_restore) { choosing = true }
        }
    }

    all?.firstOrNull { it.place.id == opened }?.let { s ->
        val id = s.place.id
        PlaceSheet(
            s, b, ::change, { opened = null; run(Backup.Look.SOME) }, onOpen, { opened = null; pick(id) },
            onSign = {
                opened = null
                bringing = false
                if (s.place.kind == Destination.DRIVE) google() else signing = id
            },
            onNew = { opened = null; fresh(b.encrypted) },
            onEncrypt = { opened = null; mustEncrypt = false; encrypting = true }, onStop = { leaving = id }, onClose = { opened = null },
        ) { opened = null; computer() }
    }
    all?.firstOrNull { it.place.id == signing }?.let { s ->
        PlaceForm(sortOf(s.place), s.place, false, b, { added { b.add(it) }; signing = null }) { signing = null }
    }
    if (choosing) Sheet(stringResource(R.string.backup_from_any), { choosing = false }) {
        Text(stringResource(R.string.backup_restore_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        Block { for (sort in Sort.here) Cell(stringResource(sort.title), icon = sort.icon) { choosing = false; choose(sort, true) } }
    }
    adding?.let { sort ->
        if (sort == Sort.DRIVE) Sheet(stringResource(sort.title), { adding = null }) {
            Text(stringResource(sort.about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.form_sees), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            Main(stringResource(R.string.drive_open)) { adding = null; google() }
        } else PlaceForm(sort, null, bringing, b, { added { b.add(it) }; adding = null }) { adding = null }
    }
    if (encrypting) Sheet(stringResource(R.string.encrypt_start), { encrypting = false }) {
        if (mustEncrypt) Text(stringResource(R.string.encrypt_why), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.encrypt_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        // A backup with a key is another one, and sound that is not on the phone would not move to it.
        val behind = behindBy(b)
        // It is counted while the window is already open, and is read out when it appears.
        if (!behind.isNullOrEmpty()) {
            Text(pluralStringResource(R.plurals.new_backup_blocked, behind.size, behind.size), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyMedium)
            Main(stringResource(R.string.away_bring)) { encrypting = false; bring(behind) }
            TextButton({ encrypting = false; anyway = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.new_backup_anyway), style = MaterialTheme.typography.bodyLarge) }
        } else {
            if (behind == null && freeing()) Text(stringResource(R.string.stranded_wait), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            Main(stringResource(R.string.encrypt_start), enabled = behind != null) { encrypting = false; fresh(true) }
        }
    }
    (wrong ?: untook)?.let { w ->
        val seen = { if (wrong != null) wrong = null else untaken.value = null }
        AlertDialog(seen, { TextButton(seen) { Text(stringResource(R.string.backup_key_close)) } }, text = { Text(stringResource(w), style = MaterialTheme.typography.bodyLarge) })
    }
    all?.firstOrNull { it.place.id == leaving }?.let { s ->
        val lost = strandedBy(b, s.place.id)
        Sure(stringResource(R.string.place_stop_title, ctx.nameOf(s)), stringResource(R.string.place_stop_text) + stranded(lost), stringResource(R.string.place_stop), { leaving = null }, enabled = lost != null) {
            opened = null
            leave(listOf(s.place)) { b.remove(s.place.id) }
        }
    }
    if (stopping) {
        val lost = strandedBy(b, null)
        Sure(stringResource(R.string.backup_stop_title), stringResource(if (b.encrypted) R.string.backup_stop_closed else R.string.backup_stop_open) + stranded(lost), stringResource(R.string.backup_stop), { stopping = false }, enabled = lost != null) {
            leave(all.orEmpty().map { it.place }, b::stop)
        }
    }
    risky?.let { (old, go) ->
        val lost = strandedBy(b, old)
        if (lost?.count == 0) LaunchedEffect(Unit) { risky = null } // brought back meanwhile
        Sure(stringResource(R.string.stranded_title), stranded(lost).trim(), stringResource(R.string.stranded_go), { risky = null }, enabled = lost != null) { go() }
    }
    blocked?.let { encrypted ->
        val behind = behindBy(b)
        if (behind?.isEmpty() == true) LaunchedEffect(Unit) { blocked = null }
        else {
            val said = if (behind != null) pluralStringResource(R.plurals.new_backup_blocked, behind.size, behind.size) else if (freeing()) stringResource(R.string.stranded_wait) else ""
            // The sound may never fit on the phone, or be gone for good already, so there is also a way on without it.
            Sure(
                stringResource(R.string.stranded_title), said, stringResource(if (remember(now) { reads() }) R.string.away_bring else R.string.backup_from_any), { blocked = null }, enabled = behind != null,
                other = stringResource(R.string.new_backup_anyway), onOther = { anyway = encrypted },
            ) { bring(behind.orEmpty()) }
        }
    }
    anyway?.let { encrypted ->
        val behind = behindBy(b)
        if (behind?.isEmpty() == true) LaunchedEffect(Unit) { anyway = null } // brought back meanwhile
        else {
            val said = if (behind != null) pluralStringResource(R.plurals.new_backup_leaves, behind.size, behind.size) else if (freeing()) stringResource(R.string.stranded_wait) else ""
            // The yes is about these recordings. Should sound of another one leave meanwhile, it is asked again.
            Sure(stringResource(R.string.stranded_title), said, stringResource(R.string.new_backup_anyway), { anyway = null }, enabled = behind != null) { fresh(encrypted, behind.orEmpty()) }
        }
    }
}

/** Sound is being removed from the phone now. */
@Composable
internal fun freeing(): Boolean {
    val job by Jobs.now.collectAsStateWithLifecycle()
    return job?.job is Job.Free
}

/** What [count] says about sound that is not on the phone. Null while it is counted, and while room is made: the answer would be old in a moment. Counted again after every change. */
@Composable
private fun <T> counted(about: String?, count: () -> T): T? {
    val changed by Backups.changed.collectAsStateWithLifecycle()
    val freeing = freeing()
    return key(about, changed, freeing) {
        val n by produceState<T?>(null) { if (!freeing) value = withContext(Dispatchers.IO) { count() } }
        n
    }
}

/** How many recordings have their sound neither on the phone nor in a backup that is sure to keep it, apart from [without]. Null until it is known: see [counted]. */
@Composable
internal fun strandedBy(b: Backups, without: String?): Backups.Stranded? = counted(without) { b.stranded(without) }

/** Recordings whose sound a backup under a new key would leave behind. Null until it is known: see [counted]. */
@Composable
private fun behindBy(b: Backups): List<String>? = counted(null) { b.behind() }

/** What is added to a question about ending something: empty when nothing is lost by it. */
@Composable
internal fun stranded(lost: Backups.Stranded?) = when {
    // The recovery key is named only where it opens what has the sound: a backup without a key has none.
    lost != null -> if (lost.count == 0) "" else "\n\n" + pluralStringResource(if (lost.keyed) R.plurals.stranded else R.plurals.stranded_open, lost.count, lost.count)
    freeing() -> "\n\n" + stringResource(R.string.stranded_wait)
    else -> ""
}

/** Nothing is backed up yet, and the owner chooses whether a key closes it. */
@Composable
private fun Begin(onKey: () -> Unit, onOpen: () -> Unit) = Block {
    var closed by rememberSaveable { mutableStateOf(true) }
    Text(stringResource(R.string.backup_about), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
    Column(Modifier.selectableGroup().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Choice(closed, stringResource(R.string.backup_closed), stringResource(R.string.backup_closed_about)) { closed = true }
        Choice(!closed, stringResource(R.string.backup_open), stringResource(R.string.backup_open_about)) { closed = false }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Main(stringResource(R.string.backup_begin)) { if (closed) onKey() else onOpen() } }
}

/** All of it in one sentence, and what runs now. */
@Composable
private fun Standing(all: List<Backups.Status>?, somewhere: Boolean, onRun: (Backup.Look) -> Unit) = Block {
    val c = Hed.colors
    val ctx = LocalContext.current
    val job by Jobs.now.collectAsStateWithLifecycle()
    // It is shown here, so its window stays closed.
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { Jobs.now.collect { if (it?.job is Job.Backup && !it.hidden) Jobs.hide() } } }
    val (said, bad) = all?.let { ctx.standing(it, somewhere) } ?: (" " to false)
    Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Icon(painterResource(if (bad) D.drawable.ic_warn else D.drawable.ic_backup), null, tint = if (bad) c.rec else c.tape)
        Text(said, Modifier.weight(1f), color = if (bad) c.rec else c.ink, style = MaterialTheme.typography.titleMedium)
    }
    val runs = job?.takeIf { it.job is Job.Backup }
    if (runs != null) Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        val progress by animateFloatAsState(runs.progress, label = "progress")
        Text(stringResource(Jobs.name(runs.job)), style = MaterialTheme.typography.bodyLarge)
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(vertical = 12.dp), color = c.tape, trackColor = c.background)
        TextButton({ Jobs.cancel() }) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.bodyLarge) }
    } else if (job != null) Text(stringResource(R.string.backup_after, stringResource(Jobs.name(job!!.job))), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
    else if (somewhere) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Main(stringResource(R.string.backup_now)) { onRun(Backup.Look.SOME) }
        TextButton({ onRun(Backup.Look.ALL) }) { Text(stringResource(R.string.backup_check), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** How the backup is doing, in one sentence, and whether the owner has something to do. */
internal fun Context.standing(all: List<Backups.Status>, somewhere: Boolean): Pair<String, Boolean> {
    val on = all.filter { it.place.on }
    val bad = on.filter { it.wrong }
    val waiting = on.maxOfOrNull { it.waiting } ?: 0
    return when {
        on.any { it.why == Place.Why.KEY } -> getString(R.string.backup_key_lost) to true
        on.isEmpty() -> getString(R.string.backup_nowhere) to true
        bad.size == 1 -> bad[0].let { s ->
            val what = when {
                s.why != null && !s.why!!.passes && s.why != Place.Why.WIFI -> placeProblem(s.why!!, s.place, nameOf(s))
                s.held -> getString(R.string.place_held)
                s.late -> getString(R.string.place_week)
                s.gone > 0 -> resources.getQuantityString(R.plurals.place_gone, s.gone, s.gone)
                else -> resources.getQuantityString(R.plurals.backup_damaged, s.damaged, s.damaged)
            }
            // Many of them begin with the name already.
            (if (nameOf(s) in what) what else getString(R.string.backup_needs_one, nameOf(s), what)) to true
        }
        bad.isNotEmpty() -> getString(R.string.backup_needs, bad.joinToString(", ") { "\u2068${nameOf(it)}\u2069" }) to true
        !somewhere -> getString(R.string.backup_nowhere) to true
        waiting > 0 -> resources.getQuantityString(R.plurals.backup_waiting, waiting, waiting) to false
        on.any { it.at == 0L } -> getString(R.string.backup_first) to false
        else -> resources.getQuantityString(R.plurals.backup_there, on.size, on.size) to false
    }
}

/** When it runs, what goes along, and the key. */
@Composable
private fun How(b: Backups, now: Int, change: (() -> Unit) -> Unit, onOpen: (Ask) -> Unit, onEncrypt: () -> Unit, onStop: () -> Unit) = Block(stringResource(R.string.backup_how)) {
    val ctx = LocalContext.current
    Cell(stringResource(R.string.backup_alone), stringResource(R.string.backup_alone_about), icon = D.drawable.ic_backup)
    var charging by remember(now) { mutableStateOf(b.charging) }
    Flip(stringResource(R.string.backup_charging), null, charging) { change { b.charging = it }; charging = it }
    if (remember { Voices(ctx).on }) {
        var voices by remember(now) { mutableStateOf(b.voices) }
        Flip(stringResource(R.string.backup_voices), stringResource(if (b.encrypted) R.string.backup_voices_about else R.string.backup_voices_open), voices) { change { b.voices = it }; voices = it }
    }
    if (!b.encrypted) Cell(stringResource(R.string.encrypt_start), icon = D.drawable.ic_lock, onClick = onEncrypt)
    else remember(now) { b.key }.let { k -> if (k == null) Note(stringResource(R.string.backup_key_lost), Hed.colors.rec) else Cell(stringResource(R.string.backup_key_show), icon = D.drawable.ic_lock) { onOpen(Ask.BackupKey(k)) } }
    Cell(stringResource(R.string.backup_stop), icon = D.drawable.ic_close, acts = true, tint = Hed.colors.rec, onClick = onStop)
}

/**
 * Asks once before something ends. Without [enabled] what it would cost is not known yet, and it cannot be answered with a yes.
 * [other]: a second way on, next to the yes, which gives something up. Then it is the red one, and the yes is the safe one.
 */
@Composable
internal fun Sure(title: String, text: String, yes: String, onClose: () -> Unit, enabled: Boolean = true, other: String? = null, onOther: () -> Unit = {}, onYes: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onYes() }, enabled = enabled) { Text(yes, color = if (enabled && other == null) Hed.colors.rec else Color.Unspecified) } },
    dismissButton = {
        TextButton(onClose) { Text(stringResource(R.string.cancel)) }
        if (other != null) TextButton({ onClose(); onOther() }, enabled = enabled) { Text(other, color = if (enabled) Hed.colors.rec else Color.Unspecified) }
    },
    title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
)

/** Opens the window of Google when it is needed. After a yes, [onAllowed]. */
@Composable
internal fun askGoogle(b: Backups, onWrong: (Int) -> Unit, onAllowed: () -> Unit): () -> Unit {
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
internal fun KeyField(name: Int, typed: String, onType: (String) -> Unit, wrong: String?, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        typed, { onType(it.take(80)) }, Modifier.fillMaxWidth().focusRequester(focus).padding(vertical = 8.dp), label = { Text(stringResource(name)) }, isError = wrong != null,
        // Read out when it appears. A part of its own, so that typing in the field does not read it again.
        supportingText = wrong?.let { { Text(it, Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) } },
        textStyle = Hed.digits.merge(MaterialTheme.typography.titleMedium).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
        // The keyboard is told that it is a password, so it does not learn it.
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onDone() },
    )
}

/** [old] is shown again. Without it a new key is made, and nothing is encrypted with it before the owner has typed it back. [leaving]: see [Backups.begin]. */
@Composable
fun BackupKeySheet(old: String?, draft: Draft, onDone: () -> Unit, onClose: () -> Unit, leaving: List<String> = emptyList()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stays by remember { mutableStateOf<Int?>(null) }
    CodeSheet(R.string.backup_key, R.string.backup_key_about, R.string.backup_key_warning, R.string.backup_key_turn_on, old, draft, onClose) { key ->
        scope.launch {
            // Sound may have left the phone while the key was written down.
            val left = withContext(Dispatchers.IO) { Backups(ctx, Store(ctx)).let { b -> if (b.begin(key, leaving.toSet())) null else b.behind().size } }
            if (left == null) {
                Backups.changed.value++
                onDone()
            } else stays = left
        }
    }
    stays?.let { n ->
        AlertDialog(
            onClose, { TextButton(onClose) { Text(stringResource(R.string.backup_key_close)) } },
            title = { Text(stringResource(R.string.stranded_title), style = MaterialTheme.typography.titleLarge) }, text = { Text(pluralStringResource(R.plurals.new_backup_blocked, n, n), style = MaterialTheme.typography.bodyLarge) },
        )
    }
}

/** The code of the locked recordings, before the first one is locked. */
@Composable
fun LockCodeSheet(old: String?, draft: Draft, onDone: () -> Unit, onClose: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    CodeSheet(R.string.lock_code, R.string.lock_code_about, if (failed) R.string.lock_code_failed else R.string.lock_code_warning, R.string.lock_code_turn_on, old, draft, onClose) {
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
private fun CodeSheet(title: Int, about: Int, warning: Int, use: Int, old: String?, draft: Draft, onClose: () -> Unit, onKey: (String) -> Unit) {
    val ctx = LocalContext.current
    // The same key while the screen is turned, so what was written down stays right. A closed sheet forgets it, and only one that was typed back is ever used.
    val key = old ?: draft.key
    Sheet(stringResource(title), onClose, secret = true) {
        if (!draft.written) {
            Text(stringResource(about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            // Not selectable: the button below copies it marked as secret, and a copy from a selection would not be.
            // Letter by letter, with a stop after each group of four: read as words they could not be written down.
            val letters = Vault.shown(key).split('-').joinToString(", ") { it.toList().joinToString(" ") }
            Text(
                Vault.shown(key).split('-').chunked(4).joinToString("\n") { it.joinToString(" - ") }, Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Hed.colors.deck, Hed.buttonShape).padding(16.dp).semantics { contentDescription = letters },
                style = Hed.digits.merge(MaterialTheme.typography.titleLarge).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Center),
            )
            Text(stringResource(warning), color = Hed.colors.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            TextButton({ copy(ctx, Vault.shown(key)) }) { Text(stringResource(R.string.backup_key_copy), style = MaterialTheme.typography.bodyLarge) }
            if (old == null) Main(stringResource(R.string.backup_key_written)) { draft.written = true } else Main(stringResource(R.string.backup_key_close), onClose)
        } else {
            val read = Vault.read(draft.typed)
            fun finish() {
                if (read != key) return
                onKey(key)
            }
            Text(stringResource(R.string.backup_key_type), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            KeyField(title, draft.typed, { draft.typed = it }, if (draft.typed.count { it.isLetterOrDigit() } >= key.length && read != key) stringResource(R.string.backup_key_wrong) else null, ::finish)
            if (read == key) Main(stringResource(use), ::finish)
            TextButton({ draft.written = false }) { Text(stringResource(R.string.backup_key_again), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

/** Marked as a secret, so the phone does not show it in the clipboard preview. */
private fun copy(ctx: Context, key: String) {
    val clip = ClipData.newPlainText("", key)
    clip.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
