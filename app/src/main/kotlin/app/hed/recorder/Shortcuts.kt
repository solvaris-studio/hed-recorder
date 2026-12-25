package app.hed.recorder

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.SizeF
import android.widget.RemoteViews
import app.hed.audio.RecorderService
import app.hed.audio.Status
import app.hed.audio.profileName
import app.hed.design.R as D

private fun Context.canRecord() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
    getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("agreed", false)

/** The last state the recorder announced. Kept for the tile, which Android creates when it likes, and for a widget that is drawn again. */
internal object LastState {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("state", Context.MODE_PRIVATE)
    fun set(ctx: Context, s: Status) = prefs(ctx).edit()
        .putBoolean("active", s.phase == Status.Phase.RECORDING || s.phase == Status.Phase.PAUSED).putBoolean("paused", s.phase == Status.Phase.PAUSED)
        .putLong("frames", s.frames).putInt("rate", s.rate).putLong("at", s.at).apply()
    fun active(ctx: Context) = prefs(ctx).getBoolean("active", false)
    fun status(ctx: Context): Status = prefs(ctx).let { p ->
        if (!p.getBoolean("active", false)) Status()
        else Status(if (p.getBoolean("paused", false)) Status.Phase.PAUSED else Status.Phase.RECORDING, frames = p.getLong("frames", 0), rate = p.getInt("rate", 48_000), at = p.getLong("at", 0))
    }

    /** The recorder is gone without a word: the phone was turned off, or the app was updated. */
    fun reset(ctx: Context) {
        set(ctx, Status())
        RecordWidget.refresh(ctx)
        TileService.requestListeningState(ctx, ComponentName(ctx, RecordTile::class.java))
    }
}

/** From when the clock of the widget counts. The frames were read at [Status.at], which means nothing after the phone was turned off. */
internal fun chronometerBase(s: Status, now: Long) = (if (s.phase == Status.Phase.PAUSED || s.at <= 0 || s.at > now) now else s.at) - s.frames * 1000 / s.rate

/** One tap starts with the last profile, one tap stops. */
class RecordWidget : AppWidgetProvider() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != RecorderService.STATE_CHANGED) return super.onReceive(ctx, intent)
        val s = Status.from(intent.extras ?: return)
        val active = s.phase == Status.Phase.RECORDING || s.phase == Status.Phase.PAUSED
        LastState.set(ctx, s)
        if (active) PlayerService.silence()
        val m = AppWidgetManager.getInstance(ctx)
        m.updateAppWidget(ComponentName(ctx, RecordWidget::class.java), views(ctx, s))
        TileService.requestListeningState(ctx, ComponentName(ctx, RecordTile::class.java))
    }

    // Android also draws the widget again while a recording goes on, and then its buttons are still needed.
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = m.updateAppWidget(ids, views(ctx, if (RecorderService.running(ctx)) LastState.status(ctx) else Status()))

    private fun views(ctx: Context, s: Status): RemoteViews {
        val active = s.phase == Status.Phase.RECORDING || s.phase == Status.Phase.PAUSED
        val small = SizeF(56f, 40f)
        val plain = SizeF(110f, 40f)
        // Large enough for buttons that a finger hits, and for the whole time.
        val wide = SizeF(if (active) 260f else 220f, 60f)
        val tall = SizeF(180f, 144f)
        // Android takes the nearest of those that fit, and for a large widget the wide one would be nearer.
        val large = SizeF(260f, 144f)
        return RemoteViews(
            if (active) mapOf(small to recording(ctx, s, R.layout.widget_recording_small), plain to recording(ctx, s, R.layout.widget_recording), wide to recording(ctx, s, R.layout.widget_recording_wide), tall to recording(ctx, s, R.layout.widget_recording_tall), large to recording(ctx, s, R.layout.widget_recording_tall))
            else mapOf(small to idle(ctx, R.layout.widget_idle_small), plain to idle(ctx, R.layout.widget_idle), wide to idle(ctx, R.layout.widget_idle_wide), tall to idle(ctx, R.layout.widget_idle_tall), large to idle(ctx, R.layout.widget_idle_tall)),
        )
    }

    // The words are set here, because the home screen reads the layout in its own language and not in the one chosen for the app.
    private fun recording(ctx: Context, s: Status, layout: Int) = RemoteViews(ctx.packageName, layout).apply {
        val paused = s.phase == Status.Phase.PAUSED
        val more = layout == R.layout.widget_recording_wide || layout == R.layout.widget_recording_tall
        if (layout != R.layout.widget_recording_small) setChronometer(R.id.time, chronometerBase(s, SystemClock.elapsedRealtime()), null, !paused)
        val main = if (more) R.id.main else android.R.id.background
        setOnClickPendingIntent(main, RecorderService.command(ctx, RecorderService.STOP))
        // A press stops it. That it is paused is otherwise seen only.
        setContentDescription(main, ctx.getString(R.string.stop_recording) + if (paused) ", " + ctx.getString(R.string.paused) else "")
        if (!more) return@apply
        val label = ctx.getString(if (paused) R.string.resume else R.string.pause)
        val icon = if (paused) D.drawable.ic_resume else D.drawable.ic_pause
        if (layout == R.layout.widget_recording_tall) {
            setImageViewResource(R.id.pause_icon, icon)
            setTextViewText(R.id.pause_text, label)
            setTextViewText(R.id.mark_text, ctx.getString(R.string.marker))
        } else {
            setImageViewResource(R.id.pause, icon)
            setContentDescription(R.id.pause, label)
            setContentDescription(R.id.mark, ctx.getString(R.string.marker))
        }
        setOnClickPendingIntent(R.id.pause, RecorderService.command(ctx, if (paused) RecorderService.RESUME else RecorderService.PAUSE))
        setOnClickPendingIntent(R.id.mark, RecorderService.command(ctx, RecorderService.MARK))
    }

    private fun idle(ctx: Context, layout: Int) = RemoteViews(ctx.packageName, layout).apply {
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // Without permission the app opens and asks.
        fun start(profile: String?) = if (ctx.canRecord()) RecorderService.command(ctx, RecorderService.START, profile) else open
        val more = layout == R.layout.widget_idle_wide || layout == R.layout.widget_idle_tall
        setOnClickPendingIntent(if (more) R.id.main else android.R.id.background, start(null))
        if (layout == R.layout.widget_idle_small) setContentDescription(android.R.id.background, ctx.getString(R.string.record)) else setTextViewText(R.id.label, ctx.getString(R.string.record))
        if (more) {
            setOnClickPendingIntent(R.id.open, open)
            setContentDescription(R.id.open, ctx.getString(R.string.widget_open))
        }
        if (layout == R.layout.widget_idle_tall) listOf(R.id.kind1 to "note", R.id.kind2 to "lecture", R.id.kind3 to "interview").forEach { (id, profile) ->
            setTextViewText(id, ctx.resources.profileName(profile))
            setContentDescription(id, ctx.getString(R.string.record_with, ctx.resources.profileName(profile)))
            setOnClickPendingIntent(id, start(profile))
        }
    }

    companion object {
        /** After permissions change, the idle button has to do something else. */
        fun refresh(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, RecordWidget::class.java))
            if (ids.isNotEmpty() && !LastState.active(ctx)) RecordWidget().onUpdate(ctx, m, ids)
        }
    }
}

class RecordTile : TileService() {
    override fun onTileAdded() = tilePlaced(this, true)
    override fun onTileRemoved() = tilePlaced(this, false)

    override fun onStartListening() {
        tilePlaced(this, true) // one that was added by hand before this was noticed
        val active = LastState.active(this)
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(if (active) R.string.stop_recording else R.string.record)
            updateTile()
        }
    }

    override fun onClick() {
        if (LastState.active(this)) {
            startService(RecorderService.intent(this, RecorderService.STOP))
            return
        }
        // Android 12, 13 and 17 let the tile itself start the microphone.
        if (canRecord() && Build.VERSION.SDK_INT !in 34..36) {
            startForegroundService(RecorderService.intent(this, RecorderService.START))
            return
        }
        val target = Intent(this, if (canRecord()) StartActivity::class.java else MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(this, 1, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pending) else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(target)
    }
}

class StartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startForegroundService(RecorderService.intent(this, RecorderService.START))
        finish()
    }
}

/** The direct target in the share sheet, see res/xml/shortcuts.xml. Published at every start, because its name follows the language. */
fun publishQuickText(ctx: Context) {
    val s = ShortcutInfo.Builder(ctx, "quick-text").setShortLabel(ctx.getString(R.string.quick_text)).setIcon(Icon.createWithResource(ctx, R.drawable.shortcut_text))
        .setCategories(setOf("app.hed.recorder.QUICK_TEXT")).setLongLived(true)
        .setIntent(Intent(ctx, QuickText::class.java).setAction(Intent.ACTION_MAIN)) // from the home screen it asks for a file
        .build()
    ctx.getSystemService(ShortcutManager::class.java).dynamicShortcuts = listOf(s)
}
