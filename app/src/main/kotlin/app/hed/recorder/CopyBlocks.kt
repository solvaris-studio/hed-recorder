package app.hed.recorder

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import app.hed.audio.Store
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.design.R as D

private const val FOLDER = "folder"

/** Still waiting for a second copy. A locked one gets none, and one whose sound was removed to make room has nothing here to copy. */
internal fun uncopied(all: List<Recording>) = all.filter { it.deletedAt == 0L && !it.copied && !it.locked && !it.away }

/** Whether it is true that every recording has one. A locked one, and one whose sound was removed, may have none although nothing waits for it. */
internal fun allCopied(all: List<Recording>) = all.all { it.deletedAt != 0L || it.copied }

/** Where the second copy of every recording goes, and recordings that an earlier installation left there. [every] has the locked ones also while they are closed: what is said of all of them has to be true of those too. */
@Composable
fun CopyBlocks(every: List<Recording>, target: String, onTarget: (String) -> Unit, onPickFolder: () -> Unit, onFindEarlier: (Boolean) -> Unit, found: String?) = Column {
    val c = Hed.colors
    val other = target != Store.COPY_RECORDINGS && target != Store.COPY_NONE
    val folder = if (other) folderName(target.toUri()) else null
    val missing = uncopied(every).size
    Block(stringResource(R.string.copies)) {
        Pick(
            stringResource(R.string.copies_place),
            listOf(Store.COPY_RECORDINGS to stringResource(R.string.copies_recordings), FOLDER to stringResource(R.string.copies_folder), Store.COPY_NONE to stringResource(R.string.copies_off)),
            if (other) FOLDER else target, stringResource(R.string.copies_about), if (every.isNotEmpty() && target != Store.COPY_NONE && allCopied(every)) stringResource(R.string.copies_all) else null, folder?.let { "\u2068$it\u2069" },
            means = { when (it) { Store.COPY_RECORDINGS -> "Recordings/Hed"; FOLDER -> folder; else -> stringResource(R.string.copies_off_about) } },
        ) { if (it == FOLDER) onPickFolder() else onTarget(it) }
        if (target == Store.COPY_NONE) Note(stringResource(R.string.copies_off_about), c.mark, live = true)
        else if (missing > 0) Note(pluralStringResource(R.plurals.copies_missing, missing, missing), c.mark, live = true)
    }
    Block(stringResource(R.string.restore_title)) {
        Cell(stringResource(R.string.restore_phone), icon = D.drawable.ic_search, acts = true) { onFindEarlier(false) }
        Cell(stringResource(R.string.restore_folder), icon = D.drawable.ic_folder, acts = true) { onFindEarlier(true) }
        if (found != null) Note(found, c.ink, live = true)
    }
}

/** What a search finds here: the names of the rows, and more words for each. */
@Composable
fun copyRows(): List<Pair<String, String>> = listOf(
    stringResource(R.string.copies_place) to listOf(R.string.copies, R.string.copies_recordings, R.string.copies_folder, R.string.copies_off).map { stringResource(it) }.joinToString(" "),
    stringResource(R.string.restore_phone) to stringResource(R.string.restore_title),
    stringResource(R.string.restore_folder) to stringResource(R.string.restore_title),
)
