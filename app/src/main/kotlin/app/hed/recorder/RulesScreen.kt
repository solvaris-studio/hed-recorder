package app.hed.recorder

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.audio.profileName
import app.hed.data.Recording
import app.hed.design.Hed
import app.hed.rules.Do
import app.hed.rules.Entry
import app.hed.rules.If
import app.hed.rules.Miss
import app.hed.rules.On
import app.hed.rules.Reason
import app.hed.rules.Rule
import app.hed.rules.Runs
import app.hed.rules.State
import app.hed.rules.Step
import app.hed.rules.Verdict
import app.hed.rules.When
import app.hed.rules.verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Date
import java.util.UUID
import app.hed.design.R as D

// A rule in words

fun Context.hour(minute: Int): String = android.text.format.DateFormat.getTimeFormat(this).format(Date(LocalTime.of(minute / 60 % 24, minute % 60).atDate(LocalDate.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))

/** The week begins on Sunday. */
val WEEK = listOf(7, 1, 2, 3, 4, 5, 6)
fun Context.dayShort(day: Int): String = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, resources.configuration.locales[0]).removePrefix("יום ")

fun Context.sentence(w: When): String = when (w.on) {
    On.TIME -> if (w.days.size == 7) getString(R.string.on_time_daily, hour(w.minute)) else getString(R.string.on_time, WEEK.filter { it in w.days }.joinToString(", ") { dayShort(it) }, hour(w.minute))
    On.CALENDAR -> if (w.event.isBlank()) getString(R.string.on_calendar) else getString(R.string.on_calendar_word, w.event)
    On.BLUETOOTH -> getString(if (w.leaving) R.string.on_bluetooth_left else R.string.on_bluetooth, w.deviceName.ifEmpty { getString(R.string.a_device) })
    On.RECORDED -> getString(R.string.on_recorded)
    On.TEXT -> getString(R.string.on_text)
    On.FILE -> getString(R.string.on_file, w.folder.takeIf { it.isNotEmpty() }?.let { folderName(Uri.parse(it)) } ?: getString(R.string.a_folder))
}

fun Context.conditions(i: If): List<String> = listOfNotNull(
    getString(R.string.if_charging).takeIf { i.charging }, getString(R.string.if_battery, i.battery).takeIf { i.battery > 0 }, getString(R.string.if_wifi).takeIf { i.wifi },
    getString(R.string.if_hours, hour(i.from), hour(i.to)).takeIf { i.from != i.to }, getString(R.string.if_length, resources.duration(i.seconds)).takeIf { i.seconds > 0 },
    getString(R.string.if_kind, resources.profileName(i.profile)).takeIf { i.profile.isNotEmpty() }, getString(R.string.if_word, i.word).takeIf { i.word.isNotBlank() }, getString(R.string.if_speaker, i.speaker).takeIf { i.speaker.isNotBlank() },
)

fun Context.sentence(s: Step): String = when (s.what) {
    Do.START -> when (s.number) {
        0 -> getString(R.string.do_start)
        Step.EVENT -> getString(R.string.do_start_event)
        else -> getString(R.string.do_start_for, resources.duration(s.number * 60L))
    }
    Do.STOP -> getString(R.string.do_stop)
    Do.PREPARE -> getString(R.string.do_prepare)
    Do.NAME -> getString(R.string.do_name, s.text)
    Do.FOLDER -> getString(R.string.do_folder, s.text)
    Do.TAGS -> getString(R.string.do_tags, s.text.replace("\n", ", "))
    Do.LEVEL -> getString(R.string.do_level)
    Do.TRANSCRIBE -> getString(R.string.do_transcribe)
    Do.SUMMARIZE -> getString(R.string.do_summarize)
    Do.EXPORT -> getString(R.string.do_export, s.more, s.text.takeIf { it.isNotEmpty() }?.let { folderName(Uri.parse(it)) } ?: getString(R.string.a_folder))
    Do.BACKUP -> getString(R.string.do_backup)
    Do.HOOK -> getString(if (s.number == 1) R.string.do_hook_text else R.string.do_hook, s.more)
    Do.SHARE -> getString(R.string.do_share)
}

fun nameOf(ctx: Context, r: Rule): String = r.name.ifBlank { ctx.sentence(r.on) }

fun reason(r: Reason): Int = when (r) {
    Reason.NOTHING -> R.string.why_nothing
    Reason.NO_DAYS -> R.string.why_days
    Reason.NO_DEVICE -> R.string.why_device
    Reason.NO_FOLDER -> R.string.why_folder
    Reason.SAME_FOLDER -> R.string.why_same_folder
    Reason.NO_CALENDAR -> R.string.why_calendar
    Reason.NO_BLUETOOTH -> R.string.why_bluetooth
    Reason.NO_MICROPHONE -> R.string.why_microphone
    Reason.NO_NOTIFICATIONS -> R.string.why_notifications
    Reason.NO_SPEECH -> R.string.why_speech
    Reason.NO_HOME -> R.string.why_home
    Reason.NO_BACKUP -> R.string.why_backup
    Reason.NO_ADDRESS -> R.string.why_address
    Reason.NO_TEXT_ADDRESS -> R.string.why_text_address
    Reason.NOT_STANDING -> R.string.why_not_standing
    Reason.SHARING -> R.string.why_sharing
    Reason.STANDING -> R.string.why_standing
    Reason.LATE -> R.string.why_late
    Reason.QUARTER -> R.string.why_quarter
}

fun miss(m: Miss): Int = when (m) {
    Miss.CHARGING -> R.string.miss_charging
    Miss.BATTERY -> R.string.miss_battery
    Miss.WIFI -> R.string.miss_wifi
    Miss.HOURS -> R.string.miss_hours
    Miss.LENGTH -> R.string.miss_length
    Miss.PROFILE -> R.string.miss_kind
    Miss.WORD -> R.string.miss_word
    Miss.SPEAKER -> R.string.miss_speaker
}

/** The word that the journal keeps, as a text to show. */
private fun went(why: String?): Int? = when (why) {
    null -> null
    "BUSY" -> R.string.went_busy
    "IDLE" -> R.string.went_idle
    "SILENCED" -> R.string.went_silenced
    "NO_ANSWER", "NOT_ALLOWED" -> R.string.went_not_allowed
    "NO_SPACE", "DISK_FULL" -> R.string.job_no_space
    "HAS_NAME" -> R.string.went_has_name
    "HAS_FOLDER" -> R.string.went_has_folder
    "NOTHING" -> R.string.went_nothing
    "NO_TEXT" -> R.string.went_no_text
    "AWAY" -> R.string.went_away
    "NEARBY" -> R.string.place_nearby
    "CHANGED" -> R.string.home_changed
    "STRANGER" -> R.string.home_stranger
    "HOME_BUSY" -> R.string.home_busy
    "HOME_FULL" -> R.string.home_full
    "HOME_FAILED" -> R.string.home_failed
    "REFUSED" -> R.string.went_refused
    "HERE" -> R.string.went_here
    "UNREADABLE" -> R.string.went_unreadable
    "GONE" -> R.string.went_gone
    "LOCKED" -> R.string.went_locked
    "OFFLOADED" -> R.string.went_offloaded
    "QUEUED" -> R.string.went_queued
    else -> Reason.entries.firstOrNull { it.name == why }?.let(::reason) ?: R.string.went_failed
}

/** Whether it runs by itself, and why. The same words everywhere. */
@Composable
fun VerdictLine(v: Verdict, modifier: Modifier = Modifier) {
    val c = Hed.colors
    val (icon, text, color) = when (v.runs) {
        Runs.ALONE -> Triple(D.drawable.ic_check, R.string.runs_alone, c.tape)
        Runs.TAP -> Triple(D.drawable.ic_tap, R.string.runs_tap, c.ink)
        Runs.NOT -> Triple(D.drawable.ic_warn, R.string.runs_not, c.rec)
    }
    Row(modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), null, Modifier.padding(top = 1.dp).size(20.dp), tint = color)
        Column {
            Text(stringResource(text), color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            v.why.take(if (v.runs == Runs.NOT) 1 else 2).forEach { Text(stringResource(reason(it)), color = c.soft, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
internal fun Page(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().background(Hed.colors.background).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(painterResource(D.drawable.ic_back), stringResource(R.string.back)) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                actions()
            }
            content()
        }
    }

/** A new rule of one of the kinds that people start with. */
private fun starters(ctx: Context): List<Rule> {
    fun rule(on: When, vararg s: Step) = Rule(UUID.randomUUID().toString().take(8), "", on, If(), s.toList())
    return listOf(
        rule(When(On.RECORDED), Step(Do.TRANSCRIBE)), rule(When(On.CALENDAR), Step(Do.START, "meeting", number = Step.EVENT), Step(Do.NAME, "{${ctx.getString(R.string.word_event)}}")),
        rule(When(On.TIME, days = setOf(7)), Step(Do.START, "meeting", number = 60)),
    )
}

@Composable
fun RulesScreen(all: List<Recording>, hidden: Set<String>, onOpen: (Recording) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changed by Automation.changed.collectAsStateWithLifecycle()
    var log by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    editing?.let { json ->
        BackHandler { editing = null }
        return RuleEditor(Rule.parse(JSONObject(json))!!, { editing = null }) { editing = it.toJson().toString() }
    }
    if (log) {
        BackHandler { log = false }
        return JournalScreen(changed, all, hidden, onOpen) { log = false }
    }
    BackHandler(onBack = onBack)
    val c = Hed.colors
    class Seen(val rules: List<Pair<Rule, Verdict>>, val standing: Boolean)
    val seen by produceState<Seen?>(null, changed) {
        value = withContext(Dispatchers.IO) {
            val rules = Automation.rules(ctx)
            val phone = Automation.phone(ctx)
            Seen(rules.all().map { it to it.verdict(phone) }, rules.standing)
        }
    }
    fun run(what: () -> Unit) { scope.launch { ctx.kept { withContext(Dispatchers.IO) { what() } } } }
    Page(stringResource(R.string.rules), onBack, { TextButton({ log = true }) { Text(stringResource(R.string.rules_log), style = MaterialTheme.typography.bodyLarge) } }) {
        val s = seen ?: return@Page
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            if (s.rules.isEmpty()) item { Text(stringResource(R.string.rules_about), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge) }
            items(s.rules, { it.first.id }) { (r, v) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(c.deck, Hed.buttonShape).clickable(onClickLabel = stringResource(R.string.rule_edit), role = Role.Button) { editing = r.toJson().toString() }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(nameOf(ctx, r), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        val name = nameOf(ctx, r)
                        Switch(r.active, { on -> run { Automation.save(ctx, r.copy(active = on)) } }, Modifier.semantics { contentDescription = name })
                    }
                    if (r.name.isNotBlank()) Text(ctx.sentence(r.on), style = MaterialTheme.typography.bodyMedium)
                    ctx.conditions(r.only).takeIf { it.isNotEmpty() }?.let { Text(stringResource(R.string.rule_if, it.joinToString(", ")), color = c.soft, style = MaterialTheme.typography.bodyMedium) }
                    Text(stringResource(R.string.rule_then, r.steps.sortedBy { it.what }.joinToString(", ") { ctx.sentence(it) }), style = MaterialTheme.typography.bodyMedium)
                    if (r.active) VerdictLine(v) else Text(stringResource(R.string.runs_off), color = c.soft, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (s.rules.any { it.first.step(Do.START) != null }) item {
                Option(s.standing, stringResource(R.string.standing_option), stringResource(R.string.standing_about)) { on -> run { Automation.wait(ctx, on) } }
            }
            item {
                Main(stringResource(R.string.rule_new)) { editing = Rule(UUID.randomUUID().toString().take(8), "", When(), If(), emptyList()).toJson().toString() }
            }
            if (s.rules.isEmpty()) {
                item { Part(R.string.rules_examples) }
                items(starters(ctx)) { r ->
                    TextButton({ editing = r.toJson().toString() }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp)) {
                        Text(ctx.sentence(r.on) + ": " + r.steps.first().let { ctx.sentence(it) }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/** What happened, with a way back where there is one. */
@Composable
private fun JournalScreen(changed: Int, all: List<Recording>, hidden: Set<String>, onOpen: (Recording) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val scope = rememberCoroutineScope()
    val entries by produceState<List<Entry>?>(null, changed) { value = withContext(Dispatchers.IO) { Automation.rules(ctx).journal() } }
    Page(stringResource(R.string.rules_log), onBack) {
        val list = entries ?: return@Page
        if (list.isEmpty()) Text(stringResource(R.string.log_empty), Modifier.padding(20.dp), color = c.soft, style = MaterialTheme.typography.bodyLarge)
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            list.groupBy { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }.forEach { (day, of) ->
                item { Text(dayName(day), Modifier.padding(top = 16.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
                items(of, { it.id }) { e ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val time = DateUtils.formatDateTime(ctx, e.at, DateUtils.FORMAT_SHOW_TIME)
                        // What happened is read as one thing, and the buttons under it stay apart.
                        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("$time  ${e.name}", style = MaterialTheme.typography.bodyLarge)
                            // A new file is told by its name.
                            if (e.about.isNotEmpty()) Text(if (e.on == On.FILE && e.recording in hidden) stringResource(R.string.locked_one) else e.about, color = c.soft, style = MaterialTheme.typography.bodyMedium)
                            if (e.late) Text(stringResource(R.string.log_late), color = c.rec, style = MaterialTheme.typography.bodyMedium)
                            if (e.misses.isNotEmpty()) Text(stringResource(R.string.log_skipped, e.misses.map { stringResource(miss(it)) }.joinToString(", ")), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                            e.went.forEach { w ->
                                val state = stringResource(
                                    when (w.state) {
                                        State.WAITING -> R.string.state_waiting
                                        State.DONE -> if (w.tapped) R.string.state_tapped else R.string.state_done
                                        State.ASKED -> R.string.state_asked
                                        State.SKIPPED -> R.string.state_skipped
                                        State.FAILED -> R.string.state_failed
                                        State.UNDONE -> R.string.state_undone
                                    },
                                )
                                val why = went(w.why)?.let { stringResource(it) }
                                Text(stringResource(R.string.log_step, ctx.sentence(w.step), state) + if (why == null) "" else "\n$why", color = if (w.state == State.FAILED || w.why == "SILENCED") c.rec else c.ink, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        val r = all.find { it.id == e.recording }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (r != null) TextButton({ onOpen(r) }, contentPadding = PaddingValues(0.dp)) { val name = ctx.titleOf(r); Text(name, style = MaterialTheme.typography.bodyMedium.named(name)) }
                            val undo = named(stringResource(R.string.undo), "${e.name}, $time")
                            if (r != null && Automation.canUndo(e)) TextButton({ scope.launch { ctx.kept { Automation.undo(ctx.applicationContext, e) } } }, Modifier.semantics { contentDescription = undo }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.undo), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
    }
}
