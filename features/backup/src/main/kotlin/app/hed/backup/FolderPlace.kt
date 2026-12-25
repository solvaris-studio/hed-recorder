package app.hed.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.Os
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException

/** A folder the owner chose, on the phone, on a card or on a disk that is connected to it. What was written is read back and compared. */
class FolderPlace(private val ctx: Context, private val tree: Uri, private val cancelled: () -> Boolean = { false }) : Place {
    override val id = "folder-" + Vault.sha(tree.toString().toByteArray()).take(12)

    private val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    private val folders = HashMap<String, Uri>()
    private val files = HashMap<String, HashMap<String, Uri>>()
    /** What is left of writing that was cut off a while ago. */
    private val torn = ArrayList<Uri>()
    private var free: Long? = null

    /** The app that keeps the folder may never answer. A slow card is done with eight megabytes long before that. */
    private fun <T> ask(what: () -> T): T = try {
        patiently(180_000, cancelled, what)
    } catch (e: Exception) {
        throw folderSaid(e)
    }

    private class Child(val name: String, val uri: Uri, val size: Long, val folder: Boolean, val at: Long)

    private fun children(of: Uri): List<Child> {
        val found = ArrayList<Child>()
        val q = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(of))
        (ctx.contentResolver.query(q, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED), null, null, null) ?: throw Place.Refused(Place.Why.NO_FOLDER)).use {
            while (it.moveToNext()) found += Child(it.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), if (it.isNull(2)) -1 else it.getLong(2), it.getString(3) == Document.MIME_TYPE_DIR, it.getLong(4))
        }
        return found
    }

    override fun vaults(): List<String> = ask { children(root).filter { it.folder && it.name.matches(Vault.ID) }.map { folders[it.name] = it.uri; it.name } }

    override fun list(vault: String): Map<String, Long> = ask {
        val f = folder(vault, false) ?: return@ask emptyMap()
        val (new, whole) = children(f).partition { it.name.startsWith(NEW) }
        // Only looking: somebody may be writing one of them right now.
        torn += new.filter { torn(it.at, System.currentTimeMillis()) }.map { it.uri }
        files[vault] = whole.associateTo(HashMap()) { it.name to it.uri }
        whole.associate { it.name to it.size }
    }

    private fun folder(vault: String, make: Boolean): Uri? {
        folders[vault]?.let { return it }
        vaults()
        folders[vault]?.let { return it }
        if (!make) return null
        return (DocumentsContract.createDocument(ctx.contentResolver, root, Document.MIME_TYPE_DIR, vault) ?: throw IOException("create")).also { folders[vault] = it }
    }

    private fun known(vault: String): HashMap<String, Uri> {
        if (vault !in files) list(vault)
        return files.getOrPut(vault) { HashMap() }
    }

    override fun put(vault: String, name: String, data: ByteArray): String = ask {
        val f = folder(vault, true)!!
        val here = known(vault)
        torn.forEach { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, it) } }
        torn.clear()
        val made = DocumentsContract.createDocument(ctx.contentResolver, f, "application/octet-stream", NEW + name) ?: throw IOException("create")
        try {
            (ctx.contentResolver.openFileDescriptor(made, "w") ?: throw IOException("open")).use { fd ->
                val o = FileOutputStream(fd.fileDescriptor)
                for (at in data.indices step PIECE) {
                    if (cancelled()) throw CancellationException()
                    o.write(data, at, minOf(PIECE, data.size - at))
                }
                o.fd.sync()
                free = runCatching { Os.fstatvfs(fd.fileDescriptor).let { it.f_bavail * it.f_frsize } }.getOrNull()
            }
            val sha = Vault.sha(read(made))
            if (sha != Vault.sha(data)) throw Place.Refused(Place.Why.BROKEN)
            here.remove(name)?.let { DocumentsContract.deleteDocument(ctx.contentResolver, it) }
            here[name] = DocumentsContract.renameDocument(ctx.contentResolver, made, name) ?: made
            sha
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, made) }
            throw e
        }
    }

    private fun read(uri: Uri): ByteArray = (ctx.contentResolver.openInputStream(uri) ?: throw IOException("open")).use { i ->
        val o = java.io.ByteArrayOutputStream()
        val b = ByteArray(1 shl 16)
        while (true) {
            if (cancelled()) throw CancellationException()
            val n = i.read(b)
            if (n < 0) break
            o.write(b, 0, n)
            if (o.size() > Backup.MOST_FILE) throw Vault.Damaged()
        }
        o.toByteArray()
    }

    override fun get(vault: String, name: String): ByteArray = ask { try { read(known(vault)[name] ?: throw Vault.Damaged()) } catch (_: FileNotFoundException) { throw Vault.Damaged() } }

    override fun sha(vault: String, name: String): String? = ask {
        try { known(vault)[name]?.let { Vault.sha(read(it)) } } catch (_: FileNotFoundException) { null }
    }

    override fun remove(vault: String, name: String): Unit = ask {
        known(vault).remove(name)?.let { DocumentsContract.deleteDocument(ctx.contentResolver, it) }
    }

    /** The room on the disk of the last file that was written. Folders of other apps do not say. */
    override fun room(): Long? = free

    companion object {
        /** Before the name of a file that is not whole yet. */
        private const val NEW = "new-"
        private const val PIECE = 1 shl 20

        /** Whether a file that is not whole was left behind and not begun just now, as far as the folder says when it was written. */
        internal fun torn(at: Long, now: Long) = at > 0 && now - at > 86_400_000
    }
}

/** What the app that keeps the folder threw, as something the backup understands. It may be any app, and any exception. */
internal fun folderSaid(e: Exception): Exception = when {
    generateSequence<Throwable>(e) { it.cause }.take(20).any { it.message?.contains("ENOSPC") == true } -> Place.Refused(Place.Why.FULL)
    // A card that was taken out, a folder that was deleted, a permission that was taken back, or a folder where nothing can be written.
    e is SecurityException || e is IllegalArgumentException || e is UnsupportedOperationException || e is FileNotFoundException -> Place.Refused(Place.Why.NO_FOLDER)
    e is IOException || e is CancellationException -> e
    else -> Place.Refused(Place.Why.BROKEN)
}
