package app.hed.audio

import org.json.JSONArray
import org.json.JSONObject

/** A recording told again as another kind of text. Made by the computer at home, and nothing sends it but the owner. */
data class Written(val kind: Kind, val model: String, val madeAt: Long, val title: String, val blocks: List<Block>, /** A mark of the words it was made from. When they changed since, it tells of something else. */ val source: String = "") {
    enum class Kind { EMAIL, POST, LESSON }
    enum class Sort { TEXT, HEADING, POINT, TERM, QUESTION }

    /** One paragraph. [at]: where it was said, in milliseconds of the original. Only a heading has no place. */
    data class Block(val sort: Sort, val text: String, val at: List<Int>)

    /** As it is copied and sent. */
    fun plain(): String {
        val out = StringBuilder()
        var before: Sort? = null
        var question = 0
        for (b in blocks) {
            val listed = b.sort != Sort.TEXT && b.sort != Sort.HEADING
            if (before != null) out.append(if (listed && (before == b.sort || before == Sort.HEADING)) "\n" else "\n\n")
            if (b.sort == Sort.QUESTION) out.append(++question).append(". ") else if (listed) out.append("- ")
            out.append(b.text)
            before = b.sort
        }
        return out.toString()
    }

    fun renamed(before: String, name: String): Written {
        fun s(t: String) = rename(t, before, name)
        return copy(title = s(title), blocks = blocks.map { it.copy(text = s(it.text)) })
    }

    fun toJson(): JSONObject = JSONObject().put("model", model).put("madeAt", madeAt).put("title", title).put("source", source)
        .put("blocks", JSONArray(blocks.map { JSONObject().put("sort", it.sort.name.lowercase()).put("text", it.text).put("at", JSONArray(it.at)) }))

    companion object {
        fun toJson(all: List<Written>): JSONObject = JSONObject().put("v", 1).also { o -> all.forEach { o.put(it.kind.name.lowercase(), it.toJson()) } }

        fun parse(s: String): List<Written> = JSONObject(s).let { o ->
            Kind.entries.mapNotNull { k ->
                runCatching {
                    val w = o.optJSONObject(k.name.lowercase()) ?: return@mapNotNull null
                    val b = w.getJSONArray("blocks")
                    Written(k, w.getString("model"), w.getLong("madeAt"), w.getString("title"), (0 until b.length()).map { i ->
                        val at = b.getJSONObject(i).getJSONArray("at")
                        Block(Sort.valueOf(b.getJSONObject(i).getString("sort").uppercase()), b.getJSONObject(i).getString("text"), (0 until at.length()).map(at::getInt))
                    }, w.optString("source"))
                }.getOrNull()
            }
        }

        /** Without names, because a person who got a name said the same. */
        fun source(lines: List<Said>): String = java.security.MessageDigest.getInstance("SHA-256").digest(lines.joinToString("\n") { it.text }.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

        /** What the computer answered about [lines]. Whatever names no line that was sent is dropped, and so is a heading with nothing under it. Null when nothing is left. */
        fun of(kind: Kind, answer: JSONObject, lines: List<Said>, model: String, madeAt: Long): Written? {
            val all = answer.getJSONArray("blocks")
            val read = (0 until all.length()).mapNotNull { i ->
                runCatching {
                    val o = all.getJSONObject(i)
                    val sort = Sort.valueOf(o.getString("sort").uppercase())
                    Block(sort, Insight.clean(o.getString("text"), 900), if (sort == Sort.HEADING) emptyList() else Insight.places(o.getJSONArray("lines"), lines)).takeIf { it.text.isNotEmpty() && (sort == Sort.HEADING || it.at.isNotEmpty()) }
                }.getOrNull()
            }
            val blocks = read.filterIndexed { i, b -> b.sort != Sort.HEADING || read.getOrNull(i + 1)?.sort.let { it != null && it != Sort.HEADING } }
            return if (blocks.isEmpty()) null else Written(kind, model, madeAt, Insight.clean(answer.optString("title"), 120), blocks, source(lines))
        }
    }
}
