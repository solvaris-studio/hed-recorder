package app.hed.backup

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * One backup, and what closes and opens it. With a key, neither the content nor the names of the files say anything to whoever keeps them:
 * they see how many recordings there are, how large, and when they came. Without a key it only notices damage.
 */
class Vault private constructor(val id: String, master: ByteArray?) {
    /** What is there is not what was put there, or the key is another one. */
    class Damaged : IOException("backup: damaged")

    private val names = if (master != null) mac(master, "names") else ByteArray(32)
    private val content = master?.let { SecretKeySpec(mac(it, "content"), "AES") }
    val encrypted get() = content != null

    /** A name that says nothing, and is always the same for the same thing. */
    fun mark(what: String, length: Int): String = hex(mac(names, what)).take(length)

    /** [name] is closed in too, so one file cannot stand in for another. */
    fun seal(name: String, data: ByteArray): ByteArray {
        if (content == null) return byteArrayOf(PLAIN) + digest(data) + data
        val c = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, content); updateAAD(about(name)) }
        val out = ByteArray(1 + IV + data.size + TAG)
        out[0] = CLOSED
        c.iv.copyInto(out, 1)
        c.doFinal(data, 0, data.size, out, 1 + IV)
        return out
    }

    fun open(name: String, sealed: ByteArray): ByteArray {
        if (content == null) {
            if (sealed.size < 33 || sealed[0] != PLAIN) throw Damaged()
            val data = sealed.copyOfRange(33, sealed.size)
            if (!digest(data).contentEquals(sealed.copyOfRange(1, 33))) throw Damaged()
            return data
        }
        // A file that is not encrypted is not accepted here, or somebody could plant one.
        if (sealed.size < 1 + IV + TAG || sealed[0] != CLOSED) throw Damaged()
        try {
            val c = Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, content, GCMParameterSpec(TAG * 8, sealed, 1, IV)); updateAAD(about(name)) }
            return c.doFinal(sealed, 1 + IV, sealed.size - 1 - IV)
        } catch (_: GeneralSecurityException) {
            throw Damaged()
        }
    }

    private fun about(name: String) = "$id/$name".toByteArray()

    companion object {
        private const val AES = "AES/GCM/NoPadding"
        private const val IV = 12
        private const val TAG = 16
        private const val PLAIN: Byte = 1
        private const val CLOSED: Byte = 2
        /** No I, L, O or U, which are easy to misread. */
        private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val SECRET = 28
        private const val CHECK = 4
        val ID = Regex("[0-9a-f]{32}")

        /** 140 random bits, and four letters that catch a typing mistake. */
        fun newKey(): String = SecureRandom().let { r -> String(CharArray(SECRET) { LETTERS[r.nextInt(32)] }) }.let { it + check(it) }

        /** What the owner typed, the way it was made. Null when there is a mistake in it. */
        fun read(typed: String): String? {
            val k = typed.uppercase().filter { it.isLetterOrDigit() }.map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.joinToString("")
            return k.takeIf { it.length == SECRET + CHECK && it.all(LETTERS::contains) && check(it.take(SECRET)) == it.takeLast(CHECK) }
        }

        /** In groups of four, to read and to write down. */
        fun shown(key: String): String = key.chunked(4).joinToString("-")

        private fun check(secret: String): String = digest("hed key check $secret".toByteArray()).let { d -> String(CharArray(CHECK) { LETTERS[d[it].toInt() and 31] }) }

        /** The key leads to its own backup: the name of the folder comes from it, and tells nothing about it. */
        fun of(key: String): Vault = mac("hed backup v1".toByteArray(), key).let { Vault(hex(mac(it, "id")).take(32), it) }

        internal fun isClosed(b: ByteArray) = b.isNotEmpty() && b[0] == CLOSED
        /** Null when it is neither, so not one of ours or damaged. */
        internal fun closed(b: ByteArray): Boolean? = when (b.firstOrNull()) { CLOSED -> true; PLAIN -> false; else -> null }

        fun open(id: String): Vault = Vault(id, null)
        fun newOpen(): Vault = open(hex(ByteArray(16).also(SecureRandom()::nextBytes)))

        private fun mac(key: ByteArray, what: String) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(what.toByteArray())
        internal fun digest(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
        fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
        fun sha(b: ByteArray): String = hex(digest(b))
    }
}
