package app.hed.recorder

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.design.Hed
import app.hed.design.R as D
import app.hed.hear.Pack
import app.hed.text.Gate
import app.hed.text.Model
import app.hed.text.Pairing
import app.hed.text.Project
import app.hed.text.Terms
import app.hed.text.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything about turning speech into text that is decided once, in cards. [onClose]: something began that has a window of its own. */
@Composable
fun SpeechPage(onOpen: (Ask) -> Unit, onPickModel: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val model = remember { Model(ctx) }
    val gate = remember { Gate(ctx) }
    val job by Jobs.now.collectAsStateWithLifecycle()
    val ready = remember(job == null) { model.ready } // it may have come while this page is open
    var auto by remember { mutableStateOf(AutoText.since(ctx) > 0) }
    var home by remember { mutableStateOf(gate.home) }
    var on by remember { mutableStateOf(gate.on) }
    val terms = remember { Terms(ctx).all().size }
    val scope = rememberCoroutineScope()
    val voices = remember { Voices(ctx) }
    var known by remember { mutableStateOf(voices.on) }
    var sum by remember { mutableStateOf(Thoughts.auto(ctx)) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    // Whether the computer answers right now. Null while asking.
    var again by remember { mutableIntStateOf(0) }
    val hello by produceState<Result<Gate.Hello>?>(null, home, on, again) { value = null; if (home != null && on) value = withContext(Dispatchers.IO) { runCatching { gate.hello() } } }
    val can = hello?.getOrNull()
    val with = home
    val there = can?.packs.orEmpty()
    Column {
        Text(stringResource(R.string.speech_hebrew), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        Block(stringResource(R.string.speech_phone)) {
            val title = stringResource(R.string.speech_model)
            if (ready) {
                Cell(title, "\u2068${model.name}\u2069", Formatter.formatShortFileSize(ctx, model.bytes))
                Cell(stringResource(R.string.model_replace), icon = D.drawable.ic_import, acts = true, onClick = onPickModel)
            } else {
                Cell(title, stringResource(R.string.model_missing), stringResource(R.string.speech_absent))
                Sources(null, can?.phoneModel?.takeIf { it > 0 }, onPickModel, onClose)
            }
            if (with == null || !on) Why(stringResource(R.string.speech_about), apart = true)
        }
        Block(stringResource(R.string.speech_home)) {
            if (with == null) Connect(onOpen) else {
                val state = when {
                    !on -> null
                    hello == null -> stringResource(R.string.home_asking)
                    can != null -> stringResource(R.string.home_ready, can.model) + "\n" + if (can.thinks.isEmpty()) stringResource(R.string.home_no_thinks) else stringResource(R.string.home_thinks, can.thinks)
                    else -> hello?.exceptionOrNull()?.let { News.Why.of(it) }?.takeIf { it != News.Why.AWAY }?.let { stringResource(it.text) }
                        ?: stringResource(if (ready) R.string.home_away_phone else R.string.home_away)
                }
                Flip(stringResource(R.string.home_use, with.name), state, on) { gate.on = it; on = it }
                if (on) AllowNearby(Modifier.padding(horizontal = 16.dp)) { again++ }
                Cell(stringResource(R.string.home_forget), icon = D.drawable.ic_close, acts = true) { leaving = true }
                if (on) Why(stringResource(R.string.speech_about_home), apart = true)
            }
        }
        Block(stringResource(R.string.speech_new)) {
            Flip(stringResource(R.string.auto_text), stringResource(R.string.auto_text_about), auto) {
                auto = it
                AutoText.turn(ctx, it)
            }
            if (with != null && on && (can?.thinks?.isNotEmpty() ?: gate.thinks)) Flip(stringResource(R.string.auto_sum), stringResource(R.string.auto_sum_about), sum) { Thoughts.auto(ctx, it); sum = it }
        }
        Block(stringResource(R.string.speech_words)) {
            Cell(stringResource(R.string.dictionary), stringResource(R.string.dictionary_about), if (terms == 0) null else "$terms") { onOpen(Ask.Dictionary) }
            // What was learned can always be deleted, with or without a computer.
            if (known || with != null && on && can?.people != false) {
                Flip(stringResource(R.string.voices), stringResource(R.string.voices_short), known) { known = it; scope.launch(Dispatchers.IO) { voices.turn(it, Library.get(ctx).store) } }
                Why(stringResource(R.string.voices_about))
            }
        }
        Block(stringResource(R.string.speech_extra)) {
            var live by remember(job == null) { mutableStateOf(LiveText.on(ctx)) }
            Extra(Pack.LIVE, R.string.live, R.string.live_about, live, null, there, onPickModel) {
                Flip(stringResource(R.string.live_show), stringResource(R.string.live_battery), live) { live = it; LiveText.turn(ctx, it) }
            }
            val left by Meanings.left.collectAsStateWithLifecycle()
            Extra(Pack.MEANING, R.string.meaning, R.string.meaning_about, true, if (left > 0) stringResource(R.string.meaning_left, left) else null, there, onPickModel) { }
        }
    }
    if (leaving && with != null) {
        // Sound that left the phone for this computer alone cannot be brought back without it.
        // Also when the backup to it was turned off since.
        val backups = remember { Backups(ctx, Library.get(ctx).store) }
        val lost = strandedBy(backups, remember { backups.pairedPlace })
        AlertDialog(
            { leaving = false }, { TextButton({ leaving = false; gate.forget(); home = null }, enabled = lost != null) { Text(stringResource(R.string.home_forget), color = if (lost != null) Hed.colors.rec else androidx.compose.ui.graphics.Color.Unspecified) } },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.home_leave, with.name), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.home_leave_about) + stranded(lost), style = MaterialTheme.typography.bodyLarge) },
        )
    }
}

/** Where a model can come from: the computer at home, the page of the project, or a file. [home]: its size there. Without [pack] it is the model that transcribes. */
@Composable
private fun Sources(pack: Pack?, home: Long?, onPick: () -> Unit, onBegin: () -> Unit) {
    val ctx = LocalContext.current
    fun bring(web: Boolean) {
        Jobs.start(ctx, if (pack == null) Job.SpeechModel(null, web = web) else Job.SpeechModel(null, pack, web = web))
        onBegin()
    }
    if (home != null) Cell(stringResource(if (pack == null) R.string.model_from_home else R.string.pack_from_home, Formatter.formatShortFileSize(ctx, home)), icon = D.drawable.ic_import, acts = true) { bring(false) }
    val size = (if (pack == null) Project.File.SPEECH else Project.File.of(pack.id)).bytes
    Cell(stringResource(R.string.model_from_web, Formatter.formatShortFileSize(ctx, size)), icon = D.drawable.ic_import, acts = true) { bring(true) }
    Cell(stringResource(if (pack == null) R.string.model_pick else R.string.pack_pick), icon = D.drawable.ic_folder, acts = true, onClick = onPick)
}

/**
 * One of the small models: a row with how it stands, and a window with what it is for, where it comes from and how to take it out.
 * [on]: whether it is used, when it is here.
 */
@Composable
private fun Extra(pack: Pack, title: Int, about: Int, on: Boolean, hint: String?, there: Map<String, Long>, onPick: () -> Unit, whenHere: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val job by Jobs.now.collectAsStateWithLifecycle()
    var removed by remember { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf(false) }
    val here = remember(removed, job == null) { pack.ready(ctx) }
    val name = stringResource(title)
    Cell(name, hint, stringResource(if (!here) R.string.speech_absent else if (on) R.string.speech_on else R.string.speech_off)) { open = true }
    if (open) Sheet(name, { open = false }) {
        Text(stringResource(about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        Block {
            if (here) {
                whenHere()
                Cell(stringResource(R.string.pack_remove, Formatter.formatShortFileSize(ctx, pack.bytes(ctx))), icon = D.drawable.ic_trash, acts = true) {
                    if (pack == Pack.LIVE) LiveText.stop()
                    pack.remove(ctx)
                    if (pack == Pack.MEANING) Meanings.forget(ctx)
                    removed++
                }
            } else Sources(pack, there[pack.id], { open = false; onPick() }) { open = false }
        }
    }
}

/** Without a computer: a row, and a window that says how to connect one. */
@Composable
private fun Connect(onOpen: (Ask) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val pairing = remember(code) { Pairing.parse(code) }
    fun go(with: Pairing) {
        open = false
        onOpen(Ask.Pair(with))
    }
    Cell(stringResource(R.string.backup_connect), stringResource(R.string.home_short)) { open = true }
    if (open) Sheet(stringResource(R.string.backup_connect), { open = false }) {
        Text(stringResource(R.string.home_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            code, { code = it }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(stringResource(R.string.home_code)) }, singleLine = true, isError = code.isNotBlank() && pairing == null,
            supportingText = if (code.isNotBlank() && pairing == null) ({ Text(stringResource(R.string.home_bad_code)) }) else null, textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { pairing?.let(::go) },
            trailingIcon = { if (pairing != null) IconButton({ go(pairing) }) { Icon(painterResource(D.drawable.ic_check), stringResource(R.string.home_connect)) } },
        )
    }
}

/** What a search finds on this page: the names of its rows, and more words for each. */
@Composable
fun speechRows(): List<Pair<String, String>> {
    val ctx = LocalContext.current
    val gate = remember { Gate(ctx) }
    val home = remember { gate.home }
    val known = remember { Voices(ctx).on }
    return listOfNotNull(
        stringResource(R.string.speech_model) to listOf(R.string.speech_phone, R.string.model_missing, R.string.model_replace, R.string.model_pick),
        if (home == null) stringResource(R.string.backup_connect) to listOf(R.string.speech_home, R.string.home_about, R.string.home_code)
        else stringResource(R.string.home_use, home.name) to listOf(R.string.speech_home, R.string.home_forget),
        stringResource(R.string.auto_text) to listOf(R.string.auto_text_about),
        if (gate.thinks) stringResource(R.string.auto_sum) to listOf(R.string.auto_sum_about) else null,
        stringResource(R.string.dictionary) to listOf(R.string.dictionary_about),
        if (known || gate.active) stringResource(R.string.voices) to listOf(R.string.voices_about) else null,
        stringResource(R.string.live) to listOf(R.string.live_show, R.string.live_about),
        stringResource(R.string.meaning) to listOf(R.string.meaning_about),
    ).map { (title, words) -> title to words.map { stringResource(it) }.joinToString(" ") }
}
