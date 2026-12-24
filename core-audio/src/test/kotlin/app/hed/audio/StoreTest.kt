package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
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
