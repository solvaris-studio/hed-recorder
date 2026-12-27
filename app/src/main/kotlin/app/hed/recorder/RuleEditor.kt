package app.hed.recorder

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.hed.audio.Making
import app.hed.audio.Op
import app.hed.audio.Profile
import app.hed.audio.profileName
import app.hed.data.Library
import app.hed.design.Hed
import app.hed.rules.Do
import app.hed.rules.On
import app.hed.rules.Reason
import app.hed.rules.Rule
import app.hed.rules.Runs
import app.hed.rules.Step
import app.hed.rules.Verdict
import app.hed.rules.verdict
import app.hed.text.Gate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Chips(
    all: List<T>, chosen: (T) -> Boolean, text: @Composable (T) -> String, /** What is chosen here, when only one of them can be. */ one: String? = null,
    /** How a chip is read, where the short words on it would not do. */ said: ((T) -> String)? = null, onClick: (T) -> Unit,
) =
    FlowRow(if (one == null) Modifier else Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach {
            val name = text(it)
            val full = said?.invoke(it) ?: name
            FilterChip(
                chosen(it), { onClick(it) }, { Text(name, style = MaterialTheme.typography.bodyMedium) },
                if (one == null && said == null) Modifier else Modifier.semantics {
                    if (one != null) role = Role.RadioButton
                    contentDescription = if (one == null) full else "$one, $full"
                },
            )
        }
    }

@Composable
internal fun Field(value: String, label: String, ltr: Boolean = false, error: String? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(if (ltr) 2000 else 120)) }, Modifier.fillMaxWidth().padding(vertical = 6.dp), label = { Text(label) }, singleLine = true, isError = error != null, supportingText = error?.let { { Text(it) } },
    textStyle = MaterialTheme.typography.bodyLarge.let { if (ltr) it.copy(textDirection = TextDirection.Ltr) else it }, keyboardOptions = if (ltr) KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri) else KeyboardOptions.Default,
)

/** An hour, which opens a clock. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Hour(minute: Int, label: String, onChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("$label ${ctx.hour(minute)}", style = MaterialTheme.typography.titleMedium) }
    if (open) {
        val t = rememberTimePickerState(minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(ctx))
        AlertDialog(
            { open = false }, { TextButton({ open = false; onChange(t.hour * 60 + t.minute) }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(t) } },
        )
    }
}

/** When, if and then, and under them the honest answer to whether it will run by itself. */
@Composable
fun RuleEditor(rule: Rule, onClose: () -> Unit, onChange: (Rule) -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) } // a permission may have been given in the settings meanwhile
    LifecycleResumeEffect(Unit) { again++; onPauseOrDispose {} }
    var trying by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf(false) }
    var widen by remember { mutableStateOf<Gate.Hook?>(null) } // approved for the details, and now also for what was said
    var folderFor by rememberSaveable { mutableStateOf("") }
    class Known(val rule: Rule, val verdict: Verdict, val old: Boolean, val hooks: List<Gate.Hook>, val folders: List<String>)
    val known by produceState<Known?>(null, rule, again) {
        value = withContext(Dispatchers.IO) {
            val rules = Automation.rules(ctx)
            Known(rule, rule.verdict(Automation.phone(ctx, rules.standing)), rules.all().any { it.id == rule.id }, Gate(ctx).hooks(), (Library.get(ctx).folders.value + Library.get(ctx).store.all().take(200).mapNotNull { runCatching { it.readUser().folder }.getOrNull() }).distinct())
        }
    }
    fun with(s: Step?) { if (s != null) onChange(rule.copy(steps = (rule.steps.filter { it.what != s.what } + s).sortedBy { it.what })) }
    fun without(what: Do) = onChange(rule.copy(steps = rule.steps.filter { it.what != what }))
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (folderFor == "when") onChange(rule.copy(on = rule.on.copy(folder = uri.toString()))) else with((rule.step(Do.EXPORT) ?: Step(Do.EXPORT, more = "MD")).copy(text = uri.toString()))
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        again++
        // After two refusals Android does not ask any more, and only the settings are left.
        if (!ok) ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
    }
    fun fix(r: Reason) {
        when (r) {
            Reason.NO_CALENDAR -> ask.launch(Manifest.permission.READ_CALENDAR)
            Reason.NO_BLUETOOTH -> ask.launch(Manifest.permission.BLUETOOTH_CONNECT)
            Reason.NO_MICROPHONE -> ask.launch(Manifest.permission.RECORD_AUDIO)
            Reason.NO_NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            Reason.LATE -> ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", ctx.packageName, null)))
            Reason.NO_TEXT_ADDRESS -> widen = known?.hooks?.firstOrNull { it.id == rule.step(Do.HOOK)?.text }
            Reason.NOT_STANDING -> scope.launch { if (ctx.kept { withContext(Dispatchers.IO) { Automation.wait(ctx, true) } }) again++ }
            else -> {}
        }
    }
    val fixes = mapOf(
        Reason.NO_CALENDAR to R.string.fix_allow, Reason.NO_BLUETOOTH to R.string.fix_allow, Reason.NO_MICROPHONE to R.string.fix_allow, Reason.NO_NOTIFICATIONS to R.string.fix_allow, Reason.NO_TEXT_ADDRESS to R.string.hook_text,
        Reason.LATE to R.string.fix_exact, Reason.NOT_STANDING to R.string.fix_standing,
    )
    val firstWord = stringResource(if (rule.on.on == On.CALENDAR) R.string.word_event else R.string.word_date)
    // With large letters it would cover most of the screen, so there it comes after everything else.
    val large = LocalDensity.current.fontScale > 1.3f
    val foot = @Composable {
        Column(Modifier.fillMaxWidth().background(c.deck).padding(horizontal = 20.dp, vertical = 12.dp)) {
            known?.let { k ->
                VerdictLine(k.verdict, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                k.verdict.why.firstOrNull { it in fixes }?.let { r -> TextButton({ fix(r) }) { Text(stringResource(fixes.getValue(r)), style = MaterialTheme.typography.bodyLarge) } }
            }
            val ready = known?.verdict?.why?.none { it == Reason.NOTHING || it == Reason.NO_DAYS || it == Reason.SAME_FOLDER } == true
            if (ready) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ trying = true }) { Text(stringResource(R.string.rule_try), style = MaterialTheme.typography.bodyLarge) }
                    // The page closes only when the rule was written.
                    Column(Modifier.weight(1f)) { Main(stringResource(R.string.save)) { scope.launch { if (ctx.kept { withContext(Dispatchers.IO) { Automation.save(ctx, rule) } }) onClose() } } }
                }
            }
        }
    }
    Page(stringResource(if (known?.old == true) R.string.rule_edit else R.string.rule_new), onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Part(R.string.part_when)
            Chips(On.entries, { it == rule.on.on }, { stringResource(kind(it)) }, one = stringResource(R.string.part_when)) { on ->
                onChange(rule.copy(on = rule.on.copy(on = on), steps = rule.steps.filter { it.what.fits(on) }, only = if (on.about) rule.only else rule.only.copy(seconds = 0, profile = "", word = "", speaker = "")))
            }
            WhenFields(rule, again, onChange, { ask.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { folderFor = "when"; pick.launch(null) }
            Part(R.string.part_if)
            Text(stringResource(R.string.if_about), color = c.soft, style = MaterialTheme.typography.bodySmall)
            IfFields(rule, onChange)
            Part(R.string.part_then)
            for (what in Do.entries.filter { it.fits(rule.on.on) }) {
                val s = rule.step(what)
                // A name and a place belong to a recording, so without one they are not offered.
                if (!rule.on.on.about && what in setOf(Do.NAME, Do.FOLDER, Do.TAGS) && rule.step(Do.START) == null && rule.step(Do.PREPARE) == null) continue
                Option(s != null, stringResource(todo(what)), null) { on ->
                    if (!on) without(what) else when (what) {
                        // Three answers to the same question
                        Do.START, Do.STOP, Do.PREPARE -> onChange(rule.copy(steps = (rule.steps.filter { it.what !in setOf(Do.START, Do.STOP, Do.PREPARE) } + Step(what, if (what == Do.STOP) "" else "meeting")).sortedBy { it.what }))
                        Do.EXPORT -> with(Step(what, more = "MD"))
                        Do.NAME -> with(Step(what, "{$firstWord}"))
                        Do.HOOK -> with(known?.hooks?.firstOrNull()?.let { Step(what, it.id, it.host) } ?: Step(what))
                        else -> with(Step(what))
                    }
                }
                if (s != null) StepFields(rule, s, known?.hooks.orEmpty(), known?.folders.orEmpty(), ::with, { address = true }, { widen = it }) { folderFor = "then"; pick.launch(null) }
            }
            Part(R.string.name)
            Field(rule.name, ctx.sentence(rule.on)) { onChange(rule.copy(name = it)) }
            if (known?.old == true) TextButton({ scope.launch { if (ctx.kept { withContext(Dispatchers.IO) { Automation.remove(ctx, rule) } }) onClose() } }) { Text(stringResource(R.string.rule_remove), color = c.rec, style = MaterialTheme.typography.bodyLarge) }
            if (large) foot()
        }
        if (!large) foot()
    }
    if (trying) TrySheet(rule) { trying = false }
    if (address) AddressSheet(rule.step(Do.HOOK)?.number == 1, null, { address = false }) { h -> address = false; again++; with((rule.step(Do.HOOK) ?: Step(Do.HOOK)).copy(text = h.id, more = h.host)) }
    widen?.let { old -> AddressSheet(true, old, { widen = null }) { h -> widen = null; again++; with((rule.step(Do.HOOK) ?: Step(Do.HOOK)).copy(text = h.id, more = h.host, number = 1)) } }
}

private fun kind(on: On) = when (on) {
    On.TIME -> R.string.kind_time
    On.CALENDAR -> R.string.kind_calendar
    On.BLUETOOTH -> R.string.kind_bluetooth
    On.RECORDED -> R.string.kind_recorded
    On.TEXT -> R.string.kind_text
    On.FILE -> R.string.kind_file
}

private fun todo(what: Do) = when (what) {
    Do.START -> R.string.do_start
    Do.STOP -> R.string.do_stop
    Do.PREPARE -> R.string.do_prepare
    Do.NAME -> R.string.todo_name
    Do.FOLDER -> R.string.todo_folder
    Do.TAGS -> R.string.todo_tags
    Do.LEVEL -> R.string.do_level
    Do.TRANSCRIBE -> R.string.do_transcribe
    Do.SUMMARIZE -> R.string.do_summarize
    Do.EXPORT -> R.string.todo_export
    Do.BACKUP -> R.string.do_backup
    Do.HOOK -> R.string.todo_hook
    Do.SHARE -> R.string.do_share
}

@SuppressLint("MissingPermission") // asked for right here, and nothing is shown without it
private fun devices(ctx: Context): List<Pair<String, String>>? = runCatching {
    ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().map { it.address to (it.alias ?: it.name ?: it.address) }.sortedBy { it.second }
}.getOrNull()

@Composable
private fun WhenFields(rule: Rule, again: Int, onChange: (Rule) -> Unit, onAskBluetooth: () -> Unit, onPick: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val w = rule.on
    when (w.on) {
        On.TIME -> {
            Hour(w.minute, stringResource(R.string.at_hour)) { onChange(rule.copy(on = w.copy(minute = it))) }
            val locale = LocalResources.current.configuration.locales[0]
            val wholeName = { day: Int -> java.time.DayOfWeek.of(day).getDisplayName(java.time.format.TextStyle.FULL, locale) }
            Chips(WEEK, { it in w.days }, { ctx.dayShort(it) }, said = wholeName) { onChange(rule.copy(on = w.copy(days = if (it in w.days) w.days - it else w.days + it))) }
        }
        On.CALENDAR -> Field(w.event, stringResource(R.string.event_word)) { onChange(rule.copy(on = w.copy(event = it))) }
        On.BLUETOOTH -> {
            Chips(listOf(false, true), { it == w.leaving }, { stringResource(if (it) R.string.device_left else R.string.device_came) }, one = stringResource(R.string.kind_bluetooth)) { onChange(rule.copy(on = w.copy(leaving = it))) }
            val all = remember(again) { devices(ctx) }
            if (all == null) TextButton(onAskBluetooth) { Text(stringResource(R.string.device_allow), style = MaterialTheme.typography.bodyLarge) }
            else if (all.isEmpty()) Text(stringResource(R.string.device_none), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            else Column(Modifier.selectableGroup()) { all.forEach { (address, name) -> Choice(address == w.device, name) { onChange(rule.copy(on = w.copy(device = address, deviceName = name))) } } }
        }
        On.FILE -> TextButton(onPick) { Text(if (w.folder.isEmpty()) stringResource(R.string.folder_pick) else stringResource(R.string.folder_picked, folderName(Uri.parse(w.folder)).orEmpty()), style = MaterialTheme.typography.bodyLarge) }
        On.RECORDED, On.TEXT -> {}
    }
}

@Composable
private fun IfFields(rule: Rule, onChange: (Rule) -> Unit) {
    val ctx = LocalContext.current
    val i = rule.only
    fun set(only: app.hed.rules.If) = onChange(rule.copy(only = only))
    Option(i.charging, stringResource(R.string.if_charging), null) { set(i.copy(charging = it)) }
    Option(i.wifi, stringResource(R.string.if_wifi), null) { set(i.copy(wifi = it)) }
    Option(i.battery > 0, stringResource(R.string.if_battery_any), null) { set(i.copy(battery = if (it) 30 else 0)) }
    if (i.battery > 0) Chips(listOf(20, 30, 50, 80), { it == i.battery }, { stringResource(R.string.percent, it) }, one = stringResource(R.string.if_battery_any)) { set(i.copy(battery = it)) }
    Option(i.from != i.to, stringResource(R.string.if_hours_any), null) { set(if (it) i.copy(from = 8 * 60, to = 18 * 60) else i.copy(from = 0, to = 0)) }
    if (i.from != i.to) Row {
        Hour(i.from, stringResource(R.string.from_hour)) { if (it != i.to) set(i.copy(from = it)) }
        Hour(i.to, stringResource(R.string.to_hour)) { if (it != i.from) set(i.copy(to = it)) }
    }
    if (!rule.on.on.about) return
    Option(i.seconds > 0, stringResource(R.string.if_length_any), null) { set(i.copy(seconds = if (it) 60 else 0)) }
    if (i.seconds > 0) Chips(listOf(1, 5, 15, 60), { it * 60L == i.seconds }, { ctx.resources.duration(it * 60L) }, one = stringResource(R.string.if_length_any)) { set(i.copy(seconds = it * 60L)) }
    if (rule.on.on != On.FILE) {
        Option(i.profile.isNotEmpty(), stringResource(R.string.if_kind_any), null) { set(i.copy(profile = if (it) "meeting" else "")) }
        if (i.profile.isNotEmpty()) Chips((Library.get(ctx).store.kinds().map { it.id } + i.profile + Profile.IMPORTED).distinct(), { it == i.profile }, { ctx.resources.profileName(it) }, one = stringResource(R.string.if_kind_any)) { set(i.copy(profile = it)) }
    }
    if (rule.on.on == On.TEXT) {
        Field(i.word, stringResource(R.string.if_word_any)) { set(i.copy(word = it)) }
        Field(i.speaker, stringResource(R.string.if_speaker_any)) { set(i.copy(speaker = it)) }
    }
}

@Composable
private fun StepFields(rule: Rule, s: Step, hooks: List<Gate.Hook>, folders: List<String>, onChange: (Step) -> Unit, onAddress: () -> Unit, onWiden: (Gate.Hook) -> Unit, onPick: () -> Unit) {
    val ctx = LocalContext.current
    when (s.what) {
        Do.START, Do.PREPARE -> {
            val what = stringResource(todo(s.what))
            Chips((Library.get(ctx).store.kinds().map { it.id } + s.text).filter { it.isNotEmpty() }.distinct(), { it == s.text }, { ctx.resources.profileName(it) }, one = what) { onChange(s.copy(text = it)) }
            Chips(listOfNotNull(0, Step.EVENT.takeIf { rule.on.on == On.CALENDAR }, 30, 60, 120), { it == s.number }, { if (it == 0) stringResource(R.string.until_stop) else if (it == Step.EVENT) stringResource(R.string.until_event) else ctx.resources.duration(it * 60L) }, one = what) { onChange(s.copy(number = it)) }
        }
        Do.NAME -> {
            Field(s.text, stringResource(R.string.name)) { onChange(s.copy(text = it)) }
            val words = listOfNotNull(R.string.word_event.takeIf { rule.on.on == On.CALENDAR || rule.on.on == On.BLUETOOTH || rule.on.on == On.FILE }, R.string.word_date, R.string.word_time, R.string.word_day, R.string.word_kind)
            val names = words.associateWith { stringResource(it) }
            Chips(words, { false }, { stringResource(if (it != R.string.word_event || rule.on.on == On.CALENDAR) it else if (rule.on.on == On.FILE) R.string.word_file else R.string.word_device) }) { onChange(s.copy(text = (s.text.trimEnd() + " {${names[it]}}").trim())) }
        }
        Do.FOLDER -> {
            Field(s.text, stringResource(R.string.folder)) { onChange(s.copy(text = it)) }
            if (folders.isNotEmpty()) Chips(folders.take(8), { it == s.text }, { it }, one = stringResource(R.string.folder)) { onChange(s.copy(text = it)) }
        }
        Do.TAGS -> {
            var typed by rememberSaveable { mutableStateOf(s.text.replace("\n", ", ")) }
            // An Arabic keyboard has a comma of its own.
            Field(typed, stringResource(R.string.tags_commas)) { typed = it; onChange(s.copy(text = it.split(',', '،').map(String::trim).filter(String::isNotEmpty).joinToString("\n"))) }
        }
        Do.EXPORT -> {
            Chips(listOf("MD", "TXT", "DOCX", "PDF", "M4A", "OGG", "FLAC", "WAV"), { it == s.more }, { it }, one = stringResource(R.string.todo_export)) { onChange(s.copy(more = it)) }
            TextButton(onPick) { Text(if (s.text.isEmpty()) stringResource(R.string.folder_pick) else stringResource(R.string.folder_picked, folderName(Uri.parse(s.text)).orEmpty()), style = MaterialTheme.typography.bodyLarge) }
        }
        Do.HOOK -> {
            Column(Modifier.selectableGroup()) { hooks.forEach { h -> Choice(h.id == s.text, h.host) { if (s.number == 1 && !h.text) onWiden(h) else onChange(s.copy(text = h.id, more = h.host)) } } }
            Option(s.number == 1, stringResource(R.string.hook_text), stringResource(R.string.hook_text_about)) { on ->
                // An address that was approved a moment ago is not in the list yet.
                val h = hooks.firstOrNull { it.id == s.text } ?: Gate(ctx).hooks().firstOrNull { it.id == s.text }
                if (on && h?.text == false) onWiden(h) else onChange(s.copy(number = if (on) 1 else 0))
            }
            TextButton(onAddress) { Text(stringResource(R.string.hook_new), style = MaterialTheme.typography.bodyLarge) }
        }
        else -> {}
    }
}

/** Nothing leaves for an address before the owner saw here what will be sent there. */
@Composable
private fun AddressSheet(text: Boolean, again: Gate.Hook?, onClose: () -> Unit, onDone: (Gate.Hook) -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    var typed by remember { mutableStateOf("") } // not saved anywhere, because an address may have a secret in it
    val good = Gate.hookAddress(typed)
    val example by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val library = Library.get(ctx)
                library.store.all().firstOrNull { it.isFinished && it.readUser().isOpen && (!text || it.transcript.exists()) }?.let { d ->
                    val o = Automation.message(ctx, d, null, Exports(ctx, Making(ctx, library.store, library.copies)), text, d.readUser().edits.ops.any { it.type == Op.Type.HIDE })
                    if (o.has("text")) o.put("text", o.getString("text").let { if (it.length > 120) it.take(120) + "…" else it })
                    // Every part is there, also when this recording has no summary yet.
                    if (text && !o.has("summary")) o.put("summary", Automation.sample(ctx, true).getJSONObject("summary"))
                    o.toString(2)
                }
            }.getOrNull() ?: Automation.sample(ctx, text).toString(2)
        }
    }
    Sheet(stringResource(if (again == null) R.string.hook_new else R.string.hook_text), onClose) {
        Text(stringResource(if (text) R.string.hook_about_text else R.string.hook_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        if (again == null) Field(typed, stringResource(R.string.hook_address), ltr = true, error = if (typed.length > 8 && good == null) stringResource(R.string.hook_bad) else null) { typed = it }
        example?.let {
            Part(R.string.hook_example)
            Text(it, Modifier.fillMaxWidth().background(c.deck, Hed.buttonShape).padding(12.dp), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
        }
        if (again != null) return@Sheet Main(stringResource(R.string.hook_approve, again.host)) { onDone(Gate(ctx).approveText(again)) }
        if (good != null) Main(stringResource(R.string.hook_approve, good.host)) { Gate(ctx).approve(typed, text)?.let(onDone) }
        Gate(ctx).hooks().let { all ->
            var gone by remember { mutableStateOf(emptySet<String>()) }
            if (all.any { it.id !in gone }) Part(R.string.hook_approved)
            all.filter { it.id !in gone }.forEach { h -> TextButton({ Gate(ctx).forbid(h.id); gone = gone + h.id }) { Text(stringResource(R.string.hook_forbid, h.host), color = c.rec, style = MaterialTheme.typography.bodyLarge) } }
        }
    }
}

/** What the rule would do, without doing any of it. */
@Composable
private fun TrySheet(rule: Rule, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val r by produceState<Automation.Rehearsal?>(null, rule) { value = withContext(Dispatchers.IO) { Automation.rehearse(ctx, rule) } }
    Sheet(stringResource(R.string.rule_try), onClose) {
        Text(stringResource(R.string.try_about), Modifier.padding(vertical = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        val t = r ?: return@Sheet
        VerdictLine(t.verdict)
        if (rule.on.on == On.TIME || rule.on.on == On.CALENDAR) {
            Part(R.string.try_next)
            if (t.next.isEmpty()) Text(stringResource(R.string.try_no_events), style = MaterialTheme.typography.bodyLarge)
            t.next.forEach { d -> Text(listOf(android.text.format.DateUtils.formatDateTime(ctx, d.at, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME), d.about).filter { it.isNotEmpty() }.joinToString(", "), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge) }
        }
        t.files?.let { Text(pluralStringResource(R.plurals.try_files, it, it), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge) }
        if (!rule.on.on.about) Text(if (t.now.isEmpty()) stringResource(R.string.try_now_yes) else stringResource(R.string.try_now_no, t.now.map { stringResource(miss(it)) }.joinToString(", ")), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
        if (rule.on.on.about) {
            Part(R.string.try_on)
            if (t.on.isEmpty()) Text(stringResource(R.string.try_on_none), style = MaterialTheme.typography.bodyLarge)
            t.on.forEach { (title, misses, name) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (misses.isNotEmpty()) stringResource(R.string.try_no, misses.map { stringResource(miss(it)) }.joinToString(", ")) else if (name != null) stringResource(R.string.try_yes_name, name) else stringResource(R.string.try_yes),
                        color = if (misses.isEmpty()) c.tape else c.soft, fontWeight = if (misses.isEmpty()) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Part(R.string.part_then)
        rule.steps.sortedBy { it.what }.forEach { Text(ctx.sentence(it), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.bodyLarge) }
    }
}
