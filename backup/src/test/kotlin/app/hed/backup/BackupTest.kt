package app.hed.backup

import app.hed.audio.Keys
import app.hed.audio.RecordingDir
import app.hed.audio.UserMeta
import org.json.JSONArray
import org.json.JSONObject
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
import java.io.IOException
import java.util.Random

/** Keeps everything in memory, and breaks when it is told to. */
class Shelf(override val id: String = "shelf") : Place {
    val all = HashMap<String, HashMap<String, ByteArray>>()
    var calls = 0
    var puts = 0
    /** Before the answer (the file may already be there), by the number of the call. */
    var breaks: (Int) -> Boolean = { false }
    private fun <T> call(what: () -> T): T {
        val n = ++calls
        if (breaks(n) && n % 2 == 0) throw IOException("before")
        return what().also { if (breaks(n)) throw IOException("after") }
    }
    override fun vaults() = call { all.keys.toList() }
    override fun list(vault: String) = call { all[vault].orEmpty().mapValues { it.value.size.toLong() } }
    override fun put(vault: String, name: String, data: ByteArray) = call { puts++; all.getOrPut(vault) { HashMap() }[name] = data.clone(); Vault.sha(data) }
    override fun get(vault: String, name: String) = call { all[vault]?.get(name)?.clone() ?: throw Vault.Damaged() }
    override fun sha(vault: String, name: String) = call { all[vault]?.get(name)?.let(Vault::sha) }
    override fun remove(vault: String, name: String) { call { all[vault]?.remove(name) } }
}

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = Vault.newKey()
    private val vault = Vault.of(key)
    private val phone by lazy { tmp.newFolder("phone") }
    private val memory by lazy { tmp.newFolder("memory") }
    private val shelf = Shelf()
    private var tick = 1_700_000_000_000L

    private fun backup(root: File = phone, mem: File = memory, v: Vault = vault, voices: Boolean = false, locks: List<Vault> = emptyList()) = Backup(root, mem, v, voices, locks, part = 1000, wait = {})
    private fun Backup.go(look: Backup.Look = Backup.Look.NOTHING, erased: Set<String> = emptySet(), settings: JSONObject? = null) = run(shelf, settings, erased, look)

    private fun record(id: String, size: Int, seed: Long = 1): RecordingDir {
        val d = RecordingDir(File(phone, id).apply { mkdirs() })
        val sound = ByteArray(size).also { Random(seed).nextBytes(it) }
        File(d.dir, "audio.m4a").writeBytes(sound)
        d.peaks.writeBytes(byteArrayOf(1, 2, 3))
        d.done.writeText(JSONObject().put("v", 1).put("profile", "note").put("startedAt", 5L).put("zone", "UTC").put("rate", 48000).put("channels", 1).put("container", "M4A").put("bitrate", 1).put("input", "MIC")
            .put("file", "audio.m4a").put("frames", 9).put("sha256", Vault.sha(sound)).put("bytes", size).put("recovered", false).put("markers", JSONArray()).toString())
        title(d, "פגישה $id")
        return d
    }

    private fun title(d: RecordingDir, title: String, deleted: Long = 0) {
        d.user.writeText(UserMeta(title = title, tags = listOf("א"), deletedAt = deleted).toJson().toString())
        tick += 5000
        d.user.setLastModified(tick)
    }

    private fun bring(v: Vault = vault, root: File = tmp.newFolder(), locks: List<Vault> = emptyList()): Pair<Backup.Restored, File> = backup(root, tmp.newFolder(), v, locks = locks).restore(shelf) { o, peaks, sound ->
        val b = ByteArrayOutputStream().also(sound).toByteArray()
        if (Vault.sha(b) != o.getString("sha256")) return@restore false
        val d = RecordingDir(File(root, o.getString("id")).apply { mkdirs() })
        File(d.dir, "audio.m4a").writeBytes(b)
        d.peaks.writeBytes(peaks)
        d.user.writeText(o.getJSONObject("user").toString())
        d.done.writeText(o.toString())
        true
    } to root

    private fun same(id: String, there: File) {
        assertArrayEquals(File(phone, "$id/audio.m4a").readBytes(), File(there, "$id/audio.m4a").readBytes())
        assertEquals(RecordingDir(File(phone, id)).readUser(), RecordingDir(File(there, id)).readUser())
    }

    @Test fun `the settings are known before the first recording`() {
        record("20260101-100000", 3500); record("20260102-100000", 1000, 2)
        backup().go(settings = JSONObject().put("voices", JSONObject()))
        val order = mutableListOf<String>()
        backup(tmp.newFolder(), tmp.newFolder()).restore(shelf, first = { order += "settings ${it!!.has("voices")}" }) { _, _, _ -> order.add("recording") }
        assertEquals(listOf("settings true", "recording", "recording"), order)
    }

    @Test fun `everything comes back`() {
        record("20260101-100000", 3500); record("20260102-100000", 1000, 2); record("20260103-100000", 1, 3)
        val done = backup().go(settings = JSONObject().put("a", 1))
        assertEquals(Backup.Done(3, 3, 0, 0), done)
        assertEquals(0, backup().waiting(shelf))
        val (r, there) = bring()
        assertEquals(3, r.made)
        assertEquals(1, r.settings!!.getInt("a"))
        listOf("20260101-100000", "20260102-100000", "20260103-100000").forEach { same(it, there) }
    }

    @Test fun `a locked recording is closed also in a backup that everybody can read`() {
        val code = Vault.newKey()
        Keys.init(File(tmp.root, "lock-key"), { it }, { it })
        Keys.set(code)
        val locks = listOf(Vault.of(code))
        val open = Vault.newOpen()
        record("20260101-100000", 3500)
        val d = record("20260102-100000", 2500, 2)
        backup(v = open, locks = locks).go()
        val before = shelf.all.getValue(open.id).keys.toSet()
        val sound = File(d.dir, "audio.m4a").readBytes()
        d.shut()
        assertEquals(Backup.Done(2, 1, 0, 0), backup(v = open, locks = locks).go())
        // What was there while it was not locked is gone.
        val of = open.mark("recording 20260102-100000", 24)
        assertTrue(shelf.all.getValue(open.id).keys.none { it.startsWith(of) && it in before })
        shelf.all.getValue(open.id).filterKeys { it.startsWith(of) }.values.forEach { b -> assertTrue(java.util.Collections.indexOfSubList(b.toList(), sound.toList().subList(1000, 1040)) < 0); assertTrue(Vault.isClosed(b)) }
        val (without, _) = bring(open)
        assertEquals(listOf(1, 0, 1), listOf(without.made, without.damaged, without.closed))
        val (with, there) = bring(open, locks = listOf(Vault.of(Vault.newKey())) + locks)
        assertEquals(listOf(2, 0, 0), listOf(with.made, with.damaged, with.closed))
        assertArrayEquals(sound, File(there, "20260102-100000/audio.m4a").readBytes())
        assertTrue(RecordingDir(File(there, "20260102-100000")).readUser().locked)
        // In an encrypted backup it is like all the others.
        assertEquals(Backup.Done(2, 2, 0, 0), backup(mem = tmp.newFolder(), locks = locks).go())
        assertEquals(2, bring().first.made)
    }

    @Test fun `a file that is too large is not even fetched, and the others come back`() {
        record("20260101-100000", 3500)
        backup().go()
        shelf.all.getValue(vault.id)["ab".repeat(12) + "-d-" + "cd".repeat(12)] = ByteArray(Backup.MOST_FILE + 1)
        val calls = shelf.calls
        val r = bring().first
        assertEquals(1, r.made)
        assertEquals(1, r.damaged)
        assertEquals("the list, the description and the parts", 1 + shelf.all.getValue(vault.id).keys.count { it.startsWith(vault.mark("recording 20260101-100000", 24)) }, shelf.calls - calls)
        try { Backup.unzip(Backup.zip(ByteArray((64 shl 20) + 1))); fail() } catch (_: Vault.Damaged) { }
    }

    @Test fun `nothing can be read or guessed without the key`() {
        record("20260101-100000", 3500)
        backup().go(settings = JSONObject().put("names", "Dana"))
        val v = shelf.all.getValue(vault.id)
        val seen = v.entries.joinToString { it.key + String(it.value, Charsets.ISO_8859_1) }
        for (s in listOf("20260101", "sha256", "Dana", "audio.m4a", Vault.sha(File(phone, "20260101-100000/audio.m4a").readBytes()).take(16), key)) assertFalse(s, s in seen)
        assertEquals(0, bring(Vault.of(Vault.newKey())).first.made)
        v.filter { it.key != Backup.ABOUT }.forEach { (n, b) ->
            try { Vault.of(Vault.newKey()).open(n, b); fail() } catch (_: Vault.Damaged) { }
            try { vault.open("$n-", b); fail("another name") } catch (_: Vault.Damaged) { }
        }
    }

    @Test fun `ten breaks in the middle, and every file is what was sent`() {
        repeat(4) { record("2026010${it + 1}-100000", 9500, it.toLong()) }
        var broke = 0
        shelf.breaks = { n -> (n > 3 && n % 4 == 0 || n % 5 == 0).also { if (it) broke++ } }
        backup().go()
        assertTrue("$broke", broke >= 10)
        shelf.breaks = { false }
        val l = backup().ledger(shelf)
        assertEquals(shelf.all.getValue(vault.id).keys, l.names)
        l.names.forEach { assertEquals(l[it]!!.sha, Vault.sha(shelf.all.getValue(vault.id).getValue(it))) }
        val (r, there) = bring()
        assertEquals(4, r.made)
        repeat(4) { same("2026010${it + 1}-100000", there) }
    }

    @Test fun `a break that does not end is continued from the same place`() {
        record("20260101-100000", 20_000)
        shelf.breaks = { it > 9 }
        try { backup().go(); fail() } catch (_: Backup.Lost) { }
        val arrived = backup().ledger(shelf).names.size
        assertTrue("$arrived", arrived > 3)
        val before = shelf.puts
        assertEquals(1, backup().waiting(shelf))
        assertEquals(Backup.Restored(0, 0, 0, 1, null), run { shelf.breaks = { false }; bring().first })
        backup().go()
        assertEquals("20 parts, the description and the page about it, without what arrived", 22 - arrived, shelf.puts - before)
        assertEquals(1, bring().first.made)
    }

    @Test fun `a change sends only the description and removes the old one`() {
        val d = record("20260101-100000", 5000)
        backup().go()
        val puts = shelf.puts
        val size = shelf.all.getValue(vault.id).size
        title(d, "חדש")
        assertEquals(1, backup().waiting(shelf))
        backup().go()
        assertEquals(puts + 1, shelf.puts)
        assertEquals(size, shelf.all.getValue(vault.id).size)
        same("20260101-100000", bring().second)
        assertEquals(0, backup().go().sent)
    }

    @Test fun `damage there is found and repaired, and the phone is not touched`() {
        record("20260101-100000", 5000); record("20260102-100000", 5000, 2)
        backup().go()
        val before = phone.walk().filter { it.isFile }.associate { it.path to Vault.sha(it.readBytes()) }
        val v = shelf.all.getValue(vault.id)
        val hit = v.keys.filter { "-p" in it }.sorted()
        v[hit[0]]!![500] = (v[hit[0]]!![500] + 1).toByte()
        v.remove(hit[7])
        assertEquals(2, bring().first.damaged)
        val done = backup().go(Backup.Look.ALL)
        assertEquals(2, done.repaired)
        assertEquals(2, bring().first.made)
        assertEquals(before, phone.walk().filter { it.isFile }.associate { it.path to Vault.sha(it.readBytes()) })
    }

    @Test fun `a recording that is damaged here does not replace the good one there`() {
        val d = record("20260101-100000", 5000)
        val good = File(d.dir, "audio.m4a").readBytes()
        backup().go()
        File(d.dir, "audio.m4a").writeBytes(good.clone().also { it[7]++ })
        memory.deleteRecursively() // even when it remembers nothing
        title(d, "x")
        assertEquals(1, backup().go().damaged)
        val (r, there) = bring()
        assertEquals(1, r.made)
        assertArrayEquals(good, File(there, "20260101-100000/audio.m4a").readBytes())
    }

    @Test fun `only what the owner deleted is deleted there`() {
        record("20260101-100000", 5000); record("20260102-100000", 5000, 2)
        backup().go()
        phone.listFiles()!!.forEach { it.deleteRecursively() } // both are missing, one of them was deleted by the owner
        backup().go(Backup.Look.SOME, erased = setOf("20260101-100000"))
        val (r, there) = bring()
        assertEquals(1, r.made)
        assertTrue(File(there, "20260102-100000").exists())
        assertEquals(1, shelf.all.getValue(vault.id).keys.count { "-d-" in it })
    }

    @Test fun `trash stays trash and voices stay home`() {
        val d = record("20260101-100000", 10)
        title(d, "t", deleted = 77)
        File(d.dir, "voices.json").writeText("{\"voices\":{}}")
        backup().go()
        fun told() = shelf.all.getValue(vault.id).let { v -> v.keys.single { "-d-" in it }.let { JSONObject(String(Backup.unzip(vault.open(it, v.getValue(it))))) } }
        assertEquals(77L, told().getJSONObject("user").getLong("deletedAt"))
        assertFalse(told().has("voices"))
        backup(voices = true).run { ledger(shelf).again(); go() }
        assertTrue(told().has("voices"))
    }

    @Test fun `without encryption it still notices damage`() {
        record("20260101-100000", 5000)
        val open = Vault.newOpen()
        backup(v = open).go()
        assertEquals(1, bring(Vault.open(open.id)).first.made)
        val v = shelf.all.getValue(open.id)
        v.getValue(v.keys.first { "-p" in it })[99]++
        assertEquals(1, bring(Vault.open(open.id)).first.damaged)
    }

    @Test fun `the key is read the way people write it`() {
        assertEquals(key, Vault.read(Vault.shown(key).lowercase().replace("-", " ")))
        assertEquals(key, Vault.read(key.replace('0', 'O').replace('1', 'l')))
        assertNull(Vault.read(key.dropLast(1)))
        for (i in key.indices) assertNull("place $i", Vault.read(key.replaceRange(i, i + 1, if (key[i] == '7') "8" else "7")))
        assertNotEquals(Vault.newKey(), Vault.newKey())
        assertEquals(vault.id, Vault.of(key).id)
    }

    @Test fun `a torn line of the ledger costs one file`() {
        val f = File(memory, "l")
        Ledger(f).run { add("a", 1, "0".repeat(64)); add("b", 2, "1".repeat(64)); stamp("r", "s") }
        f.writeText(f.readText().dropLast(8))
        f.appendText("\n+ c 3 00")
        Ledger(f).add("d", 4, "2".repeat(64))
        assertEquals(setOf("a", "b", "d"), Ledger(f).names)
    }
}
