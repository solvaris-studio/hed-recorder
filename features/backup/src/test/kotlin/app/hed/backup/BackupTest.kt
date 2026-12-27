package app.hed.backup

import app.hed.audio.Away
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

    private fun backup(root: File = phone, mem: File = memory, v: Vault = vault, voices: Boolean = false, locks: List<Vault> = emptyList(), me: String = "a1") = Backup(root, mem, v, me, voices, locks, part = 1000, wait = {})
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

    @Test fun `of two settings files the newest comes back, also next to one without a time`() {
        fun there() = shelf.all.getValue(vault.id)
        fun kept() = there().filterKeys { it.startsWith("settings-") }.toMap()
        fun restored() = backup(tmp.newFolder(), tmp.newFolder()).restore(shelf) { _, _, _ -> true }.settings!!
        backup().go(settings = JSONObject().put("a", 1))
        val first = kept()
        Thread.sleep(5)
        backup().go(settings = JSONObject().put("a", 2))
        there().putAll(first) // as after a run that stopped before the old one was removed
        assertEquals(2, kept().size)
        assertEquals(2, restored().getInt("a"))
        assertFalse(restored().has("at"))
        first.keys.forEach { there().remove(it) }
        val old = "settings-" + "0".repeat(24)
        there()[old] = vault.seal(old, Backup.zip(JSONObject().put("a", 0).toString().toByteArray()))
        assertEquals(2, restored().getInt("a"))
    }

    @Test fun `everything comes back`() {
        record("20260101-100000", 3500); record("20260102-100000", 1000, 2); record("20260103-100000", 1, 3)
        val done = backup().go(settings = JSONObject().put("a", 1))
        assertEquals(Backup.Done(3, 3, 0, 0, looked = true), done)
        assertEquals(0, backup().waiting(shelf.id))
        val (r, there) = bring()
        assertEquals(3, r.made)
        assertEquals(1, r.settings!!.getInt("a"))
        listOf("20260101-100000", "20260102-100000", "20260103-100000").forEach { same(it, there) }
    }

    @Test fun `listening to a recording does not make it wait for the next backup`() {
        val d = record("20260101-100000", 1500)
        backup().go()
        d.writePosition(12_345)
        assertEquals(0, backup().waiting(shelf.id))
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
        assertEquals(Backup.Done(2, 2, 0, 0, looked = true), backup(mem = tmp.newFolder(), locks = locks).go())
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
        val l = backup().ledger(shelf.id)
        assertEquals(shelf.all.getValue(vault.id).keys - Backup.HOLDER, l.names)
        l.names.forEach { assertEquals(l[it]!!.sha, Vault.sha(shelf.all.getValue(vault.id).getValue(it))) }
        val (r, there) = bring()
        assertEquals(4, r.made)
        repeat(4) { same("2026010${it + 1}-100000", there) }
    }

    @Test fun `a break that does not end is continued from the same place`() {
        record("20260101-100000", 20_000)
        shelf.breaks = { it > 9 }
        try { backup().go(); fail() } catch (_: Backup.Lost) { }
        val arrived = backup().ledger(shelf.id).names.size
        assertTrue("$arrived", arrived > 3)
        val before = shelf.puts
        assertEquals(1, backup().waiting(shelf.id))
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
        assertEquals(1, backup().waiting(shelf.id))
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
        backup(voices = true).run { ledger(shelf.id).again(); go() }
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

    @Test fun `an error of the place is not a damaged recording`() {
        record("20260101-100000", 3500)
        val strange = object : Place by shelf { override fun put(vault: String, name: String, data: ByteArray): String = if ("-p" in name) throw IllegalStateException("Failed to touch") else shelf.put(vault, name, data) }
        try { fail("${backup().run(strange, null, emptySet(), Backup.Look.NOTHING)}") } catch (_: Place.Refused) { }
        val gone = object : Place by shelf { override fun put(vault: String, name: String, data: ByteArray): String = if ("-p" in name) throw Vault.Damaged() else shelf.put(vault, name, data) }
        try { fail("${backup().run(gone, null, emptySet(), Backup.Look.NOTHING)}") } catch (_: Place.Refused) { }
    }

    @Test fun `a size that the place does not say is not a file that is gone`() {
        record("20260101-100000", 3500)
        backup().go()
        val silent = object : Place by shelf { override fun list(vault: String) = shelf.list(vault).mapValues { -1L } }
        val puts = shelf.puts
        assertEquals(0, backup().run(silent, null, emptySet(), Backup.Look.SOME).repaired)
        assertEquals(puts, shelf.puts)
    }

    @Test fun `a place that has to send whole files is asked for them only when the owner wants it`() {
        record("20260101-100000", 3500)
        backup().go()
        val v = shelf.all.getValue(vault.id)
        v.getValue(v.keys.first { "-p" in it })[500]++
        var read = 0
        val heavy = object : Place by shelf { override val heavy = true; override fun sha(vault: String, name: String) = shelf.sha(vault, name).also { read++ } }
        fun repaired(look: Backup.Look) = backup().run(heavy, null, emptySet(), look).repaired
        assertEquals(listOf(0, 0), listOf(repaired(Backup.Look.SOME), read))
        assertEquals(1, repaired(Backup.Look.ALL))
        v.remove(v.keys.first { "-p" in it })
        assertEquals("what is gone is still seen", 1, repaired(Backup.Look.SOME))
    }

    @Test fun `what was removed there is never remembered as being there`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        title(d, "new")
        // It is removed, and the answer does not arrive.
        val cut = object : Place by shelf { override fun remove(vault: String, name: String) { shelf.remove(vault, name); throw Place.Refused(Place.Why.FULL) } }
        try { backup().run(cut, null, emptySet(), Backup.Look.NOTHING); fail() } catch (_: Place.Refused) { }
        assertTrue(shelf.all.getValue(vault.id).keys.containsAll(backup().ledger(shelf.id).names))
    }

    @Test fun `a place that is busy for a while gets everything in the end, and one that is not is left at once`() {
        record("20260101-100000", 3500)
        var busy = 3
        val later = object : Place by shelf { override fun put(vault: String, name: String, data: ByteArray): String = if ("-p" in name && busy-- > 0) throw Place.Refused(Place.Why.LATER) else shelf.put(vault, name, data) }
        assertEquals(1, backup().run(later, null, emptySet(), Backup.Look.NOTHING).sent)
        record("20260102-100000", 3500, 2)
        var asked = 0
        val wrong = object : Place by shelf { override fun get(vault: String, name: String): ByteArray { asked++; throw Place.Refused(Place.Why.SIGN_IN) } }
        try { backup().run(wrong, null, emptySet(), Backup.Look.NOTHING); fail() } catch (e: Place.Refused) { assertEquals(Place.Why.SIGN_IN, e.why) }
        assertEquals(1, asked)
    }

    @Test(timeout = 20_000) fun `what is stuck can be stopped, and does not last for ever`() {
        record("20260101-100000", 3500)
        val stuck = object : Place by shelf { override fun put(vault: String, name: String, data: ByteArray): String { Thread.sleep(60_000); return "" } }
        val from = System.nanoTime()
        try { backup().run(stuck, null, emptySet(), Backup.Look.NOTHING, { System.nanoTime() - from > 500_000_000 }); fail() } catch (_: java.util.concurrent.CancellationException) { }
        try { Backup(phone, memory, vault, "a1", part = 1000, limit = 300, wait = {}).run(stuck, null, emptySet(), Backup.Look.NOTHING); fail() } catch (_: Backup.Lost) { }
    }

    @Test fun `a phone that cannot write down what it sent does not blame the recording`() {
        record("20260101-100000", 3500)
        try { backup().run(shelf, null, emptySet(), Backup.Look.NOTHING, note = { _, _ -> throw IOException("no room") }); fail() } catch (_: Ledger.Unwritten) { }
        assertTrue("nothing left before it was written down", shelf.all.getValue(vault.id).keys.none { "-p" in it || "-d-" in it })
    }

    @Test fun `two phones do not clean up after each other`() {
        val both = record("20260101-100000", 3500)
        record("20260102-100000", 2500, 2)
        backup().go(settings = JSONObject().put("a", 1))
        val before = shelf.all.getValue(vault.id).toMap()
        // The new phone brought everything back, and then the owner changed one and deleted the other there.
        val memory2 = tmp.newFolder()
        val phone2 = tmp.newFolder()
        fun second() = backup(phone2, memory2, me = "b2")
        second().restore(shelf) { o, _, sound -> sound(ByteArrayOutputStream()); File(phone, o.getString("id")).copyRecursively(File(phone2, o.getString("id"))) }
        RecordingDir(File(phone2, both.id)).user.writeText(UserMeta(title = "on the new one").toJson().toString())
        File(phone2, "20260102-100000").deleteRecursively()
        val done = second().run(shelf, JSONObject().put("a", 2), setOf("20260102-100000"), Backup.Look.SOME)
        assertTrue(done.held)
        assertEquals("what it has is added", 1, done.sent)
        assertTrue("and nothing is gone", before.all { (n, b) -> b.contentEquals(shelf.all.getValue(vault.id)[n]) })
        assertEquals(1, shelf.all.getValue(vault.id).keys.count { it.startsWith("${Backup.SETTINGS}-") })
        // The first one goes on as it was.
        assertFalse(backup().go(Backup.Look.SOME).held)
        // The owner decides that the new one goes on.
        assertFalse(second().run(shelf, JSONObject().put("a", 2), setOf("20260102-100000"), Backup.Look.SOME, take = true).held)
        val (r, there) = bring()
        assertEquals(listOf(1, 0), listOf(r.made, r.damaged))
        assertEquals("on the new one", RecordingDir(File(there, both.id)).readUser().title)
        assertEquals(2, r.settings!!.getInt("a"))
        assertTrue(backup().go().held)
    }

    @Test fun `a phone that only adds never sends again what the other one changed or deleted`() {
        val both = record("20260101-100000", 3500)
        record("20260102-100000", 2500, 2)
        backup().go()
        val memory2 = tmp.newFolder()
        val phone2 = tmp.newFolder()
        fun second() = backup(phone2, memory2, me = "b2")
        second().restore(shelf) { o, _, sound -> sound(ByteArrayOutputStream()); File(phone, o.getString("id")).copyRecursively(File(phone2, o.getString("id"))) }
        fun there() = shelf.all.getValue(vault.id).keys.toSet()
        fun told(title: String) {
            val (r, folder) = bring()
            assertEquals(listOf(1, 0), listOf(r.made, r.damaged))
            assertEquals(title, RecordingDir(File(folder, both.id)).readUser().title)
        }
        // The first one changes one recording and deletes the other for good.
        title(both, "changed on the first")
        File(phone, "20260102-100000").deleteRecursively()
        backup().go(erased = setOf("20260102-100000"))
        var before = there()
        for (look in Backup.Look.entries) assertTrue(second().run(shelf, null, emptySet(), look).held)
        assertEquals("nothing comes back and nothing old is added", before, there())
        told("changed on the first")
        // The second one takes over, and now the first one is the one that only adds. What the second one still had, it would keep there, so it is deleted there too.
        File(phone2, "20260102-100000").deleteRecursively()
        second().run(shelf, null, setOf("20260102-100000"), Backup.Look.SOME, take = true)
        title(RecordingDir(File(phone2, both.id)), "changed on the second")
        second().run(shelf, null, setOf("20260102-100000"), Backup.Look.SOME)
        before = there()
        for (look in Backup.Look.entries) assertTrue(backup().go(look).held)
        assertEquals(before, there())
        told("changed on the second")
    }

    @Test fun `a backup from before is taken by the phone that sent it, and not by one that only read it`() {
        record("20260101-100000", 3500)
        backup().go()
        val v = shelf.all.getValue(vault.id)
        v.remove(Backup.HOLDER) // the app before this one did not write it
        val memory2 = tmp.newFolder()
        backup(tmp.newFolder(), memory2, me = "b2").restore(shelf) { _, _, _ -> true }
        assertTrue(backup(phone, memory2, me = "b2").go().held)
        assertTrue("one that knows nothing about it", backup(phone, tmp.newFolder(), me = "c3").go().held)
        assertFalse(Backup.HOLDER in v)
        assertFalse(backup().go().held)
        assertEquals("a1", String(vault.open(Backup.HOLDER, v.getValue(Backup.HOLDER))))
        assertFalse("nobody there can tell which phone it is", "a1" in String(v.getValue(Backup.HOLDER), Charsets.ISO_8859_1))
    }

    @Test fun `whether a key is needed is never guessed`() {
        record("20260101-100000", 3500)
        fun told(v: Vault) = Backup.closed(shelf, v.id, shelf.all.getValue(v.id).keys)
        val open = Vault.newOpen()
        for ((v, closed) in listOf(vault to true, open to false)) {
            backup(mem = tmp.newFolder(), v = v).go(settings = JSONObject().put("a", 1))
            val files = shelf.all.getValue(v.id)
            assertEquals(closed, told(v))
            files[Backup.ABOUT] = "{".toByteArray()
            assertEquals(closed, told(v))
            files.remove(Backup.ABOUT); files.remove(Backup.HOLDER)
            assertEquals(closed, told(v))
            files.keys.removeAll { it.startsWith(Backup.SETTINGS) }
        }
        assertEquals("a description that is open says so", false, told(open))
        assertNull("and one that is closed may be of a locked recording", told(vault))
        val away = object : Place by shelf { override fun get(vault: String, name: String): ByteArray = throw IOException("away") }
        try { Backup.closed(away, vault.id, setOf(Backup.ABOUT)); fail() } catch (_: IOException) { }
    }

    @Test fun `the ledger remembers what was about to be removed`() {
        val f = File(memory, "l")
        Ledger(f).run { add("a", 1, "0".repeat(64)); add("b", 1, "0".repeat(64)); leave("a"); leave("b"); drop("b"); borrow() }
        Ledger(f).run { assertEquals(emptySet<String>(), names); assertEquals(setOf("a"), leaving); assertTrue(borrowed); own() }
        assertFalse(Ledger(f).borrowed)
        Ledger(f).run { borrow(); repeat(2000) { stamp("r", "$it") } }
        // Only looking does not write it anew. Somebody else may be adding a line.
        val long = f.length()
        Ledger(f)
        assertEquals(long, f.length())
        Ledger(f).shorten()
        assertTrue(f.length() < 200)
        Ledger(f).run { assertEquals(setOf("a"), leaving); assertTrue(borrowed); assertEquals("1999", stamp("r")) }
    }

    @Test fun `a restore goes on when what it learns cannot be written down`() {
        record("20260101-100000", 3500); record("20260102-100000", 1000, 2)
        backup().go()
        val mem = tmp.newFolder()
        // The owner stops the backup while it brings back: the folder it writes in is gone.
        val r = backup(tmp.newFolder(), mem).restore(shelf) { _, _, sound -> mem.deleteRecursively(); sound(ByteArrayOutputStream()); true }
        assertEquals(listOf(2, 0), listOf(r.made, r.damaged))
    }

    // Recordings whose sound was removed from the phone to make room. What is in the place is then all there is of it.

    /** Its sound is removed the way the app does it: the place is told, and what it was is written down first. */
    private fun away(d: RecordingDir, places: List<String> = listOf(shelf.id), told: Boolean = true) {
        if (told) backup().keep(shelf, d.id)
        val info = d.readInfo()
        d.awayFile.writeText(Away(1, info.sha256, info.bytes, 1000, vault.id, places.map { it to "name" }).toJson().toString())
        assertTrue(File(d.dir, "audio.m4a").delete())
    }

    private fun there(v: Vault = vault) = shelf.all[v.id].orEmpty().keys.toSet()
    private fun parts() = shelf.all.getValue(vault.id).filterKeys { "-p" in it }.mapValues { Vault.sha(it.value) }
    private fun described() = there().filter { "-d-" in it }.toSet()
    private fun told(name: String) = JSONObject(String(Backup.unzip(vault.open(name, shelf.all.getValue(vault.id).getValue(name)))))

    @Test fun `sound that was removed from the phone is never sent, removed or called damaged`() {
        val d = record("20260101-100000", 3500); record("20260102-100000", 1000, 2)
        backup().go()
        away(d)
        val before = there()
        for (look in Backup.Look.entries) {
            backup().ledger(shelf.id).again()
            val puts = shelf.puts
            assertEquals(Backup.Done(2, 0, 0, 0, looked = look != Backup.Look.NOTHING), backup().go(look))
            assertEquals(puts, shelf.puts)
            assertEquals(before, there())
        }
        assertEquals(listOf(0, 0), listOf(backup().waiting(shelf.id), backup().absent(shelf.id)))
        assertEquals(2, backup().holds(shelf.id).size)
    }

    @Test fun `a change to a recording without sound sends only what is said about it, and the whole comes back`() {
        val d = record("20260101-100000", 3500)
        val sound = File(d.dir, "audio.m4a").readBytes()
        backup().go()
        away(d)
        val before = there()
        val old = described().single()
        val puts = shelf.puts
        title(d, "חדש")
        assertEquals(1, backup().waiting(shelf.id))
        assertEquals(Backup.Done(1, 1, 0, 0), backup().go())
        assertEquals(puts + 1, shelf.puts)
        assertNotEquals(old, described().single())
        assertEquals(before - old, there() - described())
        // A new phone gets the sound and the new title.
        val (r, folder) = bring()
        assertEquals(1, r.made)
        assertArrayEquals(sound, File(folder, "20260101-100000/audio.m4a").readBytes())
        assertEquals("חדש", RecordingDir(File(folder, d.id)).readUser().title)
    }

    @Test fun `neither a look at everything nor taking over touches the parts of sound that is not here`() {
        val d = record("20260101-100000", 3500)
        File(d.dir, "voices.json").writeText("{\"voices\":{}}")
        backup().go()
        away(d)
        val sound = parts()
        // The voices go along now, so what is said about it is another file.
        var puts = shelf.puts
        backup().ledger(shelf.id).again()
        assertEquals(Backup.Done(1, 1, 0, 0), backup(voices = true).go())
        assertEquals(puts + 1, shelf.puts)
        assertEquals(1, described().size)
        assertEquals(sound, parts())
        // This phone takes over.
        puts = shelf.puts
        assertEquals(Backup.Done(1, 0, 0, 0, looked = true), backup(voices = true).run(shelf, null, emptySet(), Backup.Look.ALL, take = true))
        assertEquals(puts, shelf.puts)
        assertEquals(sound, parts())
        // Another phone manages the backup: this one only adds.
        shelf.all.getValue(vault.id)[Backup.HOLDER] = vault.seal(Backup.HOLDER, "b2".toByteArray())
        val old = described().single()
        title(d, "while held")
        assertEquals(Backup.Done(1, 1, 0, 0, held = true, looked = true), backup(voices = true).go(Backup.Look.SOME))
        assertTrue(old in described())
        assertEquals(2, described().size)
        assertEquals(sound, parts())
    }

    @Test fun `a place that never had the sound gets nothing of a recording without it`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        title(d, "x")
        val other = Shelf("other")
        assertEquals(Backup.Done(1, 0, 0, 0, looked = true), backup().run(other, null, emptySet(), Backup.Look.SOME))
        assertTrue(other.all.getValue(vault.id).keys.none { "-p" in it || "-d-" in it })
        assertEquals(listOf(0, 1, 0), listOf(backup().waiting("other"), backup().absent("other"), backup().holds("other").size))
    }

    @Test fun `sound that is only there and is gone is told, and what is said about it stays as it was`() {
        for (spoil in listOf<(HashMap<String, ByteArray>, String) -> Unit>({ v, n -> v.remove(n) }, { v, n -> v[n] = v.getValue(n).copyOf(10) })) {
            shelf.all.clear()
            memory.deleteRecursively()
            phone.deleteRecursively()
            val d = record("20260101-100000", 3500)
            backup().go()
            away(d)
            val v = shelf.all.getValue(vault.id)
            spoil(v, v.keys.filter { "-p" in it }.sorted()[1])
            title(d, "changed")
            val said = described()
            val puts = shelf.puts
            assertEquals(Backup.Done(1, 0, 1, 0, gone = 1, looked = true), backup().go(Backup.Look.SOME))
            assertEquals("and again the next time", Backup.Done(1, 0, 0, 0, gone = 1, looked = true), backup().go(Backup.Look.SOME))
            // Also when nothing of it is remembered any more, and a truncated part is opened to see.
            memory.deleteRecursively()
            assertEquals(1, backup().go(Backup.Look.SOME).gone)
            assertEquals(said, described())
            assertTrue(shelf.puts <= puts + 1) // the page about the backup, when it was forgotten
            assertEquals(listOf(0, 1), listOf(backup().waiting(shelf.id), backup().absent(shelf.id)))
        }
    }

    @Test fun `what was forgotten about a place is learned again by opening the parts once`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        memory.deleteRecursively()
        val sound = parts()
        val before = there()
        var read = 0
        val counting = object : Place by shelf { override fun get(vault: String, name: String): ByteArray = shelf.get(vault, name).also { if ("-p" in name) read++ } }
        assertEquals(0, backup().run(counting, null, emptySet(), Backup.Look.NOTHING).gone)
        assertEquals(4, read)
        assertEquals(sound, parts())
        assertEquals(before, there())
        backup().run(counting, null, emptySet(), Backup.Look.SOME)
        assertEquals(4, read)
        assertEquals(1, backup().holds(shelf.id).size)
    }

    @Test fun `parts that were cut another way are kept, and are still described as they are`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        val sound = parts()
        title(d, "y")
        assertEquals(Backup.Done(1, 1, 0, 0), Backup(phone, memory, vault, "a1", part = 700, wait = {}).go())
        assertEquals(sound, parts())
        assertEquals(1000, told(described().single()).getInt("part"))
    }

    @Test fun `a new backup removes nothing from the old one and says nothing of sound that is not here`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        val old = there()
        val next = Vault.of(Vault.newKey())
        assertEquals(Backup.Done(1, 0, 0, 0, looked = true), backup(v = next).go(Backup.Look.SOME))
        assertTrue(there(next).none { "-p" in it || "-d-" in it })
        assertEquals(old, there())
        assertEquals(1, backup(v = next).absent(shelf.id))
    }

    @Test fun `with a mark that cannot be read nothing happens`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        d.awayFile.writeText("{")
        title(d, "x")
        val before = there()
        val puts = shelf.puts
        assertEquals(Backup.Done(1, 0, 0, 0, looked = true), backup().go(Backup.Look.SOME))
        assertEquals(puts, shelf.puts)
        assertEquals(before, there())
        assertEquals(0, backup().waiting(shelf.id))
    }

    @Test fun `erasing for good removes also the sound that is only there`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        val before = there()
        // As long as the folder is here, it was not erased.
        backup().go(Backup.Look.SOME, erased = setOf(d.id))
        assertEquals(before, there())
        d.dir.deleteRecursively()
        backup().go(Backup.Look.SOME, erased = setOf(d.id))
        assertTrue(there().none { it.startsWith(vault.mark("recording ${d.id}", 24)) })
    }

    @Test fun `bringing back fills in the sound and changes nothing else`() {
        val d = record("20260101-100000", 3500)
        val sound = File(d.dir, "audio.m4a").readBytes()
        backup().go()
        away(d)
        title(d, "here now")
        d.transcript.writeText("{\"mine\":1}")
        val filled = mutableListOf<String>()
        fun restore() = backup().restore(shelf, fill = { id, write ->
            filled += id
            File(phone, "$id/audio.m4a").writeBytes(ByteArrayOutputStream().also(write).toByteArray())
            true
        }) { _, _, _ -> throw AssertionError("nothing is made again") }
        val r = restore()
        assertEquals(listOf(1, 0, 0), listOf(r.made, r.here, r.damaged))
        assertArrayEquals(sound, File(d.dir, "audio.m4a").readBytes())
        assertEquals("here now", d.readUser().title)
        assertEquals("{\"mine\":1}", d.transcript.readText())
        assertEquals("with sound it is here, mark or not", listOf(0, 1), restore().let { listOf(it.made, it.here) })
        // Another recording of the same name is not filled with it.
        File(d.dir, "audio.m4a").delete()
        d.done.writeText(JSONObject(d.done.readText()).put("sha256", "0".repeat(64)).toString())
        assertEquals(1, restore().damaged)
        assertEquals(listOf(d.id), filled)
    }

    @Test fun `sound is proven only when all of it was read back and is the same`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        var removed = 0
        val watched = object : Place by shelf { override fun remove(vault: String, name: String) { removed++; shelf.remove(vault, name) } }
        fun why() = try { backup().prove(watched, d.id); null } catch (e: Backup.Unproven) { e.why }
        val puts = shelf.puts
        assertEquals(Backup.Proof(d.readInfo().sha256, 3500, 1000), backup().prove(watched, d.id))
        assertEquals(listOf(puts, 0), listOf(shelf.puts, removed))
        val v = shelf.all.getValue(vault.id)
        val part = v.keys.filter { "-p" in it }.sorted()[2]
        val good = v.getValue(part)
        v.remove(part)
        assertEquals(Backup.Why.DIFFERENT, why())
        v[part] = good.clone().also { it[100]++ }
        assertEquals(Backup.Why.DIFFERENT, why())
        v[part] = good
        val name = described().single()
        val said = v.remove(name)!!
        assertEquals(Backup.Why.CHANGED, why())
        v[name] = said
        assertNull(why())
        title(d, "changed since the last backup")
        assertEquals(Backup.Why.CHANGED, why())
        backup().go()
        assertNull(why())
        val holder = v.getValue(Backup.HOLDER)
        v[Backup.HOLDER] = vault.seal(Backup.HOLDER, "b2".toByteArray())
        assertEquals(Backup.Why.HELD, why())
        v.remove(Backup.HOLDER)
        assertEquals(Backup.Why.CHANGED, why())
        v[Backup.HOLDER] = holder
        val file = File(d.dir, "audio.m4a")
        val sound = file.readBytes()
        file.writeBytes(sound.clone().also { it[5]++ })
        assertEquals(Backup.Why.DAMAGED_HERE, why())
        file.writeBytes(sound)
        val away = object : Place by shelf { override fun get(vault: String, name: String): ByteArray = throw IOException("away") }
        try { backup().prove(away, d.id); fail() } catch (_: Backup.Lost) { }
        // What is written for a locked one is another thing, and its sound stays.
        d.user.writeText(UserMeta(locked = true).toJson().toString())
        assertEquals(Backup.Why.CHANGED, why())
    }

    @Test fun `a part that the place has is read for the sound, and a missing one says no`() {
        val d = record("20260101-100000", 3500)
        val sound = File(d.dir, "audio.m4a").readBytes()
        backup().go()
        away(d)
        val out = ByteArrayOutputStream()
        assertTrue(backup().sound(shelf, d.id, 1000, out))
        assertArrayEquals(sound, out.toByteArray())
        val v = shelf.all.getValue(vault.id)
        v.remove(v.keys.first { "-p" in it })
        assertFalse(backup().sound(shelf, d.id, 1000, ByteArrayOutputStream()))
    }

    @Test fun `sound that is removed while it is sent elsewhere is not called damaged`() {
        val d = record("20260101-100000", 3500)
        assertEquals(0, backup().run(shelf, null, emptySet(), Backup.Look.NOTHING, note = { _, _ -> away(d, told = false) }).damaged)
    }

    @Test fun `sound that is gone in one place does not stop the backup from being complete`() {
        var now = 1_800_000_000_000L
        val standing = Standing(Prefs()) { now }
        standing.finished("a", Backup.Done(1, 0, 0, 0, gone = 1, looked = true), looked = true, settings = true)
        assertEquals(listOf(now, 1L), listOf(standing.at("a"), standing.gone("a").toLong()))
        now += 1000
        standing.finished("a", Backup.Done(1, 0, 0, 0), looked = false, settings = true)
        assertEquals("without a look it is still known", listOf(now, 1L), listOf(standing.at("a"), standing.gone("a").toLong()))
        standing.finished("a", Backup.Done(1, 0, 0, 0, looked = true), looked = true, settings = true)
        assertEquals(0, standing.gone("a"))
        standing.finished("a", Backup.Done(1, 0, 0, 0, gone = 2), looked = false, settings = true)
        standing.forget("a")
        assertEquals(0, standing.gone("a"))
    }

    // What is asked before something is ended that sound which is not on the phone may depend on.
    @Test fun `whole sound counts for a place also when what is told about it changed since`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        title(d, "changed after it left")
        assertEquals(setOf(d.id), backup().sounds(shelf.id))
        assertEquals(emptySet<String>(), backup().holds(shelf.id))
        assertEquals(emptySet<String>(), backup().sounds("other"))
    }

    /** The same recordings on a second phone, which knows nothing about the place yet. */
    private fun second(): Pair<File, Backup> {
        val root = tmp.newFolder()
        phone.copyRecursively(root, overwrite = true)
        return root to backup(root, tmp.newFolder(), me = "b2")
    }

    @Test fun `a phone that goes on with the backup does not erase sound that another phone removed from itself`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        // The second one brought it back while the first one still had it.
        val (root, other) = second()
        away(d)
        other.run(shelf, null, emptySet(), Backup.Look.SOME, take = true)
        val sound = parts()
        File(root, d.id).deleteRecursively()
        assertEquals(setOf(d.id), other.run(shelf, null, setOf(d.id), Backup.Look.SOME).kept)
        assertEquals(sound, parts())
        assertEquals("and the next time", setOf(d.id), other.run(shelf, null, setOf(d.id), Backup.Look.NOTHING).kept)
        assertEquals(sound, parts())
        assertEquals(1, bring().first.made)
        // Only its owner says that it goes all the same.
        assertEquals(emptySet<String>(), other.run(shelf, null, setOf(d.id), Backup.Look.SOME, purge = setOf(d.id)).kept)
        assertTrue(there().none { it.startsWith(vault.mark("recording ${d.id}", 24)) })
    }

    @Test fun `what a phone says of its own removed sound does not keep it from erasing`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        away(d)
        d.dir.deleteRecursively()
        assertEquals(emptySet<String>(), backup().run(shelf, null, setOf(d.id), Backup.Look.SOME).kept)
        assertTrue(there().none { it.startsWith(vault.mark("recording ${d.id}", 24)) })
    }

    @Test fun `sound leaves only after the place was told, and not when another phone has taken over meanwhile`() {
        val d = record("20260101-100000", 3500)
        backup().go()
        val before = there()
        // A phone that is too full to write it down still tells the place: that is when room is made.
        backup().keep(shelf, d.id, note = { throw IOException("no room") })
        assertEquals(1, (there() - before).size)
        assertTrue((there() - before).single() in backup().ledger(shelf.id).names)
        shelf.all.getValue(vault.id)[Backup.HOLDER] = vault.seal(Backup.HOLDER, "b2".toByteArray())
        try { backup().keep(shelf, d.id); fail() } catch (e: Backup.Unproven) { assertEquals(Backup.Why.HELD, e.why) }
    }

    @Test fun `a place that was not told that sound left is told at the next backup, and what is not true any more is taken back`() {
        val d = record("20260101-100000", 3500)
        val sound = File(d.dir, "audio.m4a").readBytes()
        backup().go()
        fun said() = there().count { "-away-" in it }
        away(d, told = false)
        assertTrue(backup().unsaid(shelf.id))
        backup().go()
        assertFalse(backup().unsaid(shelf.id))
        assertEquals(1, said())
        File(d.dir, "audio.m4a").writeBytes(sound)
        assertTrue(d.awayFile.delete())
        backup().go()
        assertEquals(0, said())
        assertEquals(4, parts().size)
    }

    @Test fun `a backup under another key is behind every recording whose sound is not here`() {
        val d = record("20260101-100000", 3500); record("20260102-100000", 1000, 2)
        backup().go()
        assertEquals(emptyList<String>(), Backup.behind(phone, null))
        away(d)
        assertEquals(listOf(d.id), Backup.behind(phone, null))
        assertEquals(listOf(d.id), Backup.behind(phone, Vault.of(Vault.newKey()).id))
        assertEquals(emptyList<String>(), Backup.behind(phone, vault.id))
        // A mark that cannot be read counts: where the sound is, is not known.
        d.awayFile.writeText("{")
        assertEquals(listOf(d.id), Backup.behind(phone, vault.id))
    }

    @Test fun `only a place outside the phone that this phone manages keeps sound that left it`() {
        val home = Destination.home("abc", "pc")
        val server = Destination("server", "webdav", "server", emptyMap())
        assertTrue(keeps(home, shut = false, held = false))
        assertFalse("a folder cannot be asked", keeps(Destination("f", Destination.FOLDER, "f", emptyMap()), shut = false, held = false))
        assertFalse(keeps(server, shut = true, held = false))
        assertFalse("the other phone removes there", keeps(server, shut = false, held = true))
        assertFalse(keeps(server.copy(on = false), shut = false, held = false))
        val away = setOf("a", "b")
        val sounds = mapOf(home.id to setOf("a"), server.id to setOf("a", "b"))
        assertEquals(2, unkept(away, listOf(home), null, sounds::getValue))
        assertEquals(1, unkept(away, listOf(home, server), server.id, sounds::getValue))
        assertEquals(0, unkept(away, listOf(home, server), home.id, sounds::getValue))
    }

    @Test fun `what was deleted here and kept there is told until a backup removed it`() {
        val standing = Standing(Prefs()) { 1_800_000_000_000L }
        fun ran(kept: Set<String> = emptySet(), held: Boolean = false, purged: Set<String> = emptySet()) =
            standing.finished("a", Backup.Done(1, 0, 0, 0, held = held, kept = kept), looked = false, settings = true, purged = purged)
        val both = setOf("x", "y")
        ran(kept = both)
        assertEquals(both, standing.kept("a"))
        standing.purge("a", both)
        ran(kept = both)
        assertEquals("a run that was going already when the owner said so did not have it", both, standing.purging("a"))
        ran(purged = both)
        assertEquals(emptySet<String>(), standing.purging("a"))
        assertEquals(emptySet<String>(), standing.kept("a"))
        standing.purge("a", both)
        ran(held = true)
        assertEquals("another phone manages it, so the owner is asked again", emptySet<String>(), standing.purging("a"))
        standing.purge("a", both)
        standing.begin("a")
        assertEquals("and also after it was turned off and on", emptySet<String>(), standing.purging("a"))
    }

    @Test fun `the yes to delete is about the recordings that were asked about, also when that backup fails`() {
        val x = record("20260101-100000", 3500); val y = record("20260102-100000", 2500, 2)
        backup().go()
        val (root, other) = second()
        away(x); away(y)
        val standing = Standing(Prefs()) { 1_800_000_000_000L }
        fun run(vararg erased: String) = Round(standing).go(listOf(shelf), other, null, erased.toSet(), Backup.Look.SOME, { true }, { false }, { _, _, _ -> }) {}
        fun partsOf(id: String) = there().count { it.startsWith(vault.mark("recording $id", 24) + "-p") }
        standing.take(shelf.id)
        File(root, x.id).deleteRecursively()
        run(x.id)
        assertEquals(setOf(x.id), standing.kept(shelf.id))
        standing.purge(shelf.id, setOf(x.id))
        shelf.breaks = { true }
        run(x.id)
        // Meanwhile another one is deleted here for good, about which nobody was asked.
        shelf.breaks = { false }
        File(root, y.id).deleteRecursively()
        run(x.id, y.id)
        assertEquals(listOf(0, 3), listOf(partsOf(x.id), partsOf(y.id)))
        assertEquals(setOf(y.id), standing.kept(shelf.id))
        assertEquals(emptySet<String>(), standing.purging(shelf.id))
    }

    @Test fun `every place keeps the contract`() = contract { Shelf() }

    @Test fun `a torn line of the ledger costs one file`() {
        val f = File(memory, "l")
        Ledger(f).run { add("a", 1, "0".repeat(64)); add("b", 2, "1".repeat(64)); stamp("r", "s") }
        f.writeText(f.readText().dropLast(8))
        f.appendText("\n+ c 3 00")
        Ledger(f).add("d", 4, "2".repeat(64))
        assertEquals(setOf("a", "b", "d"), Ledger(f).names)
    }
}
