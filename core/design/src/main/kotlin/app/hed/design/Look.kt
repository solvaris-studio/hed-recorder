package app.hed.design

import androidx.compose.runtime.Immutable

/** How the wave is drawn. */
enum class Wave { BARS, BLOCKS, LINES }

enum class Night { SYSTEM, LIGHT, DARK }

/** What the owner chose about how the app looks. [text] comes on top of the size chosen for the whole phone. */
@Immutable
data class Look(
    val night: Night = Night.SYSTEM, val black: Boolean = false, val wallpaper: Boolean = false, val dense: Boolean = false, val text: Float = 1f, val wave: Wave = Wave.BARS,
)
