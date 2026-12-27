package app.hed.recorder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.os.BundleCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.hed.audio.FileChoice
import app.hed.audio.Keys
import app.hed.audio.Status.Phase
import app.hed.audio.Store
import app.hed.audio.Task
import app.hed.audio.fileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.data.SmartFolders
import app.hed.data.noRoom
import app.hed.design.HedTheme
import app.hed.design.R as D
import app.hed.text.Pairing
import app.hed.text.TextFormat
import app.hed.text.Voices
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var client: RecorderClient
    private lateinit var library: Library
    private lateinit var playback: Playback
    private lateinit var actions: Actions
    private val kept: Kept by viewModels()
    private var minimized by mutableStateOf(false)
    private var denied by mutableStateOf(false)
    private var welcomed by mutableStateOf(true)
    private var startAfterGrant: String? = null
    private var opened by mutableStateOf<String?>(null) // the recording in the player
    private var page by mutableStateOf(Tab.RECORD)
    private var over by mutableStateOf<Over?>(null)
    private var rules by mutableStateOf(false)
    private var settings by mutableStateOf(false)
    /** The transfer screen was opened from the settings, and back returns there. */
    private var fromSettings by mutableStateOf(false)
    private var appLock by mutableStateOf(false)
    /** Came in while the app was locked. */
    private var later = ArrayList<Intent>()
    private var asking by mutableStateOf<String?>(null) // which recording is asked about, or empty for all of them
    private var tab = 0 // where the player opens
    private var found by mutableStateOf<String?>(null)
    private var target by mutableStateOf(Store.COPY_RECORDINGS)

    private var listenAfterGrant = 0
    private var exporting: Pair<List<String>, FileChoice>? = null // waits for the place to save to
    private var writing: Job.Text? = null // the same, for transcripts
    private var searched: String? = null // what was searched for when the recording was opened
    private var visit by mutableIntStateOf(0) // a notification may ask for another tab of what is open already

    private val pickImport = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) Jobs.start(this, Job.Import(it)) }
    private val pickFile = registerForActivityResult(object : ActivityResultContracts.CreateDocument("audio/*") {
        override fun createIntent(context: Context, input: String) = super.createIntent(context, input).setType(writing?.format?.mime ?: exporting?.second?.container?.mime ?: "audio/*")
    }) { export(it, folder = false) }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { export(it, folder = true) }

    private val pickRestore = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) { keep(it); actions.dialog = Ask.Restore(it) } }
    private val saveSettings = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { if (it != null) settingsTo(it) }
    private val loadSettings = registerForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) settingsFrom(it) }
    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) Jobs.start(this, Job.SpeechModel(it)) }

    private fun export(to: Uri?, folder: Boolean) {
        writing?.let { w ->
            writing = null
            if (to != null) Jobs.start(this, Job.Text(w.ids, w.format, w.times, to, folder))
            return
        }
        val (ids, choice) = exporting ?: return
        exporting = null
        if (to != null) Jobs.start(this, Job.Export(ids, choice, to, folder))
    }

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = !hasMicrophone()
        RecordWidget.refresh(this)
        val back = listenAfterGrant
        listenAfterGrant = 0
        if (!denied && back > 0) client.listen(library.store.lastProfile, back)
        val profile = startAfterGrant
        startAfterGrant = null
        if (!denied && profile != null) client.start(profile)
    }
    private val askFiles = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) findEarlier(null) else found = getString(R.string.restore_denied) }
    private val pickEarlier = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) findEarlier(it) }
    private val pickTarget = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) {
            keep(it)
            changeTarget(it.toString())
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Looks.scale(this, base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        client = RecorderClient(this)
        library = Library.get(this)
        lifecycleScope.launch(Dispatchers.IO) { publishQuickText(applicationContext) }
        RecordWidget.refresh(this) // its words stay in the old language until it is drawn again
        playback = Playback(this)
        actions = Actions(this, library, lifecycleScope, playback, { client.sync(it) }, kept)
        target = library.store.copyTarget
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        welcomed = prefs.getBoolean("agreed", false)
        appLock = Guard.wanted(this)
        Guard.back() // before what came with the intent is looked at, because the last opening may be long ago
        savedInstanceState?.let {
            minimized = it.getBoolean("minimized")
            opened = it.getString("opened")
            page = it.getString("page")?.let(Tab::valueOf) ?: Tab.RECORD // 0.11.0 saved no page
            over = it.getString("over")?.let(Over::valueOf)
            rules = it.getBoolean("rules")
            settings = it.getBoolean("settings")
            asking = it.getString("asking")
            actions.notice = it.getString("notice")
            if (it.getBoolean("backup") && actions.dialog == null) actions.dialog = Ask.Backup
            // The question about the microphone may still be open, and its answer comes to this new screen.
            startAfterGrant = it.getString("startAfterGrant")
            listenAfterGrant = it.getInt("listenAfterGrant")
            later = BundleCompat.getParcelableArrayList(it, "later", Intent::class.java) ?: later
            visit = it.getInt("visit") // what the player keeps is found by it
        }
        exporting = savedInstanceState?.getStringArrayList("exporting")?.let { ids -> ids to FileChoice.parse(savedInstanceState.getString("choice")) }
        writing = savedInstanceState?.getStringArrayList("writing")?.let { ids -> Job.Text(ids, TextFormat.valueOf(savedInstanceState.getString("format")!!), savedInstanceState.getBoolean("times"), null) }
        if (savedInstanceState == null) receive(intent)
        AutoText.schedule(this)
        lifecycleScope.launch(Dispatchers.IO) { AutoBackup.schedule(applicationContext) }
        val state = kept.list ?: LibraryState.from(savedInstanceState?.getBundle("list"), Order.of(this)) { SmartFolders.of(filesDir).all.value }.also { kept.list = it }
        state.order = Order.of(this) // a file or a backup may have brought another one
        lifecycleScope.launch {
            // Nothing here may end the app as it opens. What was not erased is tried again the next time.
            try {
                library.eraseOld()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HED", "trash: ${e.javaClass.simpleName}")
            }
            // Never in the way of somebody who opened the app in order to record.
            if (intent.action == Intent.ACTION_MAIN) withContext(Dispatchers.IO) { library.copies.toAsk() }.let(actions::remove)
            withContext(Dispatchers.IO) { runCatching { Voices(applicationContext).tidy(library.store) } }
        }
        lifecycleScope.launch {
            library.broken.first { it }
            // The recorder has a process of its own and goes on. Twice in a row would mean that the disk is damaged, and then starting again does not help.
            val p = getSharedPreferences("app", MODE_PRIVATE)
            if (System.currentTimeMillis() - p.getLong("indexBroke", 0) < 600_000) actions.notice = getString(R.string.index_broken) else {
                p.edit(commit = true) { putLong("indexBroke", System.currentTimeMillis()) }
                startActivity(Intent.makeRestartActivityTask(componentName))
                Runtime.getRuntime().exit(0)
            }
        }
        setContent {
            HedTheme(Looks.look.collectAsStateWithLifecycle().value) {
                val s = client.status
                val active = s.phase == Phase.RECORDING || s.phase == Phase.PAUSED
                val listed by library.recordings.collectAsStateWithLifecycle(null)
                // After an update the index is built again from the folders. Until that is done an empty one does not mean that there are no recordings.
                var read by remember { mutableStateOf(false) }
                val every = listed.takeIf { read || !it.isNullOrEmpty() }
                // The locked ones are in [all] only while they are open. What looks over all the recordings together gets [plain], which never has them.
                val plain = remember(every) { every?.filter { !it.locked } }
                val all = if (Guard.recordings) every else plain
                val everyTodo by library.todos.collectAsStateWithLifecycle(emptyList())
                val todos = remember(everyTodo, plain) { val ids = plain.orEmpty().mapTo(HashSet()) { it.id }; everyTodo.filter { it.recording in ids } }
                // What is gone meanwhile is not selected any more.
                LaunchedEffect(read, all) { if (read && !all.isNullOrEmpty() && state.selected.isNotEmpty()) state.selected = state.selected.intersect(all.mapTo(HashSet()) { it.id }) }
                LaunchedEffect(s.revision, s.rescued, s.lastDone, s.phase) {
                    // A list that could not be brought up to date is not taken for the whole one: a full phone never shows that there is nothing.
                    if (library.refresh()) read = true else actions.notice = getString(R.string.job_no_space)
                    if (s.lastDone != null) withContext(Dispatchers.IO) { AutoBackup.soon(applicationContext) }
                }
                if (client.known && !active) minimized = false // a new screen does not know yet, and the turned one keeps what it had
                val places = rememberSaveableStateHolder() // where the owner was in the settings, also after the lock
                val shut = appLock && welcomed && !Guard.app
                if (shut && active) minimized = false // what stops the recording is in front of the lock
                val secret = appLock || Guard.recordings || actions.dialog.let { it is Ask.LockCode || it is Ask.BackupKey || it == Ask.HaveCode }
                LaunchedEffect(secret) { if (secret) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                LaunchedEffect(shut) { if (!shut) later.toList().let { all -> later.clear(); all.forEach(::receive) } }
                val hidden = remember(every, Guard.recordings) { if (Guard.recordings) emptySet() else every.orEmpty().filter { it.locked }.mapTo(HashSet()) { it.id } }
                LaunchedEffect(Guard.recordings) { library.show(Guard.recordings) }
                // What was open about a locked recording closes with it.
                LaunchedEffect(hidden) {
                    playback.hide(hidden)
                    if (actions.dialog?.about()?.any(hidden::contains) == true) actions.dialog = null
                    if (opened in hidden) opened = null
                }
                // What ended while its owner was here gets its name and its folder with one tap.
                var running by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(active, s.id) { if (active) { running = s.id; state.saved = null } }
                LaunchedEffect(s.lastDone) { if (s.lastDone != null && s.lastDone == running) { state.saved = running; running = null } }
                LaunchedEffect(active) {
                    if (active) {
                        question?.cancel()
                        playback.pause()
                        opened = null
                        if (actions.dialog is Ask.Text) actions.dialog = null
                        actions.jump = null
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    val r = all?.find { it.id == opened }
                    // What its owner is looking at needs no notification.
                    val seen = if (shut || !welcomed || active && !minimized) null else if (r != null && !active) r.id.takeIf { asking != it }
                        else if (asking == null && !settings && !rules && over == null && page == Tab.LIST) "" else null
                    LaunchedEffect(seen, resumes) { News.look(applicationContext, seen) }
                    // The server of the transfer screen runs only while that screen is what is drawn: not under the lock, the recording, the player or the settings.
                    val transferring = welcomed && !shut && !(active && !minimized) && (r == null || active) && asking != "" && !settings && !rules && over == Over.TRANSFER
                    LaunchedEffect(transferring) { if (!transferring) Transfer.stop() }
                    if (shut && !(active && !minimized)) {
                        // Only once it is known that nothing is being recorded, or the question would cover the button that stops.
                        LaunchedEffect(client.known) { if (client.known && Guard.able(this@MainActivity)) unlockApp() }
                        LockScreen(remember(resumes) { Guard.able(this@MainActivity) }, ::unlockApp) { Guard.phoneSettings(this@MainActivity) }
                        return@Box
                    }
                    // From a task or an answer to the moment it was said
                    val moment = { to: Recording, ms: Long ->
                        if (!active) {
                            searched = null
                            tab = 0
                            asking = asking?.takeIf { it.isEmpty() }
                            playback.open(to, titleOf(to), play = true, ms)
                            opened = to.id
                        }
                    }
                    when {
                        !welcomed -> Welcome {
                            prefs.edit().putBoolean("agreed", true).apply()
                            welcomed = true
                            requestPermissions()
                        }
                        active && !minimized -> {
                            val leave: () -> Unit = {
                                if (shut) moveTaskToBack(true)
                                if (!shut) minimized = true
                            }
                            BackHandler { leave() }
                            RecordScreen(s, client, library.store, shut, onMinimize = { leave() })
                        }
                        r != null && asking == r.id && !active -> {
                            BackHandler { asking = null }
                            AskScreen(r, all.orEmpty(), playback, moment, { actions.dialog = Ask.Speech }) { asking = null }
                        }
                        r != null && !active -> {
                            BackHandler { opened = null }
                            key(visit, r.id) { PlayerScreen(r, all.orEmpty(), everyTodo, playback, library, actions, searched, tab, { tab = SUM_TAB; asking = r.id }, moment) { opened = null } }
                        }
                        asking == "" -> {
                            BackHandler { asking = null }
                            AskScreen(null, plain.orEmpty(), playback, moment, { actions.dialog = Ask.Speech }) { asking = null }
                        }
                        settings && !rules -> {
                            BackHandler { settings = false }
                            places.SaveableStateProvider("settings") { SettingsScreen(
                                library.store, appLock, { found = null; actions.dialog = it }, { rules = true }, ::lockApp, { Guard.ask(this@MainActivity, getString(R.string.lock_code)) { actions.dialog = Keys.code()?.let { Ask.LockCode(emptyList(), it) } } },
                                { saveSettings.launch(getString(R.string.set_file)) }, { loadSettings.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, ::recreate, { settings = false; fromSettings = true; page = Tab.LIST; over = Over.TRANSFER },
                                page = { topic ->
                                    if (topic == Topic.COPIES) DisposableEffect(Unit) { onDispose { found = null } }
                                    // Whatever a window changed is read again when it closes.
                                    key(actions.dialog == null) {
                                        when (topic) {
                                            Topic.TEXT -> SpeechPage({ actions.dialog = it }, { pickModel.launch(arrayOf("*/*")) }) { }
                                            Topic.BACKUP -> Backup({ actions.dialog = it }, { pickRestore.launch(null) }) { }
                                            Topic.COPIES -> CopyBlocks(every.orEmpty(), target, ::changeTarget, { pickTarget.launch(null) }, ::findEarlier, found)
                                            else -> {}
                                        }
                                    }
                                },
                            ) { settings = false } }
                        }
                        // A rule that is half built, and the journal, stay through the lock and the recording screen.
                        rules -> places.SaveableStateProvider("rules") {
                            RulesScreen(all.orEmpty(), hidden, { to ->
                                if (!active) {
                                    searched = null
                                    tab = 0
                                    playback.open(to, titleOf(to), play = false, null)
                                    opened = to.id
                                }
                            }) { rules = false }
                        }
                        over == Over.FOLDERS -> {
                            BackHandler { over = null }
                            // A smart folder that is half filled in stays through the lock and the recording screen.
                            places.SaveableStateProvider("folders") { FoldersScreen(all.orEmpty(), actions, { folder, tag -> state.filter = Filter(folder = folder, tag = tag); state.query = null; page = Tab.LIST; over = null }, { of -> state.filter = Filter(smart = of); state.query = null; page = Tab.LIST; over = null }, hidden.size, active || s.phase == Phase.SAVING) { over = null } }
                        }
                        // The player opens above it, and back returns here.
                        over == Over.STORAGE -> {
                            BackHandler { over = null }
                            StorageScreen(all.orEmpty(), actions, { to ->
                                if (!active) {
                                    searched = null
                                    tab = 0
                                    playback.open(to, titleOf(to), play = false, null)
                                    opened = to.id
                                }
                            }, { over = Over.TRASH }, { over = Over.FREE }) { over = null }
                        }
                        over == Over.FREE -> {
                            BackHandler { over = Over.STORAGE }
                            FreeScreen(all.orEmpty(), actions) { over = Over.STORAGE }
                        }
                        over == Over.TRASH -> {
                            BackHandler { over = null }
                            TrashScreen(all.orEmpty(), every.orEmpty().count { it.id in hidden && it.deletedAt > 0 }, actions, { unlockThen { } }) { over = null }
                        }
                        over == Over.TRANSFER -> {
                            val leave = { over = null; if (fromSettings) { fromSettings = false; settings = true } }
                            BackHandler(onBack = leave)
                            TransferScreen(leave)
                        }
                        else -> {
                            val open = { it: Recording, query: String?, at: Long? ->
                                if (!active) {
                                    searched = query
                                    tab = 0
                                    playback.open(it, titleOf(it), play = playback.id != it.id && query == null, at)
                                    opened = it.id
                                }
                            }
                            BackHandler(page != Tab.RECORD) { page = Tab.RECORD }
                            Home(page, { if (it == Tab.RECORD && active) minimized = false else page = it }, below = {
                                if (active) { if (page != Tab.RECORD) Running(s) { minimized = false } } else {
                                    all?.find { it.id == state.saved }?.let { if (it.deletedAt > 0) Discarded(it, actions) { state.saved = null } else Saved(it, actions, { open(it, null, null) }) { state.saved = null } }
                                    if (playback.id != null) all?.find { it.id == playback.id }.let { now -> NowPlaying(playback, now?.let(::titleOf) ?: playback.title) { now?.let { open(it, null, null) } } }
                                    if (s.phase == Phase.READY) Listening(s, client::unlisten)
                                    if (s.phase == Phase.SAVING && page == Tab.RECORD) Saving()
                                }
                            }) {
                                places.SaveableStateProvider(page.name) {
                                    when (page) {
                                        Tab.RECORD -> RecordPage(
                                            s, client.connected, denied, library.store, all?.isEmpty() == true, playback, ::record, { minimized = false }, { actions.dialog = Ask.Back },
                                            onPermissions = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }, onOptions = { settings = true },
                                            notices = {
                                                if (s.unsaved > 0) Line(D.drawable.ic_warn, pluralStringResource(R.plurals.unsaved, s.unsaved, s.unsaved), client::recover)
                                                // The end of the day: what was said today that somebody has to do.
                                                val fresh = remember(todos, all) { val today = all.orEmpty().filter { it.deletedAt == 0L && it.day() == LocalDate.now() }.mapTo(HashSet()) { it.id }; todos.count { it.recording in today && it.state == Task.State.SUGGESTED } }
                                                if (fresh > 0) Line(D.drawable.ic_check, pluralStringResource(R.plurals.tasks_today, fresh, fresh)) { page = Tab.TASKS }
                                                // A backup that stopped working is worse than none, because nobody looks after it.
                                                val changed by Backups.changed.collectAsStateWithLifecycle()
                                                val trouble by produceState<Backups.Trouble?>(null, all, changed) { value = withContext(Dispatchers.IO) { Backups(applicationContext, library.store).trouble() } }
                                                // Which place, and why, when that is known. Otherwise only that a week has passed.
                                                val words by produceState<String?>(null, trouble, all, changed) {
                                                    value = if (trouble != Backups.Trouble.LATE) null else withContext(Dispatchers.IO) { Backups(applicationContext, library.store).let { b -> standing(b.status(), b.somewhere).takeIf { it.second }?.first } }
                                                }
                                                if (trouble != null) Line(D.drawable.ic_warn, words ?: stringResource(when (trouble) { Backups.Trouble.LATE -> R.string.backup_late; Backups.Trouble.KEY -> R.string.backup_key_lost; else -> R.string.backup_nowhere })) { actions.dialog = Ask.Backup }
                                            },
                                            card = { SetupCard(all.orEmpty(), { actions.dialog = Ask.Speech }, { actions.dialog = Ask.Backup }, { pinWidget(this@MainActivity) }, { addTile(this@MainActivity) }, again = actions.dialog) },
                                        )
                                        Tab.LIST -> ListScreen(
                                            s.phase == Phase.SAVING, library, all, state, playback.takeIf { !active }, actions, open, every.orEmpty().count { it.locked && it.deletedAt == 0L }, { then -> unlockThen(then) },
                                            onCopies = { found = null; actions.dialog = Ask.Copies }, onBackup = { actions.dialog = Ask.Backup }, onImport = { pickImport.launch(arrayOf("audio/*", "video/*", "application/ogg")) },
                                            onAsk = { q -> asking = ""; if (q != null) Thoughts.ask(this@MainActivity, "", q, plain.orEmpty()) }, onGo = { over = it },
                                            unsaved = s.unsaved, onRetry = client::recover,
                                        )
                                        Tab.TASKS -> TasksScreen(todos, all.orEmpty(), actions, moment)
                                    }
                                }
                            }
                        }
                    }
                    if (shut) return@Box // a recording goes on in front of the lock, and nothing else does
                    Undo(Modifier.align(Alignment.BottomCenter))
                    val job by Jobs.now.collectAsStateWithLifecycle()
                    job?.let { JobWindow(it) }
                    val outcomes by Jobs.outcomes.collectAsStateWithLifecycle()
                    LaunchedEffect(settings, fromSettings) { if (!settings && !fromSettings) places.removeState("settings") }
                    LaunchedEffect(rules) { if (!rules) places.removeState("rules") }
                    LaunchedEffect(over) { if (over != Over.FOLDERS) places.removeState("folders") }
                    LaunchedEffect(outcomes) { outcomes.firstOrNull()?.let { Jobs.shown(it); show(it) } }
                    val ready by Texts.ready.collectAsStateWithLifecycle()
                    LaunchedEffect(all) { if (all != null) Meanings.update(this@MainActivity) }
                    LaunchedEffect(ready) { if (ready.isNotEmpty()) { client.sync(ready); Texts.ready.value -= ready.toSet() } }
                    // After the screen is made again, a question about recordings waits for the list: until then it is not known which are locked.
                    val about = actions.dialog?.about().orEmpty()
                    // What a dialog keeps, like the words typed into it, belongs to its question and never shows in the next one.
                    if (about.isEmpty() || every != null && about.none(hidden::contains)) key(actions.dialog?.tag()) {
                        Dialogs(
                            actions, library, all.orEmpty(), s.profile.takeIf { active } ?: library.store.lastProfile, ::listen, ::export, ::exportText, { pickModel.launch(arrayOf("*/*")) }, found = found, target = target, onTarget = ::changeTarget, onPickFolder = { pickTarget.launch(null) }, onPickRestore = { pickRestore.launch(null) }, hidden = hidden, inSettings = settings && !rules,
                            onFindEarlier = ::findEarlier, every = every.orEmpty(),
                        )
                    }
                }
            }
        }
    }

    private fun findEarlier(inFolder: Boolean) {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (inFolder) pickEarlier.launch(null) else askFiles.launch(permission)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Guard.back()
        receive(intent)
    }

    /** Files another app shared with us are only copied in. A code from the computer at home only opens a question. */
    private fun receive(intent: Intent) {
        // Files are taken in right away. Nothing is shown before the lock is opened.
        if (appLock && !Guard.app && intent.action in setOf(Automation.SHARE, Intent.ACTION_VIEW, News.OPEN)) {
            later += intent
            return
        }
        if (intent.action == Automation.SHARE) {
            val id = intent.getStringExtra("id") ?: return
            lifecycleScope.launch {
                if (!withContext(Dispatchers.IO) { Automation.offered(applicationContext, intent.getStringExtra("by"), id) }) return@launch
                library.refresh()
                val r = library.recordings.first().find { it.id == id } ?: return@launch
                val go = {
                    actions.share(listOf(r))
                    lifecycleScope.launch(Dispatchers.IO) { intent.getStringExtra("by")?.let { by -> quietly { Automation.shared(applicationContext, by) } } }
                    Unit
                }
                if (r.locked) unlockThen(go) else go()
            }
            return
        }
        if (intent.action == News.OPEN) {
            val id = intent.getStringExtra("id")
            lifecycleScope.launch {
                library.refresh()
                val r = library.recordings.first().find { it.id == id && it.deletedAt == 0L }
                if (id != null && r == null) {
                    actions.notice = getString(R.string.went_gone)
                    News.gone(applicationContext, listOf(id))
                    return@launch
                }
                val go = {
                    if (client.status.phase != Phase.RECORDING && client.status.phase != Phase.PAUSED) {
                        actions.dialog = null; searched = null; asking = null; settings = false; rules = false; over = null
                        page = Tab.LIST
                        if (r == null) opened = null else {
                            tab = intent.getIntExtra("tab", 0)
                            visit++
                            playback.open(r, titleOf(r), play = false, null)
                            opened = r.id
                        }
                    }
                }
                if (r?.locked == true) unlockThen(go) else go()
            }
            return
        }
        if (intent.action == Intent.ACTION_VIEW) {
            val with = intent.dataString?.let(Pairing::parse)
            actions.dialog = with?.let(Ask::Pair)
            if (with == null) actions.notice = getString(R.string.home_bad_code)
            return
        }
        // Opened again from the recent apps, Android delivers the share once more, and it was taken in already.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isNotEmpty()) Jobs.start(this, Job.Import(uris))
    }

    /** [whole]: with everything inside, which is only shared. */
    private fun export(of: List<Recording>, choice: FileChoice, share: Boolean, whole: Boolean) {
        val ids = of.map { it.id }
        if (share) return Jobs.start(this, Job.Export(ids, choice, null, whole = whole))
        exporting = ids to choice
        if (of.size > 1) pickFolder.launch(null) else lifecycleScope.launch {
            val d = library.store.dir(ids[0])
            pickFile.launch(withContext(Dispatchers.IO) { resources.fileName(library.store.fileName, d.readInfo(), d.readUser(), choice.container.extension) })
        }
    }

    private fun exportText(of: List<Recording>, format: TextFormat, times: Boolean, share: Boolean) {
        val job = Job.Text(of.map { it.id }, format, times, null)
        if (share) return Jobs.start(this, job)
        writing = job
        if (of.size > 1) pickFolder.launch(null) else lifecycleScope.launch {
            val d = library.store.dir(of[0].id)
            pickFile.launch(withContext(Dispatchers.IO) { resources.fileName(library.store.fileName, d.readInfo(), d.readUser(), format.extension) })
        }
    }

    private fun listen(seconds: Int) {
        playback.pause()
        if (hasMicrophone()) client.listen(library.store.lastProfile, seconds) else {
            listenAfterGrant = seconds
            requestPermissions()
        }
    }

    private fun show(o: Outcome) {
        when (o) {
            is Outcome.Share -> lifecycleScope.launch {
                val go = { if (o.preview != null) actions.dialog = Ask.Preview(o) else actions.send(o.uris, o.mime, o.text) }
                val locked = withContext(Dispatchers.IO) { o.ids.any { id -> runCatching { library.store.dir(id).readUser().locked }.getOrDefault(false) } }
                if (locked) unlockThen(go) else go()
            }
            is Outcome.Saved -> actions.notice = resources.getQuantityString(R.plurals.exported, o.count, o.count)
            is Outcome.Created -> {
                client.sync(o.ids)
                actions.notice = getString(R.string.created)
            }
            is Outcome.Imported -> {
                client.sync(o.ids)
                actions.notice = listOfNotNull(
                    if (o.ids.isEmpty()) null else resources.getQuantityString(R.plurals.imported, o.ids.size, o.ids.size),
                    if (o.here.isEmpty()) null else resources.getQuantityString(R.plurals.imported_here, o.here.size, o.here.size),
                    if (o.noSound == 0) null else resources.getQuantityString(R.plurals.imported_silent, o.noSound, o.noSound),
                    if (o.unreadable == 0) null else resources.getQuantityString(R.plurals.imported_unreadable, o.unreadable, o.unreadable),
                ).joinToString(" ")
            }
            is Outcome.Leveled -> if (o.needed) client.sync(listOf(o.id)) else actions.notice = getString(R.string.level_fine)
            Outcome.PackReady -> actions.notice = getString(R.string.model_ready)
            Outcome.ModelReady -> {
                actions.notice = getString(R.string.model_ready)
                if (actions.wanted.isNotEmpty()) actions.transcribe(actions.wanted)
                actions.wanted = emptyList()
            }
            is Outcome.BackedUp -> {
                val bad = o.why.firstOrNull()
                actions.notice = if (bad != null) o.said ?: getString(backupProblem(bad.first, bad.second)) else if (o.damaged > 0) resources.getQuantityString(R.plurals.backup_damaged, o.damaged, o.damaged) else getString(R.string.backup_done)
            }
            is Outcome.Restored -> {
                if (o.what.made > 0) client.recover() // the copies outside the app
                actions.notice = listOfNotNull(
                    if (o.what.closed > 0) resources.getQuantityString(R.plurals.restored_closed, o.what.closed, o.what.closed) else null,
                    if (o.what.made > 0 || o.what.here + o.what.damaged + o.what.closed == 0) resources.getQuantityString(R.plurals.restored, o.what.made, o.what.made) else null,
                    if (o.what.here == 0) null else resources.getQuantityString(R.plurals.backup_here, o.what.here, o.what.here),
                    if (o.what.damaged == 0) null else resources.getQuantityString(R.plurals.backup_broken, o.what.damaged, o.what.damaged),
                    if (o.what.unfinished == 0) null else resources.getQuantityString(R.plurals.backup_unfinished, o.what.unfinished, o.what.unfinished),
                    o.goesOn?.let { getString(if (it) R.string.backup_goes_on else if (o.away) R.string.backup_not_on_away else R.string.backup_not_on) },
                ).joinToString(". ")
                settingsChanged()
            }
            Outcome.Cut -> actions.notice = getString(R.string.backup_cut)
            Outcome.Away -> actions.notice = getString(R.string.home_away)
            is Outcome.Home -> actions.notice = getString(o.why.text)
            Outcome.Stopped -> actions.notice = getString(R.string.job_stopped_text)
            Outcome.NotWifi -> actions.notice = getString(R.string.model_wifi)
            Outcome.NoPage -> actions.notice = getString(R.string.page_away)
            Outcome.NotModel -> actions.notice = getString(R.string.model_wrong)
            Outcome.NoSpace -> actions.notice = getString(R.string.job_no_space)
            Outcome.NoSpaceGoesOn -> actions.notice = getString(R.string.job_no_space) + " " + getString(R.string.backup_goes_on)
            Outcome.Failed -> actions.notice = getString(R.string.job_failed)
            Outcome.NeedsSound -> actions.notice = getString(R.string.away_needed)
            is Outcome.Brought -> actions.notice = brought(o)
            is Outcome.Freed -> {
                actions.notice = freed(o)
                actions.remove(o.ask)
            }
        }
    }

    @Composable
    private fun Undo(modifier: Modifier) {
        val host = remember { SnackbarHostState() }
        val notice = actions.notice
        LaunchedEffect(notice) {
            if (notice == null) return@LaunchedEffect
            host.showSnackbar(notice, duration = SnackbarDuration.Long)
            actions.notice = null
        }
        val res = LocalResources.current
        val undo = stringResource(R.string.undo)
        val ids = actions.trashed
        LaunchedEffect(ids) {
            if (ids.isEmpty()) return@LaunchedEffect
            val result = host.showSnackbar(res.getQuantityString(R.plurals.moved_to_trash, ids.size, ids.size), undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) actions.untrash(ids)
            actions.trashed = emptyList()
        }
        val refused = actions.refused
        LaunchedEffect(refused) {
            if (refused == null) return@LaunchedEffect
            val result = host.showSnackbar(res.getString(R.string.task_rejected), undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) actions.mark(refused, refused.state)
            actions.refused = null
        }
        SnackbarHost(host, modifier.navigationBarsPadding().padding(bottom = 96.dp))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("minimized", minimized)
        outState.putString("opened", opened)
        outState.putString("page", page.name)
        outState.putString("over", over?.name)
        outState.putBoolean("rules", rules)
        outState.putBoolean("settings", settings)
        outState.putString("notice", actions.notice)
        outState.putBoolean("backup", actions.dialog == Ask.Backup)
        outState.putString("startAfterGrant", startAfterGrant)
        outState.putInt("listenAfterGrant", listenAfterGrant)
        outState.putParcelableArrayList("later", later)
        outState.putString("asking", asking)
        outState.putInt("visit", visit)
        kept.list?.let { outState.putBundle("list", it.toBundle()) }
        writing?.let {
            outState.putStringArrayList("writing", ArrayList(it.ids))
            outState.putString("format", it.format.name)
            outState.putBoolean("times", it.times)
        }
        exporting?.let { (ids, choice) ->
            outState.putStringArrayList("exporting", ArrayList(ids))
            outState.putString("choice", choice.toJson().toString())
        }
    }

    /** Opens the locked recordings, or says why that is not possible. */
    private fun unlockThen(then: () -> Unit) {
        if (Guard.recordings) return then()
        if (!Guard.able(this)) {
            actions.dialog = Ask.Lock(emptyList()) // tells to set a lock on the phone
            return
        }
        Guard.ask(this, getString(R.string.locked)) {
            Guard.recordings = true
            lifecycleScope.launch {
                library.show(true) // their names, before anything about them is on the screen
                then()
                if (Keys.state == Keys.State.LOST) actions.dialog = Ask.HaveCode
                // Locked before there was a code. They are hidden, and now they can be closed too.
                else if (Keys.state == Keys.State.NONE) library.recordings.first().filter { it.locked }.map { it.id }.let { if (it.isNotEmpty()) actions.dialog = Ask.LockCode(it) }
            }
        }
    }

    private var question: CancellationSignal? = null
    private fun unlockApp() {
        question?.cancel()
        question = Guard.ask(this, getString(R.string.locked_app)) { Guard.app = true }
    }

    /** Turned on or off only by whoever can open it. */
    private fun lockApp(on: Boolean) {
        if (!Guard.able(this)) {
            actions.notice = getString(R.string.lock_no_phone)
            return
        }
        Guard.ask(this, getString(if (on) R.string.lock_app_on else R.string.lock_app_off)) {
            Guard.app = true
            Guard.want(this, on)
            appLock = on
        }
    }

    private fun settingsTo(uri: Uri) {
        lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(app.hed.backup.Settings(applicationContext, library.store).read(voices = false).put("app", "hed").toString(2).toByteArray()) } }.isSuccess
            }
            actions.notice = getString(if (done) R.string.set_saved else R.string.job_failed)
        }
    }

    private fun settingsFrom(uri: Uri) {
        lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val text = java.io.ByteArrayOutputStream()
                    contentResolver.openInputStream(uri)!!.use {
                        val b = ByteArray(1 shl 16)
                        while (true) {
                            val n = it.read(b)
                            if (n < 0) break
                            text.write(b, 0, n)
                            check(text.size() <= 2_000_000)
                        }
                    }
                    val o = JSONObject(text.toString("UTF-8"))
                    check(o.getString("app") == "hed")
                    app.hed.backup.Settings(applicationContext, library.store).write(o, over = true)
                }.isSuccess
            }
            actions.notice = getString(if (done) R.string.set_loaded else R.string.set_wrong)
            if (done) settingsChanged()
        }
    }

    /** They came from a file or from a backup. Everything on the screen reads them again. */
    private fun settingsChanged() {
        Looks.load(this)
        Looks.night(this)
        recreate()
    }

    private var resumes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumes++ // a lock may have been set on the phone meanwhile
        // Only the test hook of the debug and bench builds sets this.
        if (Transfer.show) {
            Transfer.show = false
            opened = null; asking = null; settings = false; fromSettings = false; rules = false; page = Tab.LIST; over = Over.TRANSFER
        }
    }

    override fun onStart() {
        super.onStart()
        Guard.back()
        if (hasMicrophone()) denied = false
        client.connect()
        playback.attach()
        lifecycleScope.launch(Dispatchers.IO) { quietly { Automation.opened(applicationContext) } }
        // Texts that were asked for and not done go on. The owner may have left again meanwhile, and then Android refuses.
        lifecycleScope.launch(Dispatchers.IO) { if (Texts.resume(applicationContext)) runCatching { startForegroundService(Intent(applicationContext, JobService::class.java)) } }
    }

    /** The rules write as they go, and on a full phone that must not end the app. What was not written is done the next time. */
    private inline fun quietly(what: () -> Unit) {
        try {
            what()
        } catch (e: IOException) {
            Log.w("HED", "rules: ${e.javaClass.simpleName}")
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            Transfer.stop() // another app, or the screen went off
            Guard.left()
            // A code that is shown again needs the fingerprint again. A new one stays, because the owner may be writing it down.
            actions.dialog.let { if (it is Ask.LockCode && it.old != null || it is Ask.BackupKey && it.old != null) actions.dialog = null }
        }
        client.disconnect()
        playback.detach()
    }

    private fun changeTarget(value: String) {
        if (!kept { library.store.copyTarget = value }) return
        target = value
        client.recover() // moves the copies
    }

    private fun keep(tree: Uri) =
        contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

    private fun findEarlier(tree: Uri?) {
        lifecycleScope.launch {
            if (tree != null) keep(tree)
            found = try {
                val n = library.restore(tree)
                if (n == 0) getString(R.string.restore_none) else resources.getQuantityString(R.plurals.restored, n, n)
            } catch (e: Exception) {
                if (e !is IOException && e !is android.database.SQLException) throw e
                Log.w("HED", "restore: ${e.javaClass.simpleName}")
                getString(if (noRoom(e)) R.string.job_no_space else R.string.went_failed)
            }
        }
    }

    private fun hasMicrophone() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun record(profile: String) {
        if (hasMicrophone()) client.start(profile) else {
            startAfterGrant = profile
            requestPermissions()
        }
    }

    private fun requestPermissions() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        ask.launch(wanted.toTypedArray())
    }
}
