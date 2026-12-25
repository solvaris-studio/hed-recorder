package app.hed.data

import app.hed.audio.Profile
import app.hed.audio.Recorder
import java.io.File

/** What one recording takes: its own files, and the copy outside the app if that is on the phone too. */
class Taken(val bytes: Long, val copy: Long, val trashed: Boolean)

/** What the app takes on the phone, in bytes, and what is [free] there. */
class Space(val each: Map<String, Taken>, val models: Long, val other: Long, val free: Long) {
    val recordings = each.values.sumOf { if (it.trashed) 0 else it.bytes }
    val trash = each.values.sumOf { if (it.trashed) it.bytes else 0 }
    val copies = each.values.sumOf { it.copy }

    /** What comes back when [ids] are deleted for good. */
    fun of(ids: Collection<String>) = ids.sumOf { id -> each[id]?.let { it.bytes + it.copy } ?: 0 }
}

/** [data]: everything the app has. [files]: its part that holds the [recordings] and the models. */
internal fun measure(data: File, files: File, recordings: File, free: Long, look: (File) -> Taken): Space {
    val models = files.listFiles().orEmpty().filter { it.name == "models" || it.name.startsWith("models-") }
    return Space(
        recordings.listFiles(File::isDirectory).orEmpty().associate { it.name to look(it) }, models.sumOf(::sizeOf),
        data.walkTopDown().onEnter { it != recordings && it !in models }.sumOf { if (it.isFile) it.length() else 0 }, free,
    )
}

fun sizeOf(f: File): Long = f.walkTopDown().sumOf { if (it.isFile) it.length() else 0 }

/** Files that were made to be shared, and in which nothing happened for an hour. A newer one may still be on its way to another app. */
internal fun idle(exports: File, now: Long): List<File> = exports.listFiles().orEmpty().filter { f -> now - f.walkTopDown().maxOf { it.lastModified() } > 3_600_000 }

/** How long one recording can be. While it is made there is the raw sound, and at its end the finished file next to it. */
fun Profile.secondsIn(free: Long): Long = ((free - Recorder.RESERVE) / (spec.bytesPerSecond + finishedBytes(3600L * spec.rate) / 3600)).coerceAtLeast(0)
