package app.hed.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A model file in small: the same layout, with two words and two parts. */
class ModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ByteArrayOutputStream.int(vararg v: Int) = v.forEach { write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(it).array()) }

    private fun head() = ByteArrayOutputStream().also { it.int(0x67676d6c, 51866, 1500, 1280, 20, 32, 448, 1280, 20, 4, 128, 1) }.toByteArray()

    /** One part: how many sides, the length of its name, the kind of number, the sides, the name and the numbers. */
    private fun part(type: Int, bytes: Int, vararg sides: Int) = ByteArrayOutputStream().also { o ->
        o.int(sides.size, 4, type)
        sides.forEach { o.int(it) }
        o.write("part".toByteArray())
        o.write(ByteArray(bytes))
    }.toByteArray()

    private val words = ByteArrayOutputStream().also { o ->
        o.int(1, 2) // the sound filters: one row of two
        o.int(0, 0)
        o.int(2) // two words
        o.int(3)
        o.write("abc".toByteArray())
        o.int(2)
        o.write("de".toByteArray())
    }.toByteArray()

    private val first = part(0, 3 * 2 * 4, 3, 2) // F32
    private val second = part(8, 2 * 34, 64) // Q8_0: 34 bytes for every 32 numbers
    private val good = head() + words + first + second

    private fun file(b: ByteArray) = tmp.newFile().also { it.writeBytes(b) }
    private fun here(b: ByteArray) = whole(file(b), parts = 2)

    @Test fun `a whole file passes`() = assertTrue(here(good))

    @Test fun `a file that was cut anywhere does not`() {
        assertFalse("inside the last part", here(good.copyOf(good.size - 1)))
        assertFalse("inside the beginning of a part", here(good.copyOf(good.size - second.size + 6)))
        assertFalse("inside the words", here(good.copyOf(48 + words.size - 1)))
        assertFalse("the first bytes only", here(good.copyOf(48)))
        assertFalse("nothing", here(ByteArray(0)))
        assertFalse("between one part and the next", here(good.copyOf(good.size - second.size)))
    }

    @Test fun `a kind of number that is not known passes, and a length below zero does not`() {
        assertTrue(here(head() + words + first + part(30, 5, 64)))
        val bad = ByteArrayOutputStream().also { it.int(1, -5, 0, 1) }.toByteArray()
        assertFalse(here(head() + words + first + bad))
    }

    private fun receive(from: InputStream, sha256: String? = null): File = tmp.newFile().also { receive(from, it, -1, sha256, { false }, {}, parts = 2) }

    /** As a slow source gives it. */
    private fun slowly(b: ByteArray) = object : FilterInputStream(ByteArrayInputStream(b)) {
        override fun read(to: ByteArray) = super.read(to, 0, minOf(1, to.size))
    }

    @Test fun `a source that gives a byte at a time is taken in full`() = assertArrayEquals(good, receive(slowly(good)).readBytes())

    @Test fun `an empty source, a cut one and one of another shape are refused`() {
        assertThrows(Model.NotModel::class.java) { receive(ByteArrayInputStream(ByteArray(0))) }
        assertThrows(Model.NotModel::class.java) { receive(ByteArrayInputStream(good.copyOf(47))) }
        assertThrows(Model.NotModel::class.java) { receive(ByteArrayInputStream(good.copyOf(good.size - 1))) }
        assertThrows(Model.NotModel::class.java) { receive(slowly(good.copyOf().also { it[36] = 6 })) }
    }

    /** With hed.model in local.properties: a real model, or a folder of them, passes. */
    @Test fun `a real model is all here`() {
        val at = System.getProperty("hed.model")?.let(::File)
        assumeTrue(at != null)
        val all = if (at!!.isDirectory) at.listFiles { f -> f.extension == "bin" }.orEmpty().toList() else listOf(at)
        assertTrue(all.isNotEmpty())
        all.forEach { assertTrue(it.name, whole(it)) }
    }
}
