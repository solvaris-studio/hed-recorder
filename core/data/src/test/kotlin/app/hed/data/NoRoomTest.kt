package app.hed.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class NoRoomTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun full() = IOException("write failed: ENOSPC (No space left on device)")

    @Test fun `a full disk is known by what is said`() {
        assertTrue(noRoom(full()))
        assertTrue(noRoom(IllegalStateException("not saved", full())))
        assertTrue(noRoom(RuntimeException("Error code: 13, message: database or disk is full")))
        assertTrue(noRoom(IOException("write failed: EDQUOT (Disk quota exceeded)")))
        assertFalse(noRoom(IOException("lock: no key")))
        assertFalse(noRoom(IOException()))
    }

    @Test fun `the space is taken only when there is plenty of it`() {
        val f = File(tmp.root, "reserve")
        Reserve(f) { Reserve.PLENTY }.keep()
        assertFalse(f.exists())
        val r = Reserve(f) { Reserve.PLENTY + 1 }
        r.keep()
        assertEquals(Reserve.SIZE, f.length())
        assertTrue(r.give())
        assertFalse(r.give())
    }

    @Test fun `on a full disk the space is given back and it is tried once more`() {
        val f = File(tmp.root, "reserve")
        val r = Reserve(f) { 0 }
        var tries = 0

        f.writeText("x")
        assertEquals("done", r.room { if (++tries == 1) throw full(); "done" })
        assertEquals(2, tries)
        assertFalse(f.exists())

        tries = 0
        f.writeText("x")
        assertThrows(IOException::class.java) { r.room<Unit> { tries++; throw full() } }
        assertEquals("only once more", 2, tries)

        tries = 0
        f.writeText("x")
        assertThrows(IOException::class.java) { r.room<Unit> { tries++; throw IOException("lock: no key") } }
        assertEquals(1, tries)
        assertTrue("another fault does not take it", f.exists())
    }

    @Test fun `a note about a copy that found no room is written while the folder still has the address`() {
        val dir = tmp.newFolder("c")
        for (name in listOf("audio.m4a", "seg-00000.pcm", "peaks.bin", "meta.json", "recording.json", "user.json", "copy.json", "restored")) File(dir, name).writeText("x")
        var there = emptyList<String>()
        // As on a full phone: there is room for it only after the sound is gone.
        val late = mutableListOf<() -> Unit>({
            if (File(dir, "audio.m4a").exists()) throw full()
            there = dir.list()!!.sorted()
        })
        eraseFolder(dir, late) {}
        // A stop at that moment leaves the address, and a recording in the trash that can be erased again.
        assertEquals(listOf("copy.json", "meta.json", "recording.json", "restored", "user.json"), there)
        assertTrue(late.isEmpty())
        assertFalse(dir.exists())

        // One that still finds no room stays to be tried once more, and the folder goes all the same.
        val other = tmp.newFolder("d")
        val still = mutableListOf<() -> Unit>({ throw full() })
        eraseFolder(other, still) {}
        assertEquals(1, still.size)
        assertFalse(other.exists())
    }

    @Test fun `the folder goes even when the note cannot be written first`() {
        val dir = tmp.newFolder("a").also { File(it, "audio.m4a").writeText("x") }
        var notes = 0
        eraseFolder(dir) { if (++notes == 1) throw full() }
        assertFalse(dir.exists())
        assertEquals(2, notes)

        // A note that can be written is written once, while the folder is still there.
        val other = tmp.newFolder("b")
        val there = mutableListOf<Boolean>()
        eraseFolder(other) { there += other.exists() }
        assertEquals(listOf(true), there)
        assertFalse(other.exists())
    }
}
