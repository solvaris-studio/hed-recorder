package app.hed.recorder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.data.Library
import app.hed.design.Hed
import app.hed.design.R as D
import kotlinx.coroutines.delay

/** What the running recording is called and where it goes. [given] is the name that a rule started it with. */
data class Called(val title: String?, val folder: String?, val given: String?) {
    val name get() = title ?: given
}

private const val LONGEST_NAME = 200
private const val LONGEST_NOTE = 1_000

/** There is no button to save, because the recording may end at any moment. */
@Composable
fun NameSheet(called: Called, connected: Boolean, onClose: () -> Unit, onSave: (title: String?, folder: String?) -> Boolean) = Sheet(stringResource(R.string.rec_called), onClose) {
    val ctx = LocalContext.current
    val before = remember { called }
    var title by rememberSaveable { mutableStateOf(before.name.orEmpty()) }
    var folder by rememberSaveable { mutableStateOf(before.folder) }
    var another by rememberSaveable { mutableStateOf("") }
    Saving({ title.trim() to another.trim().ifEmpty { folder } }, before.name.orEmpty() to before.folder, connected) { (t, f) -> onSave(t.takeIf { it.isNotEmpty() && it != before.given }, f) }

    val all by remember { Library.get(ctx).recordings }.collectAsStateWithLifecycle(emptyList())
    // Where a locked recording is belongs to what is hidden about it.
    val made by Library.get(ctx).folders.collectAsStateWithLifecycle() // also those that are still empty
    val folders = remember(all, made) { (made + all.filter { !it.locked }.mapNotNull { it.folder } + listOfNotNull(before.folder)).distinct().sorted() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (title.isEmpty()) focus.requestFocus() }
    Typing()
    OutlinedTextField(
        title, { title = it.take(LONGEST_NAME) }, Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus), label = { Text(stringResource(R.string.name)) }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onClose() },
    )
    Part(R.string.folder)
    val pick = { f: String? -> folder = f; another = "" }
    Column(Modifier.selectableGroup()) {
        Choice(another.isBlank() && folder == null, stringResource(R.string.folder_none)) { pick(null) }
        folders.forEach { f -> Choice(another.isBlank() && folder == f, f) { pick(f) } }
    }
    OutlinedTextField(
        another, { another = it.take(LONGEST_NAME) }, Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text(stringResource(R.string.folder_new)) }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onClose() },
    )
    Main(stringResource(R.string.done), onClose)
}

/** A note about the frame [at], however long the typing takes. [moments] are the markers and the notes until now, and each of them can be opened here. */
@Composable
fun NoteSheet(
    at: Long, rate: Int, notes: Map<Long, String>, moments: List<Long>, connected: Boolean, onOpen: (Long) -> Unit, onClose: () -> Unit, onSave: (Long, String) -> Boolean,
) = Sheet(stringResource(R.string.rec_note_at, clock(at / rate)), onClose) {
    val c = Hed.colors
    Typing()
    key(at) {
        val before = remember { notes[at].orEmpty() }
        var text by rememberSaveable { mutableStateOf(before) }
        Saving({ text.trim() }, before, connected) { onSave(at, it) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            text, { text = it.replace('\n', ' ').take(LONGEST_NOTE) }, Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus), label = { Text(stringResource(R.string.rec_note)) }, maxLines = 4,
            textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onClose() },
        )
    }
    Main(stringResource(R.string.done), onClose)
    val others = moments.filter { it != at }.asReversed()
    if (others.isNotEmpty()) Part(R.string.rec_moments)
    others.forEach { m ->
        val note = notes[m]
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.marker_edit), role = Role.Button) { onOpen(m) }.defaultMinSize(minHeight = 52.dp).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(D.drawable.ic_flag), null, Modifier.padding(end = 10.dp).size(20.dp), tint = c.mark)
            // In a box of its own, so that a note in the other language still starts next to the flag.
            Box(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(note ?: stringResource(R.string.marker), color = if (note == null) c.soft else c.ink, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(clock(m / rate), color = c.soft, style = Hed.digits.merge(MaterialTheme.typography.bodyMedium))
        }
    }
}

@Composable
private fun Typing() = Text(stringResource(R.string.rec_typing), Modifier.padding(top = 4.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)

/**
 * Saves [value] a few times a second while it changes, so typing that never pauses is saved too, and at once when the window closes, the screen turns or the app is left.
 * [save] tells whether somebody took it. If not, it is tried again when the recorder is [connected].
 */
@Composable
private fun <T> Saving(value: () -> T, stored: T, connected: Boolean, save: (T) -> Boolean) {
    val now by rememberUpdatedState(value)
    val give by rememberUpdatedState(save)
    var last by remember { mutableStateOf(stored) }
    fun put() {
        val v = now()
        if (v != last && give(v)) last = v
    }
    // A fixed beat. A wait that starts again with every letter would never end while somebody types.
    LaunchedEffect(connected) {
        while (true) {
            delay(300)
            put()
        }
    }
    LifecycleResumeEffect(Unit) { onPauseOrDispose { put() } }
}
