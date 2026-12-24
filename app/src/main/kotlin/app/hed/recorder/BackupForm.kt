package app.hed.recorder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import app.hed.backup.ADDRESS
import app.hed.backup.AT_HOME
import app.hed.backup.Backups
import app.hed.backup.Dav
import app.hed.backup.Destination
import app.hed.backup.DrivePlace
import app.hed.backup.Dropbox
import app.hed.backup.PRINT
import app.hed.backup.Place
import app.hed.backup.S3
import app.hed.backup.WITHIN
import app.hed.design.Hed
import app.hed.text.Site
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.hed.design.R as D

/** One try of a place. What it said stays until the next one. [back]: it only looks for backups there, and writes nothing. */
@Stable
internal class Trial(private val b: Backups, private val scope: CoroutineScope, private val back: Boolean, private val onFine: (Backups.Source) -> Unit) {
    var busy by mutableStateOf(false)
        private set
    var why by mutableStateOf<Place.Why?>(null)
        private set
    /** The backups that are there, after a look. */
    var found by mutableStateOf<List<Backups.Found>?>(null)
        private set
    /** What was tried last, or null when it did not even get that far. */
    var source by mutableStateOf<Backups.Source?>(null)
    private var stopped = AtomicBoolean()

    fun go(of: (cancelled: () -> Boolean) -> Backups.Source) {
        stop()
        val mine = AtomicBoolean().also { stopped = it }
        busy = true
        why = null
        found = null
        scope.launch {
            var there: List<Backups.Found>? = null
            val no = withContext(Dispatchers.IO) {
                try {
                    val s = of(mine::get).also { source = it }
                    if (back) null.also { there = b.find(s, mine::get) } else b.test(s, mine::get)
                } catch (e: Exception) {
                    (e as? Place.Refused)?.why ?: if (e is IOException) Place.Why.AWAY else Place.Why.HERE
                }
            }
            if (mine.get()) return@launch
            busy = false
            why = no
            found = there
            if (no == null) source?.let(onFine)
        }
    }

    fun stop() {
        stopped.set(true)
        busy = false
    }
}

@Composable
internal fun rememberTrial(b: Backups, back: Boolean = false, onFine: (Backups.Source) -> Unit): Trial {
    val scope = rememberCoroutineScope()
    val fine by rememberUpdatedState(onFine)
    val trial = remember { Trial(b, scope, back) { fine(it) } }
    DisposableEffect(Unit) { onDispose(trial::stop) }
    return trial
}

/**
 * What has to be typed for a place of the [sort], until it works.
 * [of]: that place signs in again, so only the secret part is asked for. [back]: it is only looked into, and what is found there can be brought back at once.
 */
@Composable
internal fun PlaceForm(sort: Sort, of: Destination?, back: Boolean, b: Backups, onAdd: (Backups.Source) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    val used = remember { AtomicBoolean() }
    val trial = rememberTrial(b, back) {
        if (back) return@rememberTrial
        used.set(true)
        onAdd(it)
    }
    // A permission that led to nothing is given back.
    if (sort == Sort.DROPBOX) DisposableEffect(Unit) { onDispose { if (!used.get()) trial.source?.let { giveBack(ctx, b, it) } } }
    val name = stringResource(sort.title)
    // Also once a backup was found: the recovery key is typed then.
    Sheet(if (of != null) stringResource(R.string.place_sign) else if (back) stringResource(R.string.backup_from, name) else name, onClose, secret = shown || !trial.found.isNullOrEmpty()) {
        val all = trial.found
        if (!all.isNullOrEmpty()) FoundPart(all) { key, vault ->
            used.set(true)
            Jobs.start(ctx, Job.Restore(Bringing.address(trial.source!!), key, vault, b.ready))
            onClose()
        } else {
            val end = End(trial, b, back, if (back) R.string.form_look else if (of != null) R.string.form_save else R.string.form_add)
            when (sort) {
                Sort.DROPBOX -> DropboxForm(end)
                Sort.STORAGE -> StorageForm(of, end, shown) { shown = it }
                else -> DavForm(sort == Sort.NEXTCLOUD, of, end, shown) { shown = it }
            }
            if (all != null) Text(stringResource(R.string.backup_none), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private fun giveBack(ctx: Context, b: Backups, from: Backups.Source) { CoroutineScope(Dispatchers.IO).launch { runCatching { Dropbox(ctx).leave(from, b) } } }

/** What every form ends with. */
private class End(val trial: Trial, val b: Backups, val back: Boolean, val label: Int) {
    /** [kind]: what it is, for as long as there is no place yet. */
    @Composable
    fun Show(kind: String, onAgain: (Map<String, String>) -> Unit, onGo: () -> Unit) {
        Text(stringResource(R.string.form_sees), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        if (trial.busy) {
            Text(stringResource(if (back) R.string.backup_looking else R.string.form_busy), Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp), color = Hed.colors.tape, trackColor = Hed.colors.deck)
        } else Main(stringResource(label), onGo)
        trial.why?.let { Failed(it, trial.source?.place ?: Destination("", kind, ""), trial.source, b, onAgain, back) }
    }
}

/** The place that was typed. One that is in the list already keeps the name that the owner gave it, and a second one of the same service is told from the first by [more]. */
private fun Backups.typed(kind: String, settings: Map<String, String>, secrets: Map<String, String>, title: String = "", more: String = ""): Backups.Source {
    val id = source(kind, title, settings, secrets)?.place?.id ?: throw Place.Refused(Place.Why.MOVED)
    val name = source(id)?.place?.name ?: if (title.isNotEmpty() && status().any { it.name == title }) "$title ($more)" else title
    return source(kind, name, settings, secrets)!!
}

/** Nextcloud, where the address is made from the one that is known from the browser, or any other server. */
@Composable
private fun DavForm(cloud: Boolean, of: Destination?, end: End, shown: Boolean, onShown: (Boolean) -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var within by rememberSaveable { mutableStateOf(DrivePlace.NAME) }
    var tried by remember { mutableStateOf(false) }
    /** What the owner said about this server after a try. */
    var said by remember(address) { mutableStateOf(emptyMap<String, String>()) }
    val typed = of?.settings ?: mapOf(ADDRESS to if (address.isBlank()) "" else if (cloud) Dav.nextcloud(address, user) else address.trim(), Dav.USER to user.trim(), WITHIN to within)
    val secret = mapOf(Dav.PASSWORD to password)
    val wrong = if (tried) Dav.wrong(typed + secret) else emptySet()
    fun go(more: Map<String, String> = emptyMap()) {
        tried = true
        said += more
        val settings = typed + said
        if (Dav.wrong(settings + secret).isEmpty()) end.trial.go { end.b.typed(Dav.name, settings, secret) }
    }
    About(if (cloud) R.string.form_nextcloud_about else R.string.form_dav_about)
    if (of == null) {
        Typed(
            if (cloud) R.string.form_address else R.string.form_dav, address, stringResource(R.string.form_example, if (cloud) "https://cloud.example.com" else "https://example.com/dav/"),
            R.string.form_bad_address.takeIf { ADDRESS in wrong }, KeyboardType.Uri,
        ) { address = it }
        Typed(R.string.form_user, user, null, (if (user.isBlank()) R.string.form_empty else R.string.form_bad).takeIf { Dav.USER in wrong }) { user = it }
    }
    Hidden(if (cloud) R.string.form_app_password else R.string.form_password, password, R.string.form_empty.takeIf { Dav.PASSWORD in wrong }, shown, onShown, ::go) { password = it }
    if (of == null) More { Typed(R.string.form_within, within, stringResource(R.string.form_within_about), R.string.form_bad.takeIf { WITHIN in wrong }) { within = it } }
    end.Show(Dav.name, ::go) { go() }
}

@Composable
private fun StorageForm(of: Destination?, end: End, shown: Boolean, onShown: (Boolean) -> Unit) {
    /** Null is a server of one's own. */
    var service by rememberSaveable { mutableStateOf<S3.Known?>(S3.Known.B2) }
    var address by rememberSaveable { mutableStateOf("") }
    var region by rememberSaveable { mutableStateOf("") }
    var bucket by rememberSaveable { mutableStateOf("") }
    var id by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var within by rememberSaveable { mutableStateOf(DrivePlace.NAME) }
    var tried by remember { mutableStateOf(false) }
    var said by remember(address, service) { mutableStateOf(emptyMap<String, String>()) }
    val with = service
    val typed = of?.settings ?: if (with != null) with.settings(address, bucket, within) else mapOf(ADDRESS to address.trim(), S3.BUCKET to bucket.trim(), WITHIN to within) + if (region.isBlank()) emptyMap() else mapOf(S3.REGION to region.trim())
    val secret = mapOf(S3.KEY_ID to id, S3.KEY to key)
    // Without an address it is the address that is wrong.
    val bad = S3.wrong((typed ?: mapOf(S3.BUCKET to bucket, WITHIN to within)) + secret)
    val wrong = if (tried) bad else emptySet()
    fun go(more: Map<String, String> = emptyMap()) {
        tried = true
        said += more
        if (typed != null && bad.isEmpty()) (typed + said).let { settings -> end.trial.go { end.b.typed(S3.name, settings, secret, with?.title.orEmpty(), bucket.trim()) } }
    }
    if (of == null) {
        val own = stringResource(R.string.form_own)
        Column(Modifier.padding(top = 8.dp)) { Chips(S3.Known.entries + null, { it == service }, { it?.title ?: own }, one = stringResource(R.string.form_service)) { service = it; tried = false } }
        About(when (with) { S3.Known.B2 -> R.string.form_b2; S3.Known.R2 -> R.string.form_r2; S3.Known.WASABI -> R.string.form_wasabi; S3.Known.AWS -> R.string.form_aws; null -> R.string.form_s3_own })
        Typed(
            when (with) { S3.Known.R2 -> R.string.form_account; S3.Known.WASABI, S3.Known.AWS -> R.string.form_region; else -> R.string.form_endpoint }, address,
            when (with) {
                S3.Known.B2 -> stringResource(R.string.form_example, "s3.eu-central-003.backblazeb2.com")
                S3.Known.R2 -> stringResource(R.string.form_account_about)
                S3.Known.WASABI -> stringResource(R.string.form_example, "eu-west-1")
                S3.Known.AWS -> stringResource(R.string.form_example, "il-central-1")
                null -> stringResource(R.string.form_example, "https://s3.example.com")
            },
            (if (address.isBlank()) R.string.form_empty else if (with == null) R.string.form_bad_address else R.string.form_bad_word).takeIf { ADDRESS in wrong }, KeyboardType.Uri,
        ) { address = it }
        Typed(R.string.form_bucket, bucket, null, (if (bucket.isBlank()) R.string.form_empty else R.string.form_bad_bucket).takeIf { S3.BUCKET in wrong }, KeyboardType.Uri) { bucket = it }
    }
    Typed(R.string.form_key_id, id, null, (if (id.isBlank()) R.string.form_empty else R.string.form_bad).takeIf { S3.KEY_ID in wrong }, KeyboardType.Uri) { id = it }
    Hidden(R.string.form_key, key, R.string.form_empty.takeIf { S3.KEY in wrong }, shown, onShown, ::go) { key = it }
    if (of == null) More(open = S3.REGION in wrong || WITHIN in wrong) {
        if (with == null) Typed(R.string.form_region_maybe, region, stringResource(R.string.form_example, "us-east-1"), R.string.form_bad.takeIf { S3.REGION in wrong }, KeyboardType.Uri) { region = it }
        Typed(R.string.form_within, within, stringResource(R.string.form_within_about), R.string.form_bad.takeIf { WITHIN in wrong }) { within = it }
    }
    end.Show(S3.name, ::go) { go() }
}

/** The owner agrees on a page of Dropbox in their browser, and brings a code from there. */
@Composable
private fun DropboxForm(end: End) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<Int?>(null) }
    val trial = end.trial
    fun again() {
        trial.stop() // one that is still looking would show what it found for a permission that is given back here
        trial.source?.let { giveBack(ctx, end.b, it) }
        trial.source = null
    }
    fun go() {
        if (trial.busy) return // the keyboard stays open, and the code is good only once
        wrong = if (code.isBlank()) R.string.form_empty else if (Dropbox.code(code) == null) R.string.place_code else null
        if (wrong != null) return
        // A code is good only once. What it gave is tried again without it.
        val had = trial.source
        trial.go { stopped -> had ?: Dropbox(ctx, stopped).agreed(code, end.b) }
    }
    About(R.string.dropbox_about)
    Act(D.drawable.ic_share, stringResource(R.string.dropbox_open)) {
        again()
        code = ""
        wrong = null
        scope.launch {
            val page = withContext(Dispatchers.IO) { Dropbox(ctx).page() }
            if (runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, page)) }.isFailure) wrong = R.string.no_browser
        }
    }
    Typed(R.string.dropbox_code, code, null, wrong, KeyboardType.Uri, ::go) {
        again()
        code = it
        wrong = null
    }
    end.Show(Dropbox.KIND, { go() }, ::go)
}

/** What most people never have to touch. */
@Composable
private fun More(open: Boolean = false, content: @Composable () -> Unit) {
    var more by rememberSaveable { mutableStateOf(false) }
    if (more || open) content() else TextButton({ more = true }) { Text(stringResource(R.string.speech_more), style = MaterialTheme.typography.bodyLarge) }
}

@Composable
private fun About(text: Int) = Text(stringResource(text), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)

/** One thing to type, always from left to right. What is [wrong] with it comes instead of the [hint]. [onDone]: it is the last one. */
@Composable
private fun Typed(label: Int, text: String, hint: String?, wrong: Int?, keyboard: KeyboardType = KeyboardType.Text, onDone: (() -> Unit)? = null, onType: (String) -> Unit) = OutlinedTextField(
    text, { onType(it.take(1000)) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(stringResource(label)) }, singleLine = true, isError = wrong != null,
    supportingText = (wrong?.let { stringResource(it) } ?: hint)?.let { { Text(it) } }, textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
    keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions { onDone() },
)

/** A password or a key. It is dots until the owner asks to see it, and it is not kept when Android closes the screen. */
@Composable
private fun Hidden(label: Int, text: String, wrong: Int?, shown: Boolean, onShown: (Boolean) -> Unit, onDone: () -> Unit, onType: (String) -> Unit) = OutlinedTextField(
    text, { onType(it.take(1000)) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(stringResource(label)) }, singleLine = true, isError = wrong != null, supportingText = wrong?.let { { Text(stringResource(it)) } },
    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr), visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
    trailingIcon = { IconButton({ onShown(!shown) }) { Icon(painterResource(D.drawable.ic_eye), stringResource(if (shown) R.string.form_hide else R.string.form_show), tint = if (shown) Hed.colors.tape else Hed.colors.soft) } },
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onDone() },
)

/** What a try goes through, in this order. */
private enum class Stage(val title: Int) {
    REACH(R.string.step_reach), SURE(R.string.step_sure), SIGN(R.string.step_sign), FOLDER(R.string.step_folder), FILE(R.string.step_file);

    /** Whether there is such a step in a place like this. */
    fun isIn(kind: String) = when (this) {
        REACH, SIGN -> kind != Destination.FOLDER
        SURE -> kind == Dav.name || kind == S3.name
        FOLDER -> kind == Destination.FOLDER || kind == Dav.name || kind == S3.name
        FILE -> true
    }

    companion object {
        fun of(why: Place.Why) = when (why) {
            Place.Why.AWAY, Place.Why.MOVED, Place.Why.INSIDE, Place.Why.NEARBY, Place.Why.WIFI -> REACH
            Place.Why.UNTRUSTED, Place.Why.CLOCK -> SURE
            Place.Why.SIGN_IN, Place.Why.SIGN_AGAIN, Place.Why.STRANGER, Place.Why.OTHER, Place.Why.OPEN, Place.Why.KEY -> SIGN
            Place.Why.NO_FOLDER -> FOLDER
            Place.Why.FULL, Place.Why.TOO_LARGE, Place.Why.BROKEN, Place.Why.LATER, Place.Why.HERE -> FILE
        }
    }
}

/** How far a try got, what stopped it, and what can be done about it right here. [onAgain]: another try, with what the owner said about the server. [back]: nothing was sent there. */
@Composable
internal fun Failed(why: Place.Why, of: Destination, source: Backups.Source?, b: Backups, onAgain: (Map<String, String>) -> Unit, back: Boolean = false) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val failed = Stage.of(why)
    // An error or a busy server can come at any step after it was reached, so nothing is said about those in between.
    val vague = why == Place.Why.BROKEN || why == Place.Why.LATER || why == Place.Why.HERE
    Block {
        for (s in Stage.entries.filter { it < failed && it.isIn(of.kind) && !(vague && it > Stage.SURE) }) Cell(stringResource(s.title), end = { Icon(painterResource(D.drawable.ic_check), stringResource(R.string.step_fine), tint = c.tape) })
        if (!(back && failed == Stage.FILE)) Cell(stringResource(failed.title), end = { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.step_failed), tint = c.rec) })
        Note(ctx.tryProblem(why, of), c.rec, live = true)
    }
    if (why == Place.Why.INSIDE && approvable(of)) Main(stringResource(R.string.fix_inside)) { onAgain(mapOf(AT_HOME to "1")) }
    if (why == Place.Why.UNTRUSTED && approvable(of) && source != null) Certificate(source, b) { onAgain(mapOf(PRINT to it)) }
    if (why == Place.Why.NEARBY) {
        var denied by remember { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onAgain(emptyMap()) else denied = true }
        if (denied) Text(stringResource(R.string.home_denied), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyMedium)
        if (Build.VERSION.SDK_INT >= 37) Main(stringResource(R.string.fix_nearby)) { ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
    }
}

/** The fingerprint of a certificate that the phone does not know. Nothing is sent to the server before the owner compared it and said that it is the right one. */
@Composable
private fun Certificate(source: Backups.Source, b: Backups, onSame: (String) -> Unit) {
    val c = Hed.colors
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var none by remember { mutableStateOf(false) }
    var print by remember(source) { mutableStateOf<String?>(null) }
    val now = print
    if (PRINT in source.place.settings) Text(stringResource(R.string.cert_changed), Modifier.padding(vertical = 8.dp), color = c.rec, style = MaterialTheme.typography.bodyMedium)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp), color = c.tape, trackColor = c.deck)
    else if (now == null) TextButton({
        busy = true
        none = false
        scope.launch {
            print = withContext(Dispatchers.IO) { b.print(source) }
            none = print == null
            busy = false
        }
    }) { Text(stringResource(R.string.cert_show), style = MaterialTheme.typography.bodyLarge) }
    else {
        Text(stringResource(R.string.cert_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        SelectionContainer {
            Text(
                Site.shown(now).split(':').chunked(8).joinToString("\n") { it.joinToString(":") }, Modifier.fillMaxWidth().padding(vertical = 8.dp).background(c.deck, Hed.buttonShape).padding(16.dp),
                style = Hed.digits.merge(MaterialTheme.typography.bodyLarge).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Center),
            )
        }
        TextButton({ onSame(now) }) { Text(stringResource(R.string.cert_same), style = MaterialTheme.typography.bodyLarge) }
    }
    if (none) Text(stringResource(R.string.cert_none), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, style = MaterialTheme.typography.bodyMedium)
}
