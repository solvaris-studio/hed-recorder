package app.hed.recorder

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.hed.backup.ADDRESS
import app.hed.backup.Backups
import app.hed.backup.Dav
import app.hed.backup.Destination
import app.hed.backup.Drive
import app.hed.backup.Dropbox
import app.hed.backup.Place
import app.hed.backup.S3
import app.hed.design.Hed
import app.hed.text.Gate
import app.hed.text.Service
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.hed.design.R as D

/** The sorts of places the way people know them, each with a line about whom it is for. */
enum class Sort(val title: Int, val about: Int, val icon: Int) {
    HOME(R.string.add_home, R.string.add_home_about, D.drawable.ic_computer),
    FOLDER(R.string.add_folder, R.string.add_folder_about, D.drawable.ic_folder),
    DROPBOX(R.string.add_dropbox, R.string.add_dropbox_about, D.drawable.ic_cloud),
    DRIVE(R.string.backup_drive, R.string.add_drive_about, D.drawable.ic_cloud),
    NEXTCLOUD(R.string.add_nextcloud, R.string.add_nextcloud_about, D.drawable.ic_cloud),
    DAV(R.string.add_dav, R.string.add_dav_about, D.drawable.ic_server),
    STORAGE(R.string.add_s3, R.string.add_s3_about, D.drawable.ic_server);

    /** It gets only an encrypted backup. */
    val outside get() = this != HOME && this != FOLDER

    companion object {
        /** Those that this build has. */
        val here = entries.filter { (it != DROPBOX || Dropbox.HERE) && (it != DRIVE || Drive.HERE) }
    }
}

/** What was chosen to get to this place. */
fun sortOf(d: Destination) = when (d.kind) {
    Destination.HOME -> Sort.HOME
    Destination.FOLDER -> Sort.FOLDER
    Destination.DRIVE -> Sort.DRIVE
    Dropbox.KIND -> Sort.DROPBOX
    Dav.name -> if ("/remote.php/" in d.settings[ADDRESS].orEmpty()) Sort.NEXTCLOUD else Sort.DAV
    else -> Sort.STORAGE
}

fun placeIcon(kind: String) = when (kind) {
    Destination.HOME -> D.drawable.ic_computer
    Destination.FOLDER -> D.drawable.ic_folder
    Dav.name, S3.name -> D.drawable.ic_server
    else -> D.drawable.ic_cloud
}

/** What a place is called, also before it is one of those that are set up. */
fun Context.nameOf(d: Destination): String = d.name.ifEmpty {
    when (d.kind) {
        Destination.HOME -> getString(R.string.add_home)
        Destination.FOLDER -> folderName(d.settings["tree"].orEmpty().toUri()) ?: getString(R.string.backup_folder)
        Destination.DRIVE -> Service.DRIVE.title
        Dropbox.KIND -> Service.DROPBOX.title
        else -> d.settings[ADDRESS].orEmpty().let { a -> (if ("://" in a) a else "https://$a").toUri().host ?: a }
    }
}

fun Context.nameOf(s: Backups.Status): String = s.name.ifEmpty { nameOf(s.place) }

/** One of the services that S3 storage is bought from, and not a server of one's own. */
fun bought(d: Destination): Boolean = d.kind == S3.name && d.settings[ADDRESS].orEmpty().let { a -> S3.Known.entries.any { it.settings(a, "")?.get(ADDRESS) == a } }

/** Why nothing gets to the place [of], and what to do about it. */
fun Context.placeProblem(why: Place.Why, of: Destination, name: String = nameOf(of)): String = when (why) {
    Place.Why.FULL -> getString(R.string.place_full, name)
    Place.Why.STRANGER -> if (of.kind == Destination.HOME) getString(R.string.home_stranger) else getString(R.string.place_allow_again, name)
    Place.Why.NO_FOLDER -> when (of.kind) {
        Dav.name -> getString(R.string.place_no_folder)
        S3.name -> getString(R.string.place_no_bucket, of.settings[S3.BUCKET].orEmpty())
        else -> getString(R.string.backup_no_folder)
    }
    Place.Why.WIFI -> getString(R.string.place_wifi, name)
    Place.Why.SIGN_IN -> if (of.kind == Dropbox.KIND) getString(R.string.place_code) else getString(if (of.kind == S3.name) R.string.place_sign_key else R.string.place_sign_in, name)
    // Who agreed on a page has nothing to type.
    Place.Why.SIGN_AGAIN -> if (of.kind == Dropbox.KIND) getString(R.string.place_allow_again, name) else getString(R.string.place_sign_again)
    Place.Why.UNTRUSTED -> if (of.kind == Destination.HOME) getString(R.string.home_changed) else getString(if (approvable(of)) R.string.place_untrusted_own else R.string.place_untrusted, name)
    Place.Why.MOVED -> when (of.kind) { Dav.name -> getString(R.string.place_moved); S3.name -> getString(R.string.place_moved_s3); else -> getString(R.string.place_broken, name) }
    Place.Why.CLOCK -> getString(R.string.place_clock)
    Place.Why.TOO_LARGE -> getString(R.string.place_too_large, name)
    Place.Why.NEARBY -> getString(R.string.place_nearby)
    Place.Why.INSIDE -> getString(R.string.place_inside)
    Place.Why.OPEN -> getString(R.string.place_open)
    Place.Why.OTHER -> getString(R.string.place_other)
    Place.Why.KEY -> getString(R.string.backup_key_lost)
    Place.Why.BROKEN -> getString(R.string.place_broken, name)
    Place.Why.LATER -> getString(R.string.place_later, name)
    Place.Why.AWAY -> getString(R.string.place_away, name)
    Place.Why.HERE -> getString(R.string.place_here)
}

/** The same after a try. The owner waits for the answer, so it does not say that the backup goes on by itself. */
fun Context.tryProblem(why: Place.Why, of: Destination, name: String = nameOf(of)): String = when {
    why != Place.Why.AWAY -> placeProblem(why, of, name)
    of.kind == Destination.HOME -> getString(R.string.home_away)
    else -> getString(if (of.kind == Dav.name || of.kind == S3.name) R.string.try_away else R.string.try_silent, name)
}

/** Only a server of one's own may show a certificate that nobody else knows. */
fun approvable(d: Destination) = d.kind == Dav.name || d.kind == S3.name && !bought(d)

/** How a place is doing, a line for each thing: what stopped it, what waits, and when everything was there. */
fun Context.placeLines(s: Backups.Status, date: DateFormat): List<String> {
    if (!s.place.on) return listOf(getString(R.string.speech_off))
    // What passes by itself is worth a word only when something waits for it.
    val why = s.why?.takeIf { !it.passes && it != Place.Why.WIFI || s.waiting > 0 || s.at == 0L || s.late }
    return listOfNotNull(
        why?.let { placeProblem(it, s.place, nameOf(s)) },
        if (s.held) getString(R.string.place_held) else null,
        if (s.late) getString(R.string.place_week) else null,
        if (s.waiting > 0) resources.getQuantityString(R.plurals.backup_waiting, s.waiting, s.waiting) else null,
        if (s.damaged > 0) resources.getQuantityString(R.plurals.backup_damaged, s.damaged, s.damaged) else null,
        if (s.gone > 0) resources.getQuantityString(R.plurals.place_gone, s.gone, s.gone) else null,
        if (s.absent > 0) resources.getQuantityString(R.plurals.place_absent, s.absent, s.absent) else null,
        if (s.kept.isNotEmpty()) resources.getQuantityString(R.plurals.place_kept, s.kept.size, s.kept.size) else null,
        if (s.at > 0) getString(R.string.backup_last, "\u2068${date.format(Date(s.at))}\u2069") else null,
        s.room?.let { getString(R.string.place_room, Formatter.formatShortFileSize(this, it)) },
    )
}

/** Something about this place is for the owner to solve. */
val Backups.Status.wrong get() = needs || place.on && damaged > 0

/**
 * Everything about one place. [onSign]: its sign-in again, in a window of its own. [onNew]: a backup of its own for this phone.
 * [onEncrypt] explains why a backup without a key does not go there. [onStop] asks before it stops.
 */
@Composable
internal fun PlaceSheet(
    s: Backups.Status, b: Backups, onChange: (() -> Unit) -> Unit, onRun: () -> Unit, onOpen: (Ask) -> Unit, onFolder: () -> Unit, onSign: () -> Unit, onNew: () -> Unit, onEncrypt: () -> Unit, onStop: () -> Unit, onClose: () -> Unit,
    /** The backup goes to the computer that is connected now, and not to the one it went to. */ onInstead: () -> Unit,
) = Sheet(LocalContext.current.nameOf(s), onClose) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val d = s.place
    val home = d.kind == Destination.HOME
    val typed = d.kind == Dav.name || d.kind == S3.name
    var naming by rememberSaveable { mutableStateOf(false) }
    var erasing by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) } // the recordings that the owner is asked about
    var fine by remember { mutableStateOf(false) }
    val trial = rememberTrial(b) {
        fine = true
        // What stopped it is solved, or was only of the moment. What the owner said about the server is kept too.
        if (s.why != null || it.place.settings != d.settings) onChange { b.add(it) }
    }
    fun test(more: Map<String, String> = emptyMap()) {
        fine = false
        val settings = (trial.source?.place ?: d).settings + more
        trial.go { (if (settings == d.settings) b.source(d.id) else b.source(d.kind, d.name, settings, emptyMap())) ?: throw Place.Refused(Place.Why.SIGN_AGAIN) }
    }
    Text(ctx.placeLines(s, rememberDate()).joinToString("\n"), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = if (s.wrong) c.rec else c.soft, style = MaterialTheme.typography.bodyMedium)
    // The computer says by itself how much room it has, and whether it keeps backups at all.
    if (home && d.on && s.why != Place.Why.OTHER && s.why != Place.Why.STRANGER && s.why != Place.Why.UNTRUSTED) {
        val room by produceState<Long?>(null) { value = withContext(Dispatchers.IO) { runCatching { Gate(ctx).hello().backup }.getOrNull() } }
        room?.let { Text(if (it < 0) stringResource(R.string.backup_no_shelf) else stringResource(R.string.backup_room, "\u2068${Formatter.formatShortFileSize(ctx, it)}\u2069"), Modifier.padding(bottom = 8.dp), color = if (it < 0) c.rec else c.soft, style = MaterialTheme.typography.bodyMedium) }
    }
    if (s.held) Block {
        Note(stringResource(R.string.held_about), c.ink)
        Cell(stringResource(R.string.held_take), stringResource(R.string.held_take_about), icon = D.drawable.ic_check, acts = true) {
            onChange { b.takeOver(d.id) }
            onRun()
        }
        Cell(stringResource(R.string.held_new), stringResource(R.string.held_new_about), icon = D.drawable.ic_backup, acts = true, onClick = onNew)
    }
    Block {
        // What solves it comes first.
        when (s.why) {
            Place.Why.STRANGER, Place.Why.UNTRUSTED -> if (home) Cell(stringResource(R.string.backup_connect), icon = D.drawable.ic_computer, acts = true) { onOpen(Ask.Speech) }
            Place.Why.OTHER -> remember { Gate(ctx).home }?.let { now ->
                Cell(stringResource(R.string.place_instead, now.name), icon = D.drawable.ic_computer, acts = true, onClick = onInstead)
            }
            Place.Why.NO_FOLDER -> if (d.kind == Destination.FOLDER) Cell(stringResource(R.string.place_pick), icon = D.drawable.ic_folder, acts = true, onClick = onFolder)
            Place.Why.OPEN -> Cell(stringResource(R.string.encrypt_start), icon = D.drawable.ic_lock, acts = true, onClick = onEncrypt)
            else -> {}
        }
        if (d.on) {
            Cell(stringResource(R.string.place_test), icon = D.drawable.ic_check, acts = true) { test() }
            if (trial.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp), color = c.tape, trackColor = c.background)
            if (fine) Note(stringResource(R.string.place_fine), c.ink, live = true)
        } else Cell(stringResource(R.string.place_on), icon = D.drawable.ic_backup, acts = true) { if (d.outside && !b.encrypted) onEncrypt() else if (d.kind == Destination.DRIVE) onSign() else onChange { b.turn(d.id, true) } }
        if (d.outside && d.on) Cell(stringResource(R.string.place_sign), stringResource(if (typed) R.string.place_sign_typed else R.string.place_sign_page), icon = D.drawable.ic_lock, onClick = onSign)
        Cell(stringResource(R.string.rename), icon = D.drawable.ic_edit) { naming = true }
        if (s.kept.isNotEmpty() && d.on) Cell(stringResource(R.string.kept_erase), stringResource(R.string.kept_erase_about), icon = D.drawable.ic_trash, acts = true, tint = c.rec) { erasing = ArrayList(s.kept) }
        // Where the place cannot tell what it got, what was sent comes back to be compared.
        if (d.outside) Flip(stringResource(R.string.place_mobile), stringResource(if (typed) R.string.place_mobile_twice else R.string.place_mobile_about), d.mobile, D.drawable.ic_signal) { onChange { b.mobile(d.id, it) } }
    }
    trial.why?.let { Failed(it, trial.source?.place ?: d, trial.source, b, ::test) }
    Block { Cell(stringResource(R.string.place_stop), stringResource(R.string.place_stop_about), icon = D.drawable.ic_close, acts = true, tint = c.rec, onClick = onStop) }
    if (naming) TextDialog(stringResource(R.string.rename), ctx.nameOf(s), stringResource(R.string.name), { naming = false }) { onChange { b.rename(d.id, it) } }
    erasing?.let { asked ->
        Sure(stringResource(R.string.kept_erase), stringResource(R.string.kept_erase_about), stringResource(R.string.trash_delete), { erasing = null }) {
            onChange { b.purge(d.id, asked.toSet()) }
            onRun()
        }
    }
}

@Composable
internal fun rememberDate(): DateFormat {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
}
