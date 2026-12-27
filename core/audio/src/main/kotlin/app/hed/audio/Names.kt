package app.hed.audio

import android.content.res.Resources
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun Resources.profileName(id: String): String = if (id.startsWith(Profile.MINE)) id.removePrefix(Profile.MINE) else getString(
    when (id) {
        "lecture" -> R.string.profile_lecture
        "note" -> R.string.profile_note
        "interview" -> R.string.profile_interview
        "music" -> R.string.profile_music
        Profile.IMPORTED -> R.string.profile_import
        Profile.EDITED -> R.string.profile_edit
        else -> R.string.profile_meeting
    },
)

/** At most [bytes] as a file name counts them, where a Hebrew letter is two, and never half a letter. */
internal fun fit(s: String, bytes: Int): String {
    var used = 0
    var i = 0
    while (i < s.length) {
        val c = s.codePointAt(i)
        used += if (c < 0x80) 1 else if (c < 0x800) 2 else if (c < 0x10000) 3 else 4
        if (used > bytes) break
        i += Character.charCount(c)
    }
    return s.substring(0, i).trim()
}

/** A file name a person can read, and every file system accepts. [parts] are what the owner chose, see [Store.fileName]. */
fun Resources.fileName(parts: List<String>, info: Info, user: UserMeta, extension: String = info.file.substringAfterLast('.')): String {
    val time = Instant.ofEpochMilli(info.meta.startedAt).atZone(ZoneId.of(info.meta.zone))
    fun clean(s: String, most: Int) = fit(s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim(), most)
    val kind = profileName(info.meta.profile.id)
    val words = parts.mapNotNull {
        when (it) {
            "name" -> clean(user.title ?: info.meta.title ?: kind, 110)
            "date" -> time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT))
            "time" -> time.format(DateTimeFormatter.ofPattern("HH.mm", Locale.ROOT))
            "kind" -> clean(kind, 30)
            else -> user.folder?.let { f -> clean(f, 50) }
        }
    }.filter { it.isNotEmpty() }
    return words.ifEmpty { listOf(time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ROOT))) }.joinToString(" ") + ".$extension"
}
