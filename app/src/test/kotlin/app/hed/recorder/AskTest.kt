package app.hed.recorder

import app.hed.data.Recording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AskTest {
    private fun rec(id: String, title: String = id) = Recording(id, "meeting", title, 0, 1, 1, false, 48000, "a.m4a", 1, false, null, "", false, false, 0, 0, 0, false, 0, null, ByteArray(0), 0)

    @Test fun `what a dialog keeps belongs to one question, also after the recording has changed under it`() {
        assertEquals(Ask.Rename(rec("a", "one")).tag().hashCode(), Ask.Rename(rec("a", "two")).tag().hashCode())
        val all = listOf(Ask.Rename(rec("a")), Ask.Rename(rec("b")), Ask.Tags(listOf(rec("a"))), Ask.Tags(listOf(rec("b"))), Ask.Folder(listOf(rec("a"))), Ask.Template("a", null), Ask.Template("b", null))
        assertEquals(all.size, all.map { it.tag().hashCode() }.toSet().size)
    }

    @Test fun `erasing one recording is asked in words of its own, and 21 are many also where the language says one of them`() {
        assertEquals(R.string.erase_one_text, eraseText(1))
        for (count in listOf(2, 5, 21)) assertEquals(R.string.delete_text, eraseText(count))
    }

    @Test fun `the backup of now is not said to lose what is only in an earlier one`() {
        assertEquals(R.string.erase_one_backup, eraseBackupText(1, 0, on = true))
        assertNull(eraseBackupText(1, 1, on = true))
        assertEquals(R.string.delete_backup, eraseBackupText(3, 0, on = true))
        assertEquals(R.string.delete_backup, eraseBackupText(3, 2, on = true))
        assertNull(eraseBackupText(3, 3, on = true))
    }

    @Test fun `with no place on, no backup is said to be deleted`() {
        assertEquals(R.string.erase_backup_off, eraseBackupText(1, 0, on = false))
        assertEquals(R.string.erase_backup_off, eraseBackupText(3, 0, on = false))
        assertEquals(R.string.erase_backup_off, eraseBackupText(3, 2, on = false))
        assertNull(eraseBackupText(1, 1, on = false))
    }

    @Test fun `no second copy is promised for a recording whose sound was removed`() {
        assertEquals(R.string.copies_off, noCopyText(away = true))
        assertEquals(R.string.details_no_copy, noCopyText(away = false))
    }

    @Test fun `a new code is the same while its question is open and another one in the next question`() {
        for (ask in listOf<() -> Draft>({ Ask.LockCode(listOf("a")).draft }, { Ask.BackupKey(null).draft })) {
            val open = ask()
            val key = open.key
            open.written = true
            assertEquals(key, open.key)
            assertNotEquals(key, ask().key)
        }
    }

    @Test fun `a code is no part of what a question is, and is never said with it`() {
        val a = Ask.LockCode(listOf("a"), "old")
        val b = Ask.LockCode(listOf("a"), "old")
        a.draft.typed = "half"
        assertEquals(a, b)
        assertEquals("LockCode", a.toString())
        assertEquals("BackupKey", Ask.BackupKey("old").toString())
    }
}
