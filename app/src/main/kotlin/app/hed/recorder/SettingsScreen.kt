package app.hed.recorder

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.FileChoice
import app.hed.audio.Info
import app.hed.audio.Keys
import app.hed.audio.Profile
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.UserMeta
import app.hed.audio.fileName
import app.hed.audio.profileName
import app.hed.backup.Backups
import app.hed.backup.Drive
import app.hed.design.Hed
import app.hed.design.HedTheme
import app.hed.design.Look
import app.hed.design.Night
import app.hed.design.R as D
import app.hed.design.Strip
import app.hed.design.Wave
import app.hed.hear.Pack
import app.hed.text.Gate
import app.hed.text.Model
import app.hed.text.Project
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A page of its own in the settings, under one of the four headings of the front page. */
enum class Topic(val title: Int, val icon: Int, val group: Int?) {
    SOUND(R.string.page_sound, D.drawable.ic_mic, R.string.set_recording),
    EXPORT(R.string.page_export, D.drawable.ic_share, R.string.set_recording),
    TEXT(R.string.page_text, D.drawable.ic_text, R.string.group_text),
    RULES(R.string.rules, D.drawable.ic_rules, R.string.group_text),
    BACKUP(R.string.page_backup, D.drawable.ic_backup, R.string.group_keep),
    PRIVACY(R.string.topic_privacy, D.drawable.ic_lock, R.string.group_keep),
    LOOK(R.string.page_look, D.drawable.ic_look, R.string.group_app),
    ABOUT(R.string.topic_about, D.drawable.ic_info, R.string.group_app),

    /** No page of its own: the cards of the copies outside the app, on the page of the backup. */
    COPIES(R.string.copies, D.drawable.ic_folder, null),
}

private val GIVE = listOf(
    "Ko-fi" to "https://ko-fi.com/solvaris1", "Buy Me a Coffee" to "https://buymeacoffee.com/solvaris",
    "GitHub Sponsors" to "https://github.com/sponsors/DrummingBird1", "Patreon" to "https://patreon.com/Solvaris",
)

/** Asks for a newer version when it is tapped, and never by itself. */
@Composable
private fun Update() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Result<String?>?>(null) }
    val f = found
    val newer = f?.getOrNull()
    val about = when {
        asking -> stringResource(R.string.update_asking)
        f == null -> stringResource(R.string.update_about)
        f.isFailure -> stringResource(R.string.page_away)
        newer == null -> stringResource(R.string.update_none)
        else -> stringResource(R.string.update_there, "\u2066$newer\u2069")
    }
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Cell(stringResource(if (newer == null) R.string.update_check else R.string.update_get), about, icon = D.drawable.ic_restore, acts = true) {
            if (newer != null) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Project.RELEASES.toUri())) }
            else if (!asking) scope.launch {
                asking = true
                found = withContext(Dispatchers.IO) { runCatching { Gate(ctx).newer(BuildConfig.VERSION_NAME) } }
                asking = false
            }
        }
    }
}

/**
 * One thing that can be set, and the words that find it. [block]: the card it is in. [kind]: it is on the page of that kind of recording.
 * What has no [draw] is drawn by its page, and is here only to be found.
 */
private class Setting(val topic: Topic, val block: String?, val title: String, val words: String, val kind: String? = null, val draw: (@Composable () -> Unit)? = null)

fun swipeName(s: Swipe): Int = when (s) {
    Swipe.NONE -> R.string.swipe_none
    Swipe.TRASH -> R.string.trash_move
    Swipe.FAVORITE -> R.string.favorites
    Swipe.SHARE -> R.string.share
    Swipe.TRANSCRIBE -> R.string.text_start
}

private val NIGHTS = listOf(Night.SYSTEM to R.string.night_system, Night.LIGHT to R.string.night_light, Night.DARK to R.string.night_dark)
private val SIZES = Looks.SIZES.zip(listOf(R.string.text_small, R.string.text_normal, R.string.text_large, R.string.text_huge))
private val PARTS = Store.NAME_PARTS.zip(listOf(R.string.name, R.string.word_date, R.string.word_time, R.string.word_kind, R.string.folder))

/** What is chosen now in [t], in one short line. */
@Composable
private fun now(t: Topic, store: Store, appLock: Boolean): String? {
    val ctx = LocalContext.current
    val res = LocalResources.current
    return when (t) {
        Topic.SOUND -> remember { store.profile(store.lastProfile) }.let { stringResource(R.string.now_kind, res.profileName(it.id), "${it.container.shown}, ${khz(it.spec.rate)}") }
        Topic.EXPORT -> {
            val parts = remember { store.fileName }
            (listOf("\u2068${remember { ExportChoice.get(ctx) }.container.shown}\u2069") + parts.map { p -> stringResource(PARTS.first { it.first == p }.second) }).joinToString(", ", if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u200F" else "\u200E")
        }
        Topic.TEXT -> {
            val gate = remember { Gate(ctx) }
            val home = remember { if (gate.on) gate.home else null }
            if (home != null) stringResource(R.string.now_home, home.name) else stringResource(if (remember { Model(ctx).ready }) R.string.speech_phone else R.string.now_no_model)
        }
        Topic.RULES -> {
            val rules by produceState<List<Boolean>?>(null) { value = withContext(Dispatchers.IO) { Automation.rules(ctx).all().map { it.active } } }
            rules?.let { all -> val on = all.count { it }; if (all.isEmpty()) stringResource(R.string.now_rules_none) else if (on == 0) stringResource(R.string.now_rules_off) else pluralStringResource(R.plurals.now_rules, on, on) } ?: " "
        }
        Topic.BACKUP -> {
            val b = remember { Backups(ctx, store) }
            val changed by Backups.changed.collectAsStateWithLifecycle()
            val states by produceState<List<Backups.Status>?>(null, changed) { value = withContext(Dispatchers.IO) { b.status().filter { it.place.on } } }
            val all = states.orEmpty()
            val locale = LocalConfiguration.current.locales[0]
            val waiting = all.maxOfOrNull { it.waiting } ?: 0
            val last = all.minOfOrNull { it.at } ?: 0
            when {
                !b.ready -> stringResource(R.string.now_backup_off)
                !b.somewhere -> stringResource(R.string.now_backup_nowhere)
                all.any { it.wrong } -> stringResource(R.string.now_backup_wrong)
                waiting > 0 -> pluralStringResource(R.plurals.backup_waiting, waiting, waiting)
                last > 0 -> stringResource(R.string.backup_last, "\u2068${DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(last))}\u2069")
                else -> stringResource(R.string.now_backup_on)
            }
        }
        Topic.PRIVACY -> stringResource(if (appLock) R.string.now_locked else R.string.now_open)
        Topic.LOOK -> Looks.look.collectAsStateWithLifecycle().value.let { l -> stringResource(R.string.now_look, stringResource(NIGHTS.first { it.first == l.night }.second), stringResource(SIZES.first { it.first == l.text }.second)) }
        Topic.ABOUT -> stringResource(R.string.topic_version, "\u2066${BuildConfig.VERSION_NAME}\u2069")
        Topic.COPIES -> null
    }
}

@Composable
fun SettingsScreen(
    store: Store, appLock: Boolean, onOpen: (Ask) -> Unit, onRules: () -> Unit, onAppLock: (Boolean) -> Unit, /** Shows the code of the locked recordings, to whoever can open them. */ onCode: () -> Unit, onSave: () -> Unit, onLoad: () -> Unit, onResize: () -> Unit, onTransfer: () -> Unit,
    /** The pages that are also windows elsewhere. */ page: @Composable (Topic) -> Unit, onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val look by Looks.look.collectAsStateWithLifecycle()
    val swipes by Looks.swipes.collectAsStateWithLifecycle()
    val buttons by Looks.buttons.collectAsStateWithLifecycle()
    var headset by remember { mutableStateOf(store.headset) }
    var parts by remember { mutableStateOf(store.fileName) }
    var query by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf<Topic?>(null) }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var export by remember { mutableStateOf(ExportChoice.get(ctx)) }
    val sought = remember { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) TextDialog(stringResource(R.string.kind_new), "", stringResource(R.string.kind_name), { naming = false }) { name ->
        if (ctx.kept { store.addKind(name)?.let { kind = it } }) Unit
    }
    fun open(t: Topic, of: String? = null, row: String? = null) {
        if (t == Topic.RULES) return onRules()
        topic = t
        kind = of
        sought.value = row
    }
    fun set(l: Look) = Looks.save(ctx, l)
    fun web(address: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, address.toUri())) }.onFailure { Toast.makeText(ctx, R.string.no_browser, Toast.LENGTH_LONG).show() } }

    val all = buildList {
        @Composable
        fun <T> pick(topic: Topic, block: Int, title: Int, options: List<Pair<T, Int>>, now: T, about: Int? = null, sample: (@Composable (T) -> Unit)? = null, onPick: (T) -> Unit) {
            val name = stringResource(title)
            val text = about?.let { stringResource(it) }
            val names = options.map { it.first to stringResource(it.second) }
            add(Setting(topic, stringResource(block), name, text.orEmpty() + names.joinToString("") { " " + it.second }) { Pick(name, names, now, text, sample = sample, onPick = onPick) })
        }

        /** [why]: more than one line about it, for whoever asks. */
        @Composable
        fun flip(topic: Topic, block: Int, title: Int, about: Int?, on: Boolean, why: Int? = null, onChange: (Boolean) -> Unit) {
            val name = stringResource(title)
            val text = about?.let { stringResource(it) }
            val more = why?.let { stringResource(it) }
            add(Setting(topic, stringResource(block), name, "${text.orEmpty()} ${more.orEmpty()}") {
                Flip(name, null, on, onChange = onChange)
                if (more != null) Why(more)
            })
        }

        @Composable
        fun go(topic: Topic, block: Int?, icon: Int, title: Int, about: Int, acts: Boolean = false, onClick: () -> Unit) {
            val name = stringResource(title)
            val text = stringResource(about)
            add(Setting(topic, block?.let { stringResource(it) }, name, text) { Cell(name, icon = icon, acts = acts, onClick = onClick) })
        }

        val kinds = stringResource(R.string.sound_kinds)
        for (p in store.kinds()) {
            val name = res.profileName(p.id)
            // Read again after the page of one kind was closed.
            val now = remember(kind) { store.profile(p.id) }
            add(Setting(Topic.SOUND, kinds, name, "") { Cell(name, shortly(now)) { kind = p.id } })
            for ((title, words) in kindRows(now)) add(Setting(Topic.SOUND, name, title, words, p.id))
        }
        val made = stringResource(R.string.kind_new)
        add(Setting(Topic.SOUND, kinds, made, "") { Cell(made, acts = true) { naming = true } })
        flip(Topic.SOUND, R.string.sound_headset, R.string.set_headset, R.string.headset_short, headset, R.string.set_headset_about) { store.headset = it; headset = it }

        val files = stringResource(R.string.topic_export)
        add(Setting(Topic.EXPORT, files, stringResource(R.string.sound_format), FORMATS.joinToString(" ") { it.shown }) {
            fun change(f: FileChoice) {
                export = f
                ExportChoice.set(ctx, f)
            }
            FormatRow(export.container, FORMATS) { change(export.copy(container = it, kbps = 0)) }
            FileQuality(export, null, 0, ::change, rows = true)
            Why(stringResource(R.string.topic_export_about), stringResource(R.string.export_when), apart = true)
        })
        for ((title, more) in fileRows(export)) add(Setting(Topic.EXPORT, files, title, more))
        val words = PARTS.map { it.first to stringResource(it.second) }
        val name = stringResource(R.string.names_parts)
        add(Setting(Topic.EXPORT, stringResource(R.string.topic_names), name, "${stringResource(R.string.set_file_name_about)} ${words.joinToString(" ") { it.second }}") {
            FileNames(name, words, parts) { if (ctx.kept { store.fileName = it }) parts = it }
        })

        for ((title, more) in key(topic) { speechRows() }) add(Setting(Topic.TEXT, null, title, more))

        for (title in BACKUP_ROWS) add(Setting(Topic.BACKUP, null, stringResource(title), stringResource(R.string.backup)))
        for ((title, more) in copyRows()) add(Setting(Topic.BACKUP, null, title, more))
        go(Topic.BACKUP, null, D.drawable.ic_computer, R.string.transfer_title, R.string.transfer_keep, onClick = onTransfer)
        go(Topic.BACKUP, R.string.move_phone, D.drawable.ic_share, R.string.set_save, R.string.move_save, acts = true, onSave)
        val load = stringResource(R.string.set_load)
        val loads = stringResource(R.string.move_load)
        val moves = stringResource(R.string.set_save_about) + "\n\n" + stringResource(R.string.set_load_about)
        add(Setting(Topic.BACKUP, stringResource(R.string.move_phone), load, "$loads $moves") {
            Cell(load, icon = D.drawable.ic_import, acts = true, onClick = onLoad)
            Why(moves, stringResource(R.string.move_what), apart = true)
        })

        flip(Topic.PRIVACY, R.string.lock_block, R.string.set_app_lock, R.string.app_lock_short, appLock, R.string.set_app_lock_about, onAppLock)
        val code = remember(topic) { Keys.state }
        if (code == Keys.State.READY) go(Topic.PRIVACY, R.string.lock_recordings, D.drawable.ic_lock, R.string.code_show, R.string.code_show_about, onClick = onCode)
        go(Topic.PRIVACY, R.string.lock_recordings, D.drawable.ic_lock, R.string.lock_code_have, R.string.lock_code_have_about) { onOpen(Ask.HaveCode) }
        // A lost key is not something to find out by opening a window.
        if (code == Keys.State.LOST) add(Setting(Topic.PRIVACY, stringResource(R.string.lock_recordings), stringResource(R.string.lock_code_lost), "") { Note(stringResource(R.string.lock_code_lost), Hed.colors.mark) })
        go(Topic.PRIVACY, R.string.left_phone, D.drawable.ic_share, R.string.sent, R.string.topic_sent_about) { onOpen(Ask.Sent) }

        pick(Topic.LOOK, R.string.look_screen, R.string.set_night, NIGHTS, look.night) { set(look.copy(night = it)) }
        flip(Topic.LOOK, R.string.look_screen, R.string.set_black, R.string.set_black_about, look.black) { set(look.copy(black = it)) }
        flip(Topic.LOOK, R.string.look_screen, R.string.set_wallpaper, R.string.set_wallpaper_about, look.wallpaper) { set(look.copy(wallpaper = it)) }
        pick(Topic.LOOK, R.string.look_screen, R.string.set_text, SIZES, look.text, R.string.set_text_about) {
            if (it != look.text) {
                set(look.copy(text = it))
                onResize()
            }
        }
        pick(
            Topic.LOOK, R.string.look_screen, R.string.set_wave, listOf(Wave.BARS to R.string.wave_bars, Wave.BLOCKS to R.string.wave_blocks, Wave.LINES to R.string.wave_lines), look.wave,
            sample = { HedTheme(look.copy(wave = it)) { Strip(EXAMPLE, 40.dp, Modifier.padding(bottom = 8.dp)) } },
        ) { set(look.copy(wave = it)) }
        val card = stringResource(R.string.rec_buttons)
        val always = stringResource(R.string.rec_buttons_about)
        add(Setting(Topic.LOOK, card, always, card) { Note(always) }) // the name of the card finds it too
        flip(Topic.LOOK, R.string.rec_buttons, R.string.marker, null, buttons.marker) { Looks.save(ctx, buttons.copy(marker = it)) }
        flip(Topic.LOOK, R.string.rec_buttons, R.string.rec_note, null, buttons.note) { Looks.save(ctx, buttons.copy(note = it)) }
        flip(Topic.LOOK, R.string.rec_buttons, R.string.rec_called, null, buttons.name) { Looks.save(ctx, buttons.copy(name = it)) }
        // Without the small model the recording screen has no such button, and there is no switch of live text to speak of.
        if (remember(topic) { Pack.LIVE.ready(ctx) }) flip(Topic.LOOK, R.string.rec_buttons, R.string.live, R.string.rec_button_live_about, buttons.live) { Looks.save(ctx, buttons.copy(live = it)) }
        flip(Topic.LOOK, R.string.rec_buttons, R.string.microphone, null, buttons.microphone) { Looks.save(ctx, buttons.copy(microphone = it)) }
        pick(Topic.LOOK, R.string.set_list, R.string.set_density, listOf(false to R.string.density_roomy, true to R.string.density_dense), look.dense) { set(look.copy(dense = it)) }
        val does = Swipe.entries.map { it to swipeName(it) }
        pick(Topic.LOOK, R.string.set_list, R.string.swipe_right, does, swipes.right, R.string.topic_list_about) { Looks.save(ctx, swipes.copy(right = it)) }
        pick(Topic.LOOK, R.string.set_list, R.string.swipe_left, does, swipes.left, R.string.topic_list_about) { Looks.save(ctx, swipes.copy(left = it)) }

        val version = stringResource(R.string.topic_version, "\u2066${BuildConfig.VERSION_NAME}\u2069")
        add(Setting(Topic.ABOUT, null, version, "") { Cell(version) })
        add(Setting(Topic.ABOUT, null, stringResource(R.string.update_check), stringResource(R.string.update_about)) { Update() })
        go(Topic.ABOUT, R.string.about_project, D.drawable.ic_info, R.string.about_code, R.string.about_code_about) { web(Project.PAGE) }
        val policy = "${Project.PAGE}/blob/main/${stringResource(R.string.about_privacy_path)}"
        go(Topic.ABOUT, R.string.about_project, D.drawable.ic_lock, R.string.about_privacy, R.string.about_privacy_about) { web(policy) }
        go(Topic.ABOUT, R.string.about_project, D.drawable.ic_warn, R.string.about_issue, R.string.about_issue_about) { web(Project.ISSUES) }
        go(Topic.ABOUT, R.string.about_project, D.drawable.ic_check, R.string.licenses, R.string.licenses_about) { onOpen(Ask.Licenses) }
        val law = stringResource(R.string.welcome_law)
        val lawful = stringResource(R.string.about_law)
        add(Setting(Topic.ABOUT, stringResource(R.string.welcome_law_title), lawful, law) { Why(law, lawful) })
        val give = stringResource(R.string.about_give)
        val free = stringResource(R.string.about_give_about)
        GIVE.forEachIndexed { i, (name, address) ->
            add(Setting(Topic.ABOUT, give, name, free) {
                if (i == 0) Note(free)
                Cell(name, address.removePrefix("https://"), icon = D.drawable.ic_star) { web(address) }
            })
        }
    }

    val front = rememberScrollState()
    val scroll = rememberSaveable(topic, saver = ScrollState.Saver) { ScrollState(0) }
    val here = topic
    val which = kind
    val column = Modifier.fillMaxSize().padding(horizontal = 16.dp)
    if (here != null) {
        val back = {
            sought.value = null
            if (kind != null) kind = null else topic = null
        }
        BackHandler(onBack = back)
        return CompositionLocalProvider(LocalSought provides sought) {
            Page(if (which != null) res.profileName(which) else stringResource(here.title), back) {
                // The page of one kind begins at its top, and behind it the list of kinds stays where it was.
                key(here, which) {
                    Column(column.verticalScroll(if (which != null) rememberScrollState() else scroll).padding(bottom = 32.dp)) {
                        if (which != null) KindSound(which, store) { kind = it } else {
                            page(here)
                            if (here == Topic.BACKUP) page(Topic.COPIES)
                            all.filter { it.topic == here && it.draw != null }.groupBy { it.block }.forEach { (title, of) -> key(title) { Block(title) { of.forEach { key(it.title) { it.draw?.invoke() } } } } }
                        }
                    }
                }
            }
        }
    }
    Page(stringResource(R.string.settings), onBack) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge, label = { Text(stringResource(R.string.set_search)) }, shape = RoundedCornerShape(16.dp),
            leadingIcon = { Icon(painterResource(D.drawable.ic_search), null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.clear)) } },
        )
        val wanted = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        Column(column.verticalScroll(if (wanted.isEmpty()) front else rememberScrollState()).padding(bottom = 32.dp)) {
            if (wanted.isEmpty()) Topic.entries.filter { it.group != null }.groupBy { it.group!! }.forEach { (group, of) ->
                Block(stringResource(group)) { of.forEach { t -> Cell(stringResource(t.title), now(t, store, appLock), icon = t.icon) { open(t) } } }
            } else Found(wanted, all, ::open)
        }
    }
}

/** What the search found, under the names of the pages. A tap opens the page at that row. */
@Composable
private fun Found(wanted: List<String>, all: List<Setting>, onOpen: (Topic, String?, String?) -> Unit) {
    var none = true
    for (t in Topic.entries) {
        if (t.group == null) continue
        val page = stringResource(t.title)
        val about = if (t == Topic.RULES) stringResource(R.string.set_rules_about) else ""
        val whole = "$page $about".lowercase().let { text -> wanted.all { it in text } }
        // The name of the page or of the card alone does not find every row in it.
        val rows = all.filter { s ->
            val own = "${s.title} ${s.words}".lowercase()
            val with = "$own $page ${s.block.orEmpty()}".lowercase()
            s.topic == t && wanted.any { it in own } && wanted.all { it in with }
        }
        if (!whole && rows.isEmpty()) continue
        none = false
        Block(page) {
            if (whole) Cell(page, about.ifEmpty { null }, icon = t.icon) { onOpen(t, null, null) }
            rows.forEach { s -> Cell(s.title, s.block) { onOpen(t, s.kind, s.title) } }
        }
    }
    if (none) Note(stringResource(R.string.set_none), live = true)
}

/** What the names of files are made of, in the order it was chosen in. The row shows a name like that. */
@Composable
private fun FileNames(title: String, all: List<Pair<String, String>>, now: List<String>, onChange: (List<String>) -> Unit) {
    val res = LocalResources.current
    val folder = stringResource(R.string.example_folder)
    val name = stringResource(R.string.example_title)
    var open by rememberSaveable { mutableStateOf(false) }
    val example = remember(now, name) {
        val info = Info(RecordingDir.Meta(Profile.byId("meeting"), System.currentTimeMillis(), TimeZone.getDefault().id, name), "audio.m4a", 0, "", 0, false, emptyList())
        res.fileName(now, info, UserMeta(folder = folder)).substringBeforeLast('.')
    }
    Cell(title, example) { open = true }
    if (open) Sheet(title, { open = false }) {
        Text(stringResource(R.string.set_file_name_about), Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        Chips(all, { it.first in now }, { it.second }) { (p, _) -> (if (p in now) now - p else now + p).let { if (it.isNotEmpty()) onChange(it) } }
        Text(example, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The rows of the page of the backup, for the search. */
private val BACKUP_ROWS = listOf(R.string.backup_begin, R.string.backup_to, R.string.backup_now, R.string.backup_check, R.string.backup_add) + Sort.here.map { it.title } + listOf(
    R.string.backup_how, R.string.backup_alone, R.string.backup_charging, R.string.backup_voices, R.string.encrypt_start, R.string.backup_key_show, R.string.backup_stop, R.string.backup_bring, R.string.backup_from_any,
)

/** A few words and the silence between them. */
private val EXAMPLE = IntArray(64) { i -> val word = kotlin.math.abs(kotlin.math.sin(i * 0.31)); if (i % 17 > 14) 6 else (40 + 190 * word * (0.55 + 0.45 * kotlin.math.cos(i * 1.7))).toInt() }

/** What others wrote and this app uses, with the file of each text in the assets. */
private val LICENSES = listOf(
    "Rubik" to "Rubik-OFL.txt", "whisper.cpp, ggml" to "whisper.cpp-MIT.txt", "Silero VAD" to "silero-vad-MIT.txt", "LAME, jump3r" to "LGPL-2.1.txt",
    "ONNX Runtime" to "onnxruntime-MIT.txt", "ONNX Runtime, third-party notices" to "onnxruntime-ThirdPartyNotices.txt", "Whisper (ivrit.ai), Zipformer (ivrit.ai), multilingual-e5" to "models.txt",
    "AndroidX, Jetpack Compose, Media3, Room, Kotlin, kotlinx.coroutines, Guava, OkHttp, Okio" to "Apache-2.0.txt",
    "libc++" to "libcxx.txt", "Public Suffix List" to "public-suffix.txt",
) + if (Drive.HERE) listOf("Google Play services" to "play-services.txt") else emptyList()

@Composable
fun LicensesSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Sheet(stringResource(R.string.licenses), onClose) {
        Block {
            for ((what, file) in LICENSES) {
                Cell(what, end = { Icon(painterResource(if (open == file) D.drawable.ic_up else D.drawable.ic_down), null, tint = Hed.colors.soft) }, opened = open == file) { open = if (open == file) null else file }
                // Long lines were broken by hand, for paper. A paragraph is one line here.
                if (open == file) {
                    val parts = remember(file) { ctx.assets.open("licenses/$file").bufferedReader().use { it.readText() }.replace("\r", "").split(Regex("\n\\s*\n")).map { p -> p.lines().joinToString(" ") { it.trim() } } }
                    // One of them is as long as a book, so only what is seen is drawn.
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(16.dp)) {
                        items(parts.size) { Text(parts[it], Modifier.fillMaxWidth().padding(bottom = 10.dp), color = Hed.colors.soft, textAlign = TextAlign.Left, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)) }
                    }
                }
            }
        }
    }
}

/** In front of everything, when the owner locked the app. */
@Composable
fun LockScreen(able: Boolean, onOpen: () -> Unit, onPhone: () -> Unit) = Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(D.drawable.ic_lock), null, tint = Hed.colors.tape)
        Text(stringResource(R.string.locked_app), Modifier.semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        if (!able) Text(stringResource(R.string.lock_no_phone), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Main(stringResource(if (able) R.string.unlock else R.string.lock_phone_settings), if (able) onOpen else onPhone)
    }
}

/** What locking means, before it is done. */
@Composable
fun LockSheet(count: Int, able: Boolean, backup: Backed?, onLock: () -> Unit, onBackup: () -> Unit, onPhone: () -> Unit, onClose: () -> Unit) = Sheet(if (able) pluralStringResource(R.plurals.lock_title, count, count) else stringResource(R.string.locked), onClose) {
    if (!able) {
        Text(stringResource(R.string.lock_no_phone), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Main(stringResource(R.string.lock_phone_settings), onPhone)
        return@Sheet
    }
    Text(stringResource(R.string.lock_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
    if (backup != null) Text(
        stringResource(when (backup) { Backed.NO -> R.string.lock_no_backup; Backed.OPEN -> R.string.lock_open_backup; Backed.WAITING -> R.string.lock_waiting_backup; Backed.CLOSED -> R.string.lock_backup }),
        color = if (backup == Backed.CLOSED) Hed.colors.soft else Hed.colors.mark, style = MaterialTheme.typography.bodyLarge,
    )
    Main(stringResource(R.string.lock), onLock)
    if (backup != null && backup != Backed.CLOSED) TextButton(onBackup, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup), style = MaterialTheme.typography.bodyLarge) }
}

/** Whether there is a backup, whether only the owner can read it, and whether everything is already there. */
enum class Backed { NO, OPEN, WAITING, CLOSED }
