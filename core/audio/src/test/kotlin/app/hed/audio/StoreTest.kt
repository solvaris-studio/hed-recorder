package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A file from another app says which recording it is. It must never be believed over what is here. */
class StoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val store by lazy { Store(tmp.newFolder("files")) }
    private val cache by lazy { tmp.newFolder("cache") }
    private val id = "20260101-100000"
    private val sound = ByteArray(5000) { it.toByte() }

    private fun rebuild(during: () -> Unit = {}): Boolean {
        val sha = MessageDigest.getInstance("SHA-256").digest(sound).joinToString("") { "%02x".format(it) }
        val json = RecordingDir.Meta(Profile.byId("music"), 1_767_261_600_000, "UTC", null).toJson().put("id", id).put("file", "audio.wav").put("frames", 1250).put("sha256", sha)
            .put("bytes", sound.size).put("recovered", false).put("markers", JSONArray()).put("user", JSONObject(UserMeta("theirs").toJson().toString()))
        return store.rebuild(cache, json, ByteArray(3), { it.write(sound, 0, sound.size); during() })
    }

    private fun live(): File = File(store.root, id).apply { mkdirs(); File(this, "meta.json").writeText("{}"); File(this, "seg-00000.pcm").writeBytes(byteArrayOf(1, 2, 3)) }

    @Test fun `a note about a copy belongs to one recording only`() {
        val sha = "0123456789abcdef".repeat(4)
        for (x in listOf(id, "$id-1", "$id-12")) assertEquals(x, Copies.noteOf(Copies.noteName(x, sha)))
        assertNull(Copies.noteOf(sha))
        assertNull(Copies.noteOf(Copies.noteName(id, sha) + ".tmp"))
    }

    @Test fun `a folder that cannot be made is an error like any other on the disk`() {
        store.root.deleteRecursively()
        store.root.writeText("not a folder")
        assertThrows(IOException::class.java) { store.newDir(0) }
    }

    @Test fun `two recordings of the same second get two folders`() {
        assertNotEquals(store.newDir(0).id, store.newDir(0).id)
        assertEquals(2, store.all().size)
    }

    @Test fun `only a folder that never got sound is thrown away`() {
        val bare = store.newDir(0).also { it.meta.writeText("{}") }
        val sounding = store.newDir(0).also { it.segment(0).writeBytes(byteArrayOf(1, 2)) }
        store.discard(bare)
        store.discard(sounding)
        assertFalse(bare.dir.exists())
        assertTrue(sounding.segment(0).exists())
    }

    @Test fun `a write that fails leaves no half file behind`() {
        val dir = tmp.newFolder()
        // Nothing can be renamed onto a folder that is not empty.
        val target = File(dir, "user.json").apply { mkdirs(); File(this, "a").createNewFile() }
        assertThrows(IOException::class.java) { target.writeAtomically("text") }
        assertThrows(IOException::class.java) { target.save("text") }
        assertEquals(listOf("user.json"), dir.list()!!.toList())
    }

    @Test fun `listening keeps the place and leaves the time of the file, by which a backup and a copy know a change`() {
        val d = store.newDir(0)
        d.writePosition(1_000)
        assertEquals(0L, d.user.lastModified()) // there was no file, and nothing of it has to be sent
        d.writeUser(UserMeta("name"))
        d.user.setLastModified(1_000_000_000_000L)
        d.writePosition(12_345)
        assertEquals(1_000_000_000_000L, d.user.lastModified())
        assertEquals(UserMeta("name", positionMs = 12_345), d.readUser())
    }

    @Test fun `a recording that was removed comes back`() {
        assertTrue(rebuild())
        assertArrayEquals(sound, File(store.root, "$id/audio.wav").readBytes())
        assertFalse("it is here already", rebuild())
    }

    @Test fun `a recording that is going on is not touched`() {
        val d = live()
        assertFalse(rebuild())
        assertArrayEquals(byteArrayOf(1, 2, 3), File(d, "seg-00000.pcm").readBytes())
        assertEquals(2, d.list()!!.size)
    }

    @Test fun `also when it began in the middle`() {
        assertFalse(rebuild { live() })
        assertArrayEquals(byteArrayOf(1, 2, 3), File(store.root, "$id/seg-00000.pcm").readBytes())
    }

    @Test fun `one that only began, without sound yet, is not touched`() {
        val d = live().also { File(it, "seg-00000.pcm").delete() }
        assertFalse(rebuild())
        assertTrue(File(d, "meta.json").exists())
        assertEquals(emptyList<String>(), cache.list()!!.toList())
    }

    @Test fun `what is left in the middle of erasing goes, and nothing else`() {
        val later = System.currentTimeMillis() + 7_200_000
        val d = live()
        store.finishErasing(later)
        assertTrue("not erased", d.exists())
        store.erase(id)
        store.finishErasing(later)
        assertTrue("there is sound that waits to be rescued", d.exists())
        File(d, "seg-00000.pcm").delete()
        store.finishErasing()
        assertTrue("it may begin right now", d.exists())
        store.finishErasing(later)
        assertFalse(d.exists())
        assertTrue(rebuild())
        store.erase(id)
        store.finishErasing(later)
        assertTrue("whole", d.exists())
    }

    /** A finished recording whose sound was removed to make room. */
    private fun away(): RecordingDir {
        assertTrue(rebuild())
        val d = store.dir(id)
        val info = d.readInfo()
        store.markAway(d, Away(5, info.sha256, info.bytes, 1000, "0123456789abcdef", listOf("s3-1" to "Server")))
        store.dropSound(d)
        return d
    }

    private fun back(bytes: ByteArray = sound): Boolean = store.bringBack(cache, id) { it.write(bytes, 0, bytes.size) }

    @Test fun `only the sound is removed, and it is remembered what it was`() {
        assertTrue(rebuild())
        val d = store.dir(id)
        val before = d.dir.list()!!.toSet()
        val info = d.readInfo()
        val mark = Away(5, info.sha256, info.bytes, 1000, "0123456789abcdef", listOf("s3-1" to "Server"))
        assertThrows("never without the mark", IllegalStateException::class.java) { store.dropSound(d) }
        assertTrue(d.hasSound)
        store.markAway(d, mark)
        assertFalse("sound that is here is not away, whatever a mark says", d.isAway)
        assertNull(d.readAway())
        store.dropSound(d)
        assertTrue(d.isAway)
        assertEquals(mark, d.readAway())
        assertEquals(before - "audio.wav" + "away.json", d.dir.list()!!.toSet())
        assertTrue("nothing to rescue", store.unfinished().isEmpty())
        assertFalse("it is not made again over what is here", rebuild())
    }

    @Test fun `a mark that cannot be read is still a recording without sound`() {
        val d = away()
        d.awayFile.writeText("{")
        assertTrue(d.isAway)
        assertNull(d.readAway())
    }

    @Test fun `the sound comes back only when it is the very same`() {
        val d = away()
        assertFalse(back(sound.copyOf(sound.size - 1)))
        assertFalse(back(sound.clone().also { it[7]++ }))
        assertThrows(IOException::class.java) { store.bringBack(cache, id) { it.write(sound, 0, 100); throw IOException("lost") } }
        assertTrue(d.isAway)
        assertEquals(emptyList<String>(), cache.list()!!.toList())
        assertTrue(back())
        assertArrayEquals(sound, File(d.dir, "audio.wav").readBytes())
        assertFalse(d.awayFile.exists())
        assertEquals(emptyList<String>(), cache.list()!!.toList())
        assertFalse("it is here already", back())
    }

    @Test fun `sound that is missing comes back also without the mark, and never into a locked folder`() {
        val d = away()
        d.awayFile.delete()
        File(d.dir, RecordingDir.SHUT).createNewFile()
        assertFalse(back())
        File(d.dir, RecordingDir.SHUT).delete()
        assertTrue(back())
        assertArrayEquals(sound, File(d.dir, "audio.wav").readBytes())
    }

    @Test fun `what comes back into the trash stays there for thirty days again`() {
        val d = away()
        d.writeUser(d.readUser().copy(deletedAt = 1_000))
        val before = System.currentTimeMillis()
        assertTrue(back())
        assertTrue(d.readUser().deletedAt >= before)
        assertEquals("theirs", d.readUser().title)
    }

    @Test fun `what is left of an empty or an erased one gives way`() {
        val d = live().also { File(it, "seg-00000.pcm").delete() }
        store.erase(id)
        assertTrue(rebuild())
        assertFalse(id in store.erased)
        d.deleteRecursively()
        val e = live()
        File(e, "seg-00000.pcm").delete()
        RecordingDir(e).empty.createNewFile()
        assertTrue(rebuild())
    }
}
