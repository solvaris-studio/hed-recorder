package app.hed.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Google Drive, in a folder that only this app made. [Drive] makes one, once the owner agreed.
 * [call] is the gate, which allows Drive and no other address, and adds the permission the owner gave.
 */
class DrivePlace(private val call: (method: String, url: String, headers: Map<String, String>, body: ByteArray?) -> Answer) : Place {
    class Answer(val code: Int, val body: ByteArray, val headers: Map<String, String> = emptyMap())

    override val id = "drive"

    private class There(val id: String, val size: Long, val sha: String?, val at: String)

    private var root: String? = null
    private val folders = HashMap<String, String>()
    private val files = HashMap<String, HashMap<String, There>>()

    private fun ask(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): Answer {
        val a = call(method, url, headers, body)
        if (a.code in 200..299) return a
        val said = String(a.body)
        throw when {
            a.code == 404 -> Vault.Damaged()
            a.code == 401 -> Place.Refused(Place.Why.STRANGER)
            a.code == 403 && "storageQuotaExceeded" in said -> Place.Refused(Place.Why.FULL)
            a.code == 403 && "ateLimitExceeded" !in said -> Place.Refused(Place.Why.STRANGER)
            else -> IOException("drive: ${a.code}")
        }
    }

    private fun json(method: String, url: String, body: JSONObject? = null) =
        JSONObject(String(ask(method, url, if (body == null) emptyMap() else mapOf("Content-Type" to "application/json; charset=UTF-8"), body?.toString()?.toByteArray()).body))

    private fun find(q: String): List<JSONObject> {
        val all = ArrayList<JSONObject>()
        var page: String? = null
        do {
            val o = json("GET", "$API/files?q=${encode("$q and trashed = false")}&spaces=drive&pageSize=1000&fields=${encode("nextPageToken,files(id,name,size,sha256Checksum,createdTime)")}" + (page?.let { "&pageToken=${encode(it)}" } ?: ""))
            o.getJSONArray("files").let { a -> for (i in 0 until a.length()) all += a.getJSONObject(i) }
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return all
    }

    private fun folder(name: String, parent: String?, make: Boolean): String? =
        find("name = '$name' and mimeType = '$FOLDER' and '${parent ?: "root"}' in parents").minByOrNull { it.optString("createdTime") }?.getString("id")
            ?: if (make) json("POST", "$API/files?fields=id", JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", JSONArray(listOf(parent ?: "root")))).getString("id") else null

    private fun root(make: Boolean) = root ?: folder(NAME, null, make)?.also { root = it }
    private fun vault(vault: String, make: Boolean) = folders[vault] ?: root(make)?.let { folder(vault, it, make) }?.also { folders[vault] = it }

    override fun vaults(): List<String> = root(false)?.let { r -> find("mimeType = '$FOLDER' and '$r' in parents").map { it.getString("name") }.filter { it.matches(Vault.ID) }.distinct() }.orEmpty()

    override fun list(vault: String): Map<String, Long> {
        val here = HashMap<String, There>()
        vault(vault, false)?.let { f ->
            // Drive allows two files with one name. The newest is the one that counts.
            find("'$f' in parents").forEach { o ->
                val t = There(o.getString("id"), o.optString("size", "0").toLong(), o.optString("sha256Checksum").ifEmpty { null }, o.optString("createdTime"))
                if ((here[o.getString("name")]?.at ?: "") <= t.at) here[o.getString("name")] = t
            }
        }
        files[vault] = here
        return here.mapValues { it.value.size }
    }

    private fun known(vault: String): HashMap<String, There> {
        if (vault !in files) list(vault)
        return files.getValue(vault)
    }

    override fun put(vault: String, name: String, data: ByteArray): String {
        val here = known(vault)
        val about = JSONObject().put("name", name).put("parents", JSONArray(listOf(vault(vault, true)))).toString().toByteArray()
        val to = ask("POST", "$UPLOAD/files?uploadType=resumable&fields=${encode("id,size,sha256Checksum,createdTime")}",
            mapOf("Content-Type" to "application/json; charset=UTF-8", "X-Upload-Content-Type" to "application/octet-stream", "X-Upload-Content-Length" to data.size.toString()), about)
            .headers.entries.firstOrNull { it.key.equals("location", true) }?.value ?: throw IOException("drive: no address")
        val o = JSONObject(String(ask("PUT", to, mapOf("Content-Type" to "application/octet-stream"), data).body))
        val t = There(o.getString("id"), o.optString("size", "0").toLong(), o.optString("sha256Checksum"), o.optString("createdTime"))
        if (t.sha != Vault.sha(data)) {
            ask("DELETE", "$API/files/${t.id}")
            throw IOException("drive: differs")
        }
        here.put(name, t)?.let { old -> try { ask("DELETE", "$API/files/${old.id}") } catch (_: Vault.Damaged) { } }
        return t.sha
    }

    override fun get(vault: String, name: String): ByteArray = ask("GET", "$API/files/${(known(vault)[name] ?: throw Vault.Damaged()).id}?alt=media").body

    override fun sha(vault: String, name: String): String? = known(vault)[name]?.let { try { json("GET", "$API/files/${it.id}?fields=sha256Checksum").getString("sha256Checksum") } catch (_: Vault.Damaged) { null } }

    override fun remove(vault: String, name: String) {
        known(vault).remove(name)?.let { try { ask("DELETE", "$API/files/${it.id}") } catch (_: Vault.Damaged) { } }
    }

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        const val NAME = "Hed"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER = "application/vnd.google-apps.folder"
    }
}
