package app.hed.recorder

import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hed.audio.Profile
import app.hed.data.Library
import app.hed.audio.profileName
import app.hed.data.Recording
import app.hed.data.SmartFolder
import app.hed.data.named
import app.hed.design.Hed
import java.text.Collator
import java.time.LocalDate
import java.time.ZoneId

/** By name, the way folders and tags are ordered. */
internal fun List<SmartFolder>.byName(): List<SmartFolder> {
    val order = Collator.getInstance()
    return sortedWith { a, b -> order.compare(a.name, b.name) }
}

/** What stands for the choice of two dates, among the numbers of days. */
private const val BETWEEN = -1
private const val DAY_MS = 86_400_000L

/** The conditions of a smart folder. A page and not a window from below, so that a long form is not swiped away. */
@Composable
internal fun SmartEditor(
    draft: SmartFolder, new: Boolean, all: List<Recording>, /** The folders that were made, also the empty ones. */ made: List<String>,
    /** The names of the other smart folders. */ taken: List<String>, onChange: (SmartFolder) -> Unit, onClose: () -> Unit, onSave: (SmartFolder) -> Unit,
) {
    val res = LocalResources.current
    val c = Hed.colors
    BackHandler(onBack = onClose)
    // Only names that are in the open: one that only a locked recording has is never offered, so it is not written into a smart folder.
    val open = remember(all) { all.filter { !it.locked && it.deletedAt == 0L } }
    val tags = remember(open, draft.tags) { (open.flatMap { it.tagList } + draft.tags).distinct().sortedWith(Collator.getInstance()) }
    val folders = remember(open, made, draft.folder) { (made + open.mapNotNull { it.folder } + listOfNotNull(draft.folder)).distinct().sortedWith(Collator.getInstance()) }
    var between by rememberSaveable { mutableStateOf(draft.from != null || draft.to != null) }
    Page(stringResource(if (new) R.string.smart_new else R.string.smart_edit_title), onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Field(draft.name, stringResource(R.string.name)) { onChange(draft.copy(name = it)) }
            Field(draft.words, stringResource(R.string.smart_words)) { onChange(draft.copy(words = it)) }
            Text(stringResource(R.string.smart_words_about), color = c.soft, style = MaterialTheme.typography.bodySmall)
            if (tags.isNotEmpty()) {
                Part(R.string.smart_tags)
                Chips(tags, { it in draft.tags }, { it }) { t -> onChange(draft.copy(tags = if (t in draft.tags) draft.tags - t else draft.tags + t)) }
            }
            Part(R.string.smart_kind)
            Chips((Library.get(LocalContext.current).store.kinds().map { it.id } + draft.profiles + Profile.IMPORTED + Profile.EDITED).distinct(), { it in draft.profiles }, { res.profileName(it) }) { p ->
                onChange(draft.copy(profiles = if (p in draft.profiles) draft.profiles - p else draft.profiles + p))
            }
            if (folders.isNotEmpty()) {
                Part(R.string.smart_folder)
                Chips(folders, { it == draft.folder }, { it }) { f -> onChange(draft.copy(folder = f.takeIf { draft.folder != f })) }
            }
            Option(draft.favorite, stringResource(R.string.smart_favorite), null) { onChange(draft.copy(favorite = it)) }
            Part(R.string.smart_date)
            val choice = if (between) BETWEEN else draft.days
            Chips(
                listOf(0, 7, 30, 365, BETWEEN), { it == choice },
                { if (it == BETWEEN) stringResource(R.string.smart_between) else if (it == 0) stringResource(R.string.smart_any_time) else pluralStringResource(R.plurals.smart_days, it, it) },
                one = stringResource(R.string.smart_date),
            ) {
                between = it == BETWEEN
                // Dates are read only without a number of days, and a number of days leaves no dates behind.
                onChange(if (it == BETWEEN) draft.copy(days = 0) else draft.copy(days = it, from = null, to = null))
            }
            if (between) {
                DayButton(R.string.smart_from, draft.from) { onChange(draft.copy(from = it)) }
                DayButton(R.string.smart_to, draft.to) { onChange(draft.copy(to = it)) }
            }
            Part(R.string.smart_length)
            Minutes(draft.atLeast, R.string.smart_at_least) { onChange(draft.copy(atLeast = it)) }
            Minutes(draft.atMost, R.string.smart_at_most) { onChange(draft.copy(atMost = it)) }
            val clean = draft.copy(name = named(draft.name), words = draft.words.trim())
            val from = clean.from
            val to = clean.to
            val wrong = when {
                clean.name.isEmpty() -> R.string.smart_no_name
                clean.name in taken -> R.string.smart_taken
                !clean.asks -> R.string.smart_no_condition
                clean.atMost in 1 until clean.atLeast -> R.string.smart_bad_length
                from != null && to != null && to < from -> R.string.smart_bad_dates
                else -> null
            }
            if (wrong == null) Main(stringResource(R.string.save)) { onSave(clean) }
            else Text(stringResource(wrong), Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A length in minutes, which is kept in seconds. Empty: no limit. */
@Composable
private fun Minutes(seconds: Long, label: Int, onChange: (Long) -> Unit) = OutlinedTextField(
    if (seconds == 0L) "" else (seconds / 60).toString(), { typed -> onChange((typed.filter { it in '0'..'9' }.take(4).toLongOrNull() ?: 0) * 60) },
    Modifier.fillMaxWidth().padding(vertical = 6.dp), label = { Text(stringResource(label)) }, singleLine = true,
    textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)

/** The start of the day where the phone is, as the list writes days. */
private fun Context.chosenDay(day: Long) = DateUtils.formatDateTime(this, LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)

/** A day, which opens a calendar. The calendar counts in midnights of the zone with no shift. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayButton(text: Int, day: Long?, onPick: (Long) -> Unit) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Text(stringResource(text, day?.let(ctx::chosenDay) ?: stringResource(R.string.smart_not_set)), style = MaterialTheme.typography.titleMedium) }
    if (open) {
        val picked = rememberDatePickerState(initialSelectedDateMillis = day?.times(DAY_MS))
        DatePickerDialog(
            { open = false }, { TextButton({ open = false; picked.selectedDateMillis?.let { onPick(it.floorDiv(DAY_MS)) } }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picked, Modifier.verticalScroll(rememberScrollState())) }
    }
}
