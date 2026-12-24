package app.hed.backup

import java.io.File
import java.io.FileOutputStream

/**
 * What is known to be in one place: files that were compared after they arrived, and recordings that did not change since.
 * Lines are only added, so a crash costs at most the last one, and then that file is sent again.
 */
class Ledger(private val file: File) {
    class Kept(val size: Long, val sha: String)

    private val kept = HashMap<String, Kept>()
    private val stamps = HashMap<String, String>()
    private var lines = 0
    val names: Set<String> get() = kept.keys
    val isEmpty get() = kept.isEmpty()

    init {
        file.parentFile!!.mkdirs()
        if (file.exists()) file.forEachLine { l ->
            lines++
            val w = l.split(' ')
            when {
                w[0] == "+" && w.size == 4 && w[3].length == 64 -> w[2].toLongOrNull()?.let { kept[w[1]] = Kept(it, w[3]) }
                w[0] == "-" && w.size == 2 -> kept.remove(w[1])
                w[0] == "@" && w.size == 3 -> stamps[w[1]] = w[2]
                w[0] == "!" -> stamps.clear()
            }
        }
        // Much of it was replaced since, so it is written anew.
        if (lines > 1000 && lines > 3 * (kept.size + stamps.size)) {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(kept.entries.joinToString("") { "+ ${it.key} ${it.value.size} ${it.value.sha}\n" } + stamps.entries.joinToString("") { "@ ${it.key} ${it.value}\n" })
            tmp.renameTo(file)
        }
    }

    operator fun get(name: String): Kept? = kept[name]
    fun stamp(id: String): String? = stamps[id]

    fun add(name: String, size: Long, sha: String) {
        kept[name] = Kept(size, sha)
        write("+ $name $size $sha")
    }

    fun drop(name: String) {
        if (kept.remove(name) != null) write("- $name")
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

    // The line break comes first too, so a line that was cut in the middle does not spoil the next one.
    private fun write(line: String) = FileOutputStream(file, true).use { it.write("\n$line\n".toByteArray()) }
}
