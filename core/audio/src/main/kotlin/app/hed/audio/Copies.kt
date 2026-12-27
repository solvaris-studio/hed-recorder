package app.hed.audio

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** The second copy of every recording, outside the app, so it survives removing the app. */
class Copies(private val ctx: Context, private val store: Store) {
    /** Copies of erased recordings, in a place that did not answer. One small file for each, because two processes write here. */
    private val later = File(ctx.filesDir, "copies-to-remove")

    /**
     * The recorder writes copies, and the screens lock, erase and copy again what was brought back, each in its own process. Only the short steps wait for each other.
     * So what was read before one of them may be old by then, and nothing is written over copy.json without reading it again inside the step.
     */
    private fun <T> exclusive(block: () -> T): T = synchronized(LOCK) {
        RandomAccessFile(File(ctx.filesDir, "copies.lock"), "rw").use { f -> f.channel.lock().use { block() } }
    }

    /**
     * Makes the copy match the recording. Returns true when something was written.
     * A changed title or marker makes a new file first, and only then removes the old one.
     */
    fun sync(d: RecordingDir, missing: Boolean = false): Boolean {
        // Its sound is not here to copy, and what is left of it elsewhere stays as it is.
        if (d.awayFile.exists()) return false
        if (runCatching { d.readUser().locked }.getOrDefault(false)) return d.copy.exists() && runCatching { withdraw(d).let { it.refused.isEmpty() && it.unreachable == 0 } }.getOrDefault(false)
        val target = store.copyTarget
        if (target == Store.COPY_NONE) return false
        try {
            val stamp = stamp(d)
            val old = read(d)
            if (!missing && old != null && old.stamp == stamp && old.target == target) return false
            val user = d.readUser()
            if (user.deletedAt > 0) return false
            val info = d.readInfo()
            val name = ctx.resources.fileName(store.fileName, info, user)
            val content = sha(d.describe().toString())
            if (!missing && old != null && old.target == target && old.content == content && old.name == name) {
                exclusive { if (!d.readUser().locked && read(d) == old) write(d, old.copy(stamp = stamp)) } // only the listening position changed
                return false
            }
            val room = if (target == Store.COPY_RECORDINGS) Environment.getExternalStorageDirectory().usableSpace else Long.MAX_VALUE
            if (room < info.bytes + d.peaks.length() + Recorder.RESERVE) return false
            // After a new installation Android lets only the owner remove older files, so they are remembered until then.
            var before = old?.let { it.stale + it.uri }.orEmpty()
            val uri = create(target, name, info.meta.profile.container.mime) ?: return false
            // If the app is killed before the copy is written down, this is the only thing that still knows about the file.
            var note: File? = null
            try {
                note = begun(d, uri)
                (ctx.contentResolver.openFileDescriptor(uri, "w") ?: throw IOException("open")).use { fd ->
                    FileOutputStream(fd.fileDescriptor).let {
                        val out = it.buffered(1 shl 16)
                        Embedded.write(d, info, out)
                        out.flush()
                        it.fd.sync()
                    }
                }
                ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
                    FileInputStream(fd.fileDescriptor).channel.let { ch ->
                        val found = Embedded.read(ch) ?: throw IOException("copy")
                        val digest = Digest()
                        Embedded.restore(ch, found, digest)
                        if (digest.hex() != info.sha256) throw IOException("copy differs")
                    }
                }
                exclusive {
                    // The owner may have locked it, or taken its sound off the phone, while this was being written.
                    if (d.readUser().locked || d.awayFile.exists()) throw IOException("locked")
                    if (target == Store.COPY_RECORDINGS) ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    before = older(before, read(d), uri.toString())
                    write(d, Copy(uri.toString(), name, target, content, stamp, before))
                    note.delete()
                }
            } catch (e: Exception) {
                if (remove(uri) || gone(true, uri)) note?.delete()
                throw e
            }
            val removed = before.filter { remove(Uri.parse(it)) || gone(d, Uri.parse(it)) }
            if (removed.isNotEmpty()) exclusive { if (!d.readUser().locked) read(d)?.let { write(d, without(it, removed)) } }
            // The old copy held the name until now, so the new one was called "name (1)".
            if (removed.isNotEmpty() && target == Store.COPY_RECORDINGS) runCatching { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) }
            return true
        } catch (_: Exception) {
            return false // the recording itself is safe. The next opening tries again
        }
    }

    /**
     * Room is made: every copy that is kept track of and is on the phone itself goes, also an older one in another folder. One on a card or with a service stays.
     * As with [withdraw], the recording is read to its end first, and what stays behind on the phone is told.
     */
    fun withdrawFromPhone(d: RecordingDir): Left {
        // Its addresses cannot be read, so all that can be done is to say that a copy may be left.
        if (read(d) == null && d.copy.exists()) return Left(unreachable = 1)
        return withdraw(d) { address -> Uri.parse(address).let { onPhone(it.authority, runCatching { DocumentsContract.getDocumentId(it) }.getOrNull()) } }
    }

    /**
     * A locked recording has no copy outside the app. Before the copy goes, the recording itself is read to its end, because then it is the only one.
     * A damaged one keeps its copy, and this fails. What could not be removed is remembered, and tried again later.
     */
    fun withdraw(d: RecordingDir, which: (address: String) -> Boolean = { true }): Left {
        // Whoever locks writes that down first, so a copy that is not written down by now will not be made.
        exclusive { dropBegun(d) }
        if (read(d)?.let { c -> (c.stale + c.uri).any(which) } != true) return Left()
        val info = d.readInfo()
        val digest = Digest()
        Closed.stream(java.io.File(d.dir, info.file)).use { it.copyTo(digest, 1 shl 16) }
        if (digest.hex() != info.sha256) throw IOException("damaged")
        return exclusive {
            val c = read(d) ?: return@exclusive Left()
            val going = (c.stale + c.uri).filter(which)
            val left = remaining(d, going)
            val now = after(c, going, left)
            if (now == null) d.copy.delete() else write(d, now)
            sorted(left)
        }
    }

    /**
     * Before a recording is erased for good. What does not answer now is tried again whenever the copies are looked over.
     * [keep] runs each write of a note about that, so that the caller can make room for it on a full disk.
     */
    fun erase(d: RecordingDir, keep: (() -> Unit) -> Unit = { it() }): Left = exclusive {
        dropBegun(d)
        val c = read(d)
        val left = c?.let { remaining(d, it.stale + it.uri) }.orEmpty()
        val l = sorted(left)
        // A note that cannot be written must not keep the recording from being erased.
        for (uri in left) runCatching {
            keep {
                Files.createDirectories(later.toPath()) // unlike mkdirs, it says when there was no room
                File(later, if (Uri.parse(uri) in l.refused) ASK + sha(uri) else sha(uri)).writeAtomically(uri)
            }
        }
        // Its address cannot be read, so all that can be done is to say that a copy may be left.
        if (c == null && d.copy.exists()) Left(l.refused, l.unreachable + 1) else l
    }

    /** Copies of erased recordings that only the owner can remove, and nobody has asked them yet. */
    fun toAsk(): List<Uri> {
        val files = later.listFiles { f -> f.name.startsWith(ASK) && !f.name.endsWith(".tmp") }.orEmpty()
        if (files.isEmpty()) return emptyList()
        val used = inUse()
        return files.mapNotNull { f ->
            val uri = runCatching { f.readText() }.getOrNull() ?: return@mapNotNull null
            if (uri in used || !exists(Uri.parse(uri))) { f.delete(); null } else Uri.parse(uri)
        }
    }

    /** Android showed the question. The answer is the owner's, and it is not asked again. */
    fun asked(uris: List<Uri>) = uris.forEach { File(later, ASK + sha(it.toString())).delete() }

    private fun inUse() = store.all().mapNotNull(::read).flatMapTo(HashSet()) { it.stale + it.uri }

    private fun begun(d: RecordingDir, uri: Uri): File {
        later.mkdirs()
        return File(later, noteName(d.id, sha(uri.toString()))).also { it.writeAtomically(uri.toString()) }
    }

    /** Copies of this one that nobody finished. Whoever is still writing one finds out by itself that it is locked or gone. */
    private fun dropBegun(d: RecordingDir) {
        val c = read(d)
        if (c == null && d.copy.exists()) return // it cannot be read now, so nobody knows whether this is the good copy
        val notes = later.listFiles { f -> noteOf(f.name) == d.id }.orEmpty()
        if (notes.isEmpty()) return
        val used = inUse()
        for (f in notes) runCatching {
            val uri = f.readText()
            // Written down before the app was killed: a copy like any other, and it goes only after the recording was checked. Or another recording has a copy at the same address by now.
            if (uri in used || remove(Uri.parse(uri)) || gone(true, Uri.parse(uri))) f.delete()
        }
    }

    private fun removeLater() {
        val files = later.listFiles { f -> !f.name.startsWith(ASK) || f.name.endsWith(".tmp") }.orEmpty()
        if (files.isEmpty()) return
        // Brought back since, or a new copy that got the same address: not ours to remove any more.
        val used = inUse()
        for (f in files) runCatching {
            val id = noteOf(f.name)
            // One that began lately may still be on its way.
            if ((id != null || f.name.endsWith(".tmp")) && System.currentTimeMillis() - f.lastModified() < 3_600_000) return@runCatching
            if (f.name.endsWith(".tmp")) { f.delete(); return@runCatching }
            if (id != null && store.dir(id).let { it.copy.exists() && read(it) == null }) return@runCatching // maybe it is the good one
            val uri = f.readText()
            if (uri in used || remove(Uri.parse(uri)) || gone(id != null, Uri.parse(uri))) f.delete()
        }
    }

    private fun remaining(d: RecordingDir, addresses: List<String>) = addresses.filter { !remove(Uri.parse(it)) && !gone(d, Uri.parse(it)) }

    private fun sorted(left: List<String>): Left {
        val refused = left.map(Uri::parse).filter { it.authority == MediaStore.AUTHORITY && exists(it) }
        return Left(refused, left.size - refused.size)
    }

    /** [refused]: Android lets only the owner remove them. [unreachable]: nobody answers there now, like a card that was taken out. */
    class Left(val refused: List<Uri> = emptyList(), val unreachable: Int = 0)

    /** Sure that it is not there. A place that does not answer is not a proof. */
    private fun gone(d: RecordingDir, uri: Uri) = gone(!d.restored.exists(), uri)
    private fun gone(ours: Boolean, uri: Uri): Boolean = !exists(uri) && runCatching {
        if (DocumentsContract.isDocumentUri(ctx, uri)) {
            val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            ctx.contentResolver.query(root, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count > 0 } == true
        } else {
            // A file from an earlier installation is hidden from us without the permission.
            val seen = ours || ctx.checkSelfPermission(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            seen && ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count == 0 } == true
        }
    }.getOrDefault(false)

    private fun stamp(d: RecordingDir) = maxOf(d.done.lastModified(), d.user.lastModified(), d.transcript.lastModified(), d.insight.lastModified(), d.written.lastModified())

    /**
     * Every finished recording, a step for each, so that the caller can do other work between them. A step returns true when it wrote.
     * A copy that was removed from the phone's folder is made again.
     */
    fun pass(): List<() -> Boolean> {
        runCatching { removeLater() }
        val here = if (store.copyTarget == Store.COPY_RECORDINGS) runCatching { findInRecordings().mapTo(HashSet()) { it.toString() } }.getOrNull() else null
        return store.all().filter { it.isFinished }.map { d ->
            {
                val c = read(d)
                sync(d, missing = here != null && c != null && c.target == Store.COPY_RECORDINGS && c.uri !in here && !exists(Uri.parse(c.uri)))
            }
        }
    }

    fun exists(uri: Uri): Boolean = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() ?: false

    data class Copy(val uri: String, val name: String, val target: String, val content: String, val stamp: Long, val stale: List<String> = emptyList())

    fun read(d: RecordingDir): Copy? = if (!d.copy.exists()) null else runCatching {
        JSONObject(Closed.text(d.copy)).let { Copy(it.getString("uri"), it.getString("name"), it.getString("target"), it.getString("content"), it.getLong("stamp"),
                it.optJSONArray("stale")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()) }
    }.getOrNull()

    private fun write(d: RecordingDir, c: Copy) = d.copy.save(
        JSONObject().put("uri", c.uri).put("name", c.name).put("target", c.target).put("content", c.content).put("stamp", c.stamp).put("stale", JSONArray(c.stale)).toString(),
    )

    /** After a new installation the files belong to nobody we are, so Android may refuse. Then it returns false. */
    fun remove(uri: Uri): Boolean = runCatching {
        if (DocumentsContract.isDocumentUri(ctx, uri)) DocumentsContract.deleteDocument(ctx.contentResolver, uri) else ctx.contentResolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    private fun create(target: String, name: String, mime: String): Uri? {
        if (target == Store.COPY_RECORDINGS) return ctx.contentResolver.insert(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )
        val tree = Uri.parse(target)
        return DocumentsContract.createDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), mime, name)
    }

    /** Copies from an earlier installation, newest first. Reading them needs the audio permission. */
    fun findInRecordings(): List<Uri> {
        val base = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val found = mutableListOf<Uri>()
        ctx.contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf("$FOLDER/"), "${MediaStore.MediaColumns._ID} DESC")?.use {
            while (it.moveToNext()) found += ContentUris.withAppendedId(base, it.getLong(0))
        }
        return found
    }

    fun findInTree(tree: Uri): List<Uri> {
        val found = mutableListOf<Uri>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use {
            while (it.moveToNext()) if (it.getString(1)?.let { m -> m.startsWith("audio/") || m == "application/ogg" } == true) found += DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
        }
        return found
    }

    /** Rebuilds one recording from its copy. False when it is already here, is not ours, or is damaged. */
    fun restore(uri: Uri, target: String): Boolean = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            val ch = FileInputStream(fd.fileDescriptor).channel
            val found = Embedded.read(ch) ?: return false
            val id = found.json.getString("id")
            val name = ctx.resources.fileName(store.fileName, Info.parse(found.json.toString()), UserMeta.parse(found.json.getJSONObject("user").toString()))
            store.rebuild(ctx.noBackupFilesDir, found.json, found.peaks, { Embedded.restore(ch, found, it) }) { made ->
                write(made, Copy(uri.toString(), name, target, sha(made.describe().put("id", id).toString()), stamp(made)))
            }
        }
    } catch (_: Exception) {
        false
    }

    /** The same from a file that somebody else may have made, already open. [json] is what [incoming] made of its description. It is only read, and not taken over as the copy. */
    internal fun restore(ch: FileChannel, found: Embedded.Found, json: JSONObject): Boolean =
        runCatching { store.rebuild(ctx.noBackupFilesDir, json, found.peaks, { Embedded.restore(ch, found, it) }) }.getOrDefault(false)

    private fun sha(s: String) = Digest().apply { write(s.toByteArray()) }.hex()

    private class Digest : java.io.OutputStream() {
        private val d = MessageDigest.getInstance("SHA-256")
        override fun write(b: Int) = d.update(b.toByte())
        override fun write(b: ByteArray, off: Int, len: Int) = d.update(b, off, len)
        fun hex() = d.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val ASK = "ask-"

        /** Whether what is at [authority] is kept on the phone itself. [document]: the id of the file there, when it has one. */
        internal fun onPhone(authority: String?, document: String?): Boolean = when (authority) {
            MediaStore.AUTHORITY -> true
            "com.android.externalstorage.documents" -> document?.substringBefore(':') in listOf("primary", "home")
            // The Downloads shortcut of the folder picker.
            "com.android.providers.downloads.documents" -> true
            else -> false
        }

        /**
         * What is written down of the copies after those [going] were to be removed, and [left] of them could not be. Null when there is none any more.
         * A current copy that was not to be removed stays as good as it was. Otherwise nothing is ever taken for a good copy: one is made anew when one is wanted.
         */
        internal fun after(c: Copy, going: List<String>, left: List<String>): Copy? {
            val stays = (c.stale + c.uri).filter { it !in going || it in left }
            return when {
                stays.isEmpty() -> null
                c.uri !in going -> c.copy(stale = stays - c.uri)
                else -> c.copy(name = "", uri = stays.last(), stale = stays.dropLast(1), content = "", stamp = 0)
            }
        }

        /**
         * The older copies once a new one at [made] was checked: [before], those known when it was begun, and all that is written down [now], because the
         * other process may have made one of its own meanwhile. [made] itself is never one of them: the name of a file that was gone may be given again.
         */
        internal fun older(before: List<String>, now: Copy?, made: String): List<String> = (before + now?.let { it.stale + it.uri }.orEmpty()).distinct() - made

        /** What is written down once [removed] are gone. All the rest stays as it is written [now], also what the other process added meanwhile. */
        internal fun without(now: Copy, removed: List<String>): Copy = now.copy(stale = now.stale - removed.toSet())

        internal fun noteName(id: String, sha: String) = "new-$id-${sha.take(16)}"

        /** Whose note it is. One id may be the beginning of another: two recordings of the same second are called x and x-1. */
        internal fun noteOf(name: String): String? = Regex("new-(.+)-[0-9a-f]{16}").matchEntire(name)?.groupValues?.get(1)

        private val LOCK = Any()
        val FOLDER = "${Environment.DIRECTORY_RECORDINGS}/Hed"
    }
}
