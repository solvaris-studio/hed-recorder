package app.hed.recorder

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.hed.audio.Store
import app.hed.backup.Backup
import app.hed.backup.Backups
import app.hed.backup.Destination
import app.hed.backup.Dropbox
import app.hed.backup.Place
import app.hed.backup.Vault
import app.hed.design.Hed
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A place to bring back from, as the one address that a window and a job know.
 * What was typed only for this stays in memory, here, and is written nowhere.
 */
object Bringing {
    private const val SCHEME = "hed-place"
    @Volatile private var typed: Backups.Source? = null

    /** Null is the computer at home. */
    fun address(of: Backups.Source): Uri? = when (of.place.kind) {
        Destination.HOME -> null
        Destination.DRIVE -> Backups.DRIVE
        Destination.FOLDER -> of.place.settings.getValue("tree").toUri()
        else -> {
            typed = of
            Uri.fromParts(SCHEME, of.place.id, null)
        }
    }

    fun source(b: Backups, from: Uri?): Backups.Source {
        if (from?.scheme != SCHEME) return b.source(from)
        val id = from.schemeSpecificPart
        return typed?.takeIf { it.place.id == id } ?: b.source(id) ?: throw Place.Refused(Place.Why.SIGN_AGAIN)
    }

    /** Brings back what [job] says. A permission that was given only for this is given back at the end. */
    fun restore(ctx: Context, b: Backups, job: Job.Restore, cancelled: () -> Boolean, progress: (Float) -> Unit): Backup.Restored {
        val from = source(b, job.from)
        try {
            return b.restore(from, job.key, job.vault, cancelled, progress, job.had)
        } finally {
            typed = null
            if (from.place.kind == Dropbox.KIND) Dropbox(ctx).spare(from)
        }
    }
}

/** The backups that were found, and what opens them. */
@Composable
internal fun FoundPart(all: List<Backups.Found>, onStart: (key: String?, vault: String?) -> Unit) {
    if (all.isEmpty()) return Text(stringResource(R.string.backup_none), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
    var typed by remember { mutableStateOf("") }
    Text(stringResource(R.string.backup_restore_about), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
    // Where nothing there can tell whether a key is needed, both ways are offered.
    all.filter { !it.encrypted || it.unsure }.forEach { f -> Main(pluralStringResource(R.plurals.backup_restore_open, f.recordings, f.recordings)) { onStart(null, f.vault) } }
    if (all.none { it.encrypted || it.unsure }) return
    val key = remember(typed) { Vault.read(typed) }
    val which = remember(key, all) { key?.let { k -> Vault.of(k).id }?.let { id -> all.find { it.vault == id } } }
    val wrong = if (key != null && which == null) R.string.backup_key_other else if (key == null && typed.count { it.isLetterOrDigit() } >= 32) R.string.backup_key_wrong else null
    fun go() { if (which != null) onStart(key, null) }
    Text(stringResource(R.string.backup_restore_key), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
    KeyField(R.string.backup_key, typed, { typed = it }, wrong?.let { stringResource(it) }, ::go)
    if (which != null) Main(pluralStringResource(R.plurals.backup_restore_go, which.recordings, which.recordings), ::go)
}

/** Looks for backups in [from], which is an address of [Bringing], or on the computer at home. */
@Composable
fun RestoreSheet(from: Uri?, onClose: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val b = remember { Backups(ctx, Store(ctx)) }
    var again by remember { mutableIntStateOf(0) }
    val found by produceState<Result<List<Backups.Found>>?>(null, again) {
        value = null
        val stopped = AtomicBoolean()
        launch(Dispatchers.IO) { runCatching { b.find(Bringing.source(b, from), stopped::get) }.let { if (!stopped.get()) value = it } }
        awaitDispose { stopped.set(true) }
    }
    val scope = rememberCoroutineScope()
    var wrong by remember { mutableStateOf<Int?>(null) }
    val ask = askGoogle(b, { wrong = it }) {
        if (b.drive) b.agreed()
        again++
    }
    Sheet(stringResource(R.string.backup_bring), onClose, secret = true) { // the recovery key is typed here
        val r = found
        val all = r?.getOrNull()
        when {
            r == null -> {
                Text(stringResource(R.string.backup_looking), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp), color = c.tape, trackColor = c.deck)
            }
            all == null -> {
                val place = remember { runCatching { Bringing.source(b, from).place }.getOrNull() }
                val why = (r.exceptionOrNull() as? Place.Refused)?.why ?: Place.Why.AWAY
                Text(if (place == null) stringResource(R.string.place_sign_again) else ctx.tryProblem(why, place), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyLarge)
                Main(stringResource(R.string.backup_look_again)) { again++ }
            }
            else -> FoundPart(all) { key, vault ->
                Jobs.start(ctx, Job.Restore(from, key, vault, b.ready))
                onClose()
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
