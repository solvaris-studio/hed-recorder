package app.hed.recorder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hed.audio.Written
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.text.Gate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun writtenName(k: Written.Kind) = when (k) {
    Written.Kind.EMAIL -> R.string.write_email
    Written.Kind.POST -> R.string.write_post
    Written.Kind.LESSON -> R.string.write_lesson
}

/** The text, with the place in the sound next to every paragraph. */
@Composable
fun WrittenSheet(r: Recording, w: Written, actions: Actions, onClose: () -> Unit) = Sheet(stringResource(writtenName(w.kind)), onClose) {
    val ctx = LocalContext.current
    val c = Hed.colors
    Text(stringResource(R.string.write_warning), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
    if (w.title.isNotEmpty()) Text(w.title, Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium.along(w.title))
    val old by produceState(false, w) { value = withContext(Dispatchers.IO) { Thoughts.old(Library.get(ctx).store.dir(r.id), w) } }
    if (old) Text(stringResource(R.string.write_old), Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    var question = 0
    w.blocks.forEach { b ->
        if (b.sort == Written.Sort.HEADING) Text(b.text, Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp).semantics { heading() }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge.along(b.text))
        else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
            val text = if (b.sort == Written.Sort.QUESTION) "${++question}. ${b.text}" else b.text
            Text(text, Modifier.weight(1f).padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge.along(b.text))
            Moment(b.at.first()) { onClose(); actions.go(r.id, b.at.first()) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button({ actions.shareWritten(r, w) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(c.tape, c.background)) {
            Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
        }
        FilledTonalButton({ actions.copyWritten(r, w) }, Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape) { Text(stringResource(R.string.write_copy), style = MaterialTheme.typography.labelLarge) }
    }
    if (remember { Gate(ctx).thinks }) TextButton({ onClose(); Texts.write(ctx, r.id, w.kind) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.write_again), style = MaterialTheme.typography.bodyLarge) }
}
