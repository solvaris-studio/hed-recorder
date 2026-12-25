package app.hed.recorder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** What the screens hold while the phone is turned or its language changes. In memory only, so a key may be here. */
class Kept : ViewModel() {
    var list: LibraryState? = null
    var dialog by mutableStateOf<Ask?>(null)
    /** Waits for the owner to bring the model. */
    var wanted: List<String> = emptyList()
    /** What the page of folders and tags asks about. */
    internal var doing by mutableStateOf<Doing?>(null)
}
