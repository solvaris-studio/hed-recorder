package app.hed.recorder

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.backup.Backup
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.Hed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What may be offered to leave the phone. [held]: a backup outside the phone has all of it, the way it is now. [busy]: its sound is being used here. */
internal fun freeable(all: List<Recording>, held: Set<String>, busy: Set<String>) =
    all.filter { it.id in held && !it.locked && it.deletedAt == 0L && !it.away && it.id !in busy }

private class RoomLook(val free: Backups.Freeable, val outside: Boolean, val encrypted: Boolean)

/** Choosing recordings whose sound leaves the phone, and bringing it back. Nothing is removed here: the job proves each one first. */
@Composable
fun FreeScreen(all: List<Recording>, actions: Actions, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val backups = remember { Backups(ctx, Library.get(ctx).store) }
    val changed by Backups.changed.collectAsStateWithLifecycle()
    val job by Jobs.now.collectAsStateWithLifecycle()
    val now by Texts.now.collectAsStateWithLifecycle()
    val waiting by Texts.waiting.collectAsStateWithLifecycle()
    val found by produceState<RoomLook?>(null, all, changed, job == null) {
        value = withContext(Dispatchers.IO) { RoomLook(backups.freeable(), backups.outsidePhone, backups.encrypted) }
    }
    var chosen by rememberSaveable { mutableStateOf<List<String>>(ArrayList()) }
    var asking by rememberSaveable { mutableStateOf(false) }
    fun shown(bytes: Long) = Formatter.formatShortFileSize(ctx, bytes)
    Page(stringResource(R.string.free_title), onBack) {
        val f = found
        if (f == null) {
            Text(stringResource(R.string.space_looking), Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
            return@Page
        }
        val ready = freeable(all, f.free.places.keys, waiting.toSet() + listOfNotNull(now?.id)).sortedByDescending { it.bytes }
        val away = all.filter { it.away && it.deletedAt == 0L }.sortedByDescending { it.startedAt }
        val stale = all.count { it.id in f.free.stale && !it.away && !it.locked && it.deletedAt == 0L }
        val picked = ready.filter { it.id in chosen }

        @Composable
        fun Line(r: Recording) = Column {
            val name = ctx.titleOf(r)
            Text(name, style = MaterialTheme.typography.bodyLarge.named(name))
            Text(stringResource(R.string.space_line, shown(r.bytes), clock(r.seconds), ctx.shortDateOf(r)), color = c.soft, style = MaterialTheme.typography.bodySmall)
        }

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(stringResource(R.string.free_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                    if (!f.outside) Text(stringResource(R.string.free_no_place), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    else {
                        if (ready.isEmpty()) Text(stringResource(R.string.free_none), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                        if (stale > 0) Text(pluralStringResource(R.plurals.free_stale, stale, stale), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
                        if (ready.isEmpty() || stale > 0) TextButton({ Jobs.start(ctx, Job.Backup(Backup.Look.SOME)) }, enabled = job == null) {
                            Text(stringResource(R.string.backup_now), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if (ready.isNotEmpty()) Option(picked.size == ready.size, stringResource(R.string.free_all), null) { on -> chosen = if (on) ready.map { it.id } else ArrayList() }
                }
            }
            items(ready, { it.id }) { r ->
                val on = r.id in chosen
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + r.id else chosen - r.id }.defaultMinSize(minHeight = 56.dp).padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(on, null)
                    Column(Modifier.weight(1f)) {
                        Line(r)
                        Text(stringResource(R.string.free_in, f.free.places[r.id].orEmpty().joinToString(", ") { "\u2068$it\u2069" }), color = c.soft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (away.isNotEmpty()) item {
                Text(stringResource(R.string.away_section, away.size), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            items(away, { "away-" + it.id }) { r ->
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Line(r) }
                    // Which recording it brings back: the buttons of this list look alike.
                    val which = named(stringResource(R.string.away_bring), ctx.titleOf(r))
                    TextButton({ actions.bring(listOf(r.id)) }, Modifier.semantics { contentDescription = which }) { Text(stringResource(R.string.away_bring), style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        val total = picked.sumOf { it.bytes }
        if (picked.isNotEmpty()) Column(Modifier.padding(horizontal = 20.dp)) { Main(stringResource(R.string.free_remove, shown(total))) { asking = true } }
        if (asking && picked.isNotEmpty()) {
            val wordless = picked.count { it.words == 0 }
            val text = listOfNotNull(
                stringResource(R.string.free_ask_text, shown(total)),
                if (f.encrypted) stringResource(R.string.free_ask_key) else null,
                if (wordless > 0) pluralStringResource(R.plurals.free_ask_no_text, wordless, wordless) else null,
            ).joinToString("\n\n")
            AlertDialog(
                { asking = false }, { TextButton({ asking = false; chosen = ArrayList(); actions.free(picked.map { it.id }) }) { Text(stringResource(R.string.free_confirm), color = c.rec) } },
                dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
                title = { Text(pluralStringResource(R.plurals.free_ask, picked.size, picked.size), style = MaterialTheme.typography.titleLarge) },
                text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
            )
        }
    }
}
