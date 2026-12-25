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
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What goes into a new recording made of others, what a file gives back to one that is here, and what of a hidden end stays. */
class MakingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val store by lazy { Store(tmp.newFolder("files")) }
    private val spec = AudioSpec(8_000, 1)
    private val id = "20260101-100000"

    /** One second. */
    private val sound = Wav.header(spec, 16_000) + ByteArray(16_000) { (it % 100).toByte() }
    private val hide = Op(Op.Type.HIDE, 2_000, 4_000)

    private fun recording(user: UserMeta = UserMeta(), markers: List<Marker> = emptyList(), title: String? = null, id: String = this.id): RecordingDir {
        val d = store.dir(id).also { it.dir.mkdirs() }
        val file = File(d.dir, "audio.wav").apply { writeBytes(sound) }
        d.done.writeAtomically(
            RecordingDir.Meta(Profile("meeting", spec, Container.WAV, 0, Input.MIC), 1_767_261_600_000, "UTC", title).toJson()
                .put("file", file.name).put("frames", 8_000).put("sha256", sha256(file)).put("bytes", file.length()).put("recovered", false)
                .put("markers", JSONArray(markers.map { JSONObject().put("frame", it.frame).put("text", it.text) })).put("spans", JSONArray()).toString(),
        )
        d.writeUser(user)
        return d
    }

    @Test fun `a marker inside a hidden part does not go into what is made of it`() {
        val one = recording(UserMeta(markers = listOf(Marker(2_000, "בתחילת המוסתר"), Marker(3_999, "בסוף המוסתר"), Marker(4_000, "אחרי"))))
        // The second one has them as the recorder left them.
        val two = recording(markers = listOf(Marker(1_000, "גלוי"), Marker(7_000, "מוסתר עד הסוף")), id = "20260101-110000")
        val parts = listOf(one to Edits(listOf(hide, Op(Op.Type.CUT, 0, 1_000))), two to Edits(listOf(Op(Op.Type.HIDE, 6_000, 8_000))))
        assertEquals(listOf(Marker(3_000, "אחרי"), Marker(8_000, "גלוי")), carried(parts, parts.map { it.first.readInfo() }, 8_000))
    }

    @Test fun `with a hidden part a new recording is not named by the summary`() {
        val d = recording()
        val cut = Edits(listOf(Op(Op.Type.CUT, 2_000, 4_000)))
        val hidden = Edits(listOf(hide))
        // The list shows the title of the summary, which was made with all the words.
        assertEquals("הפיטורים של דנה", d.nameToPassOn("הפיטורים של דנה", listOf(cut)))
        assertNull(d.nameToPassOn("הפיטורים של דנה", listOf(cut, hidden)))
        // A name that was given goes: by the file it came from, or by the owner.
        assertEquals("שם ראשון", recording(title = "שם ראשון").nameToPassOn("שם ראשון", listOf(hidden)))
        assertEquals("ישיבה", recording(UserMeta("ישיבה"), title = "שם ראשון").nameToPassOn("ישיבה", listOf(hidden)))
    }

    /** The sound of [d] is only in a backup. */
    private fun away(d: RecordingDir) {
        store.markAway(d, Away(1, d.readInfo().sha256, sound.size.toLong(), 1, "vault", emptyList()))
        store.dropSound(d)
    }

    @Test fun `the file of one in the trash whose sound is away takes it out of the trash`() {
        val cache = tmp.newFolder("cache")
        val d = recording(UserMeta("שם", deletedAt = 7))
        away(d)
        // Other sound under the same name: nothing of the one here changes.
        assertNull(takenBack(store, cache, d) { it.write(ByteArray(10), 0, 10) })
        assertEquals(7L, d.readUser().deletedAt)
        assertFalse(d.hasSound)
        assertEquals(Making.Imported.Done(id, back = true), takenBack(store, cache, d) { it.write(sound, 0, sound.size) })
        assertEquals(0L, d.readUser().deletedAt)
        assertEquals("שם", d.readUser().title)
        assertArrayEquals(sound, File(d.dir, "audio.wav").readBytes())
        assertFalse(d.awayFile.exists())
        // With its sound here there is nothing to bring, and one that is in the trash stays there.
        d.writeUser(UserMeta(deletedAt = 7))
        assertEquals(Making.Imported.Here(id), takenBack(store, cache, d) { it.write(sound, 0, sound.size) })
        assertEquals(7L, d.readUser().deletedAt)
    }

    @Test fun `a rule that brings the file of one in the trash leaves it there as it was`() {
        val cache = tmp.newFolder("cache")
        val d = recording(UserMeta(deletedAt = 7))
        away(d)
        assertEquals(Making.Imported.Here(id), takenBack(store, cache, d, byItself = true) { it.write(sound, 0, sound.size) })
        assertEquals(7L, d.readUser().deletedAt)
        assertFalse(d.hasSound)
        assertTrue(d.awayFile.exists())
        // Out of the trash, a rule gives it its sound back as before.
        d.writeUser(UserMeta())
        assertEquals(Making.Imported.Done(id, back = true), takenBack(store, cache, d, byItself = true) { it.write(sound, 0, sound.size) })
    }

    @Test fun `sound that comes back is told apart from a new recording, and never goes into a locked one`() {
        val cache = tmp.newFolder("cache")
        val d = recording()
        away(d)
        File(d.dir, "shut").writeText("")
        assertEquals(Making.Imported.Here(id), takenBack(store, cache, d) { it.write(sound, 0, sound.size) })
        assertFalse(d.hasSound)
        File(d.dir, "shut").delete()
        assertEquals(Making.Imported.Done(id, back = true), takenBack(store, cache, d) { it.write(sound, 0, sound.size) })
        assertTrue(d.hasSound)
    }

    private fun samples(f: File) = openSound(f).use { s ->
        val out = ArrayList<Short>()
        val b = ShortArray(512)
        while (true) {
            val n = s.read(b, b.size)
            if (n < 0) break
            for (i in 0 until n) out += b[i]
        }
        out
    }

    @Test fun `what is hidden up to the end covers also what the decoder gives after it`() {
        // The file gives 8000 samples and the recording says it has 7000, as with a compressed one.
        val loud = ByteBuffer.allocate(16_000).order(ByteOrder.LITTLE_ENDIAN).also { b -> repeat(8_000) { b.putShort(if (it % 2 == 0) 20_000 else -20_000) } }.array()
        val file = File(tmp.root, "long.wav").apply { writeBytes(Wav.header(spec, 16_000) + loud) }
        val out = File(tmp.root, "made.wav")
        Render.run(listOf(Render.Part(file, 7_000, Edits(listOf(Op(Op.Type.HIDE, 6_000, 7_000))))), Profile(Profile.EDITED, spec, Container.WAV, 0, Input.MIC), out, null, { false }) {}
        val left = samples(out)
        assertTrue(left.take(6_000).all { kotlin.math.abs(it.toInt()) == 20_000 })
        assertTrue(left.drop(6_000).all { kotlin.math.abs(it.toInt()) <= 3_000 })
    }

    @Test fun `a word after the end is hidden with the end`() {
        // 7000 samples are 875 ms. The last word was heard in what the decoder gave after them.
        val t = Transcript("m", 1, listOf(Paragraph(listOf(Word("גלוי", 0, 100), Word("סוף", 800, 900))), Paragraph(listOf(Word("אחרי", 900, 950)))))
        for (hidden in listOf(Op(Op.Type.HIDE, 6_000, 7_000), Op(Op.Type.HIDE, 6_000, 7_300))) {
            val told = t.edited(Edits(listOf(hidden)), 7_000, 8_000, "[…]")
            assertEquals(listOf("גלוי […]", "[…]"), told.paragraphs.map { it.text })
        }
        // Also when all of what was chosen is after it.
        assertEquals(listOf("גלוי סוף", "[…]"), t.edited(Edits(listOf(Op(Op.Type.HIDE, 7_100, 7_900))), 7_000, 8_000, "[…]").paragraphs.map { it.text })
        // One that ends before the end of the recording ends there.
        assertEquals(listOf("גלוי […]", "אחרי"), t.edited(Edits(listOf(Op(Op.Type.HIDE, 6_000, 6_900))), 7_000, 8_000, "[…]").paragraphs.map { it.text })
    }
}
