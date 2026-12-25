package app.hed.text

import android.content.Context
import app.hed.audio.Term
import app.hed.audio.plain
import app.hed.audio.writeAtomically
import java.io.File

/** The owner's own dictionary of names and terms. */
class Terms(ctx: Context) {
    private val file = File(ctx.filesDir, "terms.json")

    @Synchronized fun all(): List<Term> = if (file.exists()) runCatching { Term.parse(file.readText()) }.getOrDefault(emptyList()) else emptyList()

    @Synchronized fun save(terms: List<Term>) = file.writeAtomically(Term.toJson(terms.sortedBy { it.term }))

    /** From now on [wrong] is written as [right]. */
    @Synchronized fun learn(wrong: String, right: String) {
        val term = right.trim().trim('.', ',', '?', '!', ':', ';')
        if (plain(term).isBlank()) return
        val heard = plain(wrong).trim()
        val before = all()
        val same = before.find { it.term == term } ?: Term(term)
        // Taught in both directions, the newer one wins.
        val rest = before.filter { it.term != term }.map { it.copy(wrong = it.wrong - heard) }
        save(rest + same.copy(wrong = if (heard.isEmpty() || heard == plain(term).trim()) same.wrong else (same.wrong + heard).distinct()))
    }
}
