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
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.os.BundleCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.hed.audio.Keys
import app.hed.audio.FileChoice
import app.hed.audio.Status.Phase
import app.hed.audio.Store
import app.hed.audio.fileName
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.data.Recording
import app.hed.design.HedTheme
import app.hed.text.Pairing
import app.hed.text.TextFormat
import app.hed.text.Voices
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
    private var minimized by mutableStateOf(false)
    private var denied by mutableStateOf(false)
    private var welcomed by mutableStateOf(true)
    private var startAfterGrant: String? = null
    private var opened by mutableStateOf<String?>(null) // the recording in the player
    private var trash by mutableStateOf(false)
    private var tasks by mutableStateOf(false)
    private var rules by mutableStateOf(false)
    private var settings by mutableStateOf(false)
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

    private val pickImport = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) Jobs.start(this, Job.Import(it)) }
    private val pickFile = registerForActivityResult(object : ActivityResultContracts.CreateDocument("audio/*") {
        override fun createIntent(context: Context, input: String) = super.createIntent(context, input).setType(writing?.format?.mime ?: exporting?.second?.container?.mime ?: "audio/*")
    }) { export(it, folder = false) }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { export(it, folder = true) }

    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) {
            keep(it)
            Backups(this, library.store).folder = it
            AutoBackup.schedule(this, again = true)
            Backups.changed.value++
        }
    }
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
        playback = Playback(this)
        actions = Actions(this, library, lifecycleScope, playback) { client.sync(it) }
        target = library.store.copyTarget
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        welcomed = prefs.getBoolean("agreed", false)
        appLock = Guard.wanted(this)
        Guard.back() // before what came with the intent is looked at, because the last opening may be long ago
        savedInstanceState?.let {
            minimized = it.getBoolean("minimized")
            opened = it.getString("opened")
            trash = it.getBoolean("trash")
            tasks = it.getBoolean("tasks")
            rules = it.getBoolean("rules")
            settings = it.getBoolean("settings")
            asking = it.getString("asking")
            actions.notice = it.getString("notice")
            later = BundleCompat.getParcelableArrayList(it, "later", Intent::class.java) ?: later
        }
        exporting = savedInstanceState?.getStringArrayList("exporting")?.let { ids -> ids to FileChoice.parse(savedInstanceState.getString("choice")) }
        writing = savedInstanceState?.getStringArrayList("writing")?.let { ids -> Job.Text(ids, TextFormat.valueOf(savedInstanceState.getString("format")!!), savedInstanceState.getBoolean("times"), null) }
        if (savedInstanceState == null) receive(intent)
        AutoText.schedule(this)
        lifecycleScope.launch(Dispatchers.IO) { AutoBackup.schedule(applicationContext) }
        val state = LibraryState()
        lifecycleScope.launch {
            library.eraseOld()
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
                LaunchedEffect(s.revision, s.rescued, s.lastDone, s.phase) {
                    library.refresh()
                    read = true
                    if (s.lastDone != null) withContext(Dispatchers.IO) { AutoBackup.soon(applicationContext) }
                }
                if (!active) minimized = false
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
                            PlayerScreen(r, all.orEmpty(), everyTodo, playback, library, actions, searched, tab, { tab = SUM_TAB; asking = r.id }, moment) { opened = null }
                        }
                        asking == "" -> {
                            BackHandler { asking = null }
                            AskScreen(null, plain.orEmpty(), playback, moment, { actions.dialog = Ask.Speech }) { asking = null }
                        }
                        tasks -> {
                            BackHandler { tasks = false }
                            TasksScreen(todos, all.orEmpty(), actions, moment) { tasks = false }
                        }
                        settings && !rules -> {
                            BackHandler { settings = false }
                            places.SaveableStateProvider("settings") { SettingsScreen(
                                library.store, appLock, { found = null; actions.dialog = it }, { rules = true }, ::lockApp, { Guard.ask(this@MainActivity, getString(R.string.lock_code)) { actions.dialog = Keys.code()?.let { Ask.LockCode(emptyList(), it) } } },
                                { saveSettings.launch(getString(R.string.set_file)) }, { loadSettings.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, ::recreate,
                                page = { topic ->
                                    if (topic == Topic.COPIES) DisposableEffect(Unit) { onDispose { found = null } }
                                    // Whatever a window changed is read again when it closes.
                                    key(actions.dialog == null) {
                                        when (topic) {
                                            Topic.TEXT -> Speech({ actions.dialog = it }, { pickModel.launch(arrayOf("*/*")) }) { }
                                            Topic.BACKUP -> Backup({ actions.dialog = it }, { pickBackup.launch(null) }, { pickRestore.launch(null) }) { }
                                            Topic.COPIES -> CopyPlaces(all.orEmpty(), target, ::changeTarget, { pickTarget.launch(null) }, ::findEarlier, found)
                                            else -> {}
                                        }
                                    }
                                },
                            ) { settings = false } }
                        }
                        rules -> RulesScreen(all.orEmpty(), hidden, { to ->
                            if (!active) {
                                searched = null
                                tab = 0
                                playback.open(to, titleOf(to), play = false, null)
                                opened = to.id
                            }
                        }) { rules = false }
                        trash -> {
                            BackHandler { trash = false }
                            TrashScreen(all.orEmpty(), every.orEmpty().count { it.id in hidden && it.deletedAt > 0 }, actions, { unlockThen { } }) { trash = false }
                        }
                        else -> HomeScreen(
                            s, client.connected, library, denied, all, state, playback, actions,
                            onOpen = { it, query, at ->
                                if (!active) {
                                    searched = query
                                    tab = 0
                                    playback.open(it, titleOf(it), play = playback.id != it.id && query == null, at)
                                    opened = it.id
                                }
                            },
                            onRecord = ::record,
                            onOpenRecording = { minimized = false },
                            onSettings = {
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                            },
                            onTrash = { trash = true },
                            onCopies = { found = null; actions.dialog = Ask.Copies }, onBackup = { actions.dialog = Ask.Backup }, onRules = { rules = true }, onOptions = { settings = true },
                            locked = every.orEmpty().count { it.locked && it.deletedAt == 0L }, onUnlock = { then -> unlockThen(then) },
                            onImport = { pickImport.launch(arrayOf("audio/*", "video/*", "application/ogg")) },
                            onUnlisten = client::unlisten, todos = todos, onTasks = { tasks = true },
                            onAsk = { q -> asking = ""; if (q != null) Thoughts.ask(this@MainActivity, "", q, plain.orEmpty()) },
                        )
                    }
                    if (shut) return@Box // a recording goes on in front of the lock, and nothing else does
                    Undo(Modifier.align(Alignment.BottomCenter))
                    val job by Jobs.now.collectAsStateWithLifecycle()
                    job?.let { JobWindow(it) }
                    val outcomes by Jobs.outcomes.collectAsStateWithLifecycle()
                    LaunchedEffect(settings) { if (!settings) places.removeState("settings") }
                    LaunchedEffect(outcomes) { outcomes.firstOrNull()?.let { Jobs.shown(it); show(it) } }
                    val ready by Texts.ready.collectAsStateWithLifecycle()
                    LaunchedEffect(all) { if (all != null) Meanings.update(this@MainActivity) }
                    LaunchedEffect(ready) { if (ready.isNotEmpty()) { client.sync(ready); Texts.ready.value -= ready.toSet() } }
                    if (actions.dialog?.about()?.any(hidden::contains) != true) Dialogs(
                        actions, library, all.orEmpty(), s.profile.takeIf { active } ?: library.store.lastProfile, ::listen, ::export, ::exportText, { pickModel.launch(arrayOf("*/*")) }, found = found, target = target, onTarget = ::changeTarget, onPickFolder = { pickTarget.launch(null) }, onPickBackup = { pickBackup.launch(null) }, onPickRestore = { pickRestore.launch(null) }, hidden = hidden, inSettings = settings && !rules,
                        onFindEarlier = ::findEarlier,
                    )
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
        if (appLock && !Guard.app && intent.action in setOf(Automation.SHARE, Intent.ACTION_VIEW)) {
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
                    lifecycleScope.launch(Dispatchers.IO) { intent.getStringExtra("by")?.let { Automation.shared(applicationContext, it) } }
                    Unit
                }
                if (r.locked) unlockThen(go) else go()
            }
            return
        }
        if (intent.action == Intent.ACTION_VIEW) {
            val with = intent.dataString?.let(Pairing::parse)
            actions.dialog = with?.let(Ask::Pair)
            if (with == null) actions.notice = getString(R.string.home_bad_code)
            return
        }
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isNotEmpty()) Jobs.start(this, Job.Import(uris))
    }

    private fun export(of: List<Recording>, choice: FileChoice, share: Boolean) {
        val ids = of.map { it.id }
        if (share) return Jobs.start(this, Job.Export(ids, choice, null))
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
                actions.notice = if (bad != null) getString(backupProblem(bad.first, bad.second)) else if (o.damaged > 0) resources.getQuantityString(R.plurals.backup_damaged, o.damaged, o.damaged) else getString(R.string.backup_done)
            }
            is Outcome.Restored -> {
                if (o.what.made > 0) client.recover() // the copies outside the app
                actions.notice = listOfNotNull(
                    if (o.what.closed > 0) resources.getQuantityString(R.plurals.restored_closed, o.what.closed, o.what.closed) else null,
                    if (o.what.made > 0 || o.what.here + o.what.damaged + o.what.closed == 0) resources.getQuantityString(R.plurals.restored, o.what.made, o.what.made) else null,
                    if (o.what.here == 0) null else resources.getQuantityString(R.plurals.backup_here, o.what.here, o.what.here),
                    if (o.what.damaged == 0) null else resources.getQuantityString(R.plurals.backup_broken, o.what.damaged, o.what.damaged),
                    if (o.what.unfinished == 0) null else resources.getQuantityString(R.plurals.backup_unfinished, o.what.unfinished, o.what.unfinished),
                    o.goesOn?.let { getString(if (it) R.string.backup_goes_on else R.string.backup_not_on) },
                ).joinToString(". ")
                settingsChanged()
            }
            Outcome.Cut -> actions.notice = getString(R.string.backup_cut)
            Outcome.Away -> actions.notice = getString(R.string.home_away)
            Outcome.Stopped -> actions.notice = getString(R.string.job_stopped_text)
            Outcome.NotWifi -> actions.notice = getString(R.string.model_wifi)
            Outcome.NoPage -> actions.notice = getString(R.string.page_away)
            Outcome.NotModel -> actions.notice = getString(R.string.model_wrong)
            Outcome.NoSpace -> actions.notice = getString(R.string.job_no_space)
            Outcome.Failed -> actions.notice = getString(R.string.job_failed)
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
        outState.putBoolean("trash", trash)
        outState.putBoolean("tasks", tasks)
        outState.putBoolean("rules", rules)
        outState.putBoolean("settings", settings)
        outState.putString("notice", actions.notice)
        outState.putParcelableArrayList("later", later)
        outState.putString("asking", asking)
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
    }

    override fun onStart() {
        super.onStart()
        Guard.back()
        if (hasMicrophone()) denied = false
        client.connect()
        playback.attach()
        lifecycleScope.launch(Dispatchers.IO) { Automation.opened(applicationContext) }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            Guard.left()
            // A code that is shown again needs the fingerprint again. A new one stays, because the owner may be writing it down.
            actions.dialog.let { if (it is Ask.LockCode && it.old != null || it is Ask.BackupKey && it.old != null) actions.dialog = null }
        }
        client.disconnect()
        playback.detach()
    }

    private fun changeTarget(value: String) {
        library.store.copyTarget = value
        target = value
        client.recover() // moves the copies
    }

    private fun keep(tree: Uri) =
        contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

    private fun findEarlier(tree: Uri?) {
        lifecycleScope.launch {
            if (tree != null) keep(tree)
            val n = library.restore(tree)
            found = if (n == 0) getString(R.string.restore_none) else resources.getQuantityString(R.plurals.restored, n, n)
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
