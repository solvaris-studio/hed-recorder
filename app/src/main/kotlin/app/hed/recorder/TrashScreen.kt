package app.hed.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.design.R as D

@Composable
fun TrashScreen(all: List<Recording>, /** Locked ones, while they are not open. */ hidden: Int, actions: Actions, onUnlock: () -> Unit, onBack: () -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    val inside = all.filter { it.deletedAt > 0 }.sortedByDescending { it.deletedAt }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
                Text(stringResource(R.string.trash), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (inside.isNotEmpty()) TextButton({ actions.dialog = Ask.Erase(inside.map { it.id }) }) {
                    Text(stringResource(R.string.trash_delete_all), color = c.rec, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                stringResource(if (inside.isEmpty() && hidden == 0) R.string.trash_empty else R.string.trash_about),
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium,
            )
            if (hidden > 0) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(D.drawable.ic_lock), null, tint = c.soft)
                Text(pluralStringResource(R.plurals.trash_locked, hidden, hidden), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyLarge)
                TextButton(onUnlock) { Text(stringResource(R.string.unlock), style = MaterialTheme.typography.bodyLarge) }
            }
            LazyColumn {
                items(inside, key = { it.id }) { r ->
                    val left = (Library.TRASH_DAYS - (System.currentTimeMillis() - r.deletedAt) / 86_400_000L).toInt().coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val name = ctx.titleOf(r)
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleMedium.named(name))
                            Text(clock(r.seconds) + ", " + if (r.away) stringResource(R.string.trash_away_row) else pluralStringResource(R.plurals.days_left, left, left), color = c.soft, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton({ actions.untrash(listOf(r.id)) }) { Icon(painterResource(D.drawable.ic_restore), named(stringResource(R.string.trash_restore), name)) }
                        IconButton({ actions.dialog = Ask.Erase(listOf(r.id)) }) { Icon(painterResource(D.drawable.ic_trash), named(stringResource(R.string.trash_delete), name), tint = c.rec) }
                    }
                }
            }
        }
    }
}
