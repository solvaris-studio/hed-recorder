package app.hed.audio

import java.io.File

/** What work that was cut short left behind: half made recordings, decoded sound, half brought models, half received files. */
fun halfMade(noBackup: File, cache: File, files: File): List<File> =
    // Half made things are never in the cache now, but an older version left them there.
    listOf(noBackup, cache).flatMap { room -> room.listFiles().orEmpty().filter { it.name == "text" || it.name == "quick" || it.name == "making" || it.name == "received" || it.name.startsWith("restore-") } } +
        // A model that was only partly here. It is large, and the next time begins anew.
        listOf(File(files, "models/speech.tmp")).filter { it.exists() } +
        files.listFiles().orEmpty().filter { it.name.startsWith("models-") && it.name.endsWith(".tmp") }

/** Folders that stay behind empty after work that went well are nothing to ask about. */
fun somethingIn(found: List<File>) = found.any { it.isFile || !it.list().isNullOrEmpty() }
