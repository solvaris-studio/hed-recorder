package app.hed.data

import app.hed.audio.Marker
import app.hed.audio.UserMeta

/** A change to the markers. Until the first one they are those the recording was made with, which [made] reads. */
internal fun UserMeta.withMarkers(made: () -> List<Marker>, edit: (List<Marker>) -> List<Marker>) =
    copy(markers = edit(markers ?: made()).sortedBy { it.frame })

/** The list with [new] where [old] is. Unchanged when [old] is not there any more. */
fun List<Marker>.replaced(old: Marker, new: Marker): List<Marker> = indexOf(old).let { i -> if (i < 0) this else toMutableList().also { it[i] = new } }
