package app.hed.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SmartTest {
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 25)
    private val any = SmartFolder("s", "n")

    private fun recording(
        at: String = "2026-12-24T10:00", seconds: Long = 60, kept: Long = seconds, profile: String = "meeting", folder: String? = null, tags: String = "",
        favorite: Boolean = false, locked: Boolean = false, deletedAt: Long = 0,
    ) = Recording(
        "1", profile, null, LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli(), seconds, kept, false, 48_000, "audio.m4a", 1, false, folder, tags, favorite, locked, deletedAt,
        0, 0, false, 0, null, ByteArray(0), 0,
    )

    private fun SmartFolder.fits(r: Recording) = fits(r, today, zone)
    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).toEpochDay()

    private val file get() = File(tmp.root, "smart.json")
    private fun store() = SmartFolders(file)
    private fun names(s: SmartFolders) = s.all.value.map { it.name }
    private fun written() = JSONObject(file.readText()).getJSONArray("folders")

    @Test fun `each condition alone`() {
        assertTrue(any.fits(recording()))
        assertFalse(any.asks)
        assertFalse(any.copy(words = "  ").asks)
        assertTrue(any.copy(words = "a").asks)

        assertTrue(any.copy(favorite = true).fits(recording(favorite = true)))
        assertFalse(any.copy(favorite = true).fits(recording()))

        assertTrue(any.copy(folder = "A").fits(recording(folder = "A")))
        assertFalse(any.copy(folder = "A").fits(recording(folder = "B")))
        assertFalse(any.copy(folder = "A").fits(recording()))

        val types = any.copy(profiles = listOf("lecture", "note"))
        assertTrue(types.fits(recording(profile = "note")))
        assertTrue(types.fits(recording(profile = "lecture")))
        assertFalse(types.fits(recording(profile = "meeting")))

        val tags = any.copy(tags = listOf("a", "b"))
        assertTrue(tags.fits(recording(tags = "c\nb\na")))
        assertFalse(tags.fits(recording(tags = "a")))
        assertFalse(tags.fits(recording()))
    }

    @Test fun `the length is what is left after the edits, and both ends are included`() {
        val between = any.copy(atLeast = 60, atMost = 120)
        assertEquals(listOf(false, true, true, false), listOf(59L, 60L, 120L, 121L).map { between.fits(recording(seconds = 1000, kept = it)) })
        assertTrue(any.copy(atLeast = 60).fits(recording(seconds = 5000)))
        assertTrue(any.copy(atMost = 60).fits(recording(seconds = 0)))
        assertTrue(any.copy(atLeast = 1).asks && any.copy(atMost = 1).asks)
    }

    @Test fun `two conditions have to hold together`() {
        val both = any.copy(folder = "A", favorite = true)
        assertTrue(both.fits(recording(folder = "A", favorite = true)))
        assertFalse(both.fits(recording(folder = "A")))
        assertFalse(both.fits(recording(favorite = true)))
    }

    @Test fun `what is locked or in the trash is never in it`() {
        for (s in listOf(any, any.copy(atLeast = 1), any.copy(folder = "A"))) {
            assertFalse(s.fits(recording(folder = "A", locked = true)))
            assertFalse(s.fits(recording(folder = "A", deletedAt = 5)))
        }
    }

    @Test fun `the last days count today, and begin at midnight`() {
        val week = any.copy(days = 7)
        assertTrue(week.fits(recording("2026-12-19T00:00")))
        assertFalse(week.fits(recording("2026-12-18T23:59")))
        assertTrue(week.fits(recording("2026-12-25T23:59")))
        assertTrue(week.fits(recording("2027-03-01T10:00"))) // a clock that was ahead
        assertFalse(any.copy(days = 1).fits(recording("2026-12-24T23:59")))
        assertTrue(any.copy(days = 1).fits(recording("2026-12-25T00:00")))
    }

    @Test fun `dates include both days, and either may be open`() {
        val some = any.copy(from = day(12, 1), to = day(12, 3))
        val at = listOf("2026-11-30T23:59", "2026-12-01T00:00", "2026-12-03T23:59", "2026-12-04T00:00")
        assertEquals(listOf(false, true, true, false), at.map { some.fits(recording(it)) })
        assertEquals(listOf(false, true, true, true), at.map { some.copy(to = null).fits(recording(it)) })
        assertEquals(listOf(true, true, true, false), at.map { some.copy(from = null).fits(recording(it)) })
        // The last days win over dates that stayed behind.
        assertTrue(some.copy(days = 7).fits(recording("2026-12-24T10:00")))
    }

    @Test fun `it follows a name that changes`() {
        val s = any.copy(folder = "A", tags = listOf("x", "y"))
        assertEquals(s.copy(folder = "B"), s.with(Renaming(Named.FOLDER, "A", "B", emptyList())))
        assertEquals(s, s.with(Renaming(Named.FOLDER, "C", "B", emptyList())))
        assertEquals(s.copy(tags = listOf("z", "y")), s.with(Renaming(Named.TAG, "x", "z", emptyList())))
        assertEquals(s.copy(tags = listOf("y")), s.with(Renaming(Named.TAG, "x", "y", emptyList()))) // two tags became one
        assertEquals(s, s.with(Renaming(Named.TAG, "A", "B", emptyList()))) // a tag, not the folder
        // What was taken away stays in the condition.
        assertEquals(s, s.with(Renaming(Named.FOLDER, "A", null, emptyList())))
        assertEquals(s, s.with(Renaming(Named.TAG, "x", null, emptyList())))
        assertTrue(s.uses(Named.FOLDER, "A") && s.uses(Named.TAG, "y"))
        assertFalse(s.uses(Named.FOLDER, "x") || s.uses(Named.TAG, "A"))
    }

    @Test fun `it is read back as it was written`() {
        val full = SmartFolder("1", "Name ", "two words ", listOf("a", "b"), listOf("note"), "F", true, 0, day(1, 2), day(3, 4), 60, 120)
        assertEquals(full, SmartFolder.parse(JSONObject(full.toJson().toString())))
        assertEquals(full.copy(from = null, to = null, days = 30), SmartFolder.parse(full.copy(from = null, to = null, days = 30).toJson()))
        assertEquals(setOf("id", "name"), any.toJson().keys().asSequence().toSet())
        assertEquals(any, SmartFolder.parse(any.toJson()))
        for (broken in listOf("""{"name":"n"}""", """{"id":"s"}""", """{"id":"s","name":"n","tags":"a"}""")) {
            try {
                SmartFolder.parse(JSONObject(broken))
                fail(broken)
            } catch (_: org.json.JSONException) {
            }
        }
    }

    @Test fun `one that cannot be read or has no name is skipped`() {
        val all = SmartFolders.parseAll(JSONArray("""[{"id":"1","name":"good"}, {"id":"2"}, {"id":"3","name":" "}, "words", null]"""))
        assertEquals(listOf("good"), all.map { it.name })
        assertEquals(emptyList<SmartFolder>(), SmartFolders.parseAll(null))
    }

    @Test fun `saved, renamed and removed, and still there the next time`() {
        val store = store()
        assertNull(store.forBackup())
        store.save(SmartFolder("1", "one", favorite = true))
        store.save(SmartFolder("2", "two", days = 7))
        store.save(SmartFolder("1", "first", favorite = true))
        assertEquals(listOf("first", "two"), names(store))
        assertEquals(store.all.value, store().all.value)
        assertEquals(2, store.forBackup()!!.length())
        store.remove("1")
        assertEquals(listOf("two"), names(store()))
        store.remove("2")
        assertNull(store.forBackup())
        try {
            store.save(SmartFolder("3", " "))
            fail()
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(emptyList<String>(), names(store()))
    }

    @Test fun `what is not understood here stays in the file and goes to the backup`() {
        file.writeText("""{"v":1,"more":3,"folders":[{"id":"9","later":true},{"id":"1","name":"one","later":"x"}]}""")
        val store = store()
        assertEquals(listOf("one"), names(store))
        store.save(SmartFolder("2", "two", favorite = true))
        assertEquals(listOf("9", "1", "2"), (0 until written().length()).map { written().getJSONObject(it).getString("id") })
        assertEquals("x", written().getJSONObject(1).getString("later"))
        assertEquals(3, JSONObject(file.readText()).getInt("more"))
        assertTrue(store.forBackup()!!.getJSONObject(0).getBoolean("later"))
        assertFalse(File(tmp.root, "smart.json.bad").exists())
    }

    @Test fun `a file that is not JSON is put aside before it is written over`() {
        file.writeText("{broken")
        val store = store()
        assertEquals(emptyList<String>(), names(store))
        assertNull(store.forBackup())
        assertEquals("{broken", file.readText())
        store.save(SmartFolder("1", "one", favorite = true))
        val aside = File(tmp.root, "smart.json.bad")
        assertEquals("{broken", aside.readText())
        assertEquals(listOf("one"), names(store()))
        file.writeText("again")
        store.save(SmartFolder("2", "two", favorite = true))
        assertEquals("{broken", aside.readText())
        assertEquals(listOf("two"), names(store()))
    }

    @Test fun `a file that cannot be read is not written over`() {
        assertTrue(File(file, "inside").mkdirs()) // a folder where the file should be
        val store = store()
        assertNull(store.forBackup())
        try {
            store.save(SmartFolder("1", "one", favorite = true))
            fail()
        } catch (_: IOException) {
        }
        assertTrue(File(file, "inside").isDirectory)
        assertEquals(emptyList<String>(), names(store))
    }

    @Test fun `an id that is written twice is shown once`() {
        file.writeText("""{"v":1,"folders":[{"id":"1","name":"one"},{"id":"1","name":"other"}]}""")
        assertEquals(listOf("one"), names(store()))
    }

    @Test fun `what is brought adds, and replaces only when asked to`() {
        val store = store()
        store.save(SmartFolder("1", "one", days = 7))
        store.save(SmartFolder("2", "two", days = 7))
        val brought = listOf(
            SmartFolder("1", "uno", days = 30), // the same id
            SmartFolder("x", "two", days = 30), // the same name
            SmartFolder("3", "three", days = 30), SmartFolder("3", "three", days = 365),
        )
        store.merge(brought, over = false)
        assertEquals(listOf("1" to "one", "2" to "two", "3" to "three"), store.all.value.map { it.id to it.name })
        assertEquals(listOf(7, 7, 30), store.all.value.map { it.days })
        store.merge(brought, over = true)
        assertEquals(listOf("1" to "uno", "x" to "two", "3" to "three"), store.all.value.map { it.id to it.name })
        assertEquals(listOf(30, 30, 365), store.all.value.map { it.days })
        store.merge(emptyList(), over = true)
        assertEquals(3, store().all.value.size)
    }

    @Test fun `there is one for each place`() = assertSame(SmartFolders.of(tmp.root), SmartFolders.of(tmp.root))
}
