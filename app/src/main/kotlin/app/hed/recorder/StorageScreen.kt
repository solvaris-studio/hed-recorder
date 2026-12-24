package app.hed.recorder

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Profile
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Space
import app.hed.data.secondsIn
import app.hed.data.sizeOf
import app.hed.design.Hed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.hed.design.R as D

/** Android's own page about what takes space on the phone. */
fun Context.openStorage() {
    for (page in listOf(StorageManager.ACTION_MANAGE_STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, Settings.ACTION_SETTINGS)) try {
        return startActivity(Intent(page))
    } catch (_: ActivityNotFoundException) { // the next one is more general
    }
}

/** Everything that is read from the disk for the page. [old]: what files take that were made to be shared. [there]: what is backed up as it is now. */
private class Room(val space: Space, val old: Long, val there: Set<String>, val kinds: List<Profile>)

/** What takes space, and what can be done about it. Nothing is deleted here without a tap. */
@Composable
fun StorageScreen(all: List<Recording>, actions: Actions, onOpen: (Recording) -> Unit, onTrash: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val scope = rememberCoroutineScope()
    val library = Library.get(ctx)
    val job by Jobs.now.collectAsStateWithLifecycle()
    val backups by Backups.changed.collectAsStateWithLifecycle()
    var again by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { again++; onPauseOrDispose {} }
    val trashed = remember(all) { all.filter { it.deletedAt > 0 }.map { it.id } }
    val room by produceState<Room?>(null, all.size, trashed, again, backups, job == null) {
        value = withContext(Dispatchers.IO) {
            val store = library.store
            Room(library.space(), if (job == null) library.leftovers().sumOf(::sizeOf) else 0, Backups(ctx, store).there(), Profile.all.map { store.profile(it.id) })
        }
    }
    var emptying by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Recording?>(null) }
    fun shown(bytes: Long) = Formatter.formatShortFileSize(ctx, bytes)
    Page(stringResource(R.string.storage), onBack) {
        val now = room
        if (now == null) {
            Text(stringResource(R.string.space_looking), Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
            return@Page
        }
        val s = now.space
        val known = remember(all) { all.mapTo(HashSet()) { it.id } }
        val hidden = s.each.count { (id, t) -> t.trashed && id !in known }
        val large = remember(all, now) { all.filter { it.deletedAt == 0L }.sortedByDescending { s.each[it.id]?.bytes ?: it.bytes }.take(20) }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                val parts = listOf(
                    Slice(R.string.recordings, s.recordings, c.tape), Slice(R.string.space_copies, s.copies, c.tape.copy(alpha = 0.5f)), Slice(R.string.trash, s.trash, c.rec, onTrash),
                    Slice(R.string.space_models, s.models, c.mark) { actions.dialog = Ask.Speech }, Slice(R.string.space_other, s.other, c.soft), Slice(R.string.space_free, s.free, c.deck),
                ).filter { it.bytes > 0 }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).height(24.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    // Even the smallest part can be seen. The numbers are below.
                    val whole = parts.sumOf { it.bytes }.toFloat()
                    parts.forEach { Box(Modifier.weight((it.bytes / whole).coerceAtLeast(0.015f)).fillMaxHeight().background(it.color)) }
                }
                parts.forEach { p ->
                    Row(
                        (if (p.onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = p.onClick)).fillMaxWidth().defaultMinSize(minHeight = if (p.onClick == null) 36.dp else 48.dp).padding(horizontal = 20.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(14.dp).background(p.color, RoundedCornerShape(3.dp)))
                        Text(stringResource(p.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(shown(p.bytes), color = c.soft, style = MaterialTheme.typography.bodyLarge)
                        if (p.onClick != null) Icon(painterResource(D.drawable.ic_go), null, tint = c.soft)
                    }
                }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    if (trashed.isNotEmpty()) Act(D.drawable.ic_trash, stringResource(R.string.trash_delete_all), stringResource(R.string.space_empty_about, shown(s.of(trashed))), c.rec) { emptying = true }
                    if (hidden > 0) Text(pluralStringResource(R.plurals.trash_locked, hidden, hidden), Modifier.padding(vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                    if (now.old > 0) Act(D.drawable.ic_close, stringResource(R.string.space_left), stringResource(R.string.space_left_about, shown(now.old))) {
                        scope.launch {
                            withContext(Dispatchers.IO) { if (Jobs.now.value == null) library.leftovers().forEach { it.deleteRecursively() } }
                            again++
                        }
                    }
                    Act(D.drawable.ic_settings, stringResource(R.string.space_phone), stringResource(R.string.space_phone_about)) { ctx.openStorage() }
                }
            }
            item {
                val res = LocalResources.current
                Heading(R.string.space_room)
                Text(stringResource(R.string.space_room_about), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                now.kinds.forEach { p ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).semantics(mergeDescendants = true) {}) {
                        Text(stringResource(R.string.space_kind, res.profileName(p.id), res.duration(p.secondsIn(s.free))), style = MaterialTheme.typography.bodyLarge)
                        Text(shortly(p), color = c.soft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (large.isNotEmpty()) item {
                Heading(R.string.space_large)
                Text(stringResource(R.string.space_large_about), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            }
            items(large, { it.id }) { r ->
                val name = ctx.titleOf(r)
                val safe = r.id in now.there
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.open)) { onOpen(r) }.defaultMinSize(minHeight = 56.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.space_line, shown(s.each[r.id]?.bytes ?: r.bytes), clock(r.seconds), ctx.shortDateOf(r)), color = c.soft, style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(if (safe) R.string.item_backed else R.string.space_not_backed), color = if (safe) c.soft else c.mark, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ if (safe) actions.trash(listOf(r.id)) else asking = r }) { Icon(painterResource(D.drawable.ic_trash), stringResource(R.string.space_trash, name), tint = c.rec) }
                }
            }
        }
        if (emptying) AlertDialog(
            { emptying = false }, { TextButton({ emptying = false; actions.erase(trashed) }) { Text(stringResource(R.string.trash_delete), color = c.rec) } },
            dismissButton = { TextButton({ emptying = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(pluralStringResource(R.plurals.delete_title, trashed.size, trashed.size), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.space_empty_text, shown(s.of(trashed)), stringResource(R.string.delete_text)), style = MaterialTheme.typography.bodyLarge) },
        )
    }
    asking?.let { r ->
        AlertDialog(
            { asking = null }, { TextButton({ asking = null; actions.trash(listOf(r.id)) }) { Text(stringResource(R.string.trash_move), color = c.rec) } },
            dismissButton = { TextButton({ asking = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.space_trash_title), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.space_trash_text, ctx.titleOf(r)), style = MaterialTheme.typography.bodyLarge) },
        )
    }
}

/** One kind of files in the bar, and the line about it. */
private class Slice(val name: Int, val bytes: Long, val color: Color, val onClick: (() -> Unit)? = null)
