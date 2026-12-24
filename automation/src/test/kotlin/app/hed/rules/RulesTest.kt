package app.hed.rules

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule as Each
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class RulesTest {
    @get:Each val tmp = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun at(d: Int, h: Int, m: Int = 0, month: Int = 12) = ZonedDateTime.of(2026, month, d, h, m, 0, 0, zone)
    private val fine = Phone(true, true, true, true, true, true, true, true, true, setOf("h1", "h3"), setOf("h3")) { true }
    private fun rule(on: When, vararg s: Step, only: If = If()) = Rule("r", "x", on, only, s.toList())
    private val facts = Facts(false, 50, false, 600)

    @Test fun `the next time`() {
        val w = When(minute = 9 * 60 + 30, days = setOf(7, 3)) // Sunday and Wednesday. 23 December 2026 is a Wednesday
        assertEquals(at(23, 9, 30), w.next(at(23, 9, 29)))
        assertEquals(at(27, 9, 30), w.next(at(23, 9, 30)))
        assertEquals(at(30, 9, 30), When(minute = 570, days = setOf(3)).next(at(23, 9, 30)))
        assertNull(When(days = emptySet()).next(at(23, 9)))
    }

    @Test fun `an hour that does not exist and one that comes twice`() {
        // In 2026 the clock in Israel jumps on 27 March at 02:00 and goes back on 25 October at 02:00.
        assertEquals(at(27, 3, 30, 3).toInstant(), When(minute = 150).next(at(27, 0, 0, 3))!!.toInstant())
        val first = When(minute = 90).next(at(25, 0, 0, 10))!!
        assertEquals(26, When(minute = 90).next(first)!!.dayOfMonth) // once that night, not twice
    }

    @Test fun `conditions`() {
        assertEquals(emptyList<Miss>(), If().misses(facts))
        assertEquals(listOf(Miss.CHARGING, Miss.BATTERY, Miss.WIFI), If(true, 51, true).misses(facts))
        assertEquals(emptyList<Miss>(), If(from = 540, to = 660).misses(facts))
        assertEquals(listOf(Miss.HOURS), If(from = 22 * 60, to = 6 * 60).misses(facts))
        assertEquals(emptyList<Miss>(), If(from = 22 * 60, to = 6 * 60).misses(facts.copy(minute = 60)))
        assertEquals(listOf(Miss.HOURS), If(from = 540, to = 600).misses(facts))
        val r = facts.copy(seconds = 59, profile = "note", said = "דיברנו על התקציב", speakers = listOf("דנה"))
        assertEquals(listOf(Miss.LENGTH, Miss.PROFILE, Miss.WORD, Miss.SPEAKER), If(seconds = 60, profile = "meeting", word = "חוזה", speaker = "יוסי").misses(r))
        assertEquals(emptyList<Miss>(), If(seconds = 59, profile = "note", word = "תקציב", speaker = "דנה ").misses(r))
    }

    @Test fun `words in hebrew`() {
        assertTrue(said("וכשבפגישה, אמרו", "אמרו"))
        assertTrue(said("נפגשנו בפגישה אתמול", "פגישה"))
        assertTrue(said("מנכ\"ל החברה", "מנכל"))
        assertTrue(said("שָׁלוֹם לכולם", "שלום"))
        assertTrue(said("זה תקציב שנתי חדש", "תקציב שנתי"))
        assertFalse(said("התקציבים", "תקציב"))
        assertFalse(said("abcat", "cat"))
        assertTrue(said("a.*b", "A.*B"))
    }

    @Test fun `names`() {
        val v = mapOf("event" to "ישיבת צוות", "date" to "23.12")
        assertEquals("ישיבת צוות 23.12", fill("{event} {date}", v))
        assertEquals("23.12", fill("{device} - {date}", v))
        assertEquals("סיכום", fill("סיכום {device}", v))
        assertEquals("", fill("{x}", v))
    }

    @Test fun `alone, with a tap, or not at all`() {
        val start = rule(When(), Step(Do.START))
        assertEquals(Verdict(Runs.ALONE, listOf(Reason.STANDING)), start.verdict(fine))
        assertEquals(Verdict(Runs.TAP, listOf(Reason.NOT_STANDING, Reason.LATE)), start.verdict(fine.copy(standing = false, exact = false)))
        assertEquals(Runs.NOT, start.verdict(fine.copy(standing = false, notifications = false)).runs)
        assertEquals(Runs.ALONE, start.verdict(fine.copy(notifications = false)).runs)
        assertEquals(listOf(Reason.NO_MICROPHONE), start.verdict(fine.copy(microphone = false)).why)
        assertEquals(listOf(Reason.NOTHING), rule(When(), Step(Do.NAME, "x")).verdict(fine).why)
        assertEquals(listOf(Reason.NOTHING), rule(When(), Step(Do.TRANSCRIBE)).verdict(fine).why)
        assertEquals(Runs.ALONE, rule(When(On.RECORDED), Step(Do.NAME, "x"), Step(Do.TRANSCRIBE), Step(Do.HOOK, "h1")).verdict(fine).runs)
        assertEquals(listOf(Reason.NO_ADDRESS), rule(When(On.TEXT), Step(Do.HOOK, "h2")).verdict(fine).why)
        assertEquals(listOf(Reason.NO_TEXT_ADDRESS), rule(When(On.TEXT), Step(Do.HOOK, "h1", number = 1)).verdict(fine).why)
        assertEquals(Runs.ALONE, rule(When(On.TEXT), Step(Do.HOOK, "h3", number = 1)).verdict(fine).runs)
        assertEquals(Runs.TAP, rule(When(On.TEXT), Step(Do.SHARE)).verdict(fine).runs)
        assertEquals(listOf(Reason.NO_DEVICE), rule(When(On.BLUETOOTH), Step(Do.STOP)).verdict(fine).why)
    }

    @Test fun `a rule cannot feed itself`() {
        val a = "content://p/tree/primary%3AIn"
        assertTrue(within("$a%2FOut", a))
        assertTrue(within(a, a))
        assertTrue(within(a, "content://p/tree/primary%3A"))
        assertFalse(within("content://p/tree/primary%3AInbox", a))
        assertFalse(within("content://q/tree/primary%3AIn", a))
        assertEquals(listOf(Reason.SAME_FOLDER), rule(When(On.FILE, folder = a), Step(Do.EXPORT, "$a%2FOut", "M4A")).verdict(fine).why)
    }

    @Test fun `what is saved is read back`() {
        val rules = Rules(tmp.root)
        val r = Rule("a", "שם", When(On.BLUETOOTH, 5, setOf(1), "e", "AA", "רכב", true, "f"), If(true, 20, true, 1, 2, 3, "note", "w", "s"), listOf(Step(Do.START, "note", "m", Step.EVENT), Step(Do.TAGS, "א\nב")), false, 77)
        rules.standing = true
        rules.save(r)
        rules.save(r.copy(id = "b"))
        rules.save(r.copy(name = "אחר"))
        assertEquals(listOf(r.copy(name = "אחר"), r.copy(id = "b")), rules.all())
        assertTrue(rules.standing)
        rules.dues = listOf(Due("a", 5, "x", 9), Due("b", 6))
        rules.remove("a")
        assertEquals(listOf(Due("b", 6)), rules.dues)
        assertNull(rules.seen("b"))
        rules.seen("b", setOf("1"))
        assertEquals(setOf("1"), rules.seen("b"))
    }

    @Test fun `a rule from a newer version is not lost`() {
        val rules = Rules(tmp.root)
        File(tmp.root, "rules.json").writeText("""{"v":2,"rules":[{"id":"new","when":{"on":"MOON"}}]}""")
        rules.save(rule(When()))
        assertEquals(1, rules.all().size)
        assertTrue(File(tmp.root, "rules.json").readText().contains("MOON"))
    }

    @Test fun `the journal remembers what waits`() {
        val rules = Rules(tmp.root)
        val e = Entry("0", 1, "r", "n", On.TIME, "a", "id", listOf(Miss.WIFI), listOf(Went(Step(Do.NAME, "x"), State.DONE, "w", "b", true, 2), Went(Step(Do.HOOK))), true)
        rules.add(e)
        repeat(Rules.MOST + 20) { rules.add(Entry("n$it", 2, "r", "n", On.TIME)) }
        assertEquals(e, rules.journal().last())
        rules.update("0", Do.HOOK) { it.copy(state = State.DONE) }
        rules.add(Entry("z", 3, "r", "n", On.TIME))
        assertEquals(Rules.MOST, rules.journal().size)
        File(tmp.root, "rules-log.json").writeText("{broken")
        assertEquals(emptyList<Entry>(), rules.journal())
    }

    @Test fun `rules come back from a backup switched off`() {
        val from = tmp.newFolder()
        val to = tmp.newFolder()
        Rules(from).save(rule(When(), Step(Do.STOP)))
        Rules.fromBackup(to, JSONArray(Rules.forBackup(from).toString()))
        assertEquals(listOf(false), Rules(to).all().map { it.active })
        Rules(to).save(rule(When()))
        Rules.fromBackup(to, Rules.forBackup(from)!!)
        assertEquals(listOf(true), Rules(to).all().map { it.active })
        assertNull(Rules.forBackup(tmp.newFolder()))
    }
}
