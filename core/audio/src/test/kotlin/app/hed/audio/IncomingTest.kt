package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

/** A file that says it is a recording of ours may have been made by anybody. */
class IncomingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val id = "20260101-100000"
    private val spec = AudioSpec(8_000, 1)
    private val sound = Wav.header(spec, 200) + ByteArray(200) { it.toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(sound).joinToString("") { "%02x".format(it) }

    private fun description() = RecordingDir.Meta(Profile("meeting", spec, Container.WAV, 0, Input.MIC), 5, "UTC", "שם").toJson()
        .put("id", id).put("file", "audio.wav").put("frames", 100).put("sha256", sha).put("bytes", sound.size).put("recovered", false)
        .put("markers", JSONArray()).put("spans", JSONArray()).put("user", UserMeta("שם").toJson())

    private fun found(json: JSONObject) = Embedded.Found(json, ByteArray(2), listOf(0L to sound.size.toLong()))

    private fun take(json: JSONObject): RecordingDir {
        val store = Store(tmp.newFolder())
        assertTrue(store.rebuild(tmp.newFolder(), incoming(found(json))!!, ByteArray(2), { it.write(sound, 0, sound.size) }))
        return store.dir(id)
    }

    private fun <T> open(bytes: ByteArray, block: (FileChannel) -> T) = FileChannel.open(tmp.newFile().apply { writeBytes(bytes) }.toPath()).use(block)

    @Test fun `a description longer than the file or than the limit is not read`() {
        val audio = tmp.newFile().apply { writeBytes(sound) }
        val whole = ByteArrayOutputStream().also { Embedded.write(description().toString().toByteArray(), ByteArray(2), audio, Container.WAV, it) }.toByteArray()
        open(whole) { assertNotNull(Embedded.read(it, INCOMING_MOST)) }
        open(whole) { assertNull(Embedded.read(it, 100)) }
        // It promises 30 MB, which is under the limit and far more than there is.
        val liar = whole.clone().also { ByteBuffer.wrap(it, sound.size + 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(30 shl 20) }
        open(liar) { assertNull(Embedded.read(it, INCOMING_MOST)) }
        // Something after the block is told, so that nothing is cut off with it.
        open(whole) { assertTrue(Embedded.read(it)!!.last) }
        open(whole + "LIST".toByteArray() + byteArrayOf(2, 0, 0, 0, 1, 2)) { assertFalse(Embedded.read(it)!!.last) }
    }

    /** The length of an ID3 tag, seven bits in each byte. */
    private fun tagLength(n: Int) = byteArrayOf((n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(), (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())

    @Test fun `an MP3 whose tag somebody wrote again is not cut in the middle of it`() {
        val audio = tmp.newFile().apply { writeBytes(byteArrayOf(-1, -5, 100, 0) + ByteArray(300) { it.toByte() }) }
        val whole = ByteArrayOutputStream().also { Embedded.write(description().toString().toByteArray(), ByteArray(2), audio, Container.MP3, it) }.toByteArray()
        val end = whole.size - audio.length().toInt()
        fun kept(file: ByteArray) = open(file) { ch ->
            val found = Embedded.read(ch, INCOMING_MOST)!!
            ByteArrayOutputStream().also { Embedded.restore(ch, found, it) }.toByteArray()
        }
        assertArrayEquals(audio.readBytes(), kept(whole))
        // Ours is still the first frame, and the tag goes on after it: with room for more, or with what the other program added.
        val longer = whole.copyOfRange(0, end) + ByteArray(32) + whole.copyOfRange(end, whole.size)
        tagLength(end - 10 + 32).copyInto(longer, 6)
        // The same as a program of the older version writes it, which counts the frame in whole bytes.
        val older = longer.clone().also { it[3] = 3 }
        ByteBuffer.wrap(older).putInt(14, end - 20)
        for (other in listOf(longer, older)) {
            // Still known as ours, so it is "already here" while its recording is. Nothing of it is cut off.
            open(other) { assertEquals(id, Embedded.read(it, INCOMING_MOST)!!.json.getString("id")) }
            assertArrayEquals(other, kept(other))
            // With no recording here it comes in as any file, not as the one it was.
            open(other) { assertNull(incoming(Embedded.read(it, INCOMING_MOST)!!)) }
        }
    }

    @Test fun `nothing that says it is closed gets in, and what gets in can be read`() {
        val json = description().put("closed", "junk, not even base64 !!")
        json.getJSONObject("user").put("closed", "QUJD").put("locked", true)
        json.put("transcript", Transcript("m", 1, listOf(Paragraph(listOf(Word("מילה", 0, 10))))).toJson().put("closed", "QUJD"))
        json.put("unknown", JSONObject().put("closed", "x"))
        val out = incoming(found(json))!!
        assertFalse(out.toString().contains("closed"))
        assertFalse(out.has("unknown"))
        val d = take(json)
        assertFalse(d.readUser().locked)
        assertNull(d.readUser().shut)
        assertEquals("שם", d.readInfo().meta.title)
        assertEquals("מילה", d.readTranscript()!!.paragraphs[0].text)
    }

    @Test fun `not locked and not in the trash, only the texts that can be read, and nothing agreed to`() {
        val json = description().put("user", UserMeta("שם", locked = true, deletedAt = 7).toJson())
        json.put("transcript", JSONObject().put("v", 1)).put("insight", "not even an object").put("written", JSONObject().put("email", JSONObject()))
        take(json).let { d ->
            assertFalse(d.readUser().locked)
            assertEquals(0L, d.readUser().deletedAt)
            assertFalse(d.transcript.exists())
            assertFalse(d.insight.exists())
            assertFalse(d.written.exists())
        }
        val tasks = Task.State.entries.map { Task(Claim("משימה ${it.name}", listOf(0)), null, null, true, it) }
        json.put("insight", Insight("m", 1, "כותרת", null, emptyList(), emptyList(), tasks, emptyList(), emptyList()).toJson())
        val states = take(json).readInsight()!!.tasks.map { it.state }
        assertEquals(listOf(Task.State.SUGGESTED, Task.State.SUGGESTED, Task.State.SUGGESTED, Task.State.REJECTED), states)
    }

    @Test fun `numbers that make no sense, a name that does not match and a wrong length are not taken`() {
        assertNotNull(incoming(found(description())))
        fun no(change: (JSONObject) -> Unit) = assertNull(description().also(change).toString(), incoming(found(description().also(change))))
        no { it.put("rate", 0) }
        no { it.put("rate", 400_000) }
        no { it.put("channels", 0) }
        no { it.put("channels", 9) }
        no { it.put("frames", 0) }
        no { it.put("file", "audio.m4a") }
        no { it.put("file", "../audio.wav") }
        no { it.put("bytes", sound.size - 1) }
        no { it.put("zone", "nowhere") }
        no { it.remove("sha256") }
        no { it.remove("id") }
        no { it.remove("user") }
        no { it.getJSONObject("user").put("edits", JSONArray().put(JSONObject().put("op", "erase"))) }
    }

    @Test fun `everything the owner made comes back`() {
        val d = RecordingDir(tmp.newFolder(id))
        File(d.dir, "audio.wav").writeBytes(sound)
        d.peaks.writeBytes(byteArrayOf(1, 2, 3))
        val spans = JSONArray().put(JSONObject().put("e", "pause").put("frame", 7).put("t", 9))
        d.done.writeAtomically(description().apply { remove("id"); remove("user") }.put("markers", JSONArray().put(JSONObject().put("frame", 3).put("text", "ראשון"))).put("spans", spans).toString())
        val user = UserMeta("ישיבה", "עבודה", listOf("א"), true, markers = listOf(Marker(5, "כאן"), Marker(9, null)), edits = Edits(listOf(Op(Op.Type.CUT, 1, 9), Op(Op.Type.HIDE, 20, 30), Op(Op.Type.LEVEL, value = 2.5))))
        d.writeUser(user)
        val copy = ByteArrayOutputStream().also { Embedded.write(d, d.readInfo(), it) }.toByteArray()
        val phone = Store(tmp.newFolder("other"))
        open(copy) { ch ->
            val found = Embedded.read(ch, INCOMING_MOST)!!
            assertTrue(phone.rebuild(tmp.newFolder("cache"), incoming(found)!!, found.peaks, { Embedded.restore(ch, found, it) }))
        }
        val there = phone.dir(id)
        assertEquals(user, there.readUser())
        assertEquals(d.readInfo(), there.readInfo())
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(there.readPeaks()))
        assertEquals(spans.toString(), JSONObject(there.done.readText()).getJSONArray("spans").toString())
    }
}
