package app.hed.recorder

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon as Picture
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.Setup
import app.hed.data.offered
import app.hed.data.setup
import app.hed.design.Hed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import app.hed.audio.R as A
import app.hed.design.R as D

private const val CLOSED = "setupClosed"
private const val TILE = "tile"
private fun Context.app() = getSharedPreferences("app", Context.MODE_PRIVATE)

private fun Context.canPin() = getSystemService(AppWidgetManager::class.java)?.isRequestPinAppWidgetSupported == true

/** Android asks the owner whether to put the widget on the home screen. False: this home screen does not let an app ask. */
fun pinWidget(ctx: Context): Boolean = ctx.canPin() && ctx.getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(ctx, RecordWidget::class.java), null, null)

/** Android asks the owner whether to add the button to the quick settings. Only from the screen, and only since Android 13. */
fun addTile(ctx: Context) {
    if (Build.VERSION.SDK_INT < 33) return
    ctx.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(ctx, RecordTile::class.java), ctx.getString(R.string.record), Picture.createWithResource(ctx, A.drawable.ic_hed_wave), ctx.mainExecutor,
    ) { if (it == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || it == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) tilePlaced(ctx, true) }
}

/** Android tells only the tile itself whether it is there, so it is written down. */
fun tilePlaced(ctx: Context, on: Boolean) {
    if (ctx.app().getBoolean(TILE, false) != on) ctx.app().edit { putBoolean(TILE, on) }
}

private fun Context.steps() = setup(
    Texts.able(this), Backups(this, Library.get(this).store).somewhere, AppWidgetManager.getInstance(this).getAppWidgetIds(ComponentName(this, RecordWidget::class.java)).isNotEmpty(), app().getBoolean(TILE, false),
)

/** What is worth preparing after the first recording. It goes away when everything is done or when the owner closes it, and never comes back. [again]: whatever changes when it should look again, like a window that closed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupCard(all: List<Recording>, onModel: () -> Unit, onBackup: () -> Unit, onWidget: () -> Unit, onTile: () -> Unit, modifier: Modifier = Modifier, again: Any? = null) {
    val ctx = LocalContext.current
    var closed by remember { mutableStateOf(ctx.app().getBoolean(CLOSED, false)) }
    if (closed || all.isEmpty()) return
    val close = {
        ctx.app().edit { putBoolean(CLOSED, true) }
        closed = true
    }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumed++; onPauseOrDispose {} }
    val backups by Backups.changed.collectAsStateWithLifecycle()
    val job by Jobs.now.collectAsStateWithLifecycle()
    val steps by produceState<Map<Setup, Boolean>?>(null, resumed, backups, job == null, again) {
        value = withContext(Dispatchers.IO) { ctx.steps() }
        delay(2_000) // the home screen and the quick settings answer a little after the app is back
        value = withContext(Dispatchers.IO) { ctx.steps() }
    }
    val now = steps ?: return
    if (!offered(all.isNotEmpty(), closed, now)) return LaunchedEffect(Unit) { close() }
    val c = Hed.colors
    Column(modifier.fillMaxWidth().background(c.deck, Hed.buttonShape).padding(start = 16.dp, end = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.setup_title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            IconButton(close) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.setup_close)) }
        }
        Line(D.drawable.ic_text, R.string.setup_text, now.getValue(Setup.TEXT), onModel)
        Line(D.drawable.ic_backup, R.string.setup_backup, now.getValue(Setup.BACKUP), onBackup)
        val button = now.getValue(Setup.BUTTON)
        val pin = remember { ctx.canPin() }
        val tile = Build.VERSION.SDK_INT >= 33
        Line(D.drawable.ic_tap, R.string.setup_button, button, null)
        if (!button) FlowRow(Modifier.padding(start = 26.dp)) {
            if (pin) TextButton(onWidget) { Text(stringResource(R.string.setup_widget), style = MaterialTheme.typography.bodyLarge) }
            if (tile) TextButton(onTile) { Text(stringResource(R.string.setup_tile), style = MaterialTheme.typography.bodyLarge) }
            if (!pin && !tile) Text(stringResource(R.string.setup_by_hand), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** One step. Without [onClick] what to tap is below it. */
@Composable
private fun Line(icon: Int, text: Int, done: Boolean, onClick: (() -> Unit)?) = Row(
    (if (done || onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(end = 12.dp, top = 4.dp, bottom = 4.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val c = Hed.colors
    Icon(painterResource(if (done) D.drawable.ic_check else icon), if (done) stringResource(R.string.setup_done) else null, tint = if (done) c.soft else c.tape)
    Text(stringResource(text), Modifier.weight(1f), color = if (done) c.soft else c.ink, style = MaterialTheme.typography.bodyLarge)
    if (!done && onClick != null) Icon(painterResource(D.drawable.ic_go), null, tint = c.soft)
}
