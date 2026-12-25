package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import app.hed.text.Service
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

/** A folder of its own in the owner's Dropbox. [Dropbox] makes the sign-in. */
internal object DropboxKind : Kind {
    override val name = Dropbox.KIND
    override val secrets = listOf(DropboxSign.REFRESH)
    /** Another account is another place, and the same one stays the same when the owner agrees again. */
    override fun same(settings: Map<String, String>) = settings[DropboxSign.ACCOUNT].orEmpty()
    override fun to(settings: Map<String, String>) = Service.DROPBOX.takeIf { same(settings).isNotEmpty() }
    override fun open(id: String, settings: Map<String, String>, line: Line): Place = DropboxPlace(id, BuildConfig.DROPBOX, line)
}

/**
 * Files in the only folder that this app sees in a Dropbox. Every file goes with the fingerprint that Dropbox counts, so it refuses what changed on the way,
 * and what it says is there now is compared once more here.
 */
internal class DropboxPlace(override val id: String, key: String, line: Line) : Place {
    private val sign = DropboxSign(key, line.ask)
    private val permit = Permit(line.ask) { sign.renew(line.secret(DropboxSign.REFRESH)) }

    private fun ask(url: String, headers: Map<String, String>, body: ByteArray? = null): Reply = permit.send(Ask("POST", url, headers, body)).also { if (it.code != 200) throw it.no() }

    private fun call(what: String, about: JSONObject) = JSONObject(String(ask("$API/$what", mapOf("Content-Type" to "application/json"), about.toString().toByteArray()).body))

    /** What is in one folder, page after page. Nothing when there is no such folder. */
    private fun all(path: String, sort: String): List<JSONObject> {
        val all = ArrayList<JSONObject>()
        var page = try { call("list_folder", JSONObject().put("path", path).put("limit", 2000)) } catch (_: Vault.Damaged) { return all }
        while (true) {
            page.getJSONArray("entries").let { a -> for (i in 0 until a.length()) all += a.getJSONObject(i) }
            if (!page.getBoolean("has_more")) return all.filter { it.getString(".tag") == sort }
            page = call("list_folder/continue", JSONObject().put("cursor", page.getString("cursor")))
        }
    }

    override fun vaults(): List<String> = all("", "folder").map { it.getString("name") }.filter { it.matches(Vault.ID) }

    override fun list(vault: String): Map<String, Long> = all("/$vault", "file").associate { it.getString("name") to it.getLong("size") }

    override fun put(vault: String, name: String, data: ByteArray): String {
        val print = count(data)
        val about = JSONObject().put("path", "/$vault/$name").put("mode", "overwrite").put("mute", true).put("content_hash", print) // mute: no message to the owner about every file
        val said = JSONObject(String(ask("$CONTENT/upload", mapOf(ABOUT to about.toString(), "Content-Type" to "application/octet-stream"), data).body))
        if (said.optString("content_hash") != print) {
            remove(vault, name)
            throw Place.Refused(Place.Why.BROKEN)
        }
        return Vault.sha(data)
    }

    override fun get(vault: String, name: String): ByteArray {
        val r = ask("$CONTENT/download", mapOf(ABOUT to JSONObject().put("path", "/$vault/$name").toString()))
        // What changed only on the way here is asked for again, and is not taken for a damaged file.
        val print = r.headers["dropbox-api-result"]?.let { JSONObject(it).optString("content_hash") }.orEmpty()
        if (print.isNotEmpty() && print != count(r.body)) throw Place.Refused(Place.Why.BROKEN)
        return r.body
    }

    /** Dropbox knows a file only by a fingerprint of its own sort, so the file comes back to be compared. */
    override fun sha(vault: String, name: String): String? = try { Vault.sha(get(vault, name)) } catch (_: Vault.Damaged) { null }

    override fun remove(vault: String, name: String) {
        try { call("delete_v2", JSONObject().put("path", "/$vault/$name")) } catch (_: Vault.Damaged) { }
    }

    /** The end of what it says changes from time to time, so it is looked at word by word. */
    private fun Reply.no(): IOException {
        if (code == 401 || code == 403) return Place.Refused(Place.Why.STRANGER)
        if (code != 409) return refusal()
        val said = runCatching { JSONObject(String(body)).getString("error_summary").split('/', '.') }.getOrDefault(emptyList())
        return when {
            "not_found" in said -> Vault.Damaged()
            said.any { it.endsWith("insufficient_space") } -> Place.Refused(Place.Why.FULL)
            "too_many_write_operations" in said || "upload_traffic_limit_reached" in said -> Place.Refused(Place.Why.LATER)
            "payload_too_large" in said -> Place.Refused(Place.Why.TOO_LARGE)
            else -> Place.Refused(Place.Why.BROKEN)
        }
    }

    companion object {
        private const val API = "https://api.dropboxapi.com/2/files"
        private const val CONTENT = "https://content.dropboxapi.com/2/files"
        private const val ABOUT = "Dropbox-API-Arg"
        private const val BLOCK = 4 shl 20

        /** The fingerprint that Dropbox counts: of the fingerprints of every four megabytes, one after the other. */
        fun count(data: ByteArray): String {
            val all = MessageDigest.getInstance("SHA-256")
            val block = MessageDigest.getInstance("SHA-256")
            for (at in data.indices step BLOCK) {
                block.update(data, at, minOf(BLOCK, data.size - at))
                all.update(block.digest())
            }
            return Vault.hex(all.digest())
        }
    }
}
