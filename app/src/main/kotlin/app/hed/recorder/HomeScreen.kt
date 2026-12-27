package app.hed.recorder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.hed.audio.Profile
import app.hed.audio.Status
import app.hed.audio.Store
import app.hed.audio.profileName
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.design.R as D
import kotlinx.coroutines.delay

/** The three pages that are always one tap away. */
enum class Tab(val title: Int, val icon: Int) { RECORD(R.string.tab_record, D.drawable.ic_mic), LIST(R.string.recordings, D.drawable.ic_list), TASKS(R.string.tasks, D.drawable.ic_check) }

/** A page that opens over the three, from the menu of the recordings. */
enum class Over { TRASH, FOLDERS, STORAGE, FREE, TRANSFER }

/** The bar with the three pages, at the bottom or at the side of a low screen. [below] stays in sight on all of them. */
@Composable
fun Home(tab: Tab, onTab: (Tab) -> Unit, below: @Composable () -> Unit, content: @Composable () -> Unit) {
    val c = Hed.colors
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
        val low = maxHeight < 480.dp && maxWidth > maxHeight
        Row(Modifier.fillMaxSize()) {
            if (low && !typing) NavigationRail(Modifier.fillMaxHeight(), containerColor = c.background, windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) {
                Spacer(Modifier.weight(1f))
                Tab.entries.forEach { t ->
                    NavigationRailItem(
                        t == tab, { onTab(t) }, { Icon(painterResource(t.icon), null) }, label = { Text(stringResource(t.title), textAlign = TextAlign.Center, maxLines = 2) },
                        colors = NavigationRailItemDefaults.colors(c.tape, c.ink, c.deck, c.soft, c.soft),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                Column(Modifier.widthIn(max = 720.dp)) { below() }
                if (!low && !typing) {
                    HorizontalDivider(color = c.deck)
                    NavigationBar(containerColor = c.background, windowInsets = WindowInsets(0, 0, 0, 0)) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                t == tab, { onTab(t) }, { Icon(painterResource(t.icon), null) }, label = { Text(stringResource(t.title), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                colors = NavigationBarItemDefaults.colors(c.tape, c.ink, c.deck, c.soft, c.soft),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The first page: one large button, and what belongs to the moment before it is pressed. */
@Composable
fun RecordPage(
    s: Status, connected: Boolean, denied: Boolean, store: Store, /** The first recording is still ahead. */ first: Boolean, playback: Playback, onRecord: (String) -> Unit, onOpenRecording: () -> Unit,
    onBack: () -> Unit, onPermissions: () -> Unit, onOptions: () -> Unit, notices: @Composable () -> Unit, card: @Composable () -> Unit,
) {
    val c = Hed.colors
    val res = LocalResources.current
    var chosen by rememberSaveable { mutableStateOf(store.lastProfile) }
    var checking by rememberSaveable { mutableStateOf(false) }
    val active = s.phase == Status.Phase.RECORDING || s.phase == Status.Phase.PAUSED
    val ready = s.phase == Status.Phase.READY
    val kinds = store.shown()
    // The kind that was chosen may have been deleted meanwhile.
    val profile = if (ready || active) s.profile else chosen.takeIf { id -> kinds.any { it.id == id } } ?: kinds.first().id

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                IconButton(onOptions) { Icon(painterResource(D.drawable.ic_settings), stringResource(R.string.settings)) }
            }
            notices()
            Problem(s, denied, onPermissions)
            BoxWithConstraints(Modifier.weight(1f)) {
                val high = maxHeight
                val round = (high * 0.36f).coerceIn(132.dp, 196.dp)
                @Composable
                fun Main() = when {
                    active -> {
                        val time = clock(s.frames / s.rate)
                        Round(round, true, c.rec, c.deck, c.rec, stringResource(R.string.back_to_recording), onOpenRecording, shows = true) {
                            Text(stringResource(if (s.phase == Status.Phase.PAUSED) R.string.paused else R.string.recording), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                            Text(time, maxLines = 1, style = Hed.digits.merge(MaterialTheme.typography.headlineMedium))
                        }
                    }
                    else -> Round(round, connected, if (ready) c.mark else c.rec, c.rec, c.onRec, if (ready) stringResource(R.string.record_back, clock(s.frames / s.rate)) else stringResource(R.string.record_with, res.profileName(profile)), { playback.pause(); onRecord(if (ready) chosen else profile) }) {
                        Icon(painterResource(D.drawable.ic_mic), null, Modifier.size(44.dp))
                        Text(stringResource(R.string.tab_record), Modifier.padding(top = 4.dp), maxLines = 1, style = MaterialTheme.typography.titleLarge)
                    }
                }
                @Composable
                fun Before() {
                    if (active) return
                    if (ready) Text(stringResource(R.string.record_back, clock(s.frames / s.rate)), color = c.soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                    else Kinds(kinds, profile) { chosen = it; store.lastProfile = it }
                }
                @Composable
                fun After() {
                    if (first) Text(stringResource(R.string.start_first), Modifier.padding(horizontal = 24.dp), color = c.soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    if (!active) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                        if (!ready) Quiet(D.drawable.ic_back_10, R.string.back_title, onBack)
                        Quiet(D.drawable.ic_ear, R.string.check_mic) { playback.pause(); checking = true }
                    }
                    card()
                }
                if (maxWidth > high && high < 440.dp) Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { Before(); After() }
                    Box(Modifier.weight(1f), Alignment.Center) { Main() }
                } else Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = high).padding(horizontal = 20.dp, vertical = 16.dp),
                    Arrangement.spacedBy(28.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) { Before(); Main(); After() }
            }
        }
    }
    if (checking) ReadinessSheet(store.profile(profile), store) { checking = false }
}

@Composable
private fun Kinds(kinds: List<Profile>, profile: String, onProfile: (String) -> Unit) {
    val res = LocalResources.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            kinds.forEach { p -> FilterChip(p.id == profile, { onProfile(p.id) }, { Text(res.profileName(p.id), style = MaterialTheme.typography.bodyLarge) }, Modifier.semantics { role = Role.RadioButton }) }
        }
        Text(res.profileAbout(profile), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
    }
}

/** [shows]: the words in it are read as they are, such as the running time, and [about] only says what a press does. */
@Composable
private fun Round(size: Dp, enabled: Boolean, ring: Color, fill: Color, ink: Color, about: String, onClick: () -> Unit, shows: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.size(size + 20.dp), Alignment.Center) {
    Surface(Modifier.size(size + 20.dp), CircleShape, Hed.colors.background, border = BorderStroke(2.dp, ring.copy(alpha = 0.45f))) {}
    Surface(onClick, Modifier.size(size).semantics { role = Role.Button; if (shows) onClick(label = about, action = null) else contentDescription = about }, enabled, CircleShape, fill, ink) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, content = content)
    }
}

@Composable
private fun Quiet(icon: Int, text: Int, onClick: () -> Unit) = TextButton(onClick, Modifier.defaultMinSize(minHeight = 48.dp)) {
    Icon(painterResource(icon), null, Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Problem(s: Status, denied: Boolean, onSettings: () -> Unit) {
    val text = if (denied) R.string.mic_denied else when (s.problem) {
        "DISK_FULL" -> R.string.problem_full
        "WRITE_FAILED" -> R.string.problem_write
        "NO_SPACE" -> R.string.problem_no_space
        "NOT_ALLOWED" -> R.string.problem_not_allowed
        "SAVE_PENDING" -> R.string.problem_pending
        else -> return
    }
    // The button goes under the words: beside them a long label squeezes them into a narrow column.
    Column(Modifier.fillMaxWidth().background(Hed.colors.deck).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(
            stringResource(text), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            color = Hed.colors.mark, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
        )
        val ctx = LocalContext.current
        val end = Modifier.align(Alignment.End)
        if (denied) TextButton(onSettings, end) { Text(stringResource(R.string.open_settings)) }
        else if (s.problem in setOf("DISK_FULL", "WRITE_FAILED", "NO_SPACE", "SAVE_PENDING")) TextButton({ ctx.openStorage() }, end) { Text(stringResource(R.string.space_phone)) }
    }
}

@Composable
fun NowPlaying(playback: Playback, title: String, onOpen: () -> Unit) {
    val c = Hed.colors
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onOpen, Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            val line = if (playback.playing) stringResource(R.string.playing_now, isolated(title)) else title
            val screen = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
            Text(
                line, Modifier.fillMaxWidth(), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = if (playback.playing) MaterialTheme.typography.bodyMedium.copy(textDirection = screen) else MaterialTheme.typography.bodyMedium.named(title),
            )
        }
        IconButton(playback::toggle) {
            Icon(painterResource(if (playback.playing) D.drawable.ic_pause else D.drawable.ic_play), stringResource(if (playback.playing) R.string.pause else R.string.play), tint = c.tape)
        }
        IconButton(playback::close) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.done)) }
    }
}

/** The microphone is open, so this stays in sight until it is turned off or a recording starts. */
@Composable
fun Listening(s: Status, onStop: () -> Unit) {
    val c = Hed.colors
    val res = LocalResources.current
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(D.drawable.ic_ear), null, tint = c.mark)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(R.string.back_listening), color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (s.silencedSince > 0 || s.lostSince > 0) R.string.back_silent else R.string.back_state, res.backLength(s.backSeconds)),
                color = c.soft, style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(onStop) { Text(stringResource(R.string.back_off), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
fun Saving() = Text(
    stringResource(R.string.saving), Modifier.fillMaxWidth().background(Hed.colors.deck).padding(horizontal = 20.dp, vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
    color = Hed.colors.ink, style = MaterialTheme.typography.bodyLarge,
)

/** Right after a recording ended. Goes away by itself, and the button that starts another one stays free. */
@Composable
fun Saved(r: Recording, actions: Actions, onOpen: () -> Unit, onGone: () -> Unit) {
    val c = Hed.colors
    val times = LocalAccessibilityManager.current
    val free = actions.dialog == null
    LaunchedEffect(r.id, free) {
        if (!free) return@LaunchedEffect // the owner is just giving it a name
        delay(times?.calculateRecommendedTimeoutMillis(8000, containsIcons = false, containsText = true, containsControls = true) ?: 8000)
        onGone()
    }
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(D.drawable.ic_check), null, tint = c.tape)
        Text(
            stringResource(R.string.saved_now), Modifier.weight(1f).clickable(onClickLabel = stringResource(R.string.open), role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 48.dp).padding(horizontal = 12.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = c.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge,
        )
        if (r.title.isNullOrBlank()) TextButton({ actions.dialog = Ask.Rename(r) }) { Text(stringResource(R.string.name), style = MaterialTheme.typography.bodyLarge) }
        if (r.folder == null) TextButton({ actions.dialog = Ask.Folder(listOf(r)) }) { Text(stringResource(R.string.folder), style = MaterialTheme.typography.bodyLarge) }
    }
}

/** A recording that was just cancelled, or thrown out, and the way back. */
@Composable
fun Discarded(r: Recording, actions: Actions, onGone: () -> Unit) {
    val c = Hed.colors
    val times = LocalAccessibilityManager.current
    LaunchedEffect(r.id) {
        delay(times?.calculateRecommendedTimeoutMillis(8000, containsIcons = false, containsText = true, containsControls = true) ?: 8000)
        onGone()
    }
    Row(Modifier.fillMaxWidth().background(c.deck).padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(D.drawable.ic_trash), null, tint = c.soft)
        Text(stringResource(R.string.rec_discarded), Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.ink, style = MaterialTheme.typography.bodyLarge)
        TextButton({ actions.untrash(listOf(r.id)) }) { Text(stringResource(R.string.trash_restore), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
fun Running(s: Status, onOpen: () -> Unit) {
    val time = clock(s.frames / s.rate)
    val description = stringResource(R.string.back_to_recording)
    Button(
        onOpen, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).defaultMinSize(minHeight = 64.dp).semantics { onClick(label = description, action = null) },
        shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.deck, Hed.colors.rec),
    ) {
        Text(
            if (s.phase == Status.Phase.PAUSED) stringResource(R.string.paused) + ", " + time else stringResource(R.string.recording_since, time),
            style = Hed.digits.merge(MaterialTheme.typography.labelLarge),
        )
    }
}
