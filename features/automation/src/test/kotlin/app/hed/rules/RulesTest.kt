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
        val e = Entry("0", 1, "r", "n", On.TIME, "a", "id", listOf(Miss.WIFI), listOf(Went(Step(Do.NAME, "x"), State.DONE, "w", "b", true, 2), Went(Step(Do.HOOK), refused = 2, refusedAt = 9)), true)
        rules.add(e)
        repeat(Rules.MOST + 20) { rules.add(Entry("n$it", 2, "r", "n", On.TIME)) }
        assertEquals(e, rules.journal().last())
        rules.update("0", Do.HOOK) { it.copy(state = State.DONE) }
        rules.add(Entry("z", 3, "r", "n", On.TIME))
        assertEquals(Rules.MOST, rules.journal().size)
        File(tmp.root, "rules-log.json").writeText("{broken")
        assertEquals(emptyList<Entry>(), rules.journal())
    }

    // In these: 1 is the classic link, 2 is low energy, 0 is what Android 12 says.

    @Test fun `a device with two kinds of link arrives once and leaves once`() {
        val rules = Rules(tmp.root)
        fun news(transport: Int, up: Boolean, at: Long) = rules.link("AA", transport, up, at, 0)
        assertTrue(news(1, true, 100_000))
        assertFalse(news(2, true, 101_000))
        assertFalse(news(2, false, 200_000)) // one link dropped while the other stays
        assertFalse(news(2, true, 201_000))
        assertTrue(news(1, false, 300_000))
        assertFalse(news(2, false, 301_000))
        assertFalse(news(2, false, 400_000)) // long after, and still the same departure
        assertTrue(news(1, true, 500_000))
        assertFalse(news(2, false, 600_000))
        assertTrue(news(1, false, 601_000))
    }

    @Test fun `what was missed does not silence a device`() {
        val rules = Rules(tmp.root)
        fun news(transport: Int, up: Boolean, at: Long) = rules.link("AA", transport, up, at, 0)
        assertTrue(news(1, true, 100_000))
        assertFalse(news(2, true, 101_000))
        // Both links went and nothing was heard of it, as during an update of the app.
        assertTrue(news(1, true, 500_000))
        assertTrue(news(1, false, 600_000))
    }

    @Test fun `a link that goes before anything was known`() {
        val rules = Rules(tmp.root)
        assertTrue(rules.link("AA", 1, false, 100_000, 0))
        assertFalse(rules.link("AA", 2, false, 101_000, 0))
        assertFalse(rules.link("BB", 2, false, 100_000, 0, listed = true)) // sound can still go to it
        assertTrue(rules.link("BB", 1, false, 105_000, 0))
        // Android 12 does not say which link: while sound can still go to it, it did not leave, and nothing is noted.
        assertFalse(rules.link("CC", 0, false, 106_000, 0, listed = true))
        assertTrue(rules.link("CC", 0, false, 108_000, 0))
    }

    @Test fun `a device with low energy alone`() {
        val rules = Rules(tmp.root)
        fun news(up: Boolean, at: Long) = rules.link("AA", 2, up, at, 0)
        assertTrue(news(true, 100_000))
        assertTrue(news(false, 200_000))
        assertTrue(news(true, 201_000)) // gone and back at once
        assertTrue(news(false, 300_000))
        assertTrue(news(false, 400_000)) // the arrival between them was missed
    }

    @Test fun `without a kind of link only what is told twice is left out`() {
        val rules = Rules(tmp.root)
        fun news(up: Boolean, at: Long) = rules.link("AA", 0, up, at, 0)
        assertTrue(news(true, 100_000))
        assertFalse(news(true, 101_000))
        assertTrue(news(false, 102_000))
        assertFalse(news(false, 103_000))
        assertTrue(news(true, 104_000))
        assertTrue(news(true, 200_000)) // the departure between them was missed
    }

    @Test fun `what was known about a device before the phone started is not known any more`() {
        val rules = Rules(tmp.root)
        assertTrue(rules.link("AA", 1, true, 100_000, 0))
        assertFalse(rules.link("AA", 2, false, 200_000, 0))
        assertTrue(rules.link("AA", 2, false, 300_000, 250_000))
    }

    @Test fun `the links are kept beside the rest of the state`() {
        val rules = Rules(tmp.root)
        rules.dues = listOf(Due("a", 5))
        rules.looked("a", 7)
        rules.seen("a", setOf("1"))
        assertTrue(rules.link("AA", 1, true, 100_000, 0))
        assertFalse(Rules(tmp.root).link("AA", 1, true, 101_000, 0))
        assertTrue(Rules(tmp.root).link("BB", 1, true, 101_000, 0))
        assertEquals(listOf(Due("a", 5)), rules.dues)
        assertEquals(7L, rules.looked("a"))
        assertEquals(setOf("1"), rules.seen("a"))
    }

    @Test fun `what is made of the words waits for them`() {
        fun entry(vararg w: Went) = Entry("e", 0, "r", "n", On.RECORDED, went = w.toList())
        val needs = listOf(Step(Do.SUMMARIZE), Step(Do.EXPORT, "f", "MD"), Step(Do.HOOK, "h", number = 1), Step(Do.SHARE))
        val free = listOf(Step(Do.NAME, "x"), Step(Do.TRANSCRIBE), Step(Do.EXPORT, "f", "M4A"), Step(Do.BACKUP), Step(Do.HOOK, "h"))
        val coming = entry(Went(Step(Do.TRANSCRIBE)))
        assertEquals(needs, needs.filter { coming.holds(it) })
        assertEquals(emptyList<Step>(), free.filter { coming.holds(it) })
        val summing = entry(Went(Step(Do.TRANSCRIBE), State.DONE), Went(Step(Do.SUMMARIZE)))
        assertTrue(summing.holds(Step(Do.HOOK, "h", number = 1)))
        assertFalse(summing.holds(Step(Do.TRANSCRIBE)))
        for (state in listOf(State.DONE, State.FAILED)) assertFalse(entry(Went(Step(Do.TRANSCRIBE), state)).holds(Step(Do.SHARE)))
        assertFalse(entry(Went(Step(Do.HOOK, "h", number = 1))).holds(Step(Do.SHARE)))
    }

    @Test fun `a computer that is away is waited for by age and not by tries`() {
        val e = Entry("e", 1_000, "r", "n", On.RECORDED)
        val day = 86_400_000L
        assertTrue(e.tryAgain(true, 50, 1_000 + 2 * day))
        assertFalse(e.tryAgain(true, 0, 1_000 + 3 * day))
        assertTrue(e.tryAgain(false, 5, 1_000 + 10 * day))
        assertFalse(e.tryAgain(false, 6, 1_000))
    }

    @Test fun `a folder that shows nothing or only a part forgets no file`() {
        val seen = setOf("a|1", "b|2")
        assertEquals(seen, stillSeen(seen, emptySet(), true))
        assertEquals(seen, stillSeen(seen, setOf("a|1"), false))
        assertEquals(setOf("a|1"), stillSeen(seen, setOf("a|1", "c|3"), true))
    }

    @Test fun `a full or busy computer is sent the same recording less and less often`() {
        val hour = 3_600_000L
        val w = Went(Step(Do.TRANSCRIBE))
        assertTrue(w.due(0))
        assertFalse(w.copy(refused = 1, refusedAt = 1_000).due(1_000 + hour - 1))
        assertTrue(w.copy(refused = 1, refusedAt = 1_000).due(1_000 + hour))
        assertFalse(w.copy(refused = 3, refusedAt = 0).due(4 * hour - 1))
        assertTrue(w.copy(refused = 3, refusedAt = 0).due(4 * hour))
    }

    @Test fun `a journal from before refusals were counted is read`() {
        val rules = Rules(tmp.root)
        rules.add(Entry("0", 1, "r", "n", On.RECORDED, went = listOf(Went(Step(Do.TRANSCRIBE), tries = 1))))
        val log = File(tmp.root, "rules-log.json")
        val o = org.json.JSONObject(log.readText())
        o.getJSONArray("log").getJSONObject(0).getJSONArray("went").getJSONObject(0).run { remove("refused"); remove("refusedAt") }
        log.writeText(o.toString())
        assertFalse("refused" in log.readText())
        assertEquals(listOf(Went(Step(Do.TRANSCRIBE), tries = 1)), rules.journal().single().went)
    }

    @Test fun `a file that could not be taken waits longer each time`() {
        val hour = 3_600_000L
        assertTrue(Tried().due(0))
        assertFalse(Tried(1, 1_000).due(1_000 + hour - 1))
        assertTrue(Tried(1, 1_000).due(1_000 + hour))
        assertFalse(Tried(2, 0).due(2 * hour - 1))
        assertTrue(Tried(2, 0).due(2 * hour))
        assertFalse(Tried(10, 0).due(32 * hour - 1))
        assertTrue(Tried(10, 0).due(32 * hour))
    }

    @Test fun `the tries are kept until the rule is looked at anew or removed`() {
        val rules = Rules(tmp.root)
        for (id in listOf("a", "b")) {
            rules.save(rule(When(On.FILE)).copy(id = id))
            rules.tried(id, "f|1", Tried(2, 7))
            rules.tried(id, "g|2", Tried(1, 8))
        }
        rules.seen("a", setOf("x|1"))
        rules.looked("a", 9)
        assertEquals(Tried(2, 7), Rules(tmp.root).tried("a", "f|1"))
        rules.tried("a", "f|1", null)
        assertEquals(Tried(), rules.tried("a", "f|1"))
        assertEquals(setOf("x|1"), rules.seen("a"))
        assertEquals(9L, rules.looked("a"))
        rules.seen("a", null)
        assertEquals(Tried(), rules.tried("a", "g|2"))
        rules.remove("b")
        assertEquals(Tried(), rules.tried("b", "g|2"))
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
