package app.hed.text

/** Something in the line of texts that ended. [key]: its name in that line. [why]: what went wrong, or null when it is ready. */
data class Ended(val key: String, val why: String? = null) {
    enum class What { TEXT, SUM, WRITTEN }

    val what get() = if (key.startsWith(WRITE)) What.WRITTEN else if (key.startsWith(SUM)) What.SUM else What.TEXT
    val recording get() = recording(key)

    companion object {
        /** Before the name of a recording that waits for its summary, in the same line as the transcriptions. */
        const val SUM = "sum:"
        /** Before the kind of text and the name of the recording it is made from. */
        const val WRITE = "write:"
        /** Before the path of a file that is not a recording. */
        const val QUICK = "quick:"
        /** The recording that something in the line of texts is about. */
        fun recording(key: String) = key.removePrefix(SUM).let { if (it.startsWith(WRITE)) it.substringAfterLast(':') else it }
    }
}

/** The last thing that happened to something takes the place of what was told about it before. */
fun List<Ended>.told(new: List<Ended>): List<Ended> = new.map { it.key }.toSet().let { keys -> filter { it.key !in keys } } + new.distinctBy { it.key }

/** What one notification says about [all], which came one after the other. */
class Notice(val all: List<Ended>) {
    val recordings = all.map { it.recording }.distinct()
    val kinds = all.mapTo(HashSet()) { it.what }
    /** Where a tap leads. Null: to the list, because there is more than one. */
    val open = recordings.singleOrNull()
    /** The tab it leads to. */
    val last = all.last().what
    /** Each reason once, although many may have failed for it. */
    val reasons = all.mapNotNull { it.why }.distinct()
}
