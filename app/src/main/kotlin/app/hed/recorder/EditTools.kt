package app.hed.recorder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hed.audio.Edits
import app.hed.audio.Op
import app.hed.audio.Span
import app.hed.design.Hed
import java.util.Locale
import app.hed.design.R as D

/** 12:04.3, because a cut needs more than whole seconds. */
fun exact(frame: Long, rate: Int): String = clock(frame / rate) + ".%d".format(Locale.ROOT, frame * 10 / rate % 10)

/** The stretch the owner is choosing. The second end is open until they set it. */
data class Selection(val from: Long, val to: Long? = null) {
    val span get() = to?.let { Span(minOf(from, it), maxOf(from, it)) }?.takeIf { it.length > 0 }
}

@Composable
fun EditBar(all: Edits, onClose: () -> Unit, onUndo: () -> Unit, onSplit: () -> Unit, onSaveNew: () -> Unit, onExport: () -> Unit, onOriginal: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val edits = all.without(Op.Type.HIDE) // what others do not hear is decided in the transcript, and not lost by a tap here
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
        Text(stringResource(R.string.edit), Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        TextButton(onUndo, enabled = !edits.isEmpty) { Text(stringResource(R.string.undo), style = MaterialTheme.typography.bodyLarge) }
        Box {
            IconButton({ open = true }) { Icon(painterResource(D.drawable.ic_more), stringResource(R.string.more)) }
            DropdownMenu(open, { open = false }) {
                @Composable
                fun Entry(icon: Int, text: Int, enabled: Boolean = true, onClick: () -> Unit) =
                    DropdownMenuItem({ Text(stringResource(text)) }, { open = false; onClick() }, leadingIcon = { Icon(painterResource(icon), null) }, enabled = enabled)
                Entry(D.drawable.ic_cut, R.string.split_here, onClick = onSplit)
                Entry(D.drawable.ic_check, R.string.save_new, !edits.isEmpty, onSaveNew)
                Entry(D.drawable.ic_share, R.string.export, onClick = onExport)
                Entry(D.drawable.ic_restore, R.string.original, !edits.isEmpty, onOriginal)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditTools(
    edits: Edits, frames: Long, rate: Int, selection: Selection?, onSelect: (Selection?) -> Unit, here: () -> Long,
    /** Gets a change and not a result, because the edits on the screen may be a step behind. */ onEdit: ((Edits) -> Edits) -> Unit,
    onLevel: () -> Unit, onGo: (Long) -> Unit, modifier: Modifier,
) {
    val c = Hed.colors
    val span = selection?.span
    // All of it scrolls together, because with large text the buttons alone fill the screen.
    LazyColumn(modifier) {
        item {
            val kept = clock(edits.length(frames) / rate)
            Text(
                when {
                    span != null -> stringResource(R.string.selected_span, exact(span.from, rate), exact(span.to, rate))
                    selection != null -> stringResource(R.string.selected_from, exact(selection.from, rate))
                    edits.without(Op.Type.HIDE).isEmpty -> stringResource(R.string.edit_hint)
                    else -> stringResource(R.string.edit_left, kept, clock(frames / rate))
                },
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = if (selection == null) c.soft else c.ink, style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (span == null) {
                    if (selection == null) Tool(R.string.select_from) { onSelect(Selection(here())) }
                    else Tool(R.string.select_to) { onSelect(selection.copy(to = here())) }
                } else {
                    Tool(R.string.cut) { onSelect(null); onEdit { it + Op(Op.Type.CUT, span.from, span.to) } }
                    Tool(R.string.keep_only) { onSelect(null); onEdit { it + Op(Op.Type.KEEP, span.from, span.to) } }
                }
                if (selection != null) TextButton({ onSelect(null) }) { Text(stringResource(R.string.select_clear), style = MaterialTheme.typography.bodyMedium) }
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val leveled = edits.gainDb != 0.0
                FilterChip(leveled, { if (leveled) onEdit { it.without(Op.Type.LEVEL) } else onLevel() }, { Text(stringResource(R.string.level), style = MaterialTheme.typography.bodyMedium) })
                val faded = edits.fade > 0
                FilterChip(faded, { onEdit { e -> e.without(Op.Type.FADE).let { if (faded) it else it + Op(Op.Type.FADE, value = 2.0) } } }, { Text(stringResource(R.string.fade), style = MaterialTheme.typography.bodyMedium) })
            }
        }
        // Each one can be taken back on its own. The places are in the original, so the others do not move.
        items(edits.ops.filter { it.type == Op.Type.CUT || it.type == Op.Type.KEEP || it.type == Op.Type.HIDE }) { op ->
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val words = stringResource(when (op.type) { Op.Type.CUT -> R.string.op_cut; Op.Type.HIDE -> R.string.op_hide; else -> R.string.op_keep }, exact(op.from, rate), exact(op.to, rate))
                TextButton({ onGo(op.from) }, Modifier.weight(1f)) { Text(words, Modifier.fillMaxWidth(), color = c.ink, style = MaterialTheme.typography.bodyLarge) }
                IconButton({ onEdit { it - op } }) { Icon(painterResource(D.drawable.ic_restore), named(stringResource(R.string.op_back), words), tint = c.soft) }
            }
        }
    }
}

@Composable
private fun Tool(text: Int, onClick: () -> Unit) = FilledTonalButton(onClick, Modifier.defaultMinSize(minHeight = 48.dp), shape = Hed.buttonShape) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}
