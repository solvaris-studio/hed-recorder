package app.hed.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

/** A folder the owner chose, on the phone, on a card or on a disk that is connected to it. What was written is read back and compared. */
class FolderPlace(private val ctx: Context, private val tree: Uri) : Place {
    override val id = "folder-" + Vault.sha(tree.toString().toByteArray()).take(12)

    private val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    private val folders = HashMap<String, Uri>()
    private val files = HashMap<String, HashMap<String, Uri>>()

    /** The folder may be gone: a card that was taken out, or a permission that was taken back. */
    private fun <T> ask(what: () -> T): T = try {
        what()
    } catch (e: SecurityException) {
        throw Place.Refused(Place.Why.NO_FOLDER)
    } catch (e: IllegalArgumentException) {
        throw Place.Refused(Place.Why.NO_FOLDER)
    } catch (e: IOException) {
        if (generateSequence<Throwable>(e) { it.cause }.any { it.message?.contains("ENOSPC") == true }) throw Place.Refused(Place.Why.FULL)
        throw e
    }

    private class Child(val name: String, val uri: Uri, val size: Long, val folder: Boolean)

    private fun children(of: Uri): List<Child> {
        val found = ArrayList<Child>()
        val q = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(of))
        (ctx.contentResolver.query(q, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE), null, null, null) ?: throw Place.Refused(Place.Why.NO_FOLDER)).use {
            while (it.moveToNext()) found += Child(it.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), it.getLong(2), it.getString(3) == Document.MIME_TYPE_DIR)
        }
        return found
    }

    override fun vaults(): List<String> = ask { children(root).filter { it.folder && it.name.matches(Vault.ID) }.map { folders[it.name] = it.uri; it.name } }

    override fun list(vault: String): Map<String, Long> = ask {
        val f = folder(vault, false) ?: return@ask emptyMap()
        val all = children(f)
        val here = HashMap<String, Uri>()
        all.forEach { if (it.name.startsWith(NEW)) runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, it.uri) } else here[it.name] = it.uri }
        files[vault] = here
        all.filter { !it.name.startsWith(NEW) }.associate { it.name to it.size }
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
        val made = DocumentsContract.createDocument(ctx.contentResolver, f, "application/octet-stream", NEW + name) ?: throw IOException("create")
        try {
            (ctx.contentResolver.openFileDescriptor(made, "w") ?: throw IOException("open")).use { fd -> FileOutputStream(fd.fileDescriptor).let { it.write(data); it.fd.sync() } }
            val sha = Vault.sha(read(made))
            if (sha != Vault.sha(data)) throw IOException("folder: differs")
            here.remove(name)?.let { DocumentsContract.deleteDocument(ctx.contentResolver, it) }
            here[name] = DocumentsContract.renameDocument(ctx.contentResolver, made, name) ?: made
            sha
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, made) }
            throw if (e is UnsupportedOperationException) Place.Refused(Place.Why.NO_FOLDER) else e
        }
    }

    private fun read(uri: Uri): ByteArray = (ctx.contentResolver.openInputStream(uri) ?: throw IOException("open")).use { i ->
        val o = java.io.ByteArrayOutputStream()
        val b = ByteArray(1 shl 16)
        while (true) {
            val n = i.read(b)
            if (n < 0) break
            o.write(b, 0, n)
            if (o.size() > Backup.MOST_FILE) throw Vault.Damaged()
        }
        o.toByteArray()
    }

    override fun get(vault: String, name: String): ByteArray = ask { read(known(vault)[name] ?: throw Vault.Damaged()) }

    override fun sha(vault: String, name: String): String? = ask {
        try { known(vault)[name]?.let { Vault.sha(read(it)) } } catch (_: FileNotFoundException) { null }
    }

    override fun remove(vault: String, name: String): Unit = ask {
        known(vault).remove(name)?.let { DocumentsContract.deleteDocument(ctx.contentResolver, it) }
    }

    private companion object {
        /** Before the name of a file that is not whole yet. */
        const val NEW = "new-"
    }
}
