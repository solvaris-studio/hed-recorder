package app.hed.backup

import app.hed.text.Gate
import org.json.JSONObject

/** The computer at home. It counts the fingerprint from its own disk, after the file was written. */
class HomePlace(private val gate: Gate) : Place {
    /** Another computer is another place, and knows nothing of what the one before it has. */
    override val id by lazy { "home-" + gate.home?.print.orEmpty().take(12) }

    private fun <T> ask(what: () -> T): T = try {
        what()
    } catch (e: Gate.Stranger) {
        throw Place.Refused(Place.Why.STRANGER)
    } catch (e: Gate.Refused) {
        throw when (e.code) {
            507 -> Place.Refused(Place.Why.FULL)
            503 -> Place.Refused(Place.Why.NO_FOLDER)
            else -> e
        }
    }

    override fun vaults(): List<String> = JSONObject(String(ask { gate.shelf("GET", "") })).getJSONArray("vaults").let { a -> (0 until a.length()).map(a::getString) }

    override fun list(vault: String): Map<String, Long> = JSONObject(String(ask { gate.shelf("GET", "/$vault") })).getJSONObject("files").let { o -> o.keys().asSequence().associateWith(o::getLong) }

    override fun put(vault: String, name: String, data: ByteArray): String = JSONObject(String(ask { gate.shelf("PUT", "/$vault/$name", data, Vault.sha(data)) })).getString("sha")

    override fun get(vault: String, name: String): ByteArray = try {
        ask { gate.shelf("GET", "/$vault/$name") }
    } catch (e: Gate.Refused) {
        throw if (e.code == 404) Vault.Damaged() else e
    }

    override fun sha(vault: String, name: String): String? = try {
        JSONObject(String(ask { gate.shelf("GET", "/$vault/$name?sha") })).getString("sha")
    } catch (e: Gate.Refused) {
        if (e.code == 404) null else throw e
    }

    override fun remove(vault: String, name: String) {
        ask { gate.shelf("DELETE", "/$vault/$name") }
    }
}
