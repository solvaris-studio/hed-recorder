package app.hed.backup

import app.hed.text.Gate
import org.json.JSONObject
import java.io.IOException

/** The computer at home. It counts the fingerprint from its own disk, after the file was written. */
class HomePlace(private val gate: Gate, private val cancelled: () -> Boolean = { false }) : Place {
    /** Another computer is another place, and knows nothing of what the one before it has. */
    override val id by lazy { "home-" + gate.home?.print.orEmpty().take(12) }

    private fun ask(method: String, path: String, data: ByteArray? = null, sha: String? = null): ByteArray = try {
        gate.shelf(method, path, data, sha, cancelled)
    } catch (e: IOException) {
        throw homeSaid(e)
    }

    override fun vaults(): List<String> = JSONObject(String(ask("GET", ""))).getJSONArray("vaults").let { a -> (0 until a.length()).map(a::getString) }

    override fun list(vault: String): Map<String, Long> = JSONObject(String(ask("GET", "/$vault"))).getJSONObject("files").let { o -> o.keys().asSequence().associateWith(o::getLong) }

    override fun put(vault: String, name: String, data: ByteArray): String = JSONObject(String(ask("PUT", "/$vault/$name", data, Vault.sha(data)))).getString("sha")

    override fun get(vault: String, name: String): ByteArray = ask("GET", "/$vault/$name")

    override fun sha(vault: String, name: String): String? = try { JSONObject(String(ask("GET", "/$vault/$name?sha"))).getString("sha") } catch (_: Vault.Damaged) { null }

    override fun remove(vault: String, name: String) {
        ask("DELETE", "/$vault/$name")
    }

    override fun room(): Long? = gate.hello().backup.takeIf { it >= 0 }
}

/** What the computer answered, or that it did not. */
internal fun homeSaid(e: IOException): IOException = when (e) {
    is Gate.Stranger -> Place.Refused(Place.Why.STRANGER)
    is Gate.Refused -> when (e.code) {
        404 -> Vault.Damaged()
        507 -> Place.Refused(Place.Why.FULL)
        503 -> Place.Refused(Place.Why.NO_FOLDER)
        else -> Place.Refused(Place.Why.BROKEN) // its disk did not keep the file, for example
    }
    else -> refused(e)
}
