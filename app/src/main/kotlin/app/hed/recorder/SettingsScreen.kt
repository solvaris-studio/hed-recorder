package app.hed.recorder

import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.runtime.rememberCoroutineScope
import app.hed.backup.Drive
import app.hed.text.Gate
import app.hed.text.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.Info
import app.hed.audio.Keys
import app.hed.audio.Profile
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.UserMeta
import app.hed.audio.fileName
import app.hed.audio.profileName
import app.hed.design.Hed
import app.hed.design.Look
import app.hed.design.Night
import app.hed.design.R as D
import app.hed.design.Strip
import app.hed.design.Wave
import java.util.TimeZone

/** A page of its own in the settings. */
enum class Topic(val title: Int, val about: Int, val icon: Int) {
    SOUND(R.string.topic_sound, R.string.topic_sound_about, D.drawable.ic_tune),
    RECORDING(R.string.set_recording, R.string.topic_recording_about, D.drawable.ic_mic),
    TEXT(R.string.topic_text, R.string.set_speech_about, D.drawable.ic_text),
    RULES(R.string.rules, R.string.set_rules_about, D.drawable.ic_rules),
    BACKUP(R.string.backup, R.string.set_backup_about, D.drawable.ic_backup),
    COPIES(R.string.copies, R.string.topic_copies_about, D.drawable.ic_folder),
    PRIVACY(R.string.topic_privacy, R.string.topic_privacy_about, D.drawable.ic_lock),
    LOOK(R.string.set_look, R.string.topic_look, D.drawable.ic_look),
    LIST(R.string.set_list, R.string.topic_list_about, D.drawable.ic_tap),
    MOVE(R.string.topic_move, R.string.topic_move_about, D.drawable.ic_import),
    ABOUT(R.string.topic_about, R.string.topic_about_about, D.drawable.ic_info),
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
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Link(D.drawable.ic_restore, stringResource(if (newer == null) R.string.update_check else R.string.update_get), about) {
            if (newer != null) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Project.RELEASES.toUri())) }
            else if (!asking) scope.launch {
                asking = true
                found = withContext(Dispatchers.IO) { runCatching { Gate(ctx).newer(BuildConfig.VERSION_NAME) } }
                asking = false
            }
        }
    }
}

/** One thing that can be set, and the words that find it. [part]: under which heading of its page. */
private class Setting(val topic: Topic, val part: String?, val words: String, val content: @Composable () -> Unit)

fun swipeName(s: Swipe): Int = when (s) {
    Swipe.NONE -> R.string.swipe_none
    Swipe.TRASH -> R.string.trash_move
    Swipe.FAVORITE -> R.string.favorites
    Swipe.SHARE -> R.string.share
    Swipe.TRANSCRIBE -> R.string.text_start
}

@Composable
fun SettingsScreen(
    store: Store, appLock: Boolean, onOpen: (Ask) -> Unit, onRules: () -> Unit, onAppLock: (Boolean) -> Unit, /** Shows the code of the locked recordings, to whoever can open them. */ onCode: () -> Unit, onSave: () -> Unit, onLoad: () -> Unit, onResize: () -> Unit,
    /** The pages that are also windows elsewhere. */ page: @Composable (Topic) -> Unit, onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val look by Looks.look.collectAsStateWithLifecycle()
    val swipes by Looks.swipes.collectAsStateWithLifecycle()
    var headset by remember { mutableStateOf(store.headset) }
    var parts by remember { mutableStateOf(store.fileName) }
    var query by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf<Topic?>(null) }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var export by remember { mutableStateOf(ExportChoice.get(ctx)) }
    fun open(t: Topic) = if (t == Topic.RULES) onRules() else topic = t
    fun set(l: Look) = Looks.save(ctx, l)

    val all = buildList {
        /** A row of choices under its name. */
        @Composable
        fun <T> choice(topic: Topic, title: Int, about: Int?, options: List<Pair<T, Int>>, now: T, more: @Composable () -> Unit = {}, onPick: (T) -> Unit) {
            val name = stringResource(title)
            val text = about?.let { stringResource(it) }
            val names = options.map { it.first to stringResource(it.second) }
            add(Setting(topic, null, listOfNotNull(name, text, names.joinToString(" ") { it.second }).joinToString(" ")) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    if (text != null) Text(text, color = c.soft, style = MaterialTheme.typography.bodySmall)
                    Chips(names, { it.first == now }, { it.second }, one = name) { onPick(it.first) }
                    more()
                }
            })
        }

        @Composable
        fun switch(topic: Topic, title: Int, about: Int?, on: Boolean, onChange: (Boolean) -> Unit) {
            val name = stringResource(title)
            val text = about?.let { stringResource(it) }
            add(Setting(topic, null, "$name ${text.orEmpty()}") { Option(on, name, text, onChange) })
        }

        @Composable
        fun link(topic: Topic, icon: Int, title: Int, about: Int, onClick: () -> Unit) {
            val name = stringResource(title)
            val text = stringResource(about)
            add(Setting(topic, null, "$name $text") { Link(icon, name, text, onClick) })
        }

        choice(Topic.LOOK, R.string.set_night, null, listOf(Night.SYSTEM to R.string.night_system, Night.LIGHT to R.string.night_light, Night.DARK to R.string.night_dark), look.night) { set(look.copy(night = it)) }
        switch(Topic.LOOK, R.string.set_black, R.string.set_black_about, look.black) { set(look.copy(black = it)) }
        switch(Topic.LOOK, R.string.set_wallpaper, R.string.set_wallpaper_about, look.wallpaper) { set(look.copy(wallpaper = it)) }
        choice(Topic.LOOK, R.string.set_text, R.string.set_text_about, Looks.SIZES.zip(listOf(R.string.text_small, R.string.text_normal, R.string.text_large, R.string.text_huge)), look.text) {
            if (it != look.text) {
                set(look.copy(text = it))
                onResize()
            }
        }
        choice(Topic.LOOK, R.string.set_density, null, listOf(false to R.string.density_roomy, true to R.string.density_dense), look.dense) { set(look.copy(dense = it)) }
        choice(
            Topic.LOOK, R.string.set_wave, null, listOf(Wave.BARS to R.string.wave_bars, Wave.BLOCKS to R.string.wave_blocks, Wave.LINES to R.string.wave_lines), look.wave,
            more = { Strip(EXAMPLE, 44.dp, Modifier.padding(top = 6.dp)) },
        ) { set(look.copy(wave = it)) }

        val kinds = stringResource(R.string.topic_kinds)
        val rates = stringResource(R.string.sound_rate) + " " + stringResource(R.string.sound_quality) + " " + stringResource(R.string.sound_channels) + " kHz kbps " + FORMATS.joinToString(" ") { it.shown }
        for (p in Profile.all) {
            val name = ctx.resources.profileName(p.id)
            // Read again after the page of one kind was closed.
            val now = remember(kind) { store.profile(p.id) }
            add(Setting(Topic.SOUND, kinds, "$name $rates ${stringResource(R.string.sound_input)}") { Link(null, name, shortly(now)) { topic = Topic.SOUND; kind = p.id } })
        }
        val files = stringResource(R.string.topic_export)
        val filesAbout = stringResource(R.string.topic_export_about)
        add(Setting(Topic.SOUND, files, "$filesAbout $rates ${stringResource(R.string.sound_level)}") {
            fun change(f: app.hed.audio.FileChoice) {
                export = f
                ExportChoice.set(ctx, f)
            }
            Text(filesAbout, color = c.soft, style = MaterialTheme.typography.bodySmall)
            FormatChoice(export.container, FORMATS) { change(export.copy(container = it, kbps = 0)) }
            FileQuality(export, null, 0, ::change)
        })
        switch(Topic.RECORDING, R.string.set_headset, R.string.set_headset_about, headset) { store.headset = it; headset = it }
        val name = stringResource(R.string.set_file_name)
        val about = stringResource(R.string.set_file_name_about)
        val words = Store.NAME_PARTS.zip(listOf(R.string.name, R.string.word_date, R.string.word_time, R.string.word_kind, R.string.folder)).map { it.first to stringResource(it.second) }
        val folder = stringResource(R.string.example_folder)
        val title = stringResource(R.string.example_title)
        add(Setting(Topic.SOUND, stringResource(R.string.topic_names), "$name $about ${words.joinToString(" ") { it.second }}") {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(about, color = c.soft, style = MaterialTheme.typography.bodySmall)
                Chips(words, { it.first in parts }, { it.second }) { (p, _) ->
                    val next = if (p in parts) parts - p else parts + p
                    if (next.isNotEmpty()) {
                        store.fileName = next
                        parts = next
                    }
                }
                val example = remember(parts) {
                    val info = Info(RecordingDir.Meta(Profile.byId("meeting"), System.currentTimeMillis(), TimeZone.getDefault().id, title), "audio.m4a", 0, "", 0, false, emptyList())
                    ctx.resources.fileName(parts, info, UserMeta(folder = folder)).substringBeforeLast('.')
                }
                Text(example, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
            }
        })

        val options = Swipe.entries.map { it to swipeName(it) }
        choice(Topic.LIST, R.string.swipe_right, null, options, swipes.right) { Looks.save(ctx, swipes.copy(right = it)) }
        choice(Topic.LIST, R.string.swipe_left, null, options, swipes.left) { Looks.save(ctx, swipes.copy(left = it)) }

        switch(Topic.PRIVACY, R.string.set_app_lock, R.string.set_app_lock_about, appLock, onAppLock)
        val code = remember { Keys.state }
        if (code == Keys.State.READY) link(Topic.PRIVACY, D.drawable.ic_lock, R.string.lock_code, R.string.lock_code_show) { onCode() }
        link(Topic.PRIVACY, D.drawable.ic_lock, R.string.lock_code_have, if (code == Keys.State.LOST) R.string.lock_code_lost else R.string.lock_code_have_about) { onOpen(Ask.HaveCode) }
        link(Topic.PRIVACY, D.drawable.ic_share, R.string.sent, R.string.topic_sent_about) { onOpen(Ask.Sent) }
        link(Topic.MOVE, D.drawable.ic_share, R.string.set_save, R.string.set_save_about, onSave)
        link(Topic.MOVE, D.drawable.ic_import, R.string.set_load, R.string.set_load_about, onLoad)
        val version = stringResource(R.string.topic_version, "\u2066${BuildConfig.VERSION_NAME}\u2069")
        add(Setting(Topic.ABOUT, null, version) { Text(version, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) })
        add(Setting(Topic.ABOUT, null, stringResource(R.string.update_check)) { Update() })
        fun open(address: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, address.toUri())) }.onFailure { Toast.makeText(ctx, R.string.no_browser, Toast.LENGTH_LONG).show() } }
        link(Topic.ABOUT, D.drawable.ic_info, R.string.about_code, R.string.about_code_about) { open(Project.PAGE) }
        link(Topic.ABOUT, D.drawable.ic_lock, R.string.about_privacy, R.string.about_privacy_about) { open(Project.PRIVACY) }
        link(Topic.ABOUT, D.drawable.ic_warn, R.string.about_issue, R.string.about_issue_about) { open(Project.ISSUES) }
        link(Topic.ABOUT, D.drawable.ic_check, R.string.licenses, R.string.licenses_about) { onOpen(Ask.Licenses) }
        val law = stringResource(R.string.welcome_law)
        add(Setting(Topic.ABOUT, null, law) { Text(law, Modifier.padding(vertical = 12.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium) })
        val give = stringResource(R.string.about_give)
        add(Setting(Topic.ABOUT, give, "$give ${stringResource(R.string.about_give_about)}") { Text(stringResource(R.string.about_give_about), Modifier.padding(vertical = 4.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium) })
        for ((name, address) in GIVE) add(Setting(Topic.ABOUT, give, name) { Link(D.drawable.ic_star, name, address.removePrefix("https://")) { open(address) } })
    }

    val scroll = Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp)
    val here = topic
    val which = kind
    if (here != null) {
        val back = { if (kind != null) kind = null else topic = null }
        BackHandler(onBack = back)
        return Page(if (which != null) ctx.resources.profileName(which) else stringResource(here.title), back) {
            // Another page begins at its top.
            key(here, which) {
                Column(scroll.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    if (which != null) KindSound(which, store) else {
                        all.filter { it.topic == here }.groupBy { it.part }.forEach { (part, of) ->
                            if (part != null) Heading(part)
                            of.forEach { it.content() }
                        }
                        page(here)
                    }
                }
            }
        }
    }
    Page(stringResource(R.string.settings), onBack) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge, label = { Text(stringResource(R.string.set_search)) },
            leadingIcon = { Icon(painterResource(D.drawable.ic_search), null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.clear)) } },
        )
        Column(scroll.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
            val wanted = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
            fun fits(text: String) = text.lowercase().let { t -> wanted.all { it in t } }
            var none = true
            for (t in Topic.entries) {
                val name = stringResource(t.title)
                val about = stringResource(t.about)
                val more = when (t) {
                    Topic.TEXT -> listOf(R.string.speech_phone, R.string.speech_home, R.string.auto_text, R.string.auto_sum, R.string.voices, R.string.dictionary, R.string.live, R.string.meaning).map { stringResource(it) }.joinToString(" ")
                    Topic.BACKUP -> listOf(R.string.backup_folder, R.string.backup_restore, R.string.backup_key, R.string.backup_charging).plus(if (Drive.HERE) listOf(R.string.backup_drive) else emptyList()).map { stringResource(it) }.joinToString(" ")
                    Topic.COPIES -> stringResource(R.string.restore_title)
                    else -> ""
                }
                val found = if (wanted.isEmpty()) emptyList() else all.filter { it.topic == t && fits("$name ${it.part.orEmpty()} ${it.words}") }
                if (found.isEmpty() && !fits("$name $about $more")) continue
                none = false
                // While looking for something, what was found is here and not a page away.
                if (found.isEmpty()) Link(t.icon, name, about) { open(t) } else {
                    Heading(name)
                    found.groupBy { it.part }.forEach { (part, of) ->
                        if (part != null) Text(part, Modifier.padding(top = 10.dp).semantics { heading() }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                        of.forEach { it.content() }
                    }
                }
            }
            if (none) Text(stringResource(R.string.set_none), Modifier.padding(top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 22.dp, bottom = 2.dp).semantics { heading() }, color = Hed.colors.tape, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Link(icon: Int?, title: String, about: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 56.dp).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    if (icon != null) Icon(painterResource(icon), null, tint = Hed.colors.tape)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
    }
    Icon(painterResource(D.drawable.ic_go), null, tint = Hed.colors.soft)
}

/** A few words and the silence between them. */
private val EXAMPLE = IntArray(64) { i -> val word = kotlin.math.abs(kotlin.math.sin(i * 0.31)); if (i % 17 > 14) 6 else (40 + 190 * word * (0.55 + 0.45 * kotlin.math.cos(i * 1.7))).toInt() }

/** What others wrote and this app uses, with the file of each text in the assets. */
private val LICENSES = listOf(
    "Rubik" to "Rubik-OFL.txt", "whisper.cpp, ggml" to "whisper.cpp-MIT.txt", "Silero VAD" to "silero-vad-MIT.txt", "LAME, jump3r" to "LGPL-2.1.txt",
    "ONNX Runtime" to "onnxruntime-MIT.txt", "ONNX Runtime, third-party notices" to "onnxruntime-ThirdPartyNotices.txt", "Whisper (ivrit.ai), Zipformer (ivrit.ai), multilingual-e5" to "models.txt",
    "AndroidX, Jetpack Compose, Media3, Room, Kotlin, kotlinx.coroutines, Guava" to "Apache-2.0.txt",
) + if (Drive.HERE) listOf("Google Play services" to "play-services.txt") else emptyList()

@Composable
fun LicensesSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Sheet(stringResource(R.string.licenses), onClose) {
        for ((what, file) in LICENSES) {
            TextButton({ open = if (open == file) null else file }, Modifier.fillMaxWidth()) { Text(what, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge) }
            // Long lines were broken by hand, for paper. A paragraph is one line here.
            if (open == file) {
                val parts = remember(file) { ctx.assets.open("licenses/$file").bufferedReader().use { it.readText() }.replace("\r", "").split(Regex("\n\\s*\n")).map { p -> p.lines().joinToString(" ") { it.trim() } } }
                // One of them is as long as a book, so only what is seen is drawn.
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(bottom = 12.dp)) {
                    items(parts.size) { Text(parts[it], Modifier.fillMaxWidth().padding(bottom = 10.dp), color = Hed.colors.soft, textAlign = TextAlign.Left, style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)) }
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
