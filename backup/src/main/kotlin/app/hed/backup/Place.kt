package app.hed.backup

import java.io.IOException

/** Somewhere that keeps files. It is not trusted: everything it says is compared with what was sent. */
interface Place {
    /** Names what this phone remembers about it. */
    val id: String

    /** The backups that are there. */
    fun vaults(): List<String>
    /** Names and sizes. Empty when there is no such backup. */
    fun list(vault: String): Map<String, Long>
    /** Puts the whole file there or nothing, instead of an older one. Returns the fingerprint of what is there now, as read from there. */
    fun put(vault: String, name: String, data: ByteArray): String
    fun get(vault: String, name: String): ByteArray
    /** The fingerprint of what is there, or null when it is gone. */
    fun sha(vault: String, name: String): String?
    fun remove(vault: String, name: String)

    /** Trying again will not help: something has to be done first. */
    class Refused(val why: Why) : IOException("backup: $why")
    enum class Why { FULL, STRANGER, NO_FOLDER, /** The connection costs money, and this place waits for another. */ WIFI }
}
