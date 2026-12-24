package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    /** Half a second a word, a second between sentences. */
    private fun words(text: String): List<Word> {
        var at = 0
        return text.split(' ').map { w -> Word(w, at, at + 500, 0.9f).also { at += if (w.endsWith('.')) 1500 else 500 } }
    }

    private fun made(text: String) = Transcript("m", 1, listOf(Paragraph(words(text))))
    private val Transcript.text get() = paragraphs.joinToString("|") { it.text }

    @Test fun `written and read back the same`() {
        val t = made("אחת שתיים, three.").fix(0, 1, 1, "שלוש ארבע")
        assertEquals(t, Transcript.parse(t.toJson().toString()).let { r -> r.copy(paragraphs = r.paragraphs) })
    }

    @Test fun `a correction keeps the time, and shares it when the number of words changes`() {
        val t = made("א ב ג ד")
        assertEquals(listOf(500, 1000), t.fix(0, 1, 1, "חדש").paragraphs[0].words[1].let { listOf(it.from, it.to) })
        val more = t.fix(0, 1, 2, "אבג אבג אבג").paragraphs[0].words
        assertEquals("א אבג אבג אבג ד", more.joinToString(" ") { it.text })
        assertEquals(500, more[1].from)
        assertEquals(1500, more[3].to)
        assertTrue(more.zipWithNext().all { (a, b) -> a.to <= b.from })
        assertEquals("א ד", t.fix(0, 1, 2, " ").text)
    }

    @Test fun `corrections survive a new transcription`() {
        val old = made("פגישה עם קרן בשעה שלוש").fix(0, 2, 2, "קרני").fix(0, 4, 4, "")
        val new = made("פגישה אם קרן בשעה שלוש").copy(model = "other")
        val t = new.carry(old)
        assertEquals("פגישה אם קרני בשעה", t.text)
        assertEquals("other", t.model)
        assertEquals("פגישה אם קרני בשעה", new.carry(t).text)
        // The new engine heard two words where there was one.
        val split = Transcript("x", 1, listOf(Paragraph(listOf(Word("פגישה", 0, 500), Word("קר", 1000, 1200), Word("ני", 1250, 1450), Word("בשעה", 1500, 2000)))))
        assertEquals("פגישה קרני בשעה", split.carry(old).text)
    }

    @Test fun `every place of the same words`() {
        val t = made("קרן באה. ואז קרן, הלכה קרן")
        assertEquals(listOf(Triple(0, 0, 0), Triple(0, 3, 3), Triple(0, 5, 5)), t.places("קרן"))
        assertEquals(1, t.places("קרן באה").size)
        assertEquals(0, t.places(" . ").size)
    }

    @Test fun `what was cut from the sound is cut from the text, and the rest moves`() {
        val t = made("א ב ג ד ה ו")
        val cut = t.edited(Edits(listOf(Op(Op.Type.CUT, 16_000, 32_000))), 48_000, 16_000)
        assertEquals("א ב ה ו", cut.text)
        assertEquals(listOf(0, 500, 1000, 1500), cut.paragraphs[0].words.map { it.from })
        assertEquals(t, t.edited(Edits(), 48_000, 16_000))
    }

    @Test fun `paragraphs end at pauses and at sentences, never in the middle of a word`() {
        val w = words(List(30) { "אחת שתיים שלוש ארבע חמש." }.joinToString(" "))
        val t = Transcript.of("m", 1, w, listOf(0..w.last().to))
        assertEquals(w, t.paragraphs.flatMap { it.words })
        assertTrue(t.paragraphs.size in 5..20)
        assertTrue(t.paragraphs.all { it.text.endsWith(".") })
        // The engine says a word lasts until the next one. The silence between them is not part of it.
        val long = Transcript.of("m", 1, listOf(Word("א", 0, 9000), Word("ב", 9000, 9500)), listOf(0..700, 8900..9600))
        assertEquals(700, long.paragraphs[0].words[0].to)
        assertEquals(2, long.paragraphs.size)
    }

    @Test fun `repeating without end is cut to what a person could say`() {
        assertEquals("לא לא לא לא", Transcript.withoutLoops(words(List(50) { "לא" }.joinToString(" "))).joinToString(" ") { it.text })
        assertEquals(9, Transcript.withoutLoops(words(List(20) { "תודה רבה לכם" }.joinToString(" "))).size)
        val normal = words("לא לא לא, אני אומר לך שלא ואני אומר לך שלא")
        assertEquals(normal, Transcript.withoutLoops(normal))
    }

    @Test fun `direction of a paragraph`() {
        assertTrue(rightToLeft("React היא ספרייה של Facebook"))
        assertTrue(rightToLeft("עשינו deploy ל־staging"))
        assertTrue(rightToLeft("12:30"))
        assertFalse(rightToLeft("The word שלום means hello and also peace"))
    }

    @Test fun `plain text for searching`() {
        assertEquals(" ארהב בפגישה staging ", plain("ארה״ב, בִּפְגִישָׁה (Staging)"))
        assertEquals(" תל אביב ", plain("תל־אביב"))
        assertEquals(" ", plain("..."))
        assertTrue("פגישה" in plain("היינו בפגישה."))
    }

    @Test fun `the dictionary corrects with prefixes and leaves other words alone`() {
        val terms = listOf(Term("קרני", listOf("קרן")), Term("staging", listOf("סטייג ינג", "סטייג'ינג")))
        fun run(s: String) = Term.apply(terms, words(s)).joinToString(" ") { it.text }
        assertEquals("אמרתי לקרני, ואז קרני הלכה", run("אמרתי לקרן, ואז קרן הלכה"))
        assertEquals("עלה לstaging. נגמר", run("עלה לסטייג ינג. נגמר"))
        assertEquals("עיקרן קרנף", run("עיקרן קרנף"))
        assertEquals(terms, Term.parse(Term.toJson(terms)))
    }

    @Test fun `whoever got the name of another speaker became that speaker`() {
        val before = Transcript("m", 1, listOf(Paragraph(words("א"), "1"), Paragraph(words("ב"), "2"), Paragraph(words("ג"), "3")), mapOf("1" to "דנה"))
        assertEquals(mapOf("1" to "1", "2" to "1", "3" to "3"), before.name("2", "דנה").name("3", "נועה").heirs(before))
        assertEquals(mapOf("1" to "1", "2" to "2", "3" to "3"), before.name("1", "").heirs(before))
    }
}
