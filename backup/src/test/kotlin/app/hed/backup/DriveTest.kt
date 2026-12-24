package app.hed.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

/** Behaves like the parts of Drive that are used: names may repeat, lists come in pages, and an upload has an address of its own. */
private class FakeDrive {
    class F(val name: String, val parent: String, val mime: String?, var data: ByteArray, val at: Int)
    val files = LinkedHashMap<String, F>()
    var next = 0
    var fail: Pair<Int, String>? = null
    var spoil = false
    private val open = HashMap<String, JSONObject>()

    fun call(method: String, url: String, headers: Map<String, String>, body: ByteArray?): DrivePlace.Answer {
        fail?.let { return DrivePlace.Answer(it.first, it.second.toByteArray()) }
        val u = URI(url)
        val q = u.rawQuery?.split('&').orEmpty().associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        fun say(o: JSONObject) = DrivePlace.Answer(200, o.toString().toByteArray())
        fun tell(id: String) = files.getValue(id).let { JSONObject().put("id", id).put("name", it.name).put("size", it.data.size.toString()).put("sha256Checksum", Vault.sha(it.data)).put("createdTime", "%09d".format(it.at)) }
        val id = u.path.substringAfter("/files", "").trim('/')
        return when {
            method == "GET" && id.isEmpty() -> {
                val w = q.getValue("q")
                val found = files.filter { (_, f) ->
                    "'${f.parent}' in parents" in w && (Regex("name = '([^']*)'").find(w)?.groupValues?.get(1) ?: f.name) == f.name && ("mimeType" !in w || f.mime != null)
                }.keys.toList()
                val from = q["pageToken"]?.toInt() ?: 0
                say(JSONObject().put("files", JSONArray(found.drop(from).take(2).map(::tell))).also { if (found.size > from + 2) it.put("nextPageToken", "${from + 2}") })
            }
            method == "POST" && "uploadType" in q -> "u${next++}".let { s -> open[s] = JSONObject(String(body!!)); DrivePlace.Answer(200, ByteArray(0), mapOf("Location" to "https://www.googleapis.com/upload/drive/v3/files?upload_id=$s")) }
            method == "PUT" -> open.remove(q.getValue("upload_id"))!!.let { o -> add(o, body!!.clone().also { if (spoil) it[0]++ }) }.let { say(tell(it)) }
            method == "POST" -> say(tell(add(JSONObject(String(body!!)), ByteArray(0))))
            id !in files -> DrivePlace.Answer(404, ByteArray(0))
            method == "DELETE" -> { files.remove(id); DrivePlace.Answer(204, ByteArray(0)) }
            q["alt"] == "media" -> DrivePlace.Answer(200, files.getValue(id).data)
            else -> say(tell(id))
        }
    }
    private fun add(o: JSONObject, data: ByteArray): String = "f${next++}".also { files[it] = F(o.getString("name"), o.getJSONArray("parents").getString(0), o.optString("mimeType").ifEmpty { null }, data, next) }
}

class DriveTest {
    private val fake = FakeDrive()
    private fun drive() = DrivePlace(fake::call)
    private val v = "ab".repeat(16)

    @Test fun `there and back`() {
        assertEquals(emptyList<String>(), drive().vaults())
        assertEquals(emptyMap<String, Long>(), drive().list(v))
        val d = drive()
        repeat(5) { assertEquals(Vault.sha(byteArrayOf(it.toByte(), 1)), d.put(v, "n-$it", byteArrayOf(it.toByte(), 1))) }
        assertEquals(listOf(v), drive().vaults())
        assertEquals((0..4).associate { "n-$it" to 2L }, drive().list(v))
        assertArrayEquals(byteArrayOf(3, 1), drive().get(v, "n-3"))
        drive().put(v, "n-3", byteArrayOf(9))
        assertEquals(5, drive().list(v).size)
        assertEquals("the old one is gone", 7, fake.files.size)
        assertArrayEquals(byteArrayOf(9), drive().get(v, "n-3"))
        drive().remove(v, "n-3")
        assertNull(drive().sha(v, "n-3"))
        assertEquals(Vault.sha(byteArrayOf(2, 1)), drive().sha(v, "n-2"))
    }

    @Test fun `what arrives damaged does not stay`() {
        val d = drive()
        d.put(v, "a", byteArrayOf(1))
        fake.spoil = true
        try { d.put(v, "a", byteArrayOf(2)); fail() } catch (e: java.io.IOException) { assertTrue("differs" in e.message!!) }
        assertArrayEquals(byteArrayOf(1), drive().get(v, "a"))
        assertEquals(1, drive().list(v).size)
    }

    @Test fun `what Drive says is understood`() {
        fun why(code: Int, said: String) = try { fake.fail = code to said; drive().vaults(); null } catch (e: Place.Refused) { e.why }
        assertEquals(Place.Why.FULL, why(403, "{\"reason\":\"storageQuotaExceeded\"}"))
        assertEquals(Place.Why.STRANGER, why(401, ""))
        for (again in listOf(403 to "userRateLimitExceeded", 403 to "rateLimitExceeded", 500 to "", 429 to "")) try { fake.fail = again; drive().vaults(); fail() } catch (e: Place.Refused) { fail("$again") } catch (_: java.io.IOException) { }
    }
}
