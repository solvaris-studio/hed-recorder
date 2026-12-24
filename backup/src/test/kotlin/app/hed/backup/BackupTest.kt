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

    @Test fun `everything comes back`() {
        record("20260101-100000", 3500); record("20260102-100000", 1000, 2); record("20260103-100000", 1, 3)
        val done = backup().go(settings = JSONObject().put("a", 1))
        assertEquals(Backup.Done(3, 3, 0, 0), done)
        assertEquals(0, backup().waiting(shelf.id))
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
