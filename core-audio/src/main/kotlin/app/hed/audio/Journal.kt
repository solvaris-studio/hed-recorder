package app.hed.audio

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Append-only event list. Every line reaches the disk before [add] returns. */
class Journal(file: File) : AutoCloseable {
    private val out = FileOutputStream(file, true)

    @Synchronized
    fun add(type: String, frame: Long, vararg extra: Pair<String, Any?>) {
        val o = JSONObject().put("e", type).put("f", frame).put("t", System.currentTimeMillis())
        extra.forEach { (k, v) -> if (v != null) o.put(k, v) }
        out.write("$o\n".toByteArray())
        out.fd.sync()
    }

    @Synchronized
    override fun close() = out.close()

    data class Event(val type: String, val frame: Long, val time: Long, val json: JSONObject)

    companion object {
        /** A line cut in half by a crash is skipped, the rest is kept. */
        fun read(file: File): List<Event> = if (!file.exists()) emptyList() else file.readLines().mapNotNull {
            runCatching { JSONObject(it).let { o -> Event(o.getString("e"), o.getLong("f"), o.getLong("t"), o) } }.getOrNull()
        }
    }
}
