package app.hed.backup

import app.hed.audio.writeAtomically
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * What is known to be in one place: files that were compared after they arrived, and recordings that did not change since.
 * Lines are only added, so a crash costs at most the last one, and then that file is sent again.
 */
class Ledger(private val file: File) {
    class Kept(val size: Long, val sha: String)
    /** The phone could not write it down. That says nothing about the place or about a recording. */
    class Unwritten(cause: IOException) : IOException("backup: ledger", cause)

    private val kept = HashMap<String, Kept>()
    private val stamps = HashMap<String, String>()
    private val going = HashSet<String>()
    private var lines = 0
    val names: Set<String> get() = kept.keys
    /** Files that were about to be removed. They may still be there. */
    val leaving: Set<String> get() = going
    /** What is known came from a restore, and another phone may still be using this backup. */
    var borrowed = false
        private set
    val isEmpty get() = kept.isEmpty()

    init {
        file.parentFile!!.mkdirs()
        if (file.exists()) file.forEachLine { l ->
            lines++
            val w = l.split(' ')
            when {
                w[0] == "+" && w.size == 4 && w[3].length == 64 -> w[2].toLongOrNull()?.let { kept[w[1]] = Kept(it, w[3]); going -= w[1] }
                w[0] == "x" && w.size == 2 -> { kept.remove(w[1]); going += w[1] }
                w[0] == "-" && w.size == 2 -> { kept.remove(w[1]); going -= w[1] }
                w[0] == "@" && w.size == 3 -> stamps[w[1]] = w[2]
                w[0] == "!" -> stamps.clear()
                w[0] == "~" -> borrowed = true
                w[0] == "=" -> borrowed = false
            }
        }
    }

    /** Written anew when much of it was replaced since. Only for whoever is sending: a line that somebody adds meanwhile would be lost. */
    fun shorten() {
        if (lines <= 1000 || lines <= 3 * (kept.size + stamps.size + going.size)) return
        val all = kept.entries.map { "+ ${it.key} ${it.value.size} ${it.value.sha}" } + going.map { "x $it" } + stamps.entries.map { "@ ${it.key} ${it.value}" } + if (borrowed) listOf("~") else emptyList()
        try { file.writeAtomically(all.joinToString("\n", postfix = "\n")) } catch (e: IOException) { throw Unwritten(e) }
        lines = all.size
    }

    operator fun get(name: String): Kept? = kept[name]
    fun stamp(id: String): String? = stamps[id]

    fun add(name: String, size: Long, sha: String) {
        kept[name] = Kept(size, sha)
        going -= name
        write("+ $name $size $sha")
    }

    /** Before it is removed there, so a stop in the middle cannot leave it here as if it were safe. */
    fun leave(name: String) {
        kept.remove(name)
        if (going.add(name)) write("x $name", now = true)
    }

    fun drop(name: String) {
        val had = kept.remove(name) != null
        if (going.remove(name) || had) write("- $name")
    }

    fun borrow() {
        borrowed = true
        write("~", now = true)
    }

    fun own() {
        if (!borrowed) return
        borrowed = false
        write("=", now = true)
    }

    fun stamp(id: String, stamp: String) {
        stamps[id] = stamp
        write("@ $id $stamp")
    }

    /** Every recording is looked at again. */
    fun again() {
        stamps.clear()
        write("!")
    }

    /** [now]: it is on the disk before anything else happens. What only says that something arrived can be lost, and costs sending it again. */
    private fun write(line: String, now: Boolean = false) {
        try {
            // The line break comes first too, so a line that was cut in the middle does not spoil the next one.
            FileOutputStream(file, true).use { it.write("\n$line\n".toByteArray()); if (now) it.fd.sync() }
        } catch (e: IOException) {
            throw Unwritten(e)
        }
        lines++
    }
}
