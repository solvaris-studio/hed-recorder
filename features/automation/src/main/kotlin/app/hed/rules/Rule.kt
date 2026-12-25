package app.hed.rules

import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime

/** What wakes a rule up. */
enum class On {
    TIME, CALENDAR, BLUETOOTH,
    /** A recording was finished, or a file was imported. */
    RECORDED,
    /** What was said in a recording is ready to read. */
    TEXT,
    /** Something new in a folder the owner chose. */
    FILE;

    /** Whether there is a recording that the rule is about. */
    val about get() = this == RECORDED || this == TEXT || this == FILE
}

data class When(
    val on: On = On.TIME,
    /** Of the day. */ val minute: Int = 9 * 60,
    /** One is Monday, seven is Sunday. */ val days: Set<Int> = (1..7).toSet(),
    /** Only events with this in their name. Empty: every event. */ val event: String = "",
    /** The address of a Bluetooth device, and the name the owner knows it by. */ val device: String = "", val deviceName: String = "",
    /** It was disconnected, not connected. */ val leaving: Boolean = false,
    val folder: String = "",
) {
    /** The next time after [now], for a rule that waits for a time. */
    fun next(now: ZonedDateTime): ZonedDateTime? = if (on != On.TIME) null else (0L..7L).asSequence().map { now.toLocalDate().plusDays(it) }
        .filter { it.dayOfWeek.value in days }.map { it.atStartOfDay().plusMinutes(minute.toLong()).atZone(now.zone) }.firstOrNull { it.isAfter(now) }
}

/** What has to be true at the moment the rule wakes up. Whatever was not chosen is not asked. */
data class If(
    val charging: Boolean = false, val battery: Int = 0, val wifi: Boolean = false,
    /** Minutes of the day. The same twice: any hour. */ val from: Int = 0, val to: Int = 0,
    val seconds: Long = 0, val profile: String = "", val word: String = "", val speaker: String = "",
) {
    /** Everything that is not as it should be. */
    fun misses(f: Facts): List<Miss> = listOfNotNull(
        Miss.CHARGING.takeIf { charging && !f.charging },
        Miss.BATTERY.takeIf { f.battery < battery },
        Miss.WIFI.takeIf { wifi && !f.wifi },
        Miss.HOURS.takeIf { from != to && !(if (from < to) f.minute in from until to else f.minute >= from || f.minute < to) },
        Miss.LENGTH.takeIf { f.seconds != null && f.seconds < seconds },
        Miss.PROFILE.takeIf { f.profile != null && profile.isNotEmpty() && f.profile != profile },
        Miss.WORD.takeIf { f.said != null && word.isNotBlank() && !said(f.said, word) },
        Miss.SPEAKER.takeIf { f.speakers != null && speaker.isNotBlank() && f.speakers.none { plain(it) == plain(speaker) } },
    )
}

enum class Miss { CHARGING, BATTERY, WIFI, HOURS, LENGTH, PROFILE, WORD, SPEAKER }

/** How things stand when a rule wakes up. What is null has nothing to do with it. */
data class Facts(
    val charging: Boolean, val battery: Int, val wifi: Boolean, val minute: Int,
    val seconds: Long? = null, val profile: String? = null, val said: String? = null, val speakers: List<String>? = null,
)

/** What a rule can do, in the order it is done. */
enum class Do {
    START, STOP,
    /** Shows a button that starts recording. */
    PREPARE,
    NAME, FOLDER, TAGS, LEVEL, TRANSCRIBE, SUMMARIZE, EXPORT, BACKUP, HOOK, SHARE;

    fun fits(on: On) = when (this) {
        START, STOP, PREPARE -> !on.about
        BACKUP, NAME, FOLDER, TAGS -> true
        LEVEL, EXPORT, HOOK, SHARE, SUMMARIZE -> on.about
        TRANSCRIBE -> on == On.RECORDED || on == On.FILE
    }
}

/**
 * One thing to do. [text]: the profile, the name, the folder, the tags with a line for each, the address of a folder, or the mark of an approved address.
 * [more]: a file format, or what an address is called. [number]: minutes to record, or [EVENT], or whether the text goes along.
 */
data class Step(val what: Do, val text: String = "", val more: String = "", val number: Int = 0) {
    companion object {
        /** As long as the event. */
        const val EVENT = -1
    }
}

data class Rule(val id: String, val name: String, val on: When, val only: If, val steps: List<Step>, val active: Boolean = true, /** Nothing older than this is touched. */ val since: Long = 0) {
    fun step(what: Do) = steps.firstOrNull { it.what == what }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("active", active).put("since", since)
        .put("when", JSONObject().put("on", on.on.name).put("minute", on.minute).put("days", JSONArray(on.days.sorted())).put("event", on.event).put("device", on.device).put("deviceName", on.deviceName).put("leaving", on.leaving).put("folder", on.folder))
        .put("if", JSONObject().put("charging", only.charging).put("battery", only.battery).put("wifi", only.wifi).put("from", only.from).put("to", only.to).put("seconds", only.seconds).put("profile", only.profile).put("word", only.word).put("speaker", only.speaker))
        .put("then", JSONArray(steps.map(Step::toJson)))

    companion object {
        /** Null when it is damaged, or was made by a newer version that knows more. */
        fun parse(o: JSONObject): Rule? = runCatching {
            val w = o.getJSONObject("when")
            val i = o.getJSONObject("if")
            Rule(
                o.getString("id"), o.getString("name"),
                When(
                    On.valueOf(w.getString("on")), w.getInt("minute").coerceIn(0, 1439), w.getJSONArray("days").let { a -> (0 until a.length()).map(a::getInt).filter { it in 1..7 }.toSet() },
                    w.getString("event"), w.getString("device"), w.getString("deviceName"), w.getBoolean("leaving"), w.getString("folder"),
                ),
                If(i.getBoolean("charging"), i.getInt("battery"), i.getBoolean("wifi"), i.getInt("from"), i.getInt("to"), i.getLong("seconds"), i.getString("profile"), i.getString("word"), i.getString("speaker")),
                o.getJSONArray("then").let { a -> (0 until a.length()).map { step(a.getJSONObject(it)) } }, o.getBoolean("active"), o.getLong("since"),
            )
        }.getOrNull()

        internal fun step(o: JSONObject) = Step(Do.valueOf(o.getString("do")), o.optString("text"), o.optString("more"), o.optInt("number"))
    }
}

internal fun Step.toJson(): JSONObject = JSONObject().put("do", what.name).put("text", text).put("more", more).put("number", number)

/** What the phone allows right now, and what is set up on it. */
data class Phone(
    val microphone: Boolean, val notifications: Boolean, val exact: Boolean, val calendar: Boolean, val bluetooth: Boolean,
    /** The app waits in the foreground, and only then may a recording start without a tap. */ val standing: Boolean,
    val speech: Boolean, val thinks: Boolean, val backup: Boolean, val hooks: Set<String>, /** Addresses that may also get what was said. */ val textHooks: Set<String>, val folders: (String) -> Boolean,
)

enum class Runs { /** By itself. */ ALONE, /** It asks, and the owner taps. */ TAP, /** Something is missing. */ NOT }

/** Why a rule runs the way it does. */
enum class Reason {
    NOTHING, NO_DAYS, NO_DEVICE, NO_FOLDER, SAME_FOLDER, NO_CALENDAR, NO_BLUETOOTH, NO_MICROPHONE, NO_NOTIFICATIONS, NO_SPEECH, NO_HOME, NO_BACKUP, NO_ADDRESS, NO_TEXT_ADDRESS,
    NOT_STANDING, SHARING, STANDING, LATE, QUARTER,
}

data class Verdict(val runs: Runs, val why: List<Reason>)

/** The honest answer to "will it run by itself?". The same one is asked while the rule is built and at the moment it runs. */
fun Rule.verdict(p: Phone): Verdict {
    val not = mutableListOf<Reason>()
    val tap = mutableListOf<Reason>()
    val also = mutableListOf<Reason>()
    if (steps.none { it.what !in setOf(Do.NAME, Do.FOLDER, Do.TAGS) || on.on.about } || steps.any { !it.what.fits(on.on) }) not += Reason.NOTHING
    when (on.on) {
        On.TIME -> if (on.days.isEmpty()) not += Reason.NO_DAYS else if (!p.exact) also += Reason.LATE
        On.CALENDAR -> if (!p.calendar) not += Reason.NO_CALENDAR else if (!p.exact) also += Reason.LATE
        On.BLUETOOTH -> if (!p.bluetooth) not += Reason.NO_BLUETOOTH else if (on.device.isEmpty()) not += Reason.NO_DEVICE
        On.FILE -> if (on.folder.isEmpty() || !p.folders(on.folder)) not += Reason.NO_FOLDER else also += Reason.QUARTER
        On.RECORDED, On.TEXT -> {}
    }
    for (s in steps) when (s.what) {
        Do.START -> {
            if (!p.microphone) not += Reason.NO_MICROPHONE
            if (p.standing) also += Reason.STANDING else tap += Reason.NOT_STANDING
        }
        Do.PREPARE -> if (!p.microphone) not += Reason.NO_MICROPHONE else if (!p.notifications) not += Reason.NO_NOTIFICATIONS
        Do.SHARE -> tap += Reason.SHARING
        Do.TRANSCRIBE -> if (!p.speech) not += Reason.NO_SPEECH
        Do.SUMMARIZE -> if (!p.thinks) not += Reason.NO_HOME
        Do.BACKUP -> if (!p.backup) not += Reason.NO_BACKUP
        Do.HOOK -> if (s.text !in p.hooks) not += Reason.NO_ADDRESS else if (s.number == 1 && s.text !in p.textHooks) not += Reason.NO_TEXT_ADDRESS
        Do.EXPORT -> if (s.text.isEmpty() || !p.folders(s.text)) not += Reason.NO_FOLDER else if (on.on == On.FILE && within(s.text, on.folder)) not += Reason.SAME_FOLDER
        else -> {}
    }
    if (tap.isNotEmpty() && !p.notifications) not += Reason.NO_NOTIFICATIONS
    return if (not.isNotEmpty()) Verdict(Runs.NOT, not.distinct()) else if (tap.isNotEmpty()) Verdict(Runs.TAP, tap + also) else Verdict(Runs.ALONE, also)
}

/** One folder is the other, or is inside it. Exporting into a watched folder would never end. */
fun within(a: String, b: String): Boolean {
    fun path(s: String) = java.net.URLDecoder.decode(s.substringAfter("/tree/").replace("+", "%2B"), "UTF-8").trimEnd('/') + "/"
    if (a.substringBefore("/tree/") != b.substringBefore("/tree/")) return false
    val (x, y) = path(a) to path(b)
    fun String.root() = if (endsWith(":/")) dropLast(1) else this
    return x.startsWith(y.root()) || y.startsWith(x.root())
}

/** Without vowel points and signs, in small letters. */
fun plain(s: String): String = s.lowercase().map { if (it.isLetterOrDigit()) it else if (it in '\u0591'..'\u05C7' || it in "\"'\u05F3\u05F4") '\u0000' else ' ' }
    .joinToString("").replace("\u0000", "").replace(Regex(" +"), " ").trim()

/** Whole words, and in Hebrew also with the small words that are written as one with them: "בפגישה" has "פגישה" in it. */
fun said(text: String, words: String): Boolean {
    val w = plain(words)
    return w.isEmpty() || Regex("(^| )[ושהבכלמ]{0,3}${Regex.escape(w)}( |$)").containsMatchIn(plain(text))
}

/** "{event} {date}" with what is known. What is not known leaves nothing behind. */
fun fill(template: String, values: Map<String, String>): String =
    Regex("\\{([^{}]*)\\}").replace(template) { values[it.groupValues[1].trim().lowercase()].orEmpty() }.replace(Regex("\\s+"), " ").trim().trim('-', ',', ' ').take(120)
