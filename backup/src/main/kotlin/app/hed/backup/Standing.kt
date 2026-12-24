package app.hed.backup

import android.content.SharedPreferences

/** What this phone remembers about each place, by its id, and what follows from it. The clock of the phone may have been wrong: a date in the future says nothing. */
internal class Standing(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private fun past(key: String): Long = prefs.getLong(key, 0).takeIf { it in 1..now() } ?: 0

    /** When everything was there the last time: every recording, none of them damaged, and the settings. */
    fun at(id: String) = past("at-$id")
    /** What stopped it since. */
    fun why(id: String): Place.Why? = prefs.getString("why-$id", null)?.let { w -> Place.Why.entries.firstOrNull { it.name == w } }
    fun damaged(id: String) = prefs.getInt("damaged-$id", 0)
    fun room(id: String): Long? = prefs.getLong("room-$id", -1).takeIf { it >= 0 }
    /** Another phone sends to the same backup there. */
    fun held(id: String) = prefs.getBoolean("held-$id", false)
    /** The owner said that this phone goes on with it. */
    fun taking(id: String) = prefs.getBoolean("take-$id", false)
    /** It was compared with what is remembered less than a day ago. */
    fun fresh(id: String) = past("looked-$id").let { it > 0 && now() - it < DAY }
    /** When its last turn began. */
    fun tried(id: String) = past("tried-$id")

    /** Not everything was there for a week, or nobody could tell: also when nothing new is waiting, because what is there may be gone. */
    fun late(id: String) = maxOf(at(id), past("since-$id")).let { it > 0 && now() - it > WEEK }

    /** Its sign-in was refused less than a day ago. Trying the same one every hour would only lock the owner out. */
    fun rests(id: String) = why(id) == Place.Why.SIGN_IN && past("tried-$id").let { it > 0 && now() - it < DAY }

    /** It was turned on, so the week begins now. */
    fun begin(id: String) = prefs.edit().putLong("since-$id", now()).remove("why-$id").apply()
    /** For places from before this was kept, and after the clock was put right. */
    fun known(id: String) { if (past("since-$id") == 0L && at(id) == 0L) prefs.edit().putLong("since-$id", now()).apply() }
    fun turn(id: String) = prefs.edit().putLong("tried-$id", now()).apply()
    fun take(id: String) = prefs.edit().putBoolean("take-$id", true).remove("looked-$id").apply()
    /** What was wrong is put right, so it is looked at again. */
    fun again(id: String) = prefs.edit().remove("why-$id").remove("looked-$id").apply()

    fun finished(id: String, done: Backup.Done, looked: Boolean, settings: Boolean) = prefs.edit().apply {
        if (done.damaged == 0 && !done.held && settings) putLong("at-$id", now())
        if (looked) putLong("looked-$id", now())
        putInt("damaged-$id", done.damaged)
        putBoolean("held-$id", done.held)
        if (done.room != null) putLong("room-$id", done.room) else remove("room-$id")
        if (!done.held) remove("take-$id")
        remove("why-$id")
    }.apply()

    fun stopped(id: String, why: Place.Why) = prefs.edit().putString("why-$id", why.name).apply()

    /** All of it: the place is not used any more, or another backup begins there. */
    fun forget(id: String) = prefs.edit().apply { for (k in listOf("at", "why", "damaged", "room", "held", "take", "looked", "tried", "since")) remove("$k-$id") }.apply()

    companion object {
        private const val DAY = 86_400_000L
        private const val WEEK = 7 * DAY
    }
}
