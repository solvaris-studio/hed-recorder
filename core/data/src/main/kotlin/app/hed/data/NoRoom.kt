package app.hed.data

import app.hed.audio.RecordingDir
import java.io.File
import java.io.FileOutputStream

/** True when [e] says that the disk is full, whether the file system says it or the database. */
fun noRoom(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(20).any { x -> FULL.any { it in x.message.orEmpty() } }

private val FULL = listOf("ENOSPC", "EDQUOT", "No space left", "database or disk is full")

/** A file that only takes space. On a full phone it is given back, so that a recording can still be moved to the trash or erased. */
class Reserve(private val file: File, private val free: () -> Long = { file.parentFile!!.usableSpace }) {
    /** Writes it, when there is plenty of room. */
    fun keep() {
        if (file.length() >= SIZE || free() <= PLENTY) return
        try {
            // Real blocks: a file that was only given a length takes no space.
            FileOutputStream(file).use { o ->
                val zeros = ByteArray(1 shl 16)
                repeat((SIZE / zeros.size).toInt()) { o.write(zeros) }
                o.fd.sync()
            }
        } catch (_: Exception) {
            file.delete()
        }
    }

    /** True when there was something to give. */
    fun give() = file.delete()

    /** Runs [write], and once more after giving the space back if there was none. So [write] must be safe to run twice. */
    inline fun <T> room(write: () -> T): T = try {
        write()
    } catch (e: Exception) {
        if (!noRoom(e) || !give()) throw e
        write()
    }

    companion object {
        const val SIZE = 8L * 1024 * 1024
        const val PLENTY = 256L * 1024 * 1024
    }
}

/**
 * The folder goes even when [note] cannot be written first, because on a full phone that is what makes room. It is written then.
 * [late] are notes about copies that found no room. Only copy.json has their addresses, so the rest of what takes room goes around it
 * and they are written while it is still there. Those that were written are taken out of [late].
 */
internal fun eraseFolder(dir: File, late: MutableList<() -> Unit> = mutableListOf(), note: () -> Unit) {
    if (late.isNotEmpty()) {
        RecordingDir(dir).hollow()
        late.removeAll { runCatching(it).isSuccess }
    }
    val noted = runCatching(note).isSuccess
    dir.deleteRecursively()
    if (!noted) note()
}
