package app.hed.recorder

import app.hed.data.Recording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeTest {
    private fun rec(id: String, locked: Boolean = false, deletedAt: Long = 0, away: Boolean = false, copied: Boolean = false) = Recording(
        id, "meeting", id, 0, 60, 60, false, 48000, "audio.m4a", 1, false, null, "", false, locked, deletedAt, 0, 0, copied, 0, null, ByteArray(0), 0, away,
    )

    @Test fun `no second copy is waited for where the sound was removed`() {
        val all = listOf(rec("waits"), rec("copied", copied = true), rec("locked", locked = true), rec("trash", deletedAt = 5), rec("gone already", away = true))
        assertEquals(listOf("waits"), uncopied(all).map { it.id })
    }

    @Test fun `every recording is said to have a copy only when it does`() {
        val copied = listOf(rec("copied", copied = true), rec("trash", deletedAt = 5))
        assertTrue(allCopied(copied))
        assertFalse(allCopied(copied + rec("gone", away = true)))
        assertFalse(allCopied(copied + rec("locked", locked = true)))
    }

    @Test fun `only what a backup holds and nothing uses is offered`() {
        val all = listOf(rec("fine"), rec("not held"), rec("locked", locked = true), rec("trash", deletedAt = 5), rec("gone already", away = true), rec("being transcribed"))
        val held = setOf("fine", "locked", "trash", "gone already", "being transcribed")
        assertEquals(listOf("fine"), freeable(all, held, setOf("being transcribed")).map { it.id })
        assertEquals(emptyList<String>(), freeable(all, emptySet(), emptySet()).map { it.id })
    }
}
