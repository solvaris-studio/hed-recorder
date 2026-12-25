package app.hed.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The texts of every language in res/xml/locales.xml beside the English ones, here and in the recorder. Lint notices a text that is missing,
 * but not every text that is broken, and the recorder fills some of them in while it records.
 */
class StringsTest {
    // Gradle says where the texts of the recorder are.
    private val modules = listOf(File("src/main/res"), File(System.getProperty("hed.recorderTexts")))

    private fun parse(f: File) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
    private fun Element.all(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }

    private val languages = parse(File("src/main/res/xml/locales.xml")).all("locale").map { it.getAttribute("android:name") }

    /** Android's folder for Hebrew still has its old code. */
    private fun folder(language: String) = when (language) {
        "en" -> "values"
        "he" -> "values-iw"
        else -> "values-$language"
    }

    private fun texts(folder: File) = folder.listFiles().orEmpty().filter { it.name.startsWith("strings") && it.extension == "xml" }.map { it.name }.toSortedSet()

    /** As Android reads it: \u2068, \n and \' are one character each. */
    private fun plain(s: String) = Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(s) { m ->
        m.groupValues[1].let { if (it.length > 1) it.drop(1).toInt(16).toChar().toString() else if (it == "n") "\n" else it }
    }

    /** A string has one text, under "", and a plural one for each quantity. */
    private fun read(f: File): Map<String, Map<String, String>> = parse(f).let { root ->
        root.all("string").associate { it.getAttribute("name") to mapOf("" to plain(it.textContent)) } +
            root.all("plurals").associate { p -> "plurals/" + p.getAttribute("name") to p.all("item").associate { it.getAttribute("quantity") to plain(it.textContent) } }
    }

    /** What [check] finds wrong with each text of each language, and where. */
    private fun wrong(check: (language: String, english: Map<String, String>, mine: Map<String, String>) -> List<String>): List<String> = modules.flatMap { res ->
        texts(File(res, "values")).flatMap { file ->
            val english = read(File(res, "values/$file"))
            languages.flatMap { language ->
                val f = File(res, "${folder(language)}/$file")
                if (!f.isFile) emptyList() else read(f).flatMap { (name, mine) -> english[name]?.let { check(language, it, mine) }.orEmpty().map { "$f $name: $it" } }
            }
        }
    }

    private val specifier = Regex("""%(\d+\$)?[sd]|%%""")

    /** "1s", "2d" or "%" for each place. Those without a number are counted in their order, so that a translation may number and move them. */
    private fun places(text: String): List<String> {
        var next = 0
        return specifier.findAll(text).map { m -> if (m.value == "%%") "%" else m.groupValues[1].removeSuffix("$").ifEmpty { "${++next}" } + m.value.last() }.toList().sorted()
    }

    /** One value of the right kind for each place that the English text fills. */
    private fun values(places: List<String>): Array<Any> {
        val kinds = places.filter { it != "%" }.associate { it.dropLast(1).toInt() to it.last() }
        return Array(kinds.keys.maxOrNull() ?: 0) { if (kinds[it + 1] == 'd') 5 else "x" }
    }

    /** What is wrong with the places that a text fills and with its isolates. */
    private fun faults(language: String, english: Map<String, String>, mine: Map<String, String>): List<String> = buildList {
        val full = places(english.getValue(if ("" in english) "" else "other"))
        val filled = english.values.any(specifier::containsMatchIn)
        val values = values(english.values.flatMap(::places))
        for ((quantity, text) in mine) {
            val at = quantity.ifEmpty { "it" }
            val here = places(text)
            val main = quantity == "" || quantity == "other"
            // In these, "one" is also said of 21 or of 0, and has to say which.
            val whole = main || quantity == "one" && language in listOf("ru", "fr", "pt")
            if (if (whole) here != full else !full.containsAll(here)) add("$at does not fill the places of the English text")
            if (filled) {
                if ('%' in specifier.replace(text, "")) add("$at has a % that is not one")
                if (runCatching { text.format(Locale.forLanguageTag(language), *values) }.isFailure) add("$at cannot be filled in")
            }
            if (main && listOf('\u2068', '\u2069').any { mark -> text.count { it == mark } < english.getValue(quantity).count { it == mark } }) add("$at has lost an isolate")
        }
    }

    /** A text is laid out the way of its first letter that has one. What is filled in and what stands between isolates does not count. */
    private fun beginsLatin(text: String): Boolean {
        if (text.none { Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC }) return false
        var inside = 0
        for (c in specifier.replace(text, " ")) when {
            c in '\u2066'..'\u2068' -> inside++
            c == '\u2069' -> inside--
            inside <= 0 -> when (Character.getDirectionality(c)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return true
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return false
            }
        }
        return false
    }

    @Test fun `the languages with texts are the languages offered, and each has every text`() {
        assertEquals(languages.toSet(), LANGUAGES.toSet())
        for (res in modules) {
            assertEquals(res.path, languages.map(::folder).toSortedSet(), res.listFiles().orEmpty().filter { texts(it).isNotEmpty() }.map { it.name }.toSortedSet())
            val english = texts(File(res, "values"))
            for (language in languages) {
                val there = File(res, folder(language))
                assertEquals(there.path, english, texts(there))
                for (file in english) assertEquals("$there/$file", read(File(res, "values/$file")).keys.sorted(), read(File(there, file)).keys.sorted())
            }
        }
    }

    @Test fun `every text can be filled in, and fills what the English one fills`() = assertEquals(emptyList<String>(), wrong(::faults))

    @Test fun `plurals have the quantities of their language`() {
        val quantities = mapOf(
            "en" to "one other", "he" to "one two other", "es" to "one many other", "fr" to "one many other", "pt" to "one many other",
            "de" to "one other", "ru" to "one few many other", "ar" to "zero one two few many other",
        )
        assertEquals(emptyList<String>(), wrong { language, _, mine -> if ("" in mine || mine.keys == quantities.getValue(language).split(' ').toSet()) emptyList() else listOf("${mine.keys}") })
    }

    /** A rule keeps the word it was written with, and the words of all the languages are looked at when a name is made. */
    @Test fun `a word of a name means one thing in every language`() {
        val keys = listOf("date", "time", "day", "event", "kind")
        val words = keys.map { it to it } + languages.flatMap { language ->
            val texts = read(File("src/main/res/${folder(language)}/strings.xml"))
            keys.map { texts.getValue("word_$it").getValue("").lowercase() to it }
        }
        assertEquals(emptyMap<String, List<String>>(), words.distinct().groupBy({ it.first }, { it.second }).filterValues { it.size > 1 })
    }

    @Test fun `no Arabic text is laid out left to right`() =
        assertEquals(emptyList<String>(), wrong { language, _, mine -> if (language == "ar" && mine.values.any(::beginsLatin)) listOf("begins with a Latin letter") else emptyList() })

    /** The checks on what they are there to catch, also while no language has it. */
    @Test fun `a broken text is noticed`() {
        val english = mapOf("" to "%1\$s \u2068%2\$d\u2069 full")
        assertEquals(emptyList<String>(), faults("fr", english, mapOf("" to "\u2068%2\$d\u2069 %1\$s")))
        for (bad in listOf("%1\$s \u2068%2\$d\u2069 %", "50 % %1\$s \u2068%2\$d\u2069", "\u2068%2\$d\u2069", "%1\$d \u2068%2\$d\u2069", "%1\$s %2\$d")) {
            assertFalse(bad, faults("fr", english, mapOf("" to bad)).isEmpty())
        }
        val plural = mapOf("one" to "1 file", "other" to "%d files")
        assertEquals(emptyList<String>(), faults("de", plural, mapOf("one" to "1", "other" to "%d")))
        assertFalse(faults("ru", plural, mapOf("one" to "1", "few" to "%d", "many" to "%d", "other" to "%d")).isEmpty())
        assertTrue(beginsLatin("Wi\u2011Fi \u063A\u064A\u0631"))
        assertFalse(beginsLatin("\u200FWi\u2011Fi \u063A\u064A\u0631"))
        assertFalse(beginsLatin("\u2068Hed\u2069 %1\$s \u063A\u064A\u0631"))
    }
}
