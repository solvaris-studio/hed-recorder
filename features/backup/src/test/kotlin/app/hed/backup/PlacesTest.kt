package app.hed.backup

import android.content.SharedPreferences
import app.hed.text.Ask
import app.hed.text.Gate
import app.hed.text.Reply
import app.hed.text.Site
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Settings that are only in memory. */
class Prefs(vararg first: Pair<String, Any>) : SharedPreferences {
    private val map = HashMap(first.toMap())
    override fun getAll(): Map<String, *> = map
    override fun getString(key: String, or: String?) = map[key] as String? ?: or
    @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, or: Set<String>?) = map[key] as Set<String>? ?: or
    override fun getInt(key: String, or: Int) = map[key] as Int? ?: or
    override fun getLong(key: String, or: Long) = map[key] as Long? ?: or
    override fun getFloat(key: String, or: Float) = map[key] as Float? ?: or
    override fun getBoolean(key: String, or: Boolean) = map[key] as Boolean? ?: or
    override fun contains(key: String) = key in map
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun edit() = object : SharedPreferences.Editor {
        private val todo = mutableListOf<() -> Unit>()
        private fun put(key: String, v: Any?) = apply { todo += { if (v == null) map.remove(key) else map[key] = v } }
        override fun putString(key: String, v: String?) = put(key, v)
        override fun putStringSet(key: String, v: Set<String>?) = put(key, v)
        override fun putInt(key: String, v: Int) = put(key, v)
        override fun putLong(key: String, v: Long) = put(key, v)
        override fun putFloat(key: String, v: Float) = put(key, v)
        override fun putBoolean(key: String, v: Boolean) = put(key, v)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply { todo.add(0) { map.clear() } }
        override fun commit() = true.also { todo.forEach { it() } }
        override fun apply() { commit() }
    }
}

class PlacesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = 86_400_000L
    private var now = 1_800_000_000_000L
    private val prefs = Prefs()
    private val standing = Standing(prefs) { now }
    private val done = Backup.Done(1, 0, 0, 0)

    private fun recorded(root: File, id: String = "20260101-100000", spoil: Boolean = false) = app.hed.audio.RecordingDir(File(root, id).apply { mkdirs() }).also { d ->
        val sound = ByteArray(2500) { it.toByte() }
        File(d.dir, "audio.m4a").writeBytes(sound)
        d.peaks.writeBytes(byteArrayOf(1))
        d.user.writeText(app.hed.audio.UserMeta(title = "x").toJson().toString())
        d.done.writeText(JSONObject().put("v", 1).put("profile", "note").put("startedAt", 5L).put("zone", "UTC").put("rate", 48000).put("channels", 1).put("container", "M4A").put("bitrate", 1).put("input", "MIC")
            .put("file", "audio.m4a").put("frames", 9).put("sha256", if (spoil) "0".repeat(64) else Vault.sha(sound)).put("bytes", 2500).put("recovered", false).put("markers", org.json.JSONArray()).toString())
    }
    private fun engine(root: File = tmp.newFolder().also { recorded(it) }) = Backup(root, tmp.newFolder(), Vault.newOpen(), "a1", part = 1000, wait = {})
    private fun Round.all(places: List<Place>, engine: Backup, settings: JSONObject? = JSONObject(), on: (Place) -> Boolean = { true }, cancelled: () -> Boolean = { false }) =
        go(places, engine, settings, emptySet(), null, on, cancelled, { _, _, _ -> }) {}.mapKeys { it.key.id }

    // One after the other

    @Test fun `whatever one place does, the others have their turn and it is told why`() {
        class Bad(id: String, val what: () -> Exception) : Place by Shelf(id) { override val id = id; override fun get(vault: String, name: String): ByteArray = throw what() }
        val last = Shelf("last")
        val said = Round(standing).all(listOf(Bad("a") { IllegalStateException("x") }, Bad("b") { IOException("x") }, Bad("c") { Place.Refused(Place.Why.UNTRUSTED) }, Bad("d") { UnsupportedOperationException() }, last), engine())
        assertEquals(mapOf("a" to Place.Why.BROKEN, "b" to Place.Why.AWAY, "c" to Place.Why.UNTRUSTED, "d" to Place.Why.BROKEN, "last" to null), said)
        assertEquals(Place.Why.UNTRUSTED, standing.why("c"))
        assertEquals(listOf(0L, now), listOf(standing.at("c"), standing.at("last")))
        assertTrue(last.puts > 0)
        // A place that cannot even be opened is asked like the others.
        assertEquals(Place.Why.OTHER, Round(standing).all(listOf(Shut("s", Place.Why.OTHER)), engine())["s"])
    }

    @Test fun `everything is there only when nothing was damaged or left out`() {
        val root = tmp.newFolder().also { recorded(it); recorded(it, "20260102-100000", spoil = true) }
        val shelf = Shelf("s")
        assertNull(Round(standing).all(listOf(shelf), engine(root))["s"])
        assertEquals(listOf(0L, 1L), listOf(standing.at("s"), standing.damaged("s").toLong()))
        Round(standing).all(listOf(Shelf("t")), engine(), settings = null)
        assertEquals("the settings could not be read", 0L, standing.at("t"))
        now += 8 * day
        assertTrue(standing.late("s"))
        Round(standing).all(listOf(shelf), engine())
        assertEquals(now, standing.at("s"))
        assertFalse(standing.late("s"))
    }

    @Test fun `whoever used up the time goes last`() {
        val order = mutableListOf<String>()
        class P(id: String) : Place by Shelf(id) { override val id = id; override fun list(vault: String): Map<String, Long> { order += id; now += 1000; if (id == "a") throw CancellationException(); return emptyMap() } }
        val places = listOf(P("a"), P("b"))
        try { Round(standing).all(places, engine(), cancelled = { order == listOf("a") }); fail() } catch (_: CancellationException) { }
        Round(standing).all(places, engine(), on = { it.id == "b" || order.size < 2 })
        assertEquals(listOf("a", "b"), order)
    }

    @Test fun `one that is turned off in the middle does not stop the others`() {
        var on = true
        val a = object : Place by Shelf("a") { override fun list(vault: String): Map<String, Long> { on = false; return emptyMap() } }
        val said = Round(standing).all(listOf(a, Shelf("b")), engine(), on = { it.id != "a" || on })
        assertEquals(mapOf("b" to null), said)
        assertNull(standing.why("a"))
    }

    @Test(timeout = 20_000) fun `a stuck place holds up nobody else, and whoever waits for it can stop`() {
        val inside = CountDownLatch(1)
        val end = CountDownLatch(1)
        val t = thread { Round.alone("stuck", { false }) { inside.countDown(); end.await() } }
        inside.await()
        assertEquals(5, Round.alone("another", { false }) { 5 })
        val from = System.nanoTime()
        try { Round.alone("stuck", { System.nanoTime() - from > 300_000_000 }) { fail() }; fail() } catch (_: CancellationException) { }
        end.countDown()
        t.join(5000)
        assertEquals(6, Round.alone("stuck", { false }) { 6 })
    }

    // What is remembered

    @Test fun `a place that says nothing for a week is late, also when nothing waits`() {
        standing.begin("a")
        assertFalse("a new one has a week too", standing.late("a"))
        now += 6 * day
        standing.finished("a", done, looked = true, settings = true)
        now += 6 * day
        standing.stopped("a", Place.Why.AWAY)
        assertFalse(standing.late("a"))
        now += 2 * day
        assertTrue(standing.late("a"))
        assertEquals(Place.Why.AWAY, standing.why("a"))
        standing.finished("a", done, looked = false, settings = true)
        assertFalse(standing.late("a"))
        assertNull(standing.why("a"))
    }

    @Test fun `a clock that was wrong is forgiven`() {
        now += 1000 * day
        standing.begin("a")
        standing.finished("a", done, looked = true, settings = true)
        now -= 1000 * day
        assertFalse("nobody looked today", standing.fresh("a"))
        assertEquals(0L, standing.at("a"))
        standing.known("a")
        now += 8 * day
        assertTrue(standing.late("a"))
    }

    @Test fun `a password that is wrong is not tried every hour`() {
        standing.turn("a")
        standing.stopped("a", Place.Why.SIGN_IN)
        now += day / 2
        assertTrue(standing.rests("a"))
        now += day
        assertFalse(standing.rests("a"))
        standing.turn("a"); standing.stopped("a", Place.Why.SIGN_IN); standing.again("a")
        assertFalse("it was typed again", standing.rests("a"))
        standing.turn("a"); standing.stopped("a", Place.Why.AWAY)
        assertFalse(standing.rests("a"))
    }

    @Test fun `it goes on with the backup of another phone only once`() {
        standing.finished("a", done.copy(held = true), looked = true, settings = true)
        assertTrue(standing.held("a"))
        assertEquals(0L, standing.at("a"))
        standing.take("a")
        assertTrue(standing.taking("a") && !standing.fresh("a"))
        standing.finished("a", done, looked = true, settings = true)
        assertFalse(standing.held("a") || standing.taking("a"))
    }

    // The list

    @Test fun `what was set up before keeps its name, so nothing is sent again`() {
        val print = "0123456789abcdef".repeat(4)
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ABackup"
        val now = Destination.home(print, "box")
        fun moved(paired: Destination?, vararg p: Pair<String, Any>) = Prefs(*p).let { Destinations(it) { paired }.all() to it }
        val (all, p) = moved(now, "home" to true, "homePrint" to print, "folder" to tree, "drive" to true, "at-drive" to 5L)
        assertEquals(listOf("home-0123456789ab", "folder-" + Vault.sha(tree.toByteArray()).take(12), "drive"), all.map { it.id })
        assertEquals(listOf("box", "", ""), all.map { it.name })
        assertTrue(all.all { it.on && !it.mobile })
        assertFalse(p.contains("home") || p.contains("folder") || p.contains("drive"))
        assertEquals(5L, p.getLong("at-drive", 0))
        assertEquals("and it is read back the same", all, Destinations(p) { null }.all())
        val other = moved(Destination.home("f".repeat(64), "new"), "home" to true, "homePrint" to print).first.single()
        assertEquals("another computer does not take its place", listOf("home-0123456789ab", ""), listOf(other.id, other.name))
        assertEquals("before the computer was remembered", now, moved(now, "home" to true).first.single())
        assertEquals(emptyList<Destination>(), moved(now, "home" to false).first)
    }

    @Test fun `the list changes one at a time, and says nothing about where they are`() {
        val list = Destinations(prefs) { null }
        val d = Destination("dav-1", "dav", "NAS", mapOf(ADDRESS to "https://nas.example/dav"))
        list.put(d)
        list.put(Destination.drive)
        list.put(d.copy(name = "disk"))
        assertEquals(listOf("disk", ""), list.all().map { it.name })
        list.change("dav-1") { it.copy(mobile = true) }
        assertTrue(list["dav-1"]!!.mobile && list["dav-1"]!!.outside)
        assertFalse("nas.example" in list.all().toString())
        list.remove("dav-1")
        assertEquals(listOf(Destination.drive), list.all())
        assertFalse(Destination.folder("x").outside || Destination.home("x", "").outside)
    }

    // Kinds

    @Test fun `every kind has a name of its own, and the ids of the older ones stay free`() {
        val names = KINDS.map { it.name }
        assertEquals(names.distinct(), names)
        names.forEach { assertTrue(it, it.matches(Regex("[a-z0-9]{2,12}")) && it !in listOf(Destination.HOME, Destination.FOLDER, Destination.DRIVE)) }
    }

    @Test fun `reasons of the way there are reasons for the owner`() {
        fun why(e: IOException) = try { line({ throw e }, { "" }, { _, _ -> }).ask(Ask("GET", "https://a.example/")); null } catch (r: Place.Refused) { r.why } catch (_: IOException) { null }
        assertEquals(Place.Why.UNTRUSTED, why(Gate.Untrusted(clock = false)))
        assertEquals(Place.Why.CLOCK, why(Gate.Untrusted(clock = true)))
        assertEquals(Place.Why.NEARBY, why(Gate.NotAllowed()))
        assertEquals(Place.Why.INSIDE, why(Gate.Inside()))
        assertEquals(Place.Why.MOVED, why(Gate.Blocked()))
        assertNull("this one is tried again", why(IOException("reset")))
    }

    @Test fun `what an answer means`() {
        val date = "Sun, 06 Nov 1994 08:49:37 GMT"
        val then = 784_111_777_000L
        fun why(code: Int, headers: Map<String, String> = emptyMap(), now: Long = then) = Reply(code, ByteArray(0), headers).refusal(now) as? Place.Refused
        assertEquals(
            listOf(Place.Why.MOVED, Place.Why.SIGN_IN, Place.Why.SIGN_IN, Place.Why.MOVED, Place.Why.TOO_LARGE, Place.Why.LATER, Place.Why.LATER, Place.Why.BROKEN, Place.Why.FULL, null),
            listOf(302, 401, 403, 404, 413, 423, 429, 500, 507, 408).map { why(it)?.why },
        )
        assertEquals(120_000L, why(429, mapOf("retry-after" to "120"))!!.after)
        assertEquals(0L, why(503, mapOf("retry-after" to date))!!.after)
        assertEquals(Place.Why.SIGN_IN, why(403, mapOf("date" to date), then + 60_000)!!.why)
        assertEquals(Place.Why.CLOCK, why(403, mapOf("date" to date), then - 1_200_000)!!.why)
    }

    @Test fun `an address is typed once for every kind`() {
        assertNull(site(emptyMap()))
        assertNull(site(mapOf(ADDRESS to "http://nas.example/")))
        val s: Site = site(mapOf(ADDRESS to "https://nas.example/dav", AT_HOME to "1", PRINT to "ab".repeat(32)))!!
        assertTrue(s.home)
        assertEquals("ab".repeat(32), s.print)
    }

    // Trying one, and what goes wrong in a folder

    @Test fun `a place is tried before it is trusted`() {
        val v = "ab".repeat(16)
        val shelf = Shelf()
        assertNull(probe(shelf, v))
        assertEquals("nothing stays there", emptyMap<String, ByteArray>(), shelf.all.getValue(v))
        assertNull(probe(Shelf().also { it.breaks = { n -> n > 1 } }, null))
        fun why(p: Place) = probe(p, v)
        assertEquals(Place.Why.BROKEN, why(object : Place by shelf { override fun get(vault: String, name: String) = byteArrayOf(1) }))
        assertEquals(Place.Why.BROKEN, why(object : Place by shelf { override fun list(vault: String) = emptyMap<String, Long>() }))
        assertEquals("what cannot be removed there fills it up", Place.Why.BROKEN, why(object : Place by shelf { override fun remove(vault: String, name: String) = Unit }))
        assertEquals(Place.Why.SIGN_IN, why(object : Place by shelf { override fun put(vault: String, name: String, data: ByteArray) = throw Place.Refused(Place.Why.SIGN_IN) }))
        assertEquals(Place.Why.AWAY, why(object : Place by shelf { override fun vaults() = throw IOException("x") }))
        assertEquals(Place.Why.AWAY, why(Patient(object : Place by shelf { override fun vaults(): List<String> { Thread.sleep(5000); return emptyList() } }, 200) { false }))
        assertEquals(Place.Why.OPEN, why(Shut("x", Place.Why.OPEN)))
    }

    @Test fun `whatever the app of a folder throws is understood`() {
        fun why(e: Exception) = (folderSaid(e) as? Place.Refused)?.why
        assertEquals(Place.Why.FULL, why(IllegalStateException("x", IOException("write failed: ENOSPC (No space left on device)"))))
        assertEquals(Place.Why.FULL, why(IOException("ENOSPC")))
        assertEquals(Place.Why.BROKEN, why(IllegalStateException("Failed to touch")))
        for (e in listOf(SecurityException(), IllegalArgumentException(), UnsupportedOperationException(), FileNotFoundException())) assertEquals(Place.Why.NO_FOLDER, why(e))
        assertNull("this one is tried again", why(IOException("EIO")))
        assertTrue(folderSaid(CancellationException()) is CancellationException)
        assertTrue(folderSaid(Vault.Damaged()) is Vault.Damaged)
    }

    @Test fun `only an old file that is not whole is cleaned up`() {
        assertTrue(FolderPlace.torn(now - 2 * day, now))
        assertFalse("somebody is writing it", FolderPlace.torn(now - 1000, now))
        assertFalse("the folder does not say when", FolderPlace.torn(0, now))
        assertFalse(FolderPlace.torn(now + day, now))
    }

    @Test fun `what the computer at home says is understood`() {
        fun why(e: IOException) = (homeSaid(e) as? Place.Refused)?.why
        assertEquals(listOf(Place.Why.FULL, Place.Why.NO_FOLDER, Place.Why.BROKEN, null), listOf(507, 503, 500, 404).map { why(Gate.Refused(it)) })
        assertTrue(homeSaid(Gate.Refused(404)) is Vault.Damaged)
        assertEquals(Place.Why.STRANGER, why(Gate.Stranger()))
        assertEquals(Place.Why.NEARBY, why(Gate.NotAllowed()))
        assertEquals(Place.Why.UNTRUSTED, why(Gate.Untrusted(false)))
        assertNull(why(Gate.Away()))
    }

    // A kind the way the next one will look, against a real server on this computer

    @Test fun `a kind works against a local server`() {
        val files = java.util.TreeMap<String, ByteArray>()
        Local { a ->
            val n = a.url.removePrefix("/store/")
            when {
                a.headers["authorization"] != "Bearer 123" -> Reply(401, ByteArray(0))
                a.method == "PUT" -> { files[n] = a.body!!; Reply(201, ByteArray(0)) }
                a.method == "DELETE" -> Reply(if (files.remove(n) == null) 404 else 204, ByteArray(0))
                a.method == "LIST" -> Reply(200, files.entries.joinToString("\n") { "${it.key} ${it.value.size}" }.toByteArray())
                else -> files[n]?.let { Reply(200, it) } ?: Reply(404, ByteArray(0))
            }
        }.use { server ->
            val settings = mapOf(ADDRESS to "https://store.example/store")
            val id = "toy-" + Vault.sha(Toy.same(settings).toByteArray()).take(12)
            contract { Toy.open(id, settings, line(server.ask, mapOf("token" to "123")::getValue) { _, _ -> }) }
            assertEquals(Place.Why.SIGN_IN, probe(Toy.open(id, settings, line(server.ask, { "wrong" }) { _, _ -> }), null))
            assertTrue(server.got.any { it.method == "LIST" })
        }
    }

    /** The smallest kind there can be. */
    private object Toy : Kind {
        override val name = "toy"
        override val secrets = listOf("token")
        override fun same(settings: Map<String, String>) = settings[ADDRESS].orEmpty()
        override fun to(settings: Map<String, String>) = site(settings)
        override fun open(id: String, settings: Map<String, String>, line: Line) = object : Place {
            override val id = id
            private fun ask(method: String, path: String, body: ByteArray? = null) = line.ask(Ask(method, "${settings[ADDRESS]}/$path", mapOf("Authorization" to "Bearer ${line.secret("token")}"), body))
            private fun Reply.ok() = also { if (code !in 200..299) throw refusal() }
            private fun all() = String(ask("LIST", "").ok().body).lines().filter { it.isNotEmpty() }.associate { it.substringBefore(' ') to it.substringAfter(' ').toLong() }
            override fun vaults() = all().keys.map { it.substringBefore('/') }.distinct()
            override fun list(vault: String) = all().filterKeys { it.startsWith("$vault/") }.mapKeys { it.key.substringAfter('/') }
            override fun put(vault: String, name: String, data: ByteArray): String { ask("PUT", "$vault/$name", data).ok(); return sha(vault, name)!! }
            override fun get(vault: String, name: String): ByteArray = ask("GET", "$vault/$name").let { if (it.code == 404) throw Vault.Damaged() else it.ok().body }
            override fun sha(vault: String, name: String) = try { Vault.sha(get(vault, name)) } catch (_: Vault.Damaged) { null }
            override fun remove(vault: String, name: String) { ask("DELETE", "$vault/$name").let { if (it.code != 404) it.ok() } }
        }
    }
}
