package app.hed.backup

import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Somewhere that keeps files. It is not trusted: everything it says is compared with what was sent. */
interface Place {
    /** Names what this phone remembers about it. */
    val id: String

    /** The backups that are there. */
    fun vaults(): List<String>
    /** Names and sizes, less than zero when it does not say. Empty when there is no such backup. */
    fun list(vault: String): Map<String, Long>
    /** Puts the whole file there or nothing, instead of an older one. Returns the fingerprint of what is there now, as read from there. */
    fun put(vault: String, name: String, data: ByteArray): String
    /** [Vault.Damaged] when it is gone. */
    fun get(vault: String, name: String): ByteArray
    /** The fingerprint of what is there, or null when it is gone. */
    fun sha(vault: String, name: String): String?
    fun remove(vault: String, name: String)
    /** It has to send a whole file to tell its fingerprint. Then the daily look is content with names and sizes, and the rest is read only when the owner asks. */
    val heavy: Boolean get() = false
    /** How many bytes it still has room for, or null when it does not say. */
    fun room(): Long? = null

    /** It answered, and the answer was no. [after]: it asked to be left alone for so many milliseconds. */
    class Refused(val why: Why, val after: Long = 0) : IOException("backup: $why")

    /** Why nothing arrives. [passes]: trying again may help. After all the others the owner has to do something first. */
    enum class Why(val passes: Boolean = false) {
        FULL,
        /** It does not know this phone or this app any more. */
        STRANGER,
        /** The folder or its disk is not there, or the permission for it is gone. */
        NO_FOLDER,
        /** The connection costs money, and this place waits for another. */
        WIFI,
        /** The name, the password or the key is wrong, or ran out. */
        SIGN_IN,
        /** What signs in stayed on the phone before this one, and has to be typed again. */
        SIGN_AGAIN,
        /** Its certificate is not one that the phone trusts, or not the one that the owner approved. */
        UNTRUSTED,
        /** The address leads elsewhere now, or to nothing. */
        MOVED,
        /** The date or the time of this phone is wrong. */
        CLOCK,
        /** It does not take files as large as ours. */
        TOO_LARGE,
        /** Android 17: the app may not talk to devices at home. */
        NEARBY,
        /** The address is inside a home, and the owner did not say that. */
        INSIDE,
        /** It is somebody else's computer, and this backup is not encrypted. */
        OPEN,
        /** The phone is paired with another computer now, and the owner did not choose that one for the backup. */
        OTHER,
        /** The phone lost what closes the backup. */
        KEY,
        /** It answered with an error of its own, or with something that is no answer. */
        BROKEN(true),
        /** It is busy. */
        LATER(true),
        /** It does not answer. */
        AWAY(true),
        /** Something went wrong on this phone, like no room to remember what was sent. */
        HERE(true),
    }
}

/** A place that is chosen and cannot be used now. It says why, whatever it is asked. */
internal class Shut(override val id: String, private val why: Place.Why) : Place {
    private fun no(): Nothing = throw Place.Refused(why)
    override fun vaults() = no()
    override fun list(vault: String) = no()
    override fun put(vault: String, name: String, data: ByteArray) = no()
    override fun get(vault: String, name: String) = no()
    override fun sha(vault: String, name: String) = no()
    override fun remove(vault: String, name: String) = no()
}

/** Whatever went wrong in or on the way to a place, as one of the reasons. */
internal fun reason(e: Exception): Place.Why = when (e) {
    is Place.Refused -> e.why
    is Vault.Damaged -> Place.Why.BROKEN
    is IOException -> Place.Why.AWAY
    else -> Place.Why.BROKEN
}

/** It said nothing for too long. Asking again would only wait again. */
internal class Stuck : IOException("backup: stuck")

/**
 * Waits for one call to a place, but not for longer than [limit] milliseconds, and not after it was [cancelled].
 * The folder of another app may never answer, and then it can only be left behind.
 */
internal fun <T> patiently(limit: Long, cancelled: () -> Boolean, what: () -> T): T {
    val task = FutureTask(what)
    val t = Thread(task, "place").apply { isDaemon = true; start() }
    val end = System.nanoTime() + limit * 1_000_000
    while (true) {
        try {
            return task.get(100, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            val stop = cancelled()
            if (!stop && System.nanoTime() < end) continue
            t.interrupt()
            throw if (stop) CancellationException() else Stuck()
        } catch (_: InterruptedException) {
            t.interrupt()
            throw CancellationException()
        } catch (e: ExecutionException) {
            throw e.cause as? Exception ?: IllegalStateException(e.cause)
        }
    }
}

/** The same place for a screen that is waiting: every call has its limit and can be stopped, and nothing is tried twice. */
internal class Patient(private val place: Place, private val limit: Long, private val cancelled: () -> Boolean) : Place {
    private fun <T> ask(what: () -> T) = patiently(limit, cancelled, what)
    override val id get() = place.id
    override fun vaults() = ask { place.vaults() }
    override fun list(vault: String) = ask { place.list(vault) }
    override fun put(vault: String, name: String, data: ByteArray) = ask { place.put(vault, name, data) }
    override fun get(vault: String, name: String) = ask { place.get(vault, name) }
    override fun sha(vault: String, name: String) = ask { place.sha(vault, name) }
    override fun remove(vault: String, name: String) = ask { place.remove(vault, name) }
    override fun room() = ask { place.room() }
}

/** Whether a place works: a small file goes into [vault], comes back the same, and is removed. Null when all of that went well. Without a [vault] it is only asked what is there. */
internal fun probe(place: Place, vault: String?): Place.Why? {
    val name = "probe-" + Vault.newOpen().id.take(16)
    val data = "Hed".toByteArray()
    var there = false
    return try {
        place.vaults()
        if (vault == null) return null
        there = true
        val same = place.put(vault, name, data) == Vault.sha(data) && place.get(vault, name).contentEquals(data) && name in place.list(vault)
        place.remove(vault, name)
        there = false
        if (same && place.sha(vault, name) == null) null else Place.Why.BROKEN
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        if (there) runCatching { place.remove(vault!!, name) }
        reason(e)
    }
}
