package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Random

class ClosedTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var keyFile: File

    @Before fun key() {
        keyFile = File(tmp.root, "lock-key")
        phone()
        Keys.set("CODE-ONE")
    }

    /** A phone that keeps the code. A broken one cannot read what it kept. */
    private fun phone(broken: Boolean = false) = Keys.init(keyFile, { it.reversed() }, { if (broken) throw IOException("gone") else it.reversed() })

    private fun file(size: Int) = File(tmp.newFolder(), "audio.m4a").also { it.writeBytes(ByteArray(size).also(Random(size.toLong())::nextBytes)) }

    @Test fun `every length comes back, also from the middle`() {
        for (size in listOf(0, 1, 31, 32, 65_535, 65_536, 65_537, 131_072, 400_001)) {
            val f = file(size)
            val plain = f.readBytes()
            Closed.close(f)
            assertTrue(Closed.isClosed(f))
            assertEquals(size.toLong(), Closed.size(f))
            assertArrayEquals(plain, Closed.bytes(f))
            Closed.open(f).use { b ->
                for (at in listOf(0, 1, size / 3, size / 2, size - 1).filter { it in 0 until size }) {
                    val out = ByteArray(minOf(100_000, size - at))
                    assertEquals(out.size, b.read(at.toLong(), out, 0, out.size))
                    assertArrayEquals(plain.copyOfRange(at, at + out.size), out)
                }
                assertEquals(-1, b.read(size.toLong(), ByteArray(1), 0, 1))
            }
            Closed.unclose(f)
            assertArrayEquals(plain, f.readBytes())
        }
    }

    @Test fun `a change anywhere is noticed`() {
        val f = file(200_000)
        Closed.close(f)
        val good = f.readBytes()
        for (at in listOf(9, 25, 31, 32, 70_000, good.size - 1)) {
            f.writeBytes(good.clone().also { it[at] = (it[at] + 1).toByte() })
            assertThrows(IOException::class.java) { Closed.bytes(f) }
        }
        f.writeBytes(good.copyOf(good.size - 20))
        assertThrows(IOException::class.java) { Closed.bytes(f) }
        // The same thing never looks the same twice.
        val a = Closed.of(ByteArray(100))
        assertFalse(a.contentEquals(Closed.of(ByteArray(100))))
    }

    @Test fun `another code does not open it, and the right one does after the phone lost it`() {
        val f = file(1000)
        val plain = f.readBytes()
        Closed.close(f)
        phone(broken = true)
        assertEquals(Keys.State.LOST, Keys.state)
        assertThrows(Keys.Missing::class.java) { Closed.bytes(f) }
        phone()
        assertFalse(Keys.set("CODE-TWO"))
        assertTrue(Keys.set("CODE-ONE"))
        assertArrayEquals(plain, Closed.bytes(f))
        Keys.also("CODE-TWO")
        assertEquals(listOf("CODE-ONE", "CODE-TWO"), Keys.codes())
        assertEquals(Keys.State.READY, Keys.state)
    }

    private fun recording(): RecordingDir = RecordingDir(tmp.newFolder()).also { d ->
        val meta = RecordingDir.Meta(Profile.byId("meeting"), 5, "UTC", "פגישה סודית")
        File(d.dir, "audio.m4a").writeBytes(ByteArray(300_000) { (it * 7).toByte() })
        d.peaks.writeBytes(ByteArray(500) { it.toByte() })
        d.journal.writeText("{\"text\":\"סוד\"}\n")
        d.notes.writeText("{\"text\":\"סוד\"}")
        d.meta.writeAtomically(meta.toJson().toString())
        d.user.writeAtomically(UserMeta("שם סודי", "תיקייה", listOf("תג"), positionMs = 7, locked = true).toJson().toString())
        d.transcript.writeAtomically(JSONObject().put("words", "מילה סודית").toString())
        d.done.writeAtomically(
            meta.toJson().put("file", "audio.m4a").put("frames", 99).put("sha256", "aa").put("bytes", 300_000).put("recovered", false)
                .put("markers", JSONArray().put(JSONObject().put("frame", 1).put("text", "סימון סודי"))).put("spans", JSONArray()).toString(),
        )
    }

    private fun everything(d: RecordingDir) = d.dir.listFiles()!!.filter { it.name != "shut" && it.name != "journal.jsonl" && it.name != "notes.json" }.associate { it.name to it.readText(Charsets.ISO_8859_1) }

    @Test fun `nothing on the disk tells what is in a locked recording`() {
        val d = recording()
        val sound = File(d.dir, "audio.m4a").readBytes()
        assertTrue(d.isAjar)
        d.shut()
        assertFalse(d.isAjar)
        for (f in d.dir.listFiles()!!) {
            val b = f.readBytes()
            val text = b.toString(Charsets.UTF_8)
            for (secret in listOf("סוד", "תיקייה", "תג", "\\u05e1")) assertFalse("${f.name}: $secret", secret in text)
            assertFalse(f.name, b.size > 1000 && b.toList().windowed(64, 5000).any { w -> java.util.Collections.indexOfSubList(sound.toList().take(1000), w) >= 0 })
        }
        assertEquals("שם סודי", d.readUser().title)
        assertEquals("פגישה סודית", d.readInfo().meta.title)
        assertEquals("סימון סודי", d.readInfo().markers[0].text)
        assertArrayEquals(sound, Closed.bytes(File(d.dir, "audio.m4a")))
        d.transcript.save("{\"new\":\"סוד\"}")
        assertTrue(Closed.isClosed(d.transcript))
        assertFalse(d.isAjar)
        d.unshut()
        assertFalse(d.isShut)
        assertArrayEquals(sound, File(d.dir, "audio.m4a").readBytes())
        assertEquals("סימון סודי", Info.parse(d.done.readText()).markers[0].text)
        assertEquals(UserMeta("שם סודי", "תיקייה", listOf("תג"), positionMs = 7), UserMeta.parse(d.user.readText()))
    }

    @Test fun `without the key it is still there, locked, and nothing in it is lost`() {
        val d = recording()
        d.shut()
        phone(broken = true)
        val u = d.readUser()
        assertTrue(u.locked)
        assertNull(u.title)
        assertEquals("audio.m4a", d.readInfo().file)
        assertNull(d.readInfo().meta.title)
        d.writeUser(u.copy(deletedAt = 44)) // thrown away while the key was gone
        assertThrows(Keys.Missing::class.java) { d.unshut() }
        phone()
        assertEquals("שם סודי", d.readUser().title)
        assertEquals(44, d.readUser().deletedAt)
    }

    @Test fun `when the file of the key is gone, only the right code is taken`() {
        val d = recording().also { it.shut() }
        val root = File(tmp.root, "all").apply { mkdirs() }
        d.dir.copyRecursively(File(root, "a"))
        val there = RecordingDir(File(root, "a"))
        keyFile.delete()
        var works = false
        Keys.init(keyFile, { if (works) it.reversed() else throw IOException("store") }, { it.reversed() }, root)
        assertEquals(Keys.State.LOST, Keys.state)
        assertFalse(Keys.set("CODE-TWO"))
        assertTrue("it opens also when it cannot be kept", Keys.set("CODE-ONE"))
        assertEquals("שם סודי", there.readUser().title)
        works = true
        assertTrue(Keys.set("CODE-ONE"))
        assertEquals("CODE-ONE", Keys.code())
    }

    @Test fun `one damaged recording does not refuse the right code`() {
        val root = File(tmp.root, "all").apply { mkdirs() }
        for (n in listOf("a", "b", "c")) recording().also { it.shut() }.dir.copyRecursively(File(root, n))
        for (n in listOf("a", "b")) File(root, "$n/user.json").let { f -> val o = JSONObject(f.readText()); f.writeText(o.put("closed", o.getString("closed").let { it.take(60) + (if (it[60] == 'A') 'B' else 'A') + it.drop(61) }).toString()) }
        keyFile.delete()
        Keys.init(keyFile, { it.reversed() }, { it.reversed() }, root)
        assertFalse(Keys.set("CODE-TWO"))
        assertTrue(Keys.set("CODE-ONE"))
    }

    @Test fun `what a killed app left open goes too`() {
        val d = recording()
        d.shut()
        assertFalse(d.isAjar)
        d.journal.writeText("סוד")
        assertTrue(d.isAjar)
        File(d.dir, "seg-00000.pcm").writeText("סוד")
        val old = File(d.dir, "transcript.json.tmp").apply { writeText("סוד"); setLastModified(System.currentTimeMillis() - 120_000) }
        val new = File(d.dir, "written.json.tmp").apply { writeText("being written") }
        d.shut()
        assertFalse(d.isAjar)
        assertFalse(d.journal.exists() || File(d.dir, "seg-00000.pcm").exists() || old.exists())
        assertTrue("somebody may be writing it", new.exists())
    }

    @Test fun `a code that could not be kept closes nothing`() {
        keyFile.delete()
        Keys.init(keyFile, { throw IOException("store") }, { it })
        assertThrows(IOException::class.java) { Keys.set("CODE-ONE") }
        assertEquals(Keys.State.NONE, Keys.state)
        val d = recording()
        assertThrows(Keys.Missing::class.java) { d.shut() }
        assertFalse(d.isShut)
    }

    @Test fun `damage in one place does not keep the rest closed`() {
        val d = recording()
        val sound = File(d.dir, "audio.m4a").readBytes()
        d.shut()
        for ((n, at) in listOf("audio.m4a" to 70_000, "peaks.bin" to 40)) File(d.dir, n).let { f -> f.writeBytes(f.readBytes().also { it[at] = (it[at] + 1).toByte() }) }
        File(d.dir, "audio.m4a.tmp").writeText("open")
        d.unshut()
        assertFalse(d.isShut)
        val now = File(d.dir, "audio.m4a").readBytes()
        assertEquals(sound.size, now.size)
        assertArrayEquals(sound.copyOf(65_536), now.copyOf(65_536))
        assertTrue(now.copyOfRange(65_536, 131_072).all { it == 0.toByte() })
        assertArrayEquals(sound.copyOfRange(131_072, sound.size), now.copyOfRange(131_072, now.size))
        assertTrue(File(d.dir, "peaks.bin.damaged").exists() && !d.peaks.exists() && !File(d.dir, "audio.m4a.tmp").exists())
        assertEquals("שם סודי", d.readUser().title)
    }

    /** Stops between any two files, and goes on. */
    @Test fun `half closed is read, and is finished later`() {
        val before = everything(recording())
        val closed = recording().also { it.shut() }
        val names = before.keys.toList()
        for (k in 0..names.size) {
            val d = recording()
            File(d.dir, "shut").writeText("")
            for (n in names.take(k)) File(closed.dir, n).copyTo(File(d.dir, n), overwrite = true)
            File(d.dir, "audio.m4a.tmp").writeText("left over")
            assertEquals("שם סודי", d.readUser().title)
            assertEquals("פגישה סודית", d.readInfo().meta.title)
            assertEquals(300_000, Closed.size(File(d.dir, "audio.m4a")))
            d.shut()
            assertFalse(d.isAjar)
            d.unshut()
            assertArrayEquals(before["audio.m4a"]!!.toByteArray(Charsets.ISO_8859_1), File(d.dir, "audio.m4a").readBytes())
            assertEquals("שם סודי", d.readUser().title)
        }
    }
}
