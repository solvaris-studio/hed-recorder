package app.hed.audio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightTest {
    @Test fun aNameIsNotTheEndOfAnotherWord() {
        assertEquals("יוסי נסע עם ירדן, ואמר ליוסי ושיוסי בא. יוסית", rename("דן נסע עם ירדן, ואמר לדן ושדן בא. יוסית", "דן", "יוסי"))
        assertEquals("Noa and Speaker 12", rename("Speaker 1 and Speaker 12", "Speaker 1", "Noa"))
    }

    @Test fun aWrittenTextComesBackFromItsFile() {
        val w = Written(Written.Kind.LESSON, "home", 5, "כותרת", listOf(Written.Block(Written.Sort.HEADING, "חלק", emptyList()), Written.Block(Written.Sort.POINT, "נקודה", listOf(1200)), Written.Block(Written.Sort.QUESTION, "למה?", listOf(7))), "ab")
        assertEquals(listOf(w), Written.parse(Written.toJson(listOf(w)).toString()))
        assertEquals("חלק\n- נקודה\n\n1. למה?", w.plain())
        // One that this version does not know does not take the others with it.
        assertEquals(listOf(w), Written.parse(Written.toJson(listOf(w)).put("email", org.json.JSONObject().put("title", "x")).toString()))
    }

    private val lines = listOf(Said("1", "נפגש ביום שני.", 0, 900), Said("2", "אני אביא את הדוח.", 1000, 2500), Said(null, "מעולה, סגרנו.", 3000, 4000))
    private fun answer(tasks: String = "[]", points: String = "[]") = JSONObject(
        """{"title":"דוח","gist":"נפגשים","gistLines":[0,8],"points":$points,"decisions":[],"tasks":$tasks,"chapters":[{"line":0,"title":"פגישה"},{"line":9,"title":"אין"}],"topics":["דוח"," ","דוח"]}""",
    )

    @Test fun `every claim has a place, and one that names no line is dropped`() {
        val i = Insight.of(answer(points = """[{"text":"נפגשים בשני","lines":[0]},{"text":"המצאה","lines":[]},{"text":"המצאה","lines":[7,-1]},{"text":"סגרנו","lines":[2,2]},{"text":" ","lines":[1]}]"""), lines, "m", 1)
        assertEquals(listOf("נפגשים בשני" to listOf(0), "סגרנו" to listOf(3000)), i.points.map { it.text to it.at })
        assertEquals(listOf(Claim("פגישה", listOf(0))), i.chapters)
        assertEquals(Claim("נפגשים", listOf(0)), i.gist)
        assertNull(Insight.of(answer().put("gistLines", org.json.JSONArray()), lines, "m", 1).gist)
        assertEquals(listOf("דוח"), i.topics)
        assertEquals(i, Insight.parse(i.toJson().toString()))
    }

    @Test fun `a name given later reaches the summary`() {
        val i = Insight.of(answer("""[{"text":"דובר 1 יביא את הדוח לדובר 12","who":"דובר 1","lines":[1]}]"""), lines, "m", 1).renamed("דובר 1", "דנה $1")
        assertEquals("דנה $1 יביא את הדוח לדובר 12" to "דנה $1", i.tasks[0].let { it.claim.text to it.who })
    }

    @Test fun `what was cut out is not summarized, and the times stay`() {
        val t = Transcript("m", 1, listOf(Paragraph(listOf(Word("שלום", 0, 400), Word("לכולם.", 500, 900))), Paragraph(listOf(Word("סוד", 2000, 2400))), Paragraph(listOf(Word("סוף", 5000, 5400)))))
        val kept = t.kept(Edits(listOf(Op(Op.Type.CUT, 1500 * 16, 3000 * 16))), 6000L * 16, 16_000)
        assertEquals(listOf(0 to "שלום לכולם.", 5000 to "סוף"), kept.said().map { it.from to it.text })
    }

    @Test fun `a damaged claim in the file does not take the others along`() {
        val o = Insight.of(answer(points = """[{"text":"נפגשים","lines":[0]}]"""), lines, "m", 1).toJson()
        o.getJSONArray("points").put(JSONObject("""{"text":"בלי מקום","at":[]}"""))
        assertEquals(1, Insight.parse(o.toString()).points.size)
    }

    @Test fun `a task keeps what the owner decided`() {
        val t = """[{"text":"להביא את הדוח","who":"דנה","when":"","due":"2026-12-28","lines":[1],"sure":true},{"text":"לקבוע פגישה","who":"","due":"מחר","lines":[0],"sure":false}]"""
        val first = Insight.of(answer(t), lines, "m", 1)
        assertEquals(listOf(null, "2026-12-28"), first.tasks.map { it.due })
        assertEquals(listOf(null, "דנה"), first.tasks.map { it.who })
        assertTrue(first.tasks.all { it.state == Task.State.SUGGESTED })
        val decided = first.mark(first.tasks[1], Task.State.DONE).mark(first.tasks[0], Task.State.REJECTED)
        val again = Insight.of(answer("""[{"text":"דנה צריכה להביא את הדוח","lines":[1]},{"text":"לקבוע פגישה ביום שני","lines":[0]},{"text":"להזמין קפה","lines":[2]}]"""), lines, "n", 2).carry(decided)
        assertEquals(listOf(Task.State.REJECTED, Task.State.DONE, Task.State.SUGGESTED), again.tasks.map { it.state })
        // Accepted once, it does not vanish because the computer did not see it the second time.
        assertEquals(listOf("להביא את הדוח"), Insight.of(answer(), lines, "n", 2).carry(decided).tasks.map { it.claim.text })
    }

    @Test fun `signs that turn the screen around are taken out`() = assertEquals("א ב", Insight.clean("\u202Eא\n\u200F ב\u0000", 10))

    private fun word(text: String, from: Int, to: Int) = Word(text, from, to)
    private val talk = listOf(word("שלום", 0, 400), word("לכם.", 450, 900), word("היי,", 1000, 1300), word("מה", 1350, 1500), word("נשמע?", 1550, 2000), word("בסדר.", 2100, 2600))

    @Test fun `a new speaker begins a new paragraph, at the end of a sentence`() {
        // The turn begins 200 ms early and ends one word late.
        val t = Transcript.of("m", 1, talk, listOf(0..2600), listOf(Turn(0, 600, "1"), Turn(600, 2000, "2"), Turn(2050, 2600, "1")))
        assertEquals(listOf("1" to "שלום לכם.", "2" to "היי, מה נשמע?", "1" to "בסדר."), t.paragraphs.map { it.speaker to it.text })
        assertEquals(t, Transcript.parse(t.name("2", "נועה").name("2", "").toJson().toString()))
        assertTrue(Transcript.of("m", 1, talk, listOf(0..2600), listOf(Turn(0, 2600, "1"))).speakers.isEmpty())
    }

    @Test fun `names stay with the person when the numbers change`() {
        val turns = listOf(Turn(0, 950, "1"), Turn(950, 2050, "2"), Turn(2050, 2600, "1"))
        val old = Transcript.of("m", 1, talk, listOf(0..2600), turns).name("2", "נועה")
        val new = Transcript.of("n", 2, talk, listOf(0..2600), turns.map { it.copy(speaker = if (it.speaker == "1") "2" else "1") })
        assertEquals(mapOf("1" to "נועה"), new.carry(old).names)
        // The phone does not tell people apart, and what was known stays.
        assertEquals(listOf("דובר 1", "נועה"), Transcript.of("p", 3, talk, listOf(0..2600)).copy(paragraphs = old.paragraphs.map { Paragraph(it.words) }).carry(old).named { "דובר $it" }.speakers)
        // Somebody the owner placed stays with them.
        val placed = old.place(2, null)
        assertEquals(listOf("1", "2", "3"), placed.speakers)
        assertEquals("3", placed.name("3", "רועי").carry(null).paragraphs[2].speaker)
        assertEquals(listOf(null, "נועה", "רועי"), new.carry(placed.name("3", "רועי")).let { t -> t.paragraphs.map { t.names[it.speaker] } })
        // Two with one name are one.
        assertEquals(listOf("1", "2", "2"), placed.name("3", "נועה").paragraphs.map { it.speaker })
    }

    @Test fun `what is hidden is not in the text, not even how long it was`() {
        val t = Transcript.of("m", 1, talk, listOf(0..2600), listOf(Turn(0, 950, "1"), Turn(950, 2050, "2"), Turn(2050, 2600, "1")))
        val e = Edits(listOf(Op(Op.Type.HIDE, 950 * 16, 2050 * 16), Op(Op.Type.HIDE, 500 * 16, 700 * 16)))
        val out = t.edited(e, 2600 * 16, 16_000, "X")
        assertEquals(listOf("1" to "שלום X", null to "X", "1" to "בסדר."), out.paragraphs.map { it.speaker to it.text })
        assertFalse(out.toJson().toString().contains("נשמע"))
        assertEquals(2600 * 16L, e.length(2600 * 16))
        assertEquals(e, Edits.parse(org.json.JSONArray(e.toJson().toString())))
    }

    @Test fun `a hidden stretch is only a tone`() {
        val n = 16_000
        val loud = ShortArray(n) { i -> if (i % 2 == 0) 20_000 else -20_000 }
        val source = object : Samples {
            var at = 0
            override val spec = AudioSpec(n, 1)
            override fun read(out: ShortArray, frames: Int): Int {
                val k = minOf(frames, n - at).also { if (it == 0) return -1 }
                loud.copyInto(out, 0, at, at + k)
                at += k
                return k
            }
        }
        val all = ShortArray(n)
        val b = ShortArray(700)
        var at = 0
        val s = HiddenSamples(source, listOf(Span(4000, 8000)))
        while (true) { val k = s.read(b, 700); if (k < 0) break; b.copyInto(all, at, 0, k); at += k }
        assertEquals(n, at)
        assertTrue((0 until 4000).all { all[it] == loud[it] } && (8000 until n).all { all[it] == loud[it] })
        assertTrue((4000 until 8000).all { kotlin.math.abs(all[it].toInt()) <= 3000 })
        // The same tone for whatever was said there.
        assertTrue((4100 until 7900 - 16).all { kotlin.math.abs(all[it] - all[it + 16]) <= 1 })
        assertNull(Edits().hidden(100).firstOrNull())
    }

    @Test fun `sentences are sent whole, and never longer than thirty words`() {
        val p = listOf(Paragraph(talk.take(2), "1"), Paragraph(List(70) { word("מילה", 3000 + it * 100, 3050 + it * 100) } + Word("", 10_000, 10_100, 1f, true), "2"))
        val said = Transcript("m", 1, p).said()
        assertEquals(listOf(2, 30, 30, 10), said.map { it.text.split(' ').size })
        assertEquals(listOf("1", "2", "2", "2"), said.map { it.speaker })
        assertEquals(3000, said[1].from)
    }
}
