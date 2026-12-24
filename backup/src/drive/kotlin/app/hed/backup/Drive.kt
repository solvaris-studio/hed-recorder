package app.hed.backup

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import app.hed.text.Gate
import app.hed.text.Service
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The permission to keep files in the owner's Google Drive. Google Play services asks the owner and holds the account, so no password and no lasting key is ever here.
 * It is only for files that this app made: nothing else in the Drive can be seen. Call from the background.
 */
class Drive(ctx: Context) {
    private val client = Identity.getAuthorizationClient(ctx)
    private val gate = Gate(ctx)
    private val scopes = listOf(Scope("https://www.googleapis.com/auth/drive.file"))
    private var token: String? = null // lives for an hour, and is never written down

    /** This version of the app is not known to Google, or the phone has no Google services. */
    class NotSetUp : IOException("drive: not set up")

    private fun <T> wait(t: Task<T>): T = try {
        Tasks.await(t, 30, TimeUnit.SECONDS)
    } catch (e: ExecutionException) {
        val code = (e.cause as? ApiException)?.statusCode
        throw if (code == CommonStatusCodes.NETWORK_ERROR || code == CommonStatusCodes.TIMEOUT) IOException("drive: away") else NotSetUp()
    } catch (_: TimeoutException) {
        throw IOException("drive: away")
    }

    private fun authorize(): AuthorizationResult = wait(client.authorize(AuthorizationRequest.builder().setRequestedScopes(scopes).build()))

    /** The question of Google to show the owner, or null when they already agreed. */
    fun question(): IntentSender? = authorize().let { r -> if (r.hasResolution()) r.pendingIntent!!.intentSender else null.also { token = r.accessToken } }

    /** What the owner answered. */
    fun agreed(answer: Intent?): Boolean = runCatching { client.getAuthorizationResultFromIntent(answer) }.getOrNull()?.accessToken?.also { token = it } != null

    /**
     * Nobody is there to answer a question, so whatever only the owner can solve is a reason of its own, and is told at once. It is not taken for a place that does not answer.
     * While the project at Google is only in testing, it comes to that every seven days.
     */
    private fun permission(): String = token ?: (try { authorize().let { if (it.hasResolution()) null else it.accessToken } } catch (_: NotSetUp) { null })?.also { token = it } ?: throw Place.Refused(Place.Why.STRANGER)

    /** The hour is over, or the owner took the permission back. Google keeps the old one until it is told. */
    private fun renew(old: String?): String {
        if (old != null) {
            runCatching { wait(client.clearToken(ClearTokenRequest.builder().setToken(old).build())) }
            token = null
        }
        return permission()
    }

    /** [before]: called before everything that is sent, and may refuse. */
    fun place(cancelled: () -> Boolean = { false }, before: () -> Unit = {}): DrivePlace {
        val permit = Permit(line(gate.door(Service.DRIVE, cancelled), { "" }, { _, _ -> }).ask, ::renew)
        return DrivePlace { before(); permit.send(it) }
    }

    /** Gives the permission back. The files stay, and the owner can delete them in Drive. False when it did not work, and then only the owner can, in their account. */
    fun leave(): Boolean = try {
        val now = authorize()
        if (!now.hasResolution()) wait(client.revokeAccess(RevokeAccessRequest.builder().setAccount(now.toGoogleSignInAccount()!!.account!!).setScopes(scopes).build()))
        true
    } catch (_: Exception) {
        false
    } finally {
        token = null
    }

    companion object {
        const val HERE = true
    }
}
