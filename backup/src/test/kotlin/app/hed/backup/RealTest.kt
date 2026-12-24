package app.hed.backup

import app.hed.audio.RecordingDir
import app.hed.audio.UserMeta
import app.hed.text.Ask
import app.hed.text.Reply
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

/** What has to be true with a real server, whatever it speaks: rclone over TLS, through the real door. The names of the folders have everything that an address does not like. */
abstract class RealTest(private val kind: Kind, private val speaks: String) {
    @get:Rule val tmp = TemporaryFolder(System.getProperty("hed.rclone.files")?.let(::File))
    protected val odd = "גיבוי שלי/100% #1 a+b & c;d=e ~x'(y)[z] é"
    protected val disk: File by lazy { tmp.newFolder("disk") }
    private val key = Vault.newKey()
    private val vault = Vault.of(key)
    private val phone by lazy { tmp.newFolder("phone") }
    private val memory by lazy { tmp.newFolder("memory") }

    protected abstract val signs: Map<String, String>
    protected abstract val server: Array<String>
    protected abstract fun settings(port: Int): Map<String, String>
    /** Where the files of a backup are on the disk of the server. */
    protected abstract val folder: File

    protected fun serve() = Rclone(speaks, disk, tmp.root, *server)
    protected fun place(server: Rclone, port: Int = server.port, sign: Map<String, String> = signs, more: Map<String, String> = emptyMap(), still: Long = 20_000, cancelled: () -> Boolean = { false }, on: (Ask, (Ask) -> Reply) -> Reply = { a, go -> go(a) }): Place {
        val s = settings(port) + (PRINT to server.print) + more
        val go = door(kind.to(s)!!, still, cancelled)
        return kind.open("real", s, line({ on(it, go) }, sign::getValue) { _, _ -> })
    }

    private fun backup(root: File = phone, mem: File = memory, part: Int = 20_000) = Backup(root, mem, vault, "a1", part = part, wait = {})
    private fun record(id: String, size: Int, seed: Long = 1) {
        val d = RecordingDir(File(phone, id).apply { mkdirs() })
        val sound = ByteArray(size).also { Random(seed).nextBytes(it) }
        File(d.dir, "audio.m4a").writeBytes(sound)
        d.peaks.writeBytes(byteArrayOf(1, 2, 3))
        d.done.writeText(JSONObject().put("v", 1).put("profile", "note").put("startedAt", 5L).put("zone", "UTC").put("rate", 48000).put("channels", 1).put("container", "M4A").put("bitrate", 1).put("input", "MIC")
            .put("file", "audio.m4a").put("frames", 9).put("sha256", Vault.sha(sound)).put("bytes", size).put("recovered", false).put("markers", JSONArray()).toString())
        d.user.writeText(UserMeta(title = "פגישה $id").toJson().toString())
    }

    /** Brings everything back to a new phone, and compares it with this one. */
    private fun back(place: Place, made: Int) {
        val root = tmp.newFolder()
        val r = backup(root, tmp.newFolder()).restore(place) { o, _, sound ->
            val id = o.getString("id")
            assertArrayEquals(File(phone, "$id/audio.m4a").readBytes(), ByteArrayOutputStream().also(sound).toByteArray())
            assertEquals("פגישה $id", o.getJSONObject("user").getString("title"))
            true
        }
        assertEquals(listOf(made, 0, 0), listOf(r.made, r.damaged, r.unfinished))
        assertEquals(1, r.settings!!.getInt("a"))
    }
    private fun run(place: Place, look: Backup.Look = Backup.Look.NOTHING, part: Int = 20_000, erased: Set<String> = emptySet(), cancelled: () -> Boolean = { false }) = backup(part = part).run(place, JSONObject().put("a", 1), erased, look, cancelled)
    private fun files() = File(folder, vault.id).listFiles().orEmpty().associate { it.name to it.readBytes() }
    /** Only whole files, and nothing that was left over. */
    private fun whole() {
        val l = backup().ledger("real")
        assertEquals(l.names + Backup.HOLDER, files().keys)
        files().forEach { (n, b) -> if (n != Backup.HOLDER) assertEquals(n, l[n]!!.sha, Vault.sha(b)) }
    }
    private fun why(what: () -> Unit) = try { what(); null } catch (e: Place.Refused) { e.why }

    @Test fun `it keeps the contract`() = serve().use { s -> contract { place(s) } }

    @Test fun `everything goes there and comes back`() = serve().use { s ->
        record("20260101-100000", 70_000); record("20260102-100000", 1, 2); record("20260103-100000", 20_000, 3)
        assertEquals(listOf(3, 0), run(place(s)).run { listOf(sent, damaged) })
        whole()
        back(place(s), 3)
        assertEquals(listOf(vault.id), place(s).vaults())
        assertEquals(true, Backup.closed(place(s), vault.id, place(s).list(vault.id).keys))
        assertEquals("nothing goes twice", 0, run(place(s), Backup.Look.SOME).sent)

        // Something happened to its disk.
        val sound = File(folder, vault.id).listFiles()!!.filter { "-p0" in it.name }.sortedBy { it.name }
        sound[0].delete()
        sound[1].writeBytes(sound[1].readBytes().also { it[9]++ })
        assertEquals("what is gone is seen every day", 1, run(place(s), Backup.Look.SOME).repaired)
        assertEquals("and what is damaged when the owner asks", 1, run(place(s), Backup.Look.ALL).repaired)
        whole()
        run(place(s), erased = setOf("20260103-100000").also { File(phone, "20260103-100000").deleteRecursively() })
        assertTrue(files().keys.none { it.startsWith(vault.mark("recording 20260103-100000", 24)) })
        back(place(s), 2)
    }

    @Test fun `eight megabytes in one piece`() = serve().use { s ->
        val b = ByteArray(Backup.PART).also { Random(1).nextBytes(it) }
        assertEquals(Vault.sha(b), place(s).put(vault.id, "about", b))
        assertArrayEquals(b, place(s).get(vault.id, "about"))
    }

    @Test fun `a connection that is cut again and again in the middle of a file`() = serve().use { s ->
        Wire(s.port).use { w ->
            record("20260101-100000", 1_500_000); record("20260102-100000", 800_000, 2)
            w.every = 450_000
            assertEquals(2, run(place(s, w.port), part = 200_000).sent)
            assertTrue("${w.cuts}", w.cuts >= 5)
            whole()
            w.every = Long.MAX_VALUE
            back(place(s, w.port), 2)
        }
    }

    @Test fun `a connection that does not come back is continued the next day`() = serve().use { s ->
        Wire(s.port).use { w ->
            record("20260101-100000", 1_500_000)
            var puts = 0
            val p = place(s, w.port, still = 2_000) { a, go -> if (a.method == "PUT" && ++puts == 5) thread { Thread.sleep(5); w.down = true }; go(a) }
            try { run(p, part = 200_000); fail() } catch (_: Backup.Lost) { }
            val arrived = backup().ledger("real").names
            assertTrue("$arrived", arrived.size in 2..5)
            w.down = false
            var again = 0
            run(place(s, w.port) { a, go -> if (a.method == "PUT" && a.body!!.size > 100_000) again++; go(a) }, part = 200_000)
            assertEquals("only what was missing", 8 - arrived.count { "-p0" in it }, again)
            whole()
            back(place(s, w.port), 1)
        }
    }

    @Test fun `a byte that changed on the way is noticed, and the file is sent again`() = serve().use { s ->
        record("20260101-100000", 70_000)
        var there = 0
        var back = 0
        val p = place(s) { a, go ->
            val spoil = a.method == "PUT" && a.body!!.size > 5000 && there++ % 2 == 0
            val r = go(if (spoil) Ask(a.method, a.url, a.headers, a.body!!.clone().also { it[777]++ }) else a)
            if (a.method == "GET" && r.body.size > 5000 && back++ % 3 == 0) Reply(r.code, r.body.clone().also { it[55]++ }, r.headers) else r
        }
        assertEquals(1, run(p).sent)
        assertTrue("$there $back", there > 8 && back > 4)
        whole()
        back(place(s), 1)
    }

    @Test(timeout = 60_000) fun `it can be stopped while a file is on its way`() = serve().use { s ->
        Wire(s.port).use { w ->
            record("20260101-100000", 3_000_000)
            w.stuck = 1_500_000
            var stop = 0L
            val end = { stop != 0L && System.nanoTime() > stop }
            val p = place(s, w.port, cancelled = end) { a, go -> if (a.method == "PUT" && a.body!!.size > 1_000_000) stop = System.nanoTime() + 1_000_000_000; go(a) }
            try { run(p, part = 2_000_000, cancelled = end); fail() } catch (_: CancellationException) { }
            assertTrue("${(System.nanoTime() - stop) / 1_000_000}", System.nanoTime() - stop < 3_000_000_000)
            assertTrue(backup().ledger("real").names.none { "-p0" in it })
            w.stuck = Long.MAX_VALUE
            run(place(s, w.port), part = 2_000_000)
            whole()
        }
    }

    @Test fun `who may not come in is told so`() = serve().use { s ->
        for (n in signs.keys) {
            val p = place(s, sign = signs + (n to "wrong"))
            assertEquals(n, Place.Why.SIGN_IN, probe(p, vault.id))
            assertEquals(n, Place.Why.SIGN_IN, why { run(p) })
        }
        assertEquals("another certificate", Place.Why.UNTRUSTED, probe(place(s, more = mapOf(PRINT to "ab".repeat(32))), vault.id))
        assertNull(probe(place(s), vault.id))
        assertTrue("nothing stays there", files().isEmpty())
    }

    @Test fun `it says nothing about itself, whatever goes wrong`() = serve().use { s ->
        val said = StringBuilder()
        for (p in listOf(place(s, sign = signs.mapValues { "not-this" }), place(s, more = mapOf(PRINT to "ab".repeat(32))))) try { p.list(vault.id) } catch (e: Exception) { said.append(e.stackTraceToString()) }
        for (n in signs.values + listOf("example", "גיבוי", "not-this", "dana", vault.id)) assertFalse(n, n in said)
    }
}

class RealDavTest : RealTest(Dav, "webdav") {
    override val signs = mapOf(Dav.PASSWORD to "סיסמה: test-only é")
    override val server = arrayOf("--user", "dana", "--pass", signs.getValue(Dav.PASSWORD))
    override fun settings(port: Int): Map<String, String> {
        File(disk, "שיתוף a+b & c").mkdir()
        return mapOf(ADDRESS to "nas.example:$port/שיתוף a+b & c", Dav.USER to "dana", WITHIN to odd)
    }
    override val folder get() = File(disk, "שיתוף a+b & c/$odd")

    @Test fun `an address that leads to nothing is not an empty backup`() = serve().use { s ->
        for (a in listOf("nas.example:${s.port}/not there", "nas.example:${s.port}/not/there")) {
            val p = place(s, more = mapOf(ADDRESS to a))
            for (v in listOf(null, "ab".repeat(16))) assertEquals(Place.Why.MOVED, probe(p, v))
        }
        assertEquals(emptyList<String>(), disk.list()!!.filter { "not" in it })
    }

    @Test fun `another user is refused`() = serve().use { s -> assertEquals(Place.Why.SIGN_IN, probe(place(s, more = mapOf(Dav.USER to "דנה")), null)) }
}

class RealS3Test : RealTest(S3, "s3") {
    override val signs = mapOf(S3.KEY_ID to "TESTONLY1", S3.KEY to "test+only/key")
    override val server = arrayOf("--auth-key", signs.values.joinToString(","))
    override fun settings(port: Int): Map<String, String> {
        File(disk, "my.bucket").mkdir()
        File(disk, "bucket2").mkdir()
        return mapOf(ADDRESS to "https://s3.example:$port", S3.BUCKET to "my.bucket", WITHIN to odd)
    }
    override val folder get() = File(disk, "my.bucket/$odd")

    @Test fun `a list of thousands comes in pages`() = serve().use { s ->
        val v = "ab".repeat(16)
        place(s).put(v, "about", byteArrayOf(1))
        val names = (0 until 2345).map { "${"%024x".format(it)}-p00000-${"%016x".format(it)}" }
        names.forEachIndexed { i, n -> File(folder, "$v/$n").writeBytes(ByteArray(i % 7)) }
        var pages = 0
        val all = place(s) { a, go -> if ("list-type" in a.url) pages++; go(a) }.list(v)
        assertEquals(3, pages)
        assertEquals(names.toSet() + "about", all.keys)
        names.forEachIndexed { i, n -> assertEquals((i % 7).toLong(), all[n]) }
    }

    @Test fun `the bucket can be in the name of the server`() = Rclone("s3", disk, tmp.root, *server, "--force-path-style=false").use { s ->
        var host = ""
        contract { place(s, more = mapOf(S3.BUCKET to "bucket2", S3.STYLE to S3.HOST)) { a, go -> host = a.url.substringAfter("://").substringBefore('/'); go(a) } }
        assertEquals("bucket2.s3.example:${s.port}", host)
    }

    @Test fun `a bucket that is not there is not made`() = serve().use { s ->
        assertEquals(Place.Why.NO_FOLDER, probe(place(s, more = mapOf(S3.BUCKET to "nothing-here")), "ab".repeat(16)))
        assertFalse(File(disk, "nothing-here").exists())
    }

    @Test fun `a clock that is wrong has its own reason`() = serve().use { s ->
        val set = settings(s.port) + (PRINT to s.print)
        for (off in listOf(-86_400_000L, 86_400_000L)) {
            val p = S3Place("x", S3.to(set)!!.base, listOf("Hed"), "us-east-1", line(door(S3.to(set)!!), signs::getValue) { _, _ -> }) { System.currentTimeMillis() + off }
            assertEquals(Place.Why.CLOCK, probe(p, null))
        }
    }
}
