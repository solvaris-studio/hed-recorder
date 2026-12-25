package app.hed.recorder

import android.content.Context
import android.net.Uri
import android.util.Log
import app.hed.audio.Copies
import app.hed.backup.Backups
import app.hed.data.Library
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CancellationException

/** Being transcribed, or waiting to be: its sound is still needed here. */
internal fun transcribing(id: String) = Texts.now.value?.id == id || id in Texts.waiting.value

/** Takes the sound of each off the phone. One that is not proven in a backup keeps it, and the others go on. */
internal fun freeUp(ctx: Context, library: Library, ids: List<String>, cancelled: () -> Boolean, report: (Float) -> Unit): Outcome {
    val backups = Backups(ctx, library.store)
    var count = 0
    var bytes = 0L
    var copies = 0
    val ask = ArrayList<Uri>()
    val kept = LinkedHashMap<Int, Int>()
    fun kept(why: Int) {
        kept[why] = (kept[why] ?: 0) + 1
    }
    try {
        ids.forEachIndexed { i, id ->
            if (cancelled()) throw CancellationException()
            if (transcribing(id)) return@forEachIndexed kept(R.string.free_why_busy)
            var left: Copies.Left? = null
            var size = 0L
            var busy = false
            val no = backups.free(id, cancelled, { report((i + it) / ids.size) }) { away ->
                // It may have been asked for while the backup was read.
                busy = transcribing(id)
                if (!busy) left = runBlocking { library.takeAway(id, away) }
                size = away.bytes
                left != null
            }
            val still = left
            if (no == null && still != null) {
                count++
                if (still.refused.isEmpty() && still.unreachable == 0) bytes += size
                copies += still.refused.size + still.unreachable
                ask += still.refused
            } else kept(if (busy) R.string.free_why_busy else why(no))
        }
    } catch (e: CancellationException) {
        if (count == 0) throw e // what was removed is told about also when the rest was cancelled
    }
    // Numbers only, never a name.
    Log.i("HED", "free: $count of ${ids.size}")
    Backups.changed.update { it + 1 }
    // Every other place that has the sound is told that it left.
    if (count > 0) AutoBackup.soon(ctx)
    return Outcome.Freed(count, bytes, kept, copies, ask)
}

private fun why(no: Backups.Refusal?) = when (no) {
    Backups.Refusal.ANSWER -> R.string.free_why_answer
    Backups.Refusal.DIFFERENT -> R.string.free_why_differs
    Backups.Refusal.HELD -> R.string.free_why_held
    Backups.Refusal.WIFI -> R.string.free_why_wifi
    Backups.Refusal.DAMAGED_HERE -> R.string.free_why_here
    Backups.Refusal.NOT_REMOVED -> R.string.free_why_write
    Backups.Refusal.CHANGED, null -> R.string.free_why_changed
}

internal fun bringAll(ctx: Context, library: Library, ids: List<String>, cancelled: () -> Boolean, report: (Float) -> Unit): Outcome {
    val backups = Backups(ctx, library.store)
    var count = 0
    var fail: Backups.BringFail? = null
    try {
        ids.forEachIndexed { i, id ->
            if (cancelled()) throw CancellationException()
            val no = backups.bringBack(id, cancelled) { report((i + it) / ids.size) }
            if (no != null) fail = no else {
                count++
                // The sound is here. What does not work now is done when the list is read again.
                runCatching { runBlocking { library.broughtBack(id) } }.onFailure { Log.w("HED", "bring: ${it.javaClass.simpleName}") }
            }
        }
    } catch (e: CancellationException) {
        if (count == 0) throw e
    }
    Log.i("HED", "bring: $count of ${ids.size}")
    return Outcome.Brought(count, fail)
}

/** The result of making room, in words. */
internal fun Context.freed(o: Outcome.Freed): String = listOfNotNull(
    if (o.count == 0) null else resources.getQuantityString(R.plurals.free_done, o.count, o.count, android.text.format.Formatter.formatShortFileSize(this, o.bytes)),
    if (o.copies == 0) null else resources.getQuantityString(R.plurals.free_copies, o.copies, o.copies),
    if (o.kept.isEmpty()) null else getString(R.string.free_kept, o.kept.entries.joinToString(", ") { "${getString(it.key)} (${it.value})" }),
).joinToString(" ")

internal fun Context.brought(o: Outcome.Brought): String = listOfNotNull(
    if (o.count == 0) null else getString(R.string.bring_done),
    when (o.fail) {
        null -> null
        Backups.BringFail.NOT_FOUND -> getString(R.string.bring_missing)
        Backups.BringFail.ANSWER -> getString(R.string.bring_away)
        Backups.BringFail.WIFI -> getString(R.string.bring_wifi)
        Backups.BringFail.ROOM -> getString(R.string.job_no_space)
    },
).joinToString(" ")
