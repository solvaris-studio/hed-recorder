package app.hed.backup

import app.hed.audio.RecordingDir
import app.hed.audio.UserMeta
import app.hed.text.Ask
import app.hed.text.Reply
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLDecoder

/** Answers like the parts of Dropbox that are used, by its documentation of December 2026. Lists come in short pages. The key of the app is not a real one. */
private class FakeDropbox {
    val files = java.util.TreeMap<String, ByteArray>()
    private val permits = mutableSetOf<String>()
    val lasting = mutableSetOf<String>()
    /** The code on the page of Dropbox, and what the app promised when it opened that page. */
    val codes = HashMap<String, String>()
    private val cursors = HashMap<String, List<JSONObject>>()
    private var next = 0
    var room = Int.MAX_VALUE
    /** Says instead of the next answers. */
    val say = ArrayDeque<Reply>()
    /** Counts another fingerprint than the one of what arrived. */
    var spoil = false

    fun hoursPass() = permits.clear()
    fun json(code: Int, o: JSONObject) = Reply(code, o.toString().toByteArray(), mapOf("Content-Type" to "application/json"))
    fun no(summary: String, code: Int = 409) = json(code, JSONObject().put("error_summary", summary).put("error", JSONObject().put(".tag", summary.substringBefore('/'))))
    private fun form(a: Ask) = String(a.body!!).split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    private fun tell(path: String, data: ByteArray) = JSONObject().put(".tag", "file").put("name", path.substringAfterLast('/')).put("path_lower", path).put("size", data.size).put("content_hash", DropboxPlace.count(data))

    fun answer(a: Ask): Reply {
        if (a.method != "POST") return Reply(405, ByteArray(0))
        if (a.url == "/oauth2/token") return token(form(a))
        if (a.headers["authorization"]?.removePrefix("Bearer ") !in permits) return no("expired_access_token/..", 401)
        say.removeFirstOrNull()?.let { return it }
        val about = a.headers["dropbox-api-arg"]?.let(::JSONObject) ?: if (a.body!!.isEmpty()) JSONObject() else JSONObject(String(a.body!!))
        val path = about.optString("path")
        return when (a.url) {
            "/2/auth/token/revoke" -> { permits.clear(); lasting.clear(); Reply(200, ByteArray(0)) }
            "/2/files/upload" -> {
                val data = a.body!!
                if (a.headers["content-type"] != "application/octet-stream") return Reply(400, "Bad HTTP \"Content-Type\" header".toByteArray())
                if (about.getString("content_hash") != DropboxPlace.count(data)) return no("content_hash_mismatch/...")
                if (files.values.sumOf { it.size } + data.size > room) return no("path/insufficient_space/..")
                files[path] = data
                json(200, tell(path, data).also { if (spoil) it.put("content_hash", "0".repeat(64)) })
            }
            "/2/files/download" -> files[path]?.let { Reply(200, it, mapOf("Dropbox-API-Result" to tell(path, it).toString())) } ?: no("path/not_found/..")
            "/2/files/delete_v2" -> if (files.remove(path) != null) json(200, JSONObject()) else no("path_lookup/not_found/...")
            "/2/files/list_folder" -> {
                val here = files.keys.filter { it.startsWith("$path/") }
                val folders = here.map { it.removePrefix("$path/") }.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { JSONObject().put(".tag", "folder").put("name", it) }
                if (here.isEmpty() && path.isNotEmpty()) no("path/not_found/.") else page(folders + here.filter { '/' !in it.removePrefix("$path/") }.map { tell(it, files.getValue(it)) })
            }
            "/2/files/list_folder/continue" -> page(cursors.getValue(about.getString("cursor")))
            else -> Reply(404, ByteArray(0))
        }
    }

    private fun page(rest: List<JSONObject>) = "c${next++}".let { c ->
        cursors[c] = rest.drop(7)
        json(200, JSONObject().put("entries", JSONArray(rest.take(7))).put("cursor", c).put("has_more", rest.size > 7))
    }

    private fun token(f: Map<String, String>): Reply {
        fun no(what: String) = json(400, JSONObject().put("error", what).put("error_description", "x"))
        if (f["client_id"] != KEY) return no("invalid_client_id: Invalid client_id")
        val o = JSONObject().put("access_token", "sl.${next++}".also { permits += it }).put("token_type", "bearer").put("expires_in", 14400)
        return when (f["grant_type"]) {
            // A code is good once, and only with the number that its page was opened with.
            "authorization_code" -> if (codes.remove(f["code"]) != DropboxSign.challenge(f.getValue("code_verifier"))) no("invalid_grant") else
                json(200, o.put("refresh_token", "r${next++}".also { lasting += it }).put("scope", "files.metadata.read").put("uid", "1").put("account_id", "dbid:AAH4f99T0taONIb-OurWxbNQ6ywGRopQngc"))
            "refresh_token" -> if (f["refresh_token"] in lasting) json(200, o) else no("invalid_grant")
            else -> no("unsupported_grant_type")
        }
    }

    companion object { const val KEY = "notarealkey0000" }
}

class DropboxTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fake = FakeDropbox()
    private val server = Local(fake::answer)
    private val sign = DropboxSign(FakeDropbox.KEY, server.ask)
    private val v = "ab".repeat(16)
    private val code = "vB3nUq5sX0AAAAAAAAAAKz7-pQ_w1Yb8cJ2dLmN4oRs"

    @After fun stop() = server.close()

    private fun query(url: String) = URI(url).rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    /** What the owner does in the browser. */
    private fun agree(page: String): String = code.also { fake.codes[it] = query(page).getValue("code_challenge") }
    private fun signedIn(): DropboxSign.Agreed = DropboxSign.proof().let { sign.agreed(agree(sign.page(it)), it) }
    private val settings = mapOf(DropboxSign.ACCOUNT to "a")
    private fun place(refresh: String) = DropboxPlace("dropbox-1", FakeDropbox.KEY, Line(server.ask, { mapOf(DropboxSign.REFRESH to refresh).getValue(it) }))
    private fun no(what: () -> Unit): Place.Refused = try { what(); throw AssertionError("it should say no") } catch (e: Place.Refused) { e }
    private fun urls() = server.got.map { it.url }

    // The sign-in

    @Test fun `the page asks for the folder of the app only, and for no address to return to`() {
        val proof = DropboxSign.proof()
        assertTrue(proof, proof.matches(Regex("[A-Za-z0-9._~-]{43,128}")))
        assertNotEquals(proof, DropboxSign.proof())
        val page = sign.page(proof)
        assertTrue(page.startsWith("https://www.dropbox.com/oauth2/authorize?"))
        assertEquals(
            mapOf("client_id" to FakeDropbox.KEY, "response_type" to "code", "code_challenge" to DropboxSign.challenge(proof), "code_challenge_method" to "S256", "token_access_type" to "offline",
                "scope" to "files.metadata.read files.content.read files.content.write"),
            query(page),
        )
        assertFalse("what proves it stays here", proof in page)
        assertEquals("the example of RFC 7636", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", DropboxSign.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun `a code becomes a permission once, and only for whoever opened the page`() {
        val proof = DropboxSign.proof()
        agree(sign.page(proof))
        assertEquals("another page was opened since", Place.Why.SIGN_IN, no { sign.agreed(code, DropboxSign.proof()) }.why)
        agree(sign.page(proof))
        val a = sign.agreed(code, proof)
        assertEquals(fake.lasting.single(), a.refresh)
        assertTrue("who it is is not kept", a.account.matches(Regex("[0-9a-f]{64}")))
        assertEquals("it was used", Place.Why.SIGN_IN, no { sign.agreed(code, proof) }.why)
        assertEquals("no secret of the app is sent", emptyList<Ask>(), server.got.filter { "secret" in String(it.body!!) || "authorization" in it.headers })
        assertEquals("the key in this build is wrong", Place.Why.STRANGER, no { DropboxSign("other", server.ask).agreed(code, proof) }.why)
        assertEquals(a.account, signedIn().account)
    }

    @Test fun `what was pasted is looked at before it is sent`() {
        assertEquals(code, Dropbox.code("  $code\n"))
        assertEquals("marks that come along from a page in Hebrew", code, Dropbox.code("\u200f\u2068$code\u2069"))
        assertEquals(code, Dropbox.code(code.chunked(20).joinToString("\n")))
        for (bad in listOf("", "abc", "https://www.dropbox.com/1/oauth2/authorize_submit", "קוד ההתחברות שלי הוא ארוך", "$code&client_id=x", "{$code}", "a".repeat(1001))) assertNull(bad, Dropbox.code(bad))
        val key = Vault.newKey()
        for (k in listOf(key, Vault.shown(key), key.lowercase())) assertNull("the key of the backup never leaves", Dropbox.code(k))
    }

    @Test fun `the same account is the same place, and without one there is none`() {
        assertNull(DropboxKind.to(emptyMap()))
        assertEquals("a", DropboxKind.same(settings))
        assertEquals("Dropbox", (DropboxKind.to(settings) as app.hed.text.Service).title)
        assertEquals("without a key it is not offered", BuildConfig.DROPBOX.isNotEmpty(), KINDS.any { it.name == Dropbox.KIND })
    }

    @Test fun `giving the permission back ends it`() {
        val a = signedIn()
        val p = place(a.refresh)
        p.put(v, "a", byteArrayOf(1))
        sign.leave(a.refresh)
        assertEquals("/2/auth/token/revoke", urls().last())
        assertEquals(emptySet<String>(), fake.lasting)
        assertEquals(Place.Why.STRANGER, no { p.vaults() }.why)
        assertEquals("what is there stays", 1, fake.files.size)
        sign.leave(a.refresh) // the owner did it before, on the page of their account
    }

    // The place

    @Test fun `it keeps the contract`() = signedIn().let { a -> contract { place(a.refresh) } }

    @Test fun `the fingerprint is the one that Dropbox counts`() {
        fun raw(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b)
        val block = 4 * 1024 * 1024
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", DropboxPlace.count(ByteArray(0)))
        assertEquals(Vault.sha(raw(byteArrayOf(5))), DropboxPlace.count(byteArrayOf(5)))
        val b = ByteArray(2 * block + 3) { (it * 31 shr 7).toByte() }
        assertEquals(Vault.sha(raw(b.copyOfRange(0, block)) + raw(b.copyOfRange(block, 2 * block)) + raw(b.copyOfRange(2 * block, b.size))), DropboxPlace.count(b))
        assertEquals(Vault.sha(raw(b.copyOf(block))), DropboxPlace.count(b.copyOf(block)))
    }

    @Test fun `what arrives damaged does not stay`() {
        val p = place(signedIn().refresh)
        p.put(v, "a", byteArrayOf(1))
        fake.say += fake.no("content_hash_mismatch/...")
        assertEquals(Place.Why.BROKEN, no { p.put(v, "a", byteArrayOf(2)) }.why)
        assertArrayEquals("it was refused there, so the one before stays", byteArrayOf(1), p.get(v, "a"))
        fake.spoil = true
        assertEquals(Place.Why.BROKEN, no { p.put(v, "b", byteArrayOf(2)) }.why)
        assertEquals(setOf("a"), p.list(v).keys)
        fake.say += Reply(200, byteArrayOf(7), mapOf("Dropbox-API-Result" to JSONObject().put("content_hash", DropboxPlace.count(byteArrayOf(1))).toString()))
        assertEquals("what changed on the way back is asked for again", Place.Why.BROKEN, no { p.get(v, "a") }.why)
    }

    @Test fun `a list of many pages is whole or nothing`() {
        val p = place(signedIn().refresh)
        repeat(20) { p.put(v, "n-$it", ByteArray(it + 1)) }
        repeat(9) { p.put("%032x".format(it), "about", byteArrayOf(1)) }
        fake.files["/a file of the owner"] = byteArrayOf(1)
        fake.files["/photos/x"] = byteArrayOf(1)
        server.got.clear()
        assertEquals((0 until 20).associate { "n-$it" to it + 1L }, p.list(v))
        assertEquals(listOf("/2/files/list_folder") + List(2) { "/2/files/list_folder/continue" }, urls())
        assertEquals((0 until 9).map { "%032x".format(it) }.toSet() + v, p.vaults().toSet())
        for (stop in listOf(fake.no("reset/.."), Reply(500, ByteArray(0)))) {
            var n = 0
            val broken = DropboxPlace("x", FakeDropbox.KEY, Line({ a -> if (a.url.endsWith("continue") && ++n == 2) stop else server.ask(a) }, { fake.lasting.single() }))
            assertEquals(Place.Why.BROKEN, no { broken.list(v) }.why)
        }
    }

    @Test fun `a permission that ran out is renewed once, and one that was taken back is told`() {
        val a = signedIn()
        val p = place(a.refresh)
        p.put(v, "a", byteArrayOf(1))
        fake.hoursPass()
        server.got.clear()
        assertArrayEquals(byteArrayOf(1), p.get(v, "a"))
        assertArrayEquals(byteArrayOf(1), p.get(v, "a"))
        assertEquals(listOf("/2/files/download", "/oauth2/token", "/2/files/download", "/2/files/download"), urls())
        server.got.clear()
        repeat(2) { fake.say += fake.no("missing_scope/..", 401) }
        assertEquals(Place.Why.STRANGER, no { p.get(v, "a") }.why)
        assertEquals("it does not ask for ever", 3, server.got.size)
        fake.hoursPass()
        fake.lasting.clear()
        server.got.clear()
        assertEquals(Place.Why.STRANGER, no { p.get(v, "a") }.why)
        assertEquals(listOf("/2/files/download", "/oauth2/token"), urls())
        assertFalse(Place.Why.STRANGER.passes)
    }

    @Test fun `what Dropbox says is understood`() {
        val p = place(signedIn().refresh)
        fun said(r: Reply) = no { fake.say += r; p.put(v, "a", byteArrayOf(1)) }
        fun why(summary: String) = said(fake.no(summary)).why
        assertEquals(Place.Why.FULL, why("path/insufficient_space/..."))
        assertEquals(Place.Why.LATER, why("path/too_many_write_operations/"))
        assertEquals(Place.Why.LATER, why("path/upload_traffic_limit_reached/."))
        assertEquals(Place.Why.TOO_LARGE, why("payload_too_large/.."))
        assertEquals(Place.Why.BROKEN, why("path/no_write_permission/.."))
        assertEquals(Place.Why.BROKEN, said(Reply(409, "no json".toByteArray())).why)
        val busy = said(Reply(429, fake.no("too_many_requests/..").body, mapOf("Retry-After" to "300")))
        assertEquals(Place.Why.LATER to 300_000L, busy.why to busy.after)
        assertEquals(Place.Why.STRANGER, said(fake.no("no_permission/..", 403)).why)
        assertEquals(Place.Why.BROKEN, said(Reply(500, ByteArray(0))).why)
        assertEquals("nothing of these arrived", emptyMap<String, ByteArray>(), fake.files)
    }

    // A whole backup

    private val key = Vault.newKey()
    private val phone by lazy { tmp.newFolder("phone") }
    private val memory by lazy { tmp.newFolder("memory") }
    private fun engine(root: File = phone, memory: File = this.memory) = Backup(root, memory, Vault.of(key), "a1", part = 1000, wait = {})
    private fun Backup.go(to: Place) = run(to, JSONObject().put("a", 1), emptySet(), Backup.Look.ALL)

    private fun record(id: String, size: Int) {
        val d = RecordingDir(File(phone, id).apply { mkdirs() })
        val sound = ByteArray(size) { (it * size shr 3).toByte() }
        File(d.dir, "audio.m4a").writeBytes(sound)
        d.peaks.writeBytes(byteArrayOf(1, 2))
        d.user.writeText(UserMeta(title = "פגישה $id").toJson().toString())
        d.done.writeText(JSONObject().put("v", 1).put("profile", "note").put("startedAt", 5L).put("zone", "UTC").put("rate", 48000).put("channels", 1).put("container", "M4A").put("bitrate", 1).put("input", "MIC")
            .put("file", "audio.m4a").put("frames", 9).put("sha256", Vault.sha(sound)).put("bytes", size).put("recovered", false).put("markers", JSONArray()).toString())
    }

    @Test fun `everything goes there and comes back, also after the storage was full`() {
        val ids = listOf("20260101-100000" to 9500, "20260102-100000" to 3500, "20260103-100000" to 1).onEach { (id, size) -> record(id, size) }.map { it.first }
        val a = signedIn()
        fake.room = 6000
        assertEquals(Place.Why.FULL, no { engine().go(place(a.refresh)) }.why)
        val sent = fake.files.size
        assertTrue("$sent", sent > 2)
        fake.room = Int.MAX_VALUE
        fake.hoursPass()
        server.got.clear()
        assertEquals(3, engine().go(place(a.refresh)).recordings)
        val names = server.got.filter { it.url.endsWith("/upload") }.map { JSONObject(it.headers.getValue("dropbox-api-arg")).getString("path") }
        assertEquals("what arrived before is not sent again", names.distinct(), names)
        assertTrue(names.size < fake.files.size)
        assertFalse("nothing there can be read", fake.files.any { (n, b) -> ids.any { it in n } || "פגישה" in String(b) })

        // One is lost there and one is spoiled. The next check finds both.
        val parts = fake.files.keys.filter { "-p0" in it }
        fake.files.remove(parts[0])
        fake.files.getValue(parts[1]).let { it[5]++ }
        engine().go(place(a.refresh))

        val there = tmp.newFolder()
        // Another phone agreed for itself.
        val r = engine(there, tmp.newFolder()).restore(place(signedIn().refresh)) { o, _, sound ->
            File(there, o.getString("id")).writeBytes(ByteArrayOutputStream().also(sound).toByteArray())
            o.getJSONObject("user").getString("title") == "פגישה ${o.getString("id")}"
        }
        assertEquals(listOf(3, 0, 1), listOf(r.made, r.damaged, r.settings!!.getInt("a")))
        ids.forEach { assertArrayEquals(File(phone, "$it/audio.m4a").readBytes(), File(there, it).readBytes()) }
    }
}
