package app.hed.recorder

import android.content.Context
import android.content.res.Resources
import android.media.AudioDeviceInfo
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import app.hed.audio.Profile
import app.hed.audio.profileName
import app.hed.audio.rightToLeft
import app.hed.data.Recording
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 42:17, and 1:02:03 from an hour up. */
fun clock(seconds: Long): String {
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%02d:%02d".format(Locale.ROOT, m, s)
}

/** Rounded words for a length: minutes matter in a short one, not in 31 hours. */
fun Resources.duration(seconds: Long): String {
    val h = (seconds / 3600).toInt()
    val m = (seconds / 60 % 60).toInt()
    val hours = if (h > 0) getQuantityString(R.plurals.hours, h, h) else null
    val minutes = if (m > 0) getQuantityString(R.plurals.minutes, m, m) else null
    return when {
        hours != null && (minutes == null || h >= 10) -> hours
        hours != null -> getString(R.string.hours_and_minutes, hours, minutes)
        else -> minutes ?: getString(R.string.less_than_minute)
    }
}

fun Resources.profileAbout(id: String) = getString(
    if (id.startsWith(Profile.MINE)) R.string.about_mine else when (id) {
        "lecture" -> R.string.about_lecture
        "note" -> R.string.about_note
        "interview" -> R.string.about_interview
        "music" -> R.string.about_music
        else -> R.string.about_meeting
    },
)

fun Resources.microphoneName(type: Int) = getString(
    when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> R.string.mic_builtin
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> R.string.mic_wired
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> R.string.mic_usb
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> R.string.mic_bluetooth
        else -> R.string.mic_other
    },
)

/** What a person would call a microphone. Internal routes such as echo reference are not among them. */
val microphoneTypes = setOf(
    AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
)

fun Context.titleOf(r: Recording): String =
    r.title ?: getString(R.string.item_title, resources.profileName(r.profile), timeOf(r))

fun Context.dateOf(r: Recording): String = dateOf(r.startedAt)

fun Context.dateOf(at: Long): String =
    DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)

fun Context.timeOf(r: Recording): String = DateFormat.getTimeFormat(this).format(Date(r.startedAt))

/** The day and the time where there is little room. The names of the day and the month are in full only for who hears them. */
fun Context.shortDateOf(r: Recording): String =
    DateUtils.formatDateTime(this, r.startedAt, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) + ", " + timeOf(r)

/**
 * Everything a person might remember about a recording, ready for the search field. Kept between searches:
 * building it for thousands of recordings takes longer than a search may.
 */
class SearchIndex(private val ctx: Context) {
    private class Entry(val stamp: Long, val text: String)

    private val locale = ctx.resources.configuration.locales[0]
    private val date = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy d.M.yyyy HH:mm", locale).withZone(ZoneId.systemDefault())
    private val entries = ConcurrentHashMap<String, Entry>()

    fun text(r: Recording): String = entries[r.id]?.takeIf { it.stamp == r.stamp && !r.locked }?.text ?: run {
        val text = listOfNotNull(r.title, ctx.resources.profileName(r.profile), date.format(Instant.ofEpochMilli(r.startedAt)), r.folder, r.tags, r.gist)
            .joinToString(" ").lowercase()
        if (r.locked) entries.remove(r.id) else entries[r.id] = Entry(r.stamp, text) // what is in a locked one is not kept
        text
    }
}

/** The direction of what was said, which is not always the direction of its first word. */
fun TextStyle.along(said: String) = copy(textDirection = if (rightToLeft(said)) TextDirection.Rtl else TextDirection.Ltr)

/** With no letters, like a date or a phone number, it is left to right, or its groups of digits would change places. */
private fun nameRightToLeft(name: String) = name.any { it.isLetter() } && rightToLeft(name)

/** A name runs the way most of it runs, not the way its first word does, and stays on the screen's side. */
@Composable
fun TextStyle.named(name: String) = copy(
    textDirection = if (nameRightToLeft(name)) TextDirection.Rtl else TextDirection.Ltr,
    textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
)

/** The same for a name inside a longer line. A first strong isolate would go by its first word again. */
internal fun isolated(name: String) = (if (nameRightToLeft(name)) "\u2067" else "\u2066") + name + "\u2069"
