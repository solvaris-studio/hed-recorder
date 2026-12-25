package app.hed.data

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.hed.audio.Transcript
import app.hed.audio.plain

/**
 * What was said in every recording, for searching inside words: "פגישה" also finds "בפגישה".
 * Only an index: it holds no readable text, and it is rebuilt from the transcripts when it is missing.
 */
class TextIndex(ctx: Context) {
    private val file = ctx.getDatabasePath("text.db").apply { parentFile!!.mkdirs() }
    private val db: SQLiteConnection by lazy { runCatching(::open).getOrElse { Library.dropFile(file); open() } }

    private fun open(): SQLiteConnection = BundledSQLiteDriver().open(file.path).also { c ->
        c.execSQL("PRAGMA journal_mode = WAL")
        c.execSQL("PRAGMA synchronous = NORMAL")
        c.execSQL("CREATE TABLE IF NOT EXISTS have (no INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE, stamp INTEGER NOT NULL, paragraphs INTEGER NOT NULL)")
        c.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS said USING fts5(text, content='', contentless_delete=1, tokenize='trigram')")
        // What the words mean, as numbers. [read]: which text they were made of.
        c.execSQL("CREATE TABLE IF NOT EXISTS read (no INTEGER PRIMARY KEY, stamp INTEGER NOT NULL)")
        c.execSQL("CREATE TABLE IF NOT EXISTS meaning (no INTEGER NOT NULL, paragraph INTEGER NOT NULL, v BLOB NOT NULL)")
        c.execSQL("CREATE INDEX IF NOT EXISTS meaning_no ON meaning (no)")
    }

    @Synchronized fun stamps(): Map<String, Long> = db.prepare("SELECT id, stamp FROM have").use { s ->
        HashMap<String, Long>().also { while (s.step()) it[s.getText(0)] = s.getLong(1) }
    }

    /** Null takes the recording out. */
    @Synchronized fun put(all: List<Triple<String, Long, Transcript?>>) {
        if (all.isEmpty()) return
        db.execSQL("BEGIN IMMEDIATE")
        try {
            for ((id, stamp, t) in all) {
                db.prepare("SELECT no, paragraphs FROM have WHERE id = ?").use { s ->
                    s.bindText(1, id)
                    if (s.step()) {
                        val no = s.getLong(0)
                        db.execSQL("DELETE FROM said WHERE rowid >= ${no * EACH} AND rowid < ${no * EACH + s.getLong(1)}")
                        db.execSQL("DELETE FROM have WHERE no = $no")
                        db.execSQL("DELETE FROM read WHERE no = $no")
                        db.execSQL("DELETE FROM meaning WHERE no = $no")
                    }
                }
                if (t == null) continue
                val no = db.prepare("INSERT INTO have (id, stamp, paragraphs) VALUES (?, ?, ?) RETURNING no").use { s ->
                    s.bindText(1, id)
                    s.bindLong(2, stamp)
                    s.bindLong(3, t.paragraphs.size.toLong())
                    s.step()
                    s.getLong(0)
                }
                db.prepare("INSERT INTO said (rowid, text) VALUES (?, ?)").use { s ->
                    t.paragraphs.forEachIndexed { i, p ->
                        s.bindLong(1, no * EACH + i)
                        s.bindText(2, plain(p.text))
                        s.step()
                        s.reset()
                    }
                }
            }
            db.execSQL("COMMIT")
        } catch (e: Exception) {
            // On a full disk SQLite has rolled back by itself, and an error about that would hide the reason.
            runCatching { db.execSQL("ROLLBACK") }
            throw e
        }
    }

    /** Rebuilds the file without what was deleted from it. */
    @Synchronized fun wipe() {
        db.execSQL("INSERT INTO said(said) VALUES('optimize')")
        db.execSQL("VACUUM")
        db.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
    }

    /**
     * Which recordings hold [word], and the first paragraph that does. Three letters are found anywhere,
     * two only at the beginning of a word, and one is not looked for.
     */
    @Synchronized fun find(word: String): Map<String, Int> {
        val w = plain(word).trim().let { if (it.length == 2) " $it" else it }
        if (w.length < 3) return emptyMap()
        val first = HashMap<Long, Int>()
        db.prepare("SELECT rowid FROM said WHERE said MATCH ?").use { s ->
            s.bindText(1, "\"$w\"")
            while (s.step()) {
                val row = s.getLong(0)
                val at = (row % EACH).toInt()
                val no = row / EACH
                first[no] = minOf(first[no] ?: at, at)
            }
        }
        if (first.isEmpty()) return emptyMap()
        val out = HashMap<String, Int>(first.size * 2)
        db.prepare("SELECT no, id FROM have").use { s -> while (s.step()) first[s.getLong(0)]?.let { out[s.getText(1)] = it } }
        return out
    }

    /** Paragraphs in which the most telling of [words] were said, the best first: a word that is everywhere says little. */
    @Synchronized fun passages(words: List<String>, most: Int): List<Pair<String, Int>> {
        val total = db.prepare("SELECT COALESCE(SUM(paragraphs), 0) FROM have").use { s -> s.step(); s.getLong(0) }
        val score = HashMap<Long, Double>()
        for (w in words.flatMap { plain(it).trim().split(' ') }.filter { it.length >= 2 }.map { if (it.length == 2) " $it" else it }.distinct()) {
            val rows = ArrayList<Long>()
            db.prepare("SELECT rowid FROM said WHERE said MATCH ?").use { s ->
                s.bindText(1, "\"$w\"")
                while (s.step()) rows += s.getLong(0)
            }
            val telling = kotlin.math.ln(1 + total.toDouble() / (1 + rows.size))
            for (r in rows) score.merge(r, telling, Double::plus)
        }
        val names = HashMap<Long, String>()
        db.prepare("SELECT no, id FROM have").use { s -> while (s.step()) names[s.getLong(0)] = s.getText(1) }
        return score.entries.sortedWith(compareByDescending<Map.Entry<Long, Double>> { it.value }.thenByDescending { it.key }).asSequence()
            .mapNotNull { (row, _) -> names[row / EACH]?.let { it to (row % EACH).toInt() } }.take(most).toList()
    }

    /** Texts whose meaning is not known yet, the newest first. */
    @Synchronized fun unread(): List<Pair<String, Long>> = db.prepare("SELECT id, stamp FROM have WHERE paragraphs > 0 AND no NOT IN (SELECT no FROM read) ORDER BY no DESC").use { s ->
        ArrayList<Pair<String, Long>>().also { while (s.step()) it += s.getText(0) to s.getLong(1) }
    }

    /** Dropped when the text changed meanwhile. */
    @Synchronized fun read(id: String, stamp: Long, rows: List<Pair<Int, ByteArray>>) {
        db.execSQL("BEGIN IMMEDIATE")
        try {
            val no = db.prepare("SELECT no FROM have WHERE id = ? AND stamp = ?").use { s -> s.bindText(1, id); s.bindLong(2, stamp); if (s.step()) s.getLong(0) else null }
            if (no != null) {
                db.execSQL("DELETE FROM meaning WHERE no = $no")
                db.prepare("INSERT INTO meaning (no, paragraph, v) VALUES ($no, ?, ?)").use { s ->
                    for ((p, v) in rows) { s.bindLong(1, p.toLong()); s.bindBlob(2, v); s.step(); s.reset() }
                }
                db.execSQL("INSERT OR REPLACE INTO read (no, stamp) VALUES ($no, $stamp)")
            }
            db.execSQL("COMMIT")
        } catch (e: Exception) {
            runCatching { db.execSQL("ROLLBACK") } // a full disk may have done it already
            throw e
        }
    }

    @Synchronized fun meanings(most: Int = -1, each: (id: String, paragraph: Int, v: ByteArray) -> Unit) {
        val names = HashMap<Long, String>()
        db.prepare("SELECT no, id FROM have").use { s -> while (s.step()) names[s.getLong(0)] = s.getText(1) }
        db.prepare("SELECT no, paragraph, v FROM meaning LIMIT $most").use { s -> while (s.step()) names[s.getLong(0)]?.let { each(it, s.getInt(1), s.getBlob(2)) } }
    }

    @Synchronized fun forgetMeanings() {
        db.execSQL("DELETE FROM meaning")
        db.execSQL("DELETE FROM read")
    }

    private companion object {
        const val EACH = 1_000_000L // room for the paragraphs of one recording
    }
}
