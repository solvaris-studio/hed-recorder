package app.hed.text

import app.hed.audio.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Those that wait for a text, on the disk. Keys only, never a word of what was said. */
class Line(private val file: File) {
    /** [kind]: what sort of recording, when the owner said so for a summary. [locked]: it was locked already when it was asked for. [tries]: how often it was begun and nothing came of it. [broke]: how often the computer at home took it and could not do it. */
    data class Item(val key: String, val kind: String? = null, val locked: Boolean = false, val tries: Int = 0, val broke: Int = 0)

    /** [GONE]: no finished recording, or in the trash. */
    enum class Found { OPEN, LOCKED, GONE }

    /** A file that is not there, or is damaged, gives nothing. */
    fun read(): List<Item> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map(a::getJSONObject).map { o -> Item(o.getString("key"), if (o.has("kind")) o.getString("kind") else null, o.optBoolean("locked"), o.optInt("tries"), o.optInt("broke")) }
    }.getOrDefault(emptyList())

    /** A message that is not kept is never written down. */
    fun write(items: List<Item>) {
        val all = items.filterNot { it.key.startsWith(Ended.QUICK) }
        if (all.isEmpty()) file.delete()
        else file.writeAtomically(JSONArray(all.map { JSONObject().put("key", it.key).put("kind", it.kind).put("locked", it.locked).put("tries", it.tries).put("broke", it.broke) }).toString())
    }

    companion object {
        /** Begun this often with nothing done, it may be what ends the app, and is not begun again by itself. */
        private const val TRIES = 3

        /** The first go back into the line, the second were begun too often. What is gone, or was locked since it was asked for, is in neither. */
        fun sort(items: List<Item>, found: (Item) -> Found): Pair<List<Item>, List<Item>> =
            items.filter { i -> found(i).let { it == Found.OPEN || it == Found.LOCKED && i.locked } }.partition { it.tries < TRIES }
    }
}
