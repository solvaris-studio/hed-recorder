package app.hed.backup

import android.content.Context
import android.net.Uri
import app.hed.text.Ask
import app.hed.text.Gate
import app.hed.text.Reply
import app.hed.text.Service
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CancellationException

/**
 * The permission to keep files in a folder of its own in the owner's Dropbox. They agree on a page of Dropbox in their browser, which shows them a code to paste here.
 * Nothing else in their Dropbox can be seen, and the app never learns who they are.
 */
class Dropbox(ctx: Context, cancelled: () -> Boolean = { false }) {
    private val gate = Gate(ctx)
    private val sign = DropboxSign(BuildConfig.DROPBOX, line(gate.door(Service.DROPBOX, cancelled), { "" }, { _, _ -> }).ask)

    /** The page to open in the browser, and never inside the app. Only when the owner taps: every call begins anew, and a code from an earlier page does not fit any more. */
    fun page(): Uri {
        val proof = DropboxSign.proof()
        gate.keep(ASKED, mapOf(PROOF to proof)) // Android may close the app while the owner is in the browser
        return Uri.parse(sign.page(proof))
    }

    /**
     * Turns the code into a place, to look into, to try or to add. The account that is in the list already gives the same place, with the name it had. Call from the background.
     * Throws only [Place.Refused]: [Place.Why.SIGN_IN] when the code is not right, ran out or was used, and then it begins again with [page].
     */
    fun agreed(typed: String, b: Backups): Backups.Source {
        val code = code(typed) ?: throw Place.Refused(Place.Why.SIGN_IN)
        val proof = gate.kept(ASKED)?.get(PROOF) ?: throw Place.Refused(Place.Why.SIGN_IN)
        val a = try { sign.agreed(code, proof) } catch (e: Exception) { throw e as? CancellationException ?: Place.Refused(reason(e)) }
        gate.drop(ASKED)
        fun source(name: String) = b.source(KIND, name, mapOf(DropboxSign.ACCOUNT to a.account), mapOf(DropboxSign.REFRESH to a.refresh))!!
        return source("").let { new -> b.source(new.place.id)?.place?.name?.let(::source) ?: new }
    }

    /**
     * Gives the permission back. A place of the list leaves it first, so nothing more is sent whatever comes of it, and what is there stays there. Call from the background.
     * False when Dropbox did not take it back, and then only the owner can, in their account.
     */
    fun leave(from: Backups.Source, b: Backups): Boolean {
        val refresh = (from.typed ?: gate.kept(from.place.id))?.get(DropboxSign.REFRESH)
        if (from.typed == null) b.remove(from.place.id)
        return refresh != null && runCatching { sign.leave(refresh) }.isSuccess
    }

    /** Gives back a permission that was given for a place and is not the one that is kept for it: one that was only for bringing back, or one that another sign-in replaced. Call from the background. */
    fun spare(from: Backups.Source) {
        from.typed?.get(DropboxSign.REFRESH)?.let { spare(from.place.id, it) }
    }

    internal fun spare(id: String, refresh: String) {
        if (gate.kept(id)?.get(DropboxSign.REFRESH) != refresh) runCatching { sign.leave(refresh) }
    }

    companion object {
        /** Whoever built the app has an app key. Without one there is no Dropbox at all. */
        val HERE = BuildConfig.DROPBOX.isNotEmpty()
        /** What [Destination.kind] says about it. */
        const val KIND = "dropbox"
        private const val ASKED = "dropbox"
        private const val PROOF = "proof"
        /** Dropbox does not say what a code looks like, so this only keeps out what is surely something else, like an address or a sentence. */
        private val CODE = Regex("[A-Za-z0-9._~+/=-]{16,1000}")

        /** What was pasted, without the spaces and the hidden marks around it, or null when it cannot be a code. The key of the backup is not one, and must not be sent. */
        fun code(typed: String): String? = typed.filterNot { it.isWhitespace() || it.category == CharCategory.FORMAT }.takeIf { it.matches(CODE) && Vault.read(it) == null }
    }
}

/**
 * What is said to Dropbox to get, renew and give back the permission. The app has no secret of its own there: [key] only names it, and is known to everybody.
 * Instead, a number that never leaves the phone before the code came back shows that both ends of a sign-in are the same app.
 */
internal class DropboxSign(private val key: String, private val ask: (Ask) -> Reply) {
    /** [account] tells one from another, and nothing about who it is. */
    class Agreed(val account: String, val refresh: String)

    fun page(proof: String): String = "https://www.dropbox.com/oauth2/authorize?" + form(
        "client_id" to key, "response_type" to "code", "code_challenge" to challenge(proof), "code_challenge_method" to "S256", "token_access_type" to "offline", "scope" to MAY,
    ).replace("+", "%20")

    fun agreed(code: String, proof: String): Agreed =
        token(Place.Why.SIGN_IN, "grant_type" to "authorization_code", "code" to code, "code_verifier" to proof).let { Agreed(Vault.sha(it.getString("account_id").toByteArray()), it.getString("refresh_token")) }

    /** A permission for the next hours. [Place.Why.STRANGER] when the owner took it back. */
    fun renew(refresh: String): String = token(Place.Why.STRANGER, "grant_type" to "refresh_token", "refresh_token" to refresh).getString("access_token")

    /** After this [refresh] is good for nothing. */
    fun leave(refresh: String) {
        val permit = try { renew(refresh) } catch (e: Place.Refused) { if (e.why == Place.Why.STRANGER) return else throw e }
        val r = ask(Ask("POST", "$API/2/auth/token/revoke", mapOf("Authorization" to "Bearer $permit")))
        if (r.code != 200) throw r.refusal()
    }

    /** [no]: what it means that the code or the [refresh] is not good. */
    private fun token(no: Place.Why, vararg what: Pair<String, String>): JSONObject {
        val r = ask(Ask("POST", "$API/oauth2/token", mapOf("Content-Type" to "application/x-www-form-urlencoded"), form(*what, "client_id" to key).toByteArray()))
        if (r.code == 200) return JSONObject(String(r.body))
        val said = runCatching { JSONObject(String(r.body)).getString("error") }.getOrDefault("")
        throw if (said.startsWith("invalid_grant")) Place.Refused(no) else if (r.code == 401 || r.code == 403 || said.startsWith("invalid_client") || said.startsWith("unauthorized_client")) Place.Refused(Place.Why.STRANGER) else r.refusal()
    }

    private fun form(vararg what: Pair<String, String>) = what.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    companion object {
        /** The names of what is remembered: who agreed, among the settings, and what renews the permission, closed in the gate. */
        const val ACCOUNT = "account"
        const val REFRESH = "refresh"
        private const val API = "https://api.dropboxapi.com"
        /** Only files, and only in its own folder. Not who the owner is, and so not how much room they have either, because Dropbox tells the two together. */
        private const val MAY = "files.metadata.read files.content.read files.content.write"

        fun proof(): String = url(ByteArray(32).also(SecureRandom()::nextBytes))
        fun challenge(proof: String): String = url(Vault.digest(proof.toByteArray()))
        private fun url(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }
}
