package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.channels.FileChannel
import java.util.concurrent.CancellationException

/** What leaves the phone for another device: all of it, or all but what was hidden. */
class OutgoingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val store by lazy { Store(tmp.newFolder("files")) }
    private val spec = AudioSpec(8_000, 1)
    private val id = "20260101-100000"

    /** One second. */
    private val sound = Wav.header(spec, 16_000) + ByteArray(16_000) { (it % 100).toByte() }
    private var renders = 0

    /** From a quarter of a second to half of one. */
    private val hide = Op(Op.Type.HIDE, 2_000, 4_000)

    private val transcript = Transcript(
        "model", 1,
        listOf(
            Paragraph(listOf(Word("שלום", 0, 100), Word("גלוי", 100, 200)), "1"),
            Paragraph(listOf(Word("סודי", 260, 480)), "2"),
        ),
        mapOf("1" to "דנה", "2" to "נסתר סודי"),
    )
    private val insight = Insight("model", 1, "כותרת סודי", Claim("תקציר סודי", listOf(300)), emptyList(), emptyList(), listOf(Task(Claim("משימה", listOf(0)), null, null, true, Task.State.ACCEPTED)), emptyList(), emptyList())
    private val written = Written(Written.Kind.EMAIL, "model", 1, "מייל סודי", listOf(Written.Block(Written.Sort.TEXT, "גוף סודי", listOf(300))))

    private fun recording(user: UserMeta = UserMeta(), markers: List<Marker> = emptyList(), title: String? = "שם ראשון", id: String = this.id): RecordingDir {
        val d = store.dir(id).also { it.dir.mkdirs() }
        val file = File(d.dir, "audio.wav").apply { writeBytes(sound) }
        d.peaks.writeBytes(byteArrayOf(1, 2, 3))
        d.done.writeAtomically(
            RecordingDir.Meta(Profile("meeting", spec, Container.WAV, 0, Input.MIC), 1_767_261_600_000, "UTC", title).toJson()
                .put("file", file.name).put("frames", 8_000).put("sha256", sha256(file)).put("bytes", file.length()).put("recovered", true)
                .put("markers", JSONArray(markers.map { JSONObject().put("frame", it.frame).put("text", it.text) }))
                .put("spans", JSONArray().put(JSONObject().put("e", "pause").put("frame", 100).put("t", 5))).toString(),
        )
        d.writeUser(user)
        return d
    }

    private fun texts(d: RecordingDir) {
        d.transcript.writeAtomically(transcript.toJson().toString())
        d.insight.writeAtomically(insight.toJson().toString())
        d.written.writeAtomically(Written.toJson(listOf(written)).toString())
    }

    /** The sound made anew is stood in for, with other bytes every time. */
    private fun outgoing(d: RecordingDir): Outgoing? = Snapshot.of(d)?.let { s ->
        Outgoing(s, s.name("פגישה"), "a.wav", "[…]", { true }) { _, _, _, use ->
            renders++
            val made = tmp.newFile().apply { writeBytes(Wav.header(spec, 16_000) + ByteArray(16_000) { renders.toByte() }) }
            use(made, Render.Made(8_000, byteArrayOf(9, 9)))
        }
    }

    private class Sent(val bytes: ByteArray, val json: JSONObject, val peaks: ByteArray, val sound: ByteArray)

    private fun send(o: Outgoing): Sent {
        val out = ByteArrayOutputStream()
        o.write(out, { false })
        val file = tmp.newFile().apply { writeBytes(out.toByteArray()) }
        return FileChannel.open(file.toPath()).use { ch ->
            val found = Embedded.read(ch, INCOMING_MOST)!!
            val audio = ByteArrayOutputStream().also { Embedded.restore(ch, found, it) }
            Sent(out.toByteArray(), found.json, found.peaks, audio.toByteArray())
        }
    }

    private fun Sent.says(word: String) = String(bytes, Charsets.UTF_8).contains(word)
    private fun Sent.user() = UserMeta.parse(json.getJSONObject("user").toString())

    @Test fun `only a whole recording that is here and open may leave`() {
        assertNotNull(outgoing(recording()))
        assertNull(outgoing(recording(UserMeta(locked = true))))
        assertNull(outgoing(recording(UserMeta(deletedAt = 5))))
        // Away: the mark is there and the sound is not.
        recording().let { d -> d.awayFile.writeText("{}"); File(d.dir, "audio.wav").delete(); assertNull(outgoing(d)); d.awayFile.delete() }
        recording().let { d -> d.done.delete(); assertNull(outgoing(d)) }
        recording().let { d -> File(d.dir, "shut").writeText(""); assertNull(outgoing(d)); File(d.dir, "shut").delete() }
        recording().let { d -> File(d.dir, "audio.wav").writeBytes("HEDLOCK1".toByteArray() + ByteArray(100)); assertNull(outgoing(d)) }
        recording().let { d -> d.user.writeText("{"); assertNull(outgoing(d)) }
        recording().let { d -> d.done.writeText("{"); assertNull(outgoing(d)) }
        assertNotNull(outgoing(recording()))
    }

    @Test fun `what is hidden is nowhere in what is sent`() {
        val markers = listOf(Marker(3_000, "ישן סודי"), Marker(6_000, "סימון גלוי"))
        val d = recording(UserMeta(edits = Edits(listOf(hide)), markers = listOf(Marker(2_500, "סימון סודי"), Marker(6_000, "סימון גלוי"))), markers)
        texts(d)
        val o = outgoing(d)!!
        assertTrue(o.hidden)
        assertNull(o.size)
        val sent = send(o)
        assertFalse(sent.says("סודי"))
        assertEquals(listOf(Marker(6_000, "סימון גלוי")), sent.user().markers)
        assertFalse(sent.json.has("insight"))
        assertFalse(sent.json.has("written"))
        val told = Transcript.parse(sent.json.getJSONObject("transcript").toString())
        assertEquals(listOf("שלום גלוי", "[…]"), told.paragraphs.map { it.text })
        assertEquals(mapOf("1" to "דנה"), told.names)
        assertTrue(sent.user().edits.isEmpty)
        assertArrayEquals(byteArrayOf(9, 9), sent.peaks)
        assertEquals(sent.sound.size.toLong(), sent.json.getLong("bytes"))
        assertEquals("pause", sent.json.getJSONArray("spans").getJSONObject(0).getString("e"))
    }

    @Test fun `a task that was refused stays on the phone`() {
        val d = recording()
        val refused = Task(Claim("משימה שנדחתה", listOf(0)), null, null, true, Task.State.REJECTED)
        d.insight.writeAtomically(insight.copy(tasks = insight.tasks + refused).toJson().toString())
        val o = outgoing(d)!!
        val sent = send(o)
        assertFalse(sent.says("שנדחתה"))
        assertEquals(insight, Insight.parse(sent.json.getJSONObject("insight").toString()))
        assertEquals(o.size, sent.bytes.size.toLong())
    }

    @Test fun `a marker at the very end goes with an end that is hidden`() {
        val d = recording(UserMeta(markers = listOf(Marker(8_000, "בקצה סודי")), edits = Edits(listOf(Op(Op.Type.HIDE, 6_000, 8_000)))))
        val sent = send(outgoing(d)!!)
        assertFalse(sent.says("סודי"))
        assertEquals(emptyList<Marker>(), sent.user().markers)
    }

    @Test fun `a deleted or reworded marker never leaves, in either shape`() {
        val markers = listOf(Marker(10, "נמחק"), Marker(20, "ניסוח ישן"))
        for (edits in listOf(Edits(), Edits(listOf(hide)))) {
            val sent = send(outgoing(recording(UserMeta("שם חדש", markers = listOf(Marker(20, "ניסוח חדש")), edits = edits), markers))!!)
            for (old in listOf("נמחק", "ישן", "ראשון")) assertFalse(old, sent.says(old))
            assertEquals(listOf(Marker(20, "ניסוח חדש")), sent.user().markers)
            assertEquals("שם חדש", sent.user().title)
            assertEquals(0, sent.json.getJSONArray("markers").length())
            assertFalse(sent.json.has("title"))
        }
    }

    @Test fun `with only cuts the sound goes as it is, with everything, and the cut can be undone there`() {
        val edits = Edits(listOf(Op(Op.Type.CUT, 2_000, 4_000), Op(Op.Type.LEVEL, value = 3.0), Op(Op.Type.FADE, value = 1.0)))
        val d = recording(UserMeta(edits = edits, positionMs = 700), listOf(Marker(3_000, "בתוך החתוך")))
        texts(d)
        val o = outgoing(d)!!
        assertTrue(o.cut)
        assertFalse(o.hidden)
        val sent = send(o)
        assertEquals(0, renders)
        assertEquals(o.size, sent.bytes.size.toLong())
        assertArrayEquals(sound, sent.sound)
        assertArrayEquals(byteArrayOf(1, 2, 3), sent.peaks)
        assertEquals(id, sent.json.getString("id"))
        assertEquals(edits, sent.user().edits)
        assertEquals(0L, sent.user().positionMs)
        assertEquals("שם ראשון", sent.user().title)
        assertEquals(listOf(Marker(3_000, "בתוך החתוך")), sent.user().markers)
        assertEquals(transcript, Transcript.parse(sent.json.getJSONObject("transcript").toString()))
        assertEquals(insight, Insight.parse(sent.json.getJSONObject("insight").toString()))
        assertEquals(listOf(written), Written.parse(sent.json.getJSONObject("written").toString()))
        assertTrue(sent.json.getBoolean("recovered"))
    }

    @Test fun `one made anew has an id of its own, the same for the same edits`() {
        val d = recording(UserMeta(edits = Edits(listOf(hide))))
        val first = send(outgoing(d)!!)
        val again = send(outgoing(d)!!)
        assertFalse(first.sound.contentEquals(again.sound))
        val made = first.json.getString("id")
        assertEquals(made, again.json.getString("id"))
        assertTrue(made, made.matches(Regex("[0-9]{8}-[0-9]{6}(-[0-9]+)?")))
        assertNotEquals(id, made)
        assertTrue(made.substringAfterLast('-').toLong() >= 1_000)
        val sha = d.readInfo().sha256
        assertEquals(made, madeId(id, sha, Edits(listOf(hide))))
        assertEquals(made, madeId("$id-1", sha, Edits(listOf(hide))))
        assertNotEquals(made, madeId(id, sha, Edits(listOf(Op(Op.Type.HIDE, 2_000, 4_001)))))
        assertNotEquals(made, madeId(id, sha, Edits(listOf(hide, Op(Op.Type.CUT, 0, 10)))))
        assertNotEquals(made, madeId(id, "0".repeat(64), Edits(listOf(hide))))
    }

    @Test fun `the name never comes from what was said`() {
        val d = recording(title = null)
        texts(d)
        assertEquals("פגישה", outgoing(d)!!.name)
        assertEquals("שם ראשון", outgoing(recording())!!.name)
        assertEquals("אחר", outgoing(recording(UserMeta("אחר")))!!.name)
    }

    @Test fun `what was made anew is taken in once, with its names and markers`() {
        val d = recording(UserMeta("ישיבה", "עבודה", listOf("א", "ב"), true, markers = listOf(Marker(6_000, "כאן")), edits = Edits(listOf(hide, Op(Op.Type.CUT, 7_000, 8_000)))))
        texts(d)
        val sent = send(outgoing(d)!!)
        val phone = Store(tmp.newFolder("other"))
        val cache = tmp.newFolder("cache")
        val file = tmp.newFile().apply { writeBytes(sent.bytes) }
        FileChannel.open(file.toPath()).use { ch ->
            val found = Embedded.read(ch, INCOMING_MOST)!!
            val json = incoming(found)!!
            assertTrue(phone.rebuild(cache, json, found.peaks, { Embedded.restore(ch, found, it) }))
            assertFalse(phone.rebuild(cache, json, found.peaks, { Embedded.restore(ch, found, it) }))
        }
        val there = phone.dir(sent.json.getString("id"))
        assertEquals(sent.user(), there.readUser())
        assertEquals(listOf("א", "ב"), there.readUser().tags)
        assertEquals(Edits(listOf(Op(Op.Type.CUT, 7_000, 8_000))), there.readUser().edits)
        assertEquals(listOf(Marker(6_000, "כאן")), there.readUser().markers)
        assertEquals("ישיבה", there.readUser().title)
        assertEquals("[…]", there.readTranscript()!!.paragraphs[1].text)
    }

    @Test fun `changed since it was looked at, nothing of it leaves`() {
        for (user in listOf(UserMeta(locked = true), UserMeta(deletedAt = 1), UserMeta(edits = Edits(listOf(hide))), UserMeta("אחר"))) {
            val d = recording()
            val o = outgoing(d)!!
            d.writeUser(user)
            val out = ByteArrayOutputStream()
            assertThrows(Outgoing.Changed::class.java) { o.write(out, { false }) }
            assertEquals(0, out.size())
        }
        // Where listening got to is not a change.
        val d = recording()
        val o = outgoing(d)!!
        d.writePosition(900)
        send(o)
    }

    @Test fun `a transfer that is given up stops`() {
        val o = outgoing(recording())!!
        val out = ByteArrayOutputStream()
        assertThrows(CancellationException::class.java) { o.write(out, { out.size() > 0 }) }
        assertTrue(out.size() < o.size!!)
    }

    @Test fun `one that goes as it is tells how far it got`() {
        val told = ArrayList<Float>()
        outgoing(recording())!!.write(ByteArrayOutputStream(), { false }) { told += it }
        assertTrue(told.first() < 1f)
        assertEquals(told.sorted(), told)
        assertEquals(1f, told.last())
    }

    @Test fun `the length is known to the byte before anything is written`() {
        val head = "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + ByteArray(34) { 7 }
        val sounds = mapOf(Container.WAV to sound, Container.M4A to ByteArray(300), Container.FLAC to head + ByteArray(90), Container.MP3 to ByteArray(301), Container.OGG to ByteArray(302))
        for ((container, bytes) in sounds) for (more in 0..1) {
            val audio = tmp.newFile().apply { writeBytes(bytes) }
            val json = ("{}" + " ".repeat(more)).toByteArray()
            val out = ByteArrayOutputStream()
            Embedded.write(json, byteArrayOf(1, 2), audio, container, out)
            assertEquals("$container", out.size().toLong(), Embedded.size(json, byteArrayOf(1, 2), audio.length(), container))
        }
    }
}
