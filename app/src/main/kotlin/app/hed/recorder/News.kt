package app.hed.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import app.hed.audio.profileName
import app.hed.data.Library
import app.hed.rules.Do
import app.hed.rules.State
import app.hed.text.Ended
import app.hed.text.Gate
import app.hed.text.Notice
import app.hed.text.told
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Date
import app.hed.design.R as D

/**
 * Tells the owner that a transcript or a summary is ready, or why there is none, when they are not looking. One notification for all that is ready and one for all that is not.
 * What was told is kept in the notification itself: it is still known after the process ended, and forgotten when the owner swipes it away.
 */
object News {
    /** What a tap sends to the app: "id" of the recording and its "tab", or neither of them for the list. */
    const val OPEN = "app.hed.OPEN"
    /** The tab of the transcript, also when there is none yet and there are markers to show instead. */
    const val TEXT = -1
    /** What "try again" sends to [JobService], with [KEYS]. */
    const val AGAIN = "app.hed.TEXTS_AGAIN"
    const val KEYS = "keys"
    private const val WHYS = "whys"
    private const val CHANNEL = "news"
    private const val READY = 13
    private const val FAILED = 14

    /** [again]: trying once more may help, and may begin from the notification. */
    enum class Why(val text: Int, val again: Boolean = false) {
        SPACE(R.string.job_no_space, true), AWAY(R.string.home_away, true), STRANGER(R.string.home_stranger), MEMORY(R.string.news_memory, true),
        NOTHING(R.string.write_nothing), SILENT(R.string.quick_silent),
        /** After this Android lets it begin again only from the screen of the app, and opening it is enough. */
        STOPPED(R.string.news_stopped), UNKNOWN(R.string.news_unknown, true),
        // The names are kept in the notification, so they are only added, never renamed.
        HOME_BUSY(R.string.home_busy, true), HOME_FULL(R.string.home_full, true), HOME_FAILED(R.string.home_failed, true), HOME_CHANGED(R.string.home_changed), NEARBY(R.string.place_nearby);

        companion object {
            /** What went wrong with the computer at home, or null when it was something else. */
            fun of(e: Throwable): Why? = when (e) {
                is Gate.Away -> AWAY
                is Gate.Stranger -> STRANGER
                is Gate.Untrusted -> HOME_CHANGED
                is Gate.NotAllowed -> NEARBY
                is Gate.HomeFailed -> HOME_FAILED
                is Gate.Refused -> when (e.code) { 503 -> HOME_BUSY; 507 -> HOME_FULL; else -> HOME_FAILED }
                else -> null
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** What the app shows: a recording, or empty for the list. Null: something else. */
    @Volatile private var here: String? = ""
    // Android knows what was told, but only a moment after it was told.
    private var last = emptyList<Ended>()
    private var at = 0L

    /** The app shows this now, as in [here]. What was told about it was seen. */
    fun look(ctx: Context, shown: String?) {
        here = shown
        if (shown != null) scope.launch {
            val seen = drop(ctx) { if (shown.isEmpty()) it.why == null else it.recording == shown }
            // The notification may be older than this process, and then only it knows what went wrong. What was stopped says so by itself, and may go on alone.
            Texts.failed.update { f -> seen.filter { it.why != null && why(it) != Why.STOPPED }.associate { it.key to Texts.problem(it.key, why(it)) } + f }
        }
    }

    /** They were locked, thrown away or erased, or something else tells about them. */
    fun gone(ctx: Context, ids: Collection<String>) {
        scope.launch { drop(ctx) { it.recording in ids } }
    }

    /** These are tried again. */
    fun again(ctx: Context, keys: Collection<String>) {
        drop(ctx) { it.key in keys }
    }

    /** [keys]: as in the line of texts. [why] is null when they are ready. */
    @Synchronized fun tell(ctx: Context, keys: List<String>, why: Why? = null) = safely(Unit) {
        val new = keys.filter { key ->
            val id = Ended.recording(key)
            !key.startsWith(Texts.QUICK) && (Guard.away || here != "" && here != id) && (why != null || !shared(ctx, id))
        }.map { Ended(it, why?.name) }
        if (new.isNotEmpty()) {
            val m = channel(ctx)
            val old = told(m)
            show(ctx, m, old, old.told(new))
        }
    }

    /** Whatever happens to a notification, the work it tells about is done. */
    private fun <T> safely(otherwise: T, run: () -> T): T = try {
        run()
    } catch (e: Exception) {
        Log.w("HED", "news: ${e.javaClass.simpleName}")
        otherwise
    }

    /** A rule is about to offer this one for sharing, with a notification of its own. */
    private fun shared(ctx: Context, id: String) = Automation.rules(ctx).journal().any { e -> e.recording == id && e.went.any { it.step.what == Do.SHARE && it.state == State.WAITING } }

    /** The owner can turn it off in the settings of Android, and there it has to be before the first time. */
    fun channel(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.news_channel), NotificationManager.IMPORTANCE_LOW).apply { description = ctx.getString(R.string.news_channel_about) })
    }

    private fun why(e: Ended) = Why.entries.firstOrNull { it.name == e.why } ?: Why.UNKNOWN

    private fun told(m: NotificationManager): List<Ended> = if (at > 0 && SystemClock.elapsedRealtime() - at < 1000) last else m.activeNotifications.filter { it.id == READY || it.id == FAILED }.sortedBy { it.postTime }.flatMap { n ->
        val whys = n.notification.extras.getStringArrayList(WHYS)
        n.notification.extras.getStringArrayList(KEYS).orEmpty().mapIndexed { i, key -> Ended(key, whys?.getOrNull(i)) }
    }

    /** Returns what was taken out. */
    @Synchronized private fun drop(ctx: Context, which: (Ended) -> Boolean): List<Ended> = safely(emptyList()) {
        val m = ctx.getSystemService(NotificationManager::class.java)
        val old = told(m)
        val (out, stay) = old.partition(which)
        if (out.isNotEmpty()) show(ctx, m, old, stay)
        out
    }

    private fun show(ctx: Context, m: NotificationManager, old: List<Ended>, all: List<Ended>) {
        val dirs = all.map { it.recording }.distinct().associateWith(Library.get(ctx).store::dir)
        val users = dirs.mapNotNull { (id, d) -> if (d.isFinished) runCatching { id to d.readUser() }.getOrNull()?.takeIf { it.second.deletedAt == 0L } else null }.toMap()
        // With the app locked not even a name is told, and the name of a locked recording never is.
        val names = if (Guard.wanted(ctx)) emptyMap() else users.filterValues { !it.locked }.mapNotNull { (id, user) ->
            runCatching {
                val i = dirs.getValue(id).readInfo()
                // Not the title that the summary gave it, which the list does show: that one is made of what was said.
                id to (user.title ?: i.meta.title ?: ctx.getString(R.string.item_title, ctx.resources.profileName(i.meta.profile.id), DateFormat.getTimeFormat(ctx).format(Date(i.meta.startedAt))))
            }.getOrNull()
        }.toMap()
        last = all.filter { it.recording in users }
        at = SystemClock.elapsedRealtime()
        val (good, bad) = last.partition { it.why == null }
        val (goodBefore, badBefore) = old.partition { it.why == null }
        if (good.isEmpty()) m.cancel(READY) else if (good != goodBefore) m.notify(READY, build(ctx, READY, good, names, emptyList()))
        if (bad.isEmpty()) m.cancel(FAILED) else if (bad != badBefore) m.notify(FAILED, build(ctx, FAILED, bad, names, bad.filter { why(it).again && users[it.recording]?.locked == false }.map { it.key }))
    }

    /** [again]: what "try again" begins. */
    private fun build(ctx: Context, id: Int, all: List<Ended>, names: Map<String, String>, again: List<String>): Notification {
        val n = Notice(all)
        val open = Intent(ctx, MainActivity::class.java).setAction(OPEN).putExtra("id", n.open).putExtra("tab", if (n.last == Ended.What.TEXT) TEXT else SUM_TAB)
        fun said(names: List<String>): Notification.Builder {
            val named = names.joinToString(", ") { "\u2068$it\u2069" }
            val reasons = n.reasons.map { r -> ctx.getString(why(Ended("", r)).text) }
            val text = if (names.isEmpty() || reasons.isEmpty()) named + reasons.joinToString("\n") else if (n.open != null) "$named: ${reasons.last()}" else (reasons + named).joinToString("\n")
            return Notification.Builder(ctx, CHANNEL).setSmallIcon(if (id == READY) D.drawable.ic_text else D.drawable.ic_warn).setContentTitle(ctx.resources.title(n, id == READY)).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setShowWhen(true)
        }
        // What a locked screen shows has no names in it.
        val b = said(n.recordings.mapNotNull(names::get)).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(said(emptyList()).build()).setOnlyAlertOnce(true)
            // What failed goes away when its recording is on the screen, and leaves the reason there.
            .setAutoCancel(id == READY)
            .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addExtras(Bundle().apply {
                putStringArrayList(KEYS, all.mapTo(ArrayList()) { it.key })
                if (id == FAILED) putStringArrayList(WHYS, all.mapTo(ArrayList()) { it.why })
            })
        if (again.isNotEmpty()) {
            val begin = PendingIntent.getForegroundService(ctx, id, Intent(ctx, JobService::class.java).setAction(AGAIN).putStringArrayListExtra(KEYS, ArrayList(again)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(Icon.createWithResource(ctx, D.drawable.ic_restore), ctx.getString(R.string.backup_look_again), begin).build())
        }
        return b.build()
    }

    private fun Resources.title(n: Notice, ready: Boolean): String {
        val texts = n.kinds == setOf(Ended.What.TEXT)
        val count = n.recordings.size
        if (!ready && n.reasons == listOf(Why.STOPPED.name)) return getString(R.string.job_stopped)
        if (count > 1) return getQuantityString(if (ready) (if (texts) R.plurals.news_texts else R.plurals.news_many) else if (texts) R.plurals.news_texts_failed else R.plurals.news_many_failed, count, count)
        if (ready && n.kinds.size > 1) return getString(if (Ended.What.WRITTEN in n.kinds) R.string.news_all else R.string.news_both)
        return getString(
            when (n.last) {
                Ended.What.TEXT -> if (ready) R.string.news_text else R.string.news_text_failed
                Ended.What.SUM -> if (ready) R.string.news_sum else R.string.news_sum_failed
                Ended.What.WRITTEN -> if (ready) R.string.news_written else R.string.news_written_failed
            },
        )
    }
}

/** How long is left, in words. [minutes]: as the pace of the work tells. */
fun Resources.left(minutes: Int): String = when {
    minutes == 0 -> getString(R.string.left_moment)
    minutes < 60 -> getQuantityString(R.plurals.left_minutes, minutes, minutes)
    minutes == 60 -> getString(R.string.left_hour)
    else -> getString(R.string.left_long, duration(minutes * 60L))
}
