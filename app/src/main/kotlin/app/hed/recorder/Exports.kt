package app.hed.recorder

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.hed.audio.Edits
import app.hed.audio.FileChoice
import app.hed.audio.Making
import app.hed.audio.Op
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.fileName
import app.hed.audio.hasRoom
import app.hed.text.TextFormat
import app.hed.text.Writing
import java.io.File
import java.text.DateFormat
import java.util.Date
import app.hed.design.R as D

/** The edits that what others read follows. With everything inside ([whole]) the sound keeps what was cut, and only the hidden is left out. */
internal fun told(edits: Edits, whole: Boolean) = if (whole) Edits(edits.ops.filter { it.type == Op.Type.HIDE }) else edits

/** Files for others, made from recordings. What the owner hid is hidden in all of them. */
class Exports(private val ctx: Context, private val making: Making) {
    val root = File(ctx.cacheDir, "exports")

    private fun free(dir: File, name: String, extension: String): File {
        var out = File(dir, name)
        var n = 1
        while (out.exists()) out = File(dir, "${name.substringBeforeLast('.')} (${n++}).$extension")
        return out
    }

    fun sound(d: RecordingDir, choice: FileChoice, dir: File, cancelled: () -> Boolean, progress: (Float) -> Unit): File {
        val name = ctx.resources.fileName(Store(ctx).fileName, d.readInfo(), d.readUser(), choice.container.extension)
        return free(dir, name, choice.container.extension).also { making.export(d, choice, name.substringBeforeLast('.'), it, cancelled, progress = progress) }
    }

    /** One file with everything inside, for another device: see [Making.outgoing]. Throws when it may not leave, or changed while it was made. */
    fun whole(d: RecordingDir, dir: File, cancelled: () -> Boolean, progress: (Float) -> Unit): File {
        val o = making.outgoing(d, ctx.getString(R.string.hidden_word)) ?: throw java.io.IOException("export: may not leave")
        val size = o.size
        if (!o.hasRoom || size != null && !hasRoom(ctx, Store(ctx), size)) throw Making.NoSpace()
        return free(dir, o.fileName, o.container.extension).also { f -> f.outputStream().use { o.write(it, cancelled, progress) } }
    }

    /** Null when there is no transcript. */
    fun text(d: RecordingDir, format: TextFormat, times: Boolean, dir: File): File? {
        val info = d.readInfo()
        val user = d.readUser()
        val t = d.readTranscript()?.edited(user.edits, info.frames, info.meta.profile.spec.rate, ctx.getString(R.string.hidden_word))?.named { ctx.getString(R.string.speaker, it) } ?: return null
        val name = ctx.resources.fileName(Store(ctx).fileName, info, user, format.extension)
        val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, ctx.resources.configuration.locales[0])
        return free(dir, name, format.extension).also { f ->
            f.outputStream().use { Writing(t, user.title ?: info.meta.title ?: name.substringBeforeLast('.'), date.format(Date(info.meta.startedAt)), times, ctx.resources.getFont(D.font.rubik_regular)).write(format, it) }
        }
    }

    /** What was said, the way others will read it. */
    fun said(d: RecordingDir, edits: Edits): String {
        val info = d.readInfo()
        val t = d.readTranscript()?.edited(edits, info.frames, info.meta.profile.spec.rate, ctx.getString(R.string.hidden_word)) ?: return ""
        return t.named { ctx.getString(R.string.speaker, it) }.paragraphs.joinToString("\n\n") { p -> listOfNotNull(p.speaker, p.text).joinToString(": ") }
    }

    /** Null when nothing is hidden, and then there is nothing to look at first. [whole]: with everything inside. */
    fun preview(of: List<RecordingDir>, whole: Boolean = false): String? = of.filter { d -> !d.readUser().edits.hidden(d.readInfo().frames).isEmpty() }
        .takeIf { it.isNotEmpty() }?.joinToString("\n\n") { said(it, told(it.readUser().edits, whole)) }

    /** Into the document the owner made, or new ones in the folder they chose. */
    fun save(files: List<File>, dir: File, place: Uri, folder: Boolean, mime: String) {
        try {
            for (f in files) {
                val to = if (!folder) place else DocumentsContract.createDocument(
                    ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(place, DocumentsContract.getTreeDocumentId(place)), mime, f.name,
                ) ?: throw java.io.IOException("create")
                ctx.contentResolver.openOutputStream(to, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
