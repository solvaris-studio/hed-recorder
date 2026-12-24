package app.hed.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.util.Random

class ProjectTest {
    @Test fun `only the files of this project`() {
        for (f in Project.File.entries) assertTrue(Project.allows(f.url))
        assertTrue(Project.allows("https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=a"))
        for (bad in listOf(
            "http://github.com/solvaris-studio/hed-recorder/releases/download/models-1/a", "https://github.com/other/hed-recorder/releases/download/models-1/a",
            "https://github.com/solvaris-studio/hed-recorder/releases/download/models-1/../../../../../x", "https://github.com/solvaris-studio/hed-recorder/releases/download/models-1/%2e%2e/x",
            "https://github.com.evil.example/solvaris-studio/hed-recorder/releases/download/models-1/a", "https://a@github.com/solvaris-studio/hed-recorder/releases/download/models-1/a",
            "https://github.com:444/solvaris-studio/hed-recorder/releases/download/models-1/a", "https://raw.githubusercontent.com/a", "file:///a", "",
        )) assertFalse(bad, Project.allows(bad))
    }

    @Test fun `a newer version is the largest number, and other tags are not versions`() {
        assertEquals("0.12.0", Project.newer(listOf("models-1", "v0.9.0", "v0.12.0", "v0.11.5", "v9"), "0.11.0"))
        assertEquals("0.11.10", Project.newer(listOf("v0.11.9", "v0.11.10"), "0.11.9"))
        assertNull(Project.newer(listOf("v0.11.0", "models-7"), "0.11.0"))
        assertNull(Project.newer(emptyList(), "0.11.0"))
        assertNull(Project.newer(listOf("v1.0.0/../../evil"), "0.11.0"))
    }

    private val all = ByteArray(200_000).also(Random(1)::nextBytes)

    /** Breaks after [after] bytes, with an error or as if the file ended. */
    private fun breaking(at: Long, after: Int, quiet: Boolean) = object : InputStream() {
        var i = at.toInt()
        override fun read() = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (i >= at + after) if (quiet) return -1 else throw IOException("gone")
            return minOf(len, (at + after).toInt() - i, all.size - i).also { all.copyInto(b, off, i, i + it); i += it }
        }
    }

    @Test fun `goes on from where it broke`() {
        for (quiet in listOf(true, false)) {
            val from = mutableListOf<Long>()
            val got = Steady(all.size.toLong(), wait = {}) { at -> from += at; breaking(at, 30_000, quiet) }.readBytes()
            assertArrayEquals(all, got)
            assertEquals(listOf(0L, 30_000L, 60_000L, 90_000L, 120_000L, 150_000L, 180_000L), from)
        }
    }

    @Test fun `gives up when nothing comes, and at once when it was refused`() {
        var n = 0
        assertThrows(Gate.Away::class.java) { Steady(10, wait = {}) { n++; throw IOException("away") }.read() }
        assertEquals(6, n)
        n = 0
        assertThrows(Gate.Refused::class.java) { Steady(10, wait = {}) { n++; throw Gate.Refused(404) }.read() }
        assertEquals(1, n)
        assertThrows(Gate.NotWifi::class.java) { Steady(10, wait = {}, go = { throw Gate.NotWifi() }) { throw AssertionError() }.read() }
    }
}
