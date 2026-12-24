package app.hed.data

import app.hed.audio.RecordingDir
import app.hed.audio.UserMeta
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class OrderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun recording(id: String, folder: String? = null, tags: String = "", seconds: Long = 60, deletedAt: Long = 0, locked: Boolean = false) =
        Recording(id, "note", null, 0, seconds, seconds, false, 48_000, "audio.m4a", 1, false, folder, tags, false, locked, deletedAt, 0, 0, false, 0, null, ByteArray(0), 0)

    private fun dir(id: String) = RecordingDir(File(tmp.root, id))
    private fun make(id: String, u: UserMeta) = dir(id).let { d -> d.dir.mkdirs(); d.done.writeText("{}"); d.writeUser(u) }
    private fun user(id: String) = dir(id).readUser()
    private fun run(vararg all: Renaming, put: (List<RecordingDir>) -> Unit = {}, progress: (Int) -> Unit = {}) = runBlocking { renameAll(all.toList(), ::dir, Mutex(), { put(it) }, progress) }

    @Test fun `folders and tags are counted the way the list shows them`() {
        val all = listOf(
            recording("1", "Work", "a\nb"), recording("2", "Work", "b", 30), recording("3", "Home", deletedAt = 5), recording("4", "Work", locked = true), recording("5"),
        )
        val folders = groups(all, Named.FOLDER, listOf("Empty", "Work"))
        assertEquals(listOf("Empty", "Home", "Work"), folders.map { it.name })
        assertEquals(listOf(0, 0, 2), folders.map { it.count })
        assertEquals(90, folders[2].seconds)
        assertEquals(listOf("1", "2", "4"), folders[2].ids)
        assertEquals(listOf("3"), folders[1].ids)
        assertEquals(listOf("a" to 1, "b" to 2), groups(all, Named.TAG).map { it.name to it.count })
    }

    @Test fun `a name is one line`() = assertEquals("a b", named(" a\nb "))

    @Test fun `a folder is renamed only where it still is, and comes back`() {
        make("1", UserMeta(title = "t", folder = "A", tags = listOf("x"), favorite = true, positionMs = 7))
        make("2", UserMeta(folder = "B"))
        make("3", UserMeta(folder = "A"))
        val put = mutableListOf<String>()
        val back = run(Renaming(Named.FOLDER, "A", "C", listOf("1", "2", "3", "gone")), put = { l -> put += l.map { it.id } })
        assertEquals(UserMeta(title = "t", folder = "C", tags = listOf("x"), favorite = true, positionMs = 7), user("1"))
        assertEquals(listOf("C", "B", "C"), listOf("1", "2", "3").map { user(it).folder })
        assertEquals(listOf("1", "3"), put)
        assertFalse(dir("gone").dir.exists())
        make("3", UserMeta(folder = "D")) // the owner moved it since
        run(*back.toTypedArray())
        assertEquals(listOf("A", "B", "D"), listOf("1", "2", "3").map { user(it).folder })
    }

    @Test fun `after two folders became one, the way back tells them apart`() {
        make("1", UserMeta(folder = "A"))
        make("2", UserMeta(folder = "B"))
        val back = run(Renaming(Named.FOLDER, "A", "B", listOf("1")))
        assertEquals("B", user("1").folder)
        run(*back.toTypedArray())
        assertEquals(listOf("A", "B"), listOf(user("1").folder, user("2").folder))
    }

    @Test fun `a folder that was taken away comes back, but not over another one`() {
        for (i in 1..2) make("$i", UserMeta(folder = "A"))
        val back = run(Renaming(Named.FOLDER, "A", null, listOf("1", "2")))
        assertNull(user("1").folder)
        make("2", UserMeta(folder = "B"))
        run(*back.toTypedArray())
        assertEquals(listOf("A", "B"), listOf(user("1").folder, user("2").folder))
    }

    @Test fun `tags become one, and each recording gets back what it had`() {
        make("1", UserMeta(tags = listOf("x", "a", "y")))
        make("2", UserMeta(tags = listOf("a", "b")))
        make("3", UserMeta(tags = listOf("b")))
        val r = Renaming(Named.TAG, "a", "b", listOf("1", "2", "3"))
        val back = run(r)
        assertEquals(listOf(listOf("x", "b", "y"), listOf("b"), listOf("b")), (1..3).map { user("$it").tags })
        assertTrue(run(r).isEmpty()) // a second time there is nothing left to do
        run(*back.toTypedArray())
        assertEquals(listOf("x", "a", "y"), user("1").tags)
        assertEquals(setOf("a", "b"), user("2").tags.toSet())
        assertEquals(listOf("b"), user("3").tags)
    }

    @Test fun `a tag that was taken away comes back`() {
        make("1", UserMeta(tags = listOf("a", "b")))
        val back = run(Renaming(Named.TAG, "a", null, listOf("1")))
        assertEquals(listOf("b"), user("1").tags)
        run(*back.toTypedArray())
        assertEquals(setOf("a", "b"), user("1").tags.toSet())
    }

    @Test fun `the folders that were made follow`() {
        assertEquals(listOf("B", "C"), Renaming(Named.FOLDER, "A", "B", emptyList()).names(listOf("A", "B", "C")))
        assertEquals(listOf("C"), Renaming(Named.FOLDER, "A", null, emptyList()).names(listOf("A", "C")))
        assertEquals(listOf("C"), Renaming(Named.FOLDER, "A", "B", emptyList()).names(listOf("C")))
    }

    @Test fun `stopped in the middle, it is done to the end`() {
        val ids = (1..120).map { "r$it" }
        ids.forEach { make(it, UserMeta(folder = "A")) }
        val r = Renaming(Named.FOLDER, "A", "B", ids)
        val file = File(tmp.root, "renaming.json")
        val seen = mutableListOf<Int>()
        Unfinished(file).all = listOf(r)
        try {
            run(r, put = { if (user("r60").folder == "B") throw IOException("full") }, progress = seen::add)
            fail()
        } catch (_: IOException) {
        }
        assertEquals(listOf(50), seen)
        assertEquals("A", user("r120").folder)
        val left = Unfinished(file)
        assertEquals(listOf(r), left.all)
        run(*left.all.toTypedArray())
        assertTrue(ids.all { user(it).folder == "B" })
        left.all = emptyList()
        assertFalse(file.exists())
    }

    @Test fun `what cannot be read stays as it is`() {
        make("1", UserMeta(folder = "A"))
        dir("1").user.writeText("{\"folder\":")
        make("2", UserMeta(folder = "A"))
        dir("2").user.writeText("""{"locked":true,"deletedAt":0,"closed":"AAAA"}""")
        assertTrue(run(Renaming(Named.FOLDER, "A", "B", listOf("1", "2")), Renaming(Named.FOLDER, null, "B", listOf("1", "2"))).isEmpty())
        assertEquals("{\"folder\":", dir("1").user.readText())
        assertEquals("""{"locked":true,"deletedAt":0,"closed":"AAAA"}""", dir("2").user.readText())
        File(tmp.root, "x").writeText("[{")
        assertTrue(Unfinished(File(tmp.root, "x")).all.isEmpty())
    }
}
