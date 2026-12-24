package app.hed.text

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import app.hed.audio.Paragraph
import app.hed.audio.Transcript
import app.hed.audio.Word
import app.hed.audio.rightToLeft
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class TextFormat(val extension: String, val mime: String) {
    TXT("txt", "text/plain"), MD("md", "text/markdown"), PDF("pdf", "application/pdf"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    SRT("srt", "application/x-subrip"), VTT("vtt", "text/vtt"), JSON("json", "application/json"),
}

/** A transcript as a file. [date] is ready to read, and [times] puts the time before every paragraph. */
class Writing(private val t: Transcript, private val title: String, private val date: String, private val times: Boolean, private val face: Typeface) {
    fun write(format: TextFormat, out: OutputStream) = when (format) {
        TextFormat.TXT -> out.write(text().toByteArray())
        TextFormat.MD -> out.write(markdown().toByteArray())
        TextFormat.SRT -> out.write(srt().toByteArray())
        TextFormat.VTT -> out.write(vtt().toByteArray())
        TextFormat.JSON -> out.write(json().toByteArray())
        TextFormat.DOCX -> docx(out)
        TextFormat.PDF -> pdf(out)
    }

    private fun clock(ms: Int) = (ms / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(Locale.ROOT, s / 60, s % 60) }
    private fun head(p: Paragraph) = listOfNotNull(if (times) clock(p.from) else null, p.speaker).joinToString(" ")

    fun text() = buildString {
        append(title).append('\n').append(date).append("\n\n")
        for (p in t.paragraphs) {
            head(p).let { if (it.isNotEmpty()) append(it).append('\n') }
            append(p.text).append("\n\n")
        }
    }.trimEnd() + "\n"

    fun markdown() = buildString {
        fun safe(s: String) = s.replace(Regex("([\\\\`*_\\[\\]<>#])"), "\\\\$1")
        append("# ").append(safe(title)).append("\n\n").append(date).append("\n\n")
        for (p in t.paragraphs) {
            head(p).let { if (it.isNotEmpty()) append("**").append(safe(it)).append("** ") }
            // "1. " or "- " at the beginning of a paragraph would become a list
            append(safe(p.text).replace(Regex("^(\\d+)([.)])"), "$1\\\\$2").replace(Regex("^([-+])"), "\\\\$1")).append("\n\n")
        }
    }.trimEnd() + "\n"

    /** Lines a person can read in time: up to two rows, up to six seconds, ending where the speaker breathes. */
    class Cue(val from: Int, val to: Int, val rows: List<String>)

    fun cues(): List<Cue> {
        val out = mutableListOf<Cue>()
        fun close(w: List<Word>) {
            if (w.isEmpty()) return
            val all = w.joinToString(" ") { it.text }
            val rows = if (all.length <= ROW) listOf(all) else {
                // The two rows as even as possible
                val at = all.indices.filter { all[it] == ' ' }.minByOrNull { kotlin.math.abs(it - all.length / 2) }
                if (at == null) listOf(all) else listOf(all.substring(0, at), all.substring(at + 1))
            }
            out += Cue(w.first().from, maxOf(w.last().to, w.first().from + 1), rows)
        }
        for (p in t.paragraphs) {
            var open = mutableListOf<Word>()
            for (w in p.words) {
                val length = open.sumOf { it.text.length + 1 } + w.text.length
                val last = open.lastOrNull()
                val ends = last != null && (last.text.last() in ".?!" && open.size >= 3 || last.text.last() == ',' && length > ROW || w.from - last.to > 1000)
                if (last != null && (ends || length > 2 * ROW || w.to - open.first().from > 6000)) {
                    close(open)
                    open = mutableListOf()
                }
                open += w
            }
            close(open)
        }
        // Too short to read: stays until the next one, up to a second and a half.
        return out.mapIndexed { i, c ->
            val next = out.getOrNull(i + 1)?.from ?: Int.MAX_VALUE
            Cue(c.from, minOf(maxOf(c.to, c.from + 1500), maxOf(next, c.from + 1)), c.rows)
        }
    }

    private fun stamp(ms: Int, dot: Char) = "%02d:%02d:%02d%c%03d".format(Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, dot, ms % 1000)

    fun srt() = cues().withIndex().joinToString("\n") { (i, c) -> "${i + 1}\n${stamp(c.from, ',')} --> ${stamp(c.to, ',')}\n${c.rows.joinToString("\n", transform = ::marked)}\n" }

    fun vtt() = "WEBVTT\n\n" + cues().joinToString("\n") { c ->
        "${stamp(c.from, '.')} --> ${stamp(c.to, '.')}\n" + c.rows.joinToString("\n") { marked(it).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") } + "\n"
    }

    fun json(): String = JSONObject().put("title", title).put("date", date).put("model", t.model).put("paragraphs", JSONArray(t.paragraphs.map { p ->
        JSONObject().put("from", p.from).put("to", p.to).put("speaker", p.speaker).put("text", p.text)
            .put("words", JSONArray(p.words.map { JSONObject().put("text", it.text).put("from", it.from).put("to", it.to).put("sure", (it.sure * 100).toInt() / 100.0).put("corrected", it.fixed) }))
    })).toString(2)

    private fun docx(out: OutputStream) = ZipOutputStream(out).run {
        fun part(name: String, xml: String) {
            putNextEntry(ZipEntry(name))
            write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$xml").toByteArray())
            closeEntry()
        }
        part(
            "[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""",
        )
        part("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        part("word/document.xml", document())
        finish()
        flush()
    }

    /** The title stands on the side of the text, also when it is in the other language. */
    private val right = rtl(t.paragraphs.firstOrNull()?.text ?: title)

    private fun rtl(s: String) = rightToLeft(s)

    /** Players go by the first letter, so a Hebrew line that begins in English needs a mark. */
    private fun marked(row: String) = if (rtl(row) && row.firstOrNull { it.isLetter() }?.let { it < '\u0590' } == true) "\u200F$row" else row

    /** Word asks to be told the direction of every paragraph, and of every stretch in the other language. */
    fun document(): String = buildString {
        fun xml(s: String) = s.filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun line(s: String, size: Int, bold: Boolean = false, gray: Boolean = false, after: Int = 160, keep: Boolean = false, bidi: Boolean = rtl(s)) {
            if (s.isEmpty()) return
            append("<w:p><w:pPr>")
            if (keep) append("<w:keepNext/>")
            if (bidi) append("<w:bidi/>")
            append("<w:spacing w:after=\"$after\" w:line=\"300\" w:lineRule=\"auto\"/></w:pPr>")
            for (m in Regex("[A-Za-z][A-Za-z0-9 .,'’&/+-]*[A-Za-z0-9]|[A-Za-z]|[^A-Za-z]+").findAll(s)) {
                val latin = m.value[0] in 'A'..'Z' || m.value[0] in 'a'..'z'
                append("<w:r><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/>")
                if (bold) append("<w:b/><w:bCs/>")
                if (gray) append("<w:color w:val=\"48606A\"/>")
                append("<w:sz w:val=\"$size\"/><w:szCs w:val=\"$size\"/>")
                if (!latin && bidi) append("<w:rtl/>")
                append("<w:lang w:bidi=\"he-IL\"/></w:rPr><w:t xml:space=\"preserve\">").append(xml(m.value)).append("</w:t></w:r>")
            }
            append("</w:p>")
        }
        append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
        line(title, 36, bold = true, after = 40, bidi = right)
        line(date, 22, gray = true, after = 320, bidi = right)
        for (p in t.paragraphs) {
            // The time stands on the side of the text it belongs to.
            val h = head(p)
            if (h.isNotEmpty()) line(if (rtl(p.text)) "\u200F$h" else h, 20, gray = true, after = 20, keep = true)
            line(p.text, 24)
        }
        append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/><w:bidi/></w:sectPr></w:body></w:document>""")
    }

    private fun pdf(out: OutputStream) {
        val doc = PdfDocument()
        val margin = 52f
        val width = (595 - 2 * margin).toInt()
        val bottom = 842 - margin
        var number = 0
        var page: PdfDocument.Page? = null
        var y = margin
        val small = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 9f; color = Color.rgb(0x48, 0x60, 0x6A) }
        fun open(): PdfDocument.Page = page ?: doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create()).also { page = it; y = margin }
        fun close() {
            val p = page ?: return
            val n = number.toString()
            p.canvas.drawText(n, (595 - small.measureText(n)) / 2, 842 - 26f, small)
            doc.finishPage(p)
            page = null
        }
        /** Goes on to the next page between two lines, never through one. */
        fun block(s: String, paint: TextPaint, after: Float, with: Float = 0f, head: Boolean = false) {
            if (s.isEmpty()) return
            val l = StaticLayout.Builder.obtain(s, 0, s.length, paint, width).setTextDirection(if (if (head) right else rtl(s)) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.25f).build()
            var line = 0
            while (line < l.lineCount) {
                val from = line
                val top = l.getLineTop(from)
                open()
                while (line < l.lineCount && y + l.getLineBottom(line) - top + with <= bottom) line++
                if (line == from) { // not even one fits
                    if (y == margin) line++ else { close(); continue }
                }
                val c = page!!.canvas
                c.save()
                c.translate(margin, y - top)
                c.clipRect(0f, top.toFloat(), width.toFloat(), l.getLineBottom(line - 1).toFloat())
                l.draw(c)
                c.restore()
                y += l.getLineBottom(line - 1) - top
                if (line < l.lineCount) close()
            }
            y += after
        }
        try {
            fun paint(size: Float, bold: Boolean = false) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face; textSize = size; color = Color.rgb(0x0F, 0x24, 0x2C) }
            val body = paint(12f)
            block(title, paint(20f, true), 2f, head = true)
            block(date, small, 18f, head = true)
            for (p in t.paragraphs) {
                val h = head(p)
                block(if (h.isEmpty()) "" else if (rtl(p.text)) "\u200F$h" else "\u200E$h", small, 1f, with = 24f)
                block(p.text, body, 10f)
            }
            open()
            close()
            doc.writeTo(out)
        } finally {
            page?.let(doc::finishPage)
            doc.close()
        }
    }

    private companion object {
        const val ROW = 42
    }
}
