package app.hed.recorder

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.design.Hed
import app.hed.design.Stop
import app.hed.design.around
import app.hed.design.colons
import app.hed.design.typedTime
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import app.hed.design.R as D

/** Where the head is, in milliseconds. While a finger drags, the finger decides. */
class Head(private val id: String, private val playback: Playback, private val lengthMs: Long) {
    val ms = mutableFloatStateOf(playback.positionMs.toFloat())
    private var dragging = false
    /** Where the listening was when the finger came down. */
    private var began = 0f
    /** A finger is moving through the recording. */
    var held by mutableStateOf(false)
        private set
    /** How fast the finger on the strip goes, or null when it is not there. */
    var pace by mutableStateOf<Float?>(null)
        private set
    /** Quiet again from here on, after a few seconds of a voice. Whoever goes elsewhere meanwhile is not stopped there. */
    var hush by mutableStateOf<Int?>(null)

    fun follow() {
        if (!dragging) ms.floatValue = playback.positionMs.toFloat().coerceIn(0f, lengthMs.toFloat())
    }

    fun drag(byMs: Float) {
        if (!held) began = ms.floatValue
        dragging = true
        held = true
        ms.floatValue = (ms.floatValue + byMs).coerceIn(0f, lengthMs.toFloat())
    }

    fun slide(toMs: Float, pace: Float) {
        drag(toMs - ms.floatValue)
        this.pace = pace
    }

    /** The finger stays where it is, and what is there is heard already. */
    fun rest() {
        if (!dragging) return
        playback.seek(ms.floatValue.toLong())
        dragging = false
    }

    fun drop() {
        rest()
        hush = null
        Tuning.jumped(began.toLong(), ms.floatValue.toLong())
        held = false
        pace = null
    }

    fun step(byMs: Long) = put(Tuning.step(id, ms.floatValue.toLong(), byMs))

    /** To another place, with a way back. */
    fun go(toMs: Long) {
        val from = ms.floatValue.toLong()
        put(toMs)
        Tuning.jumped(from, ms.floatValue.toLong())
    }

    fun put(toMs: Long) {
        ms.floatValue = toMs.toFloat().coerceIn(0f, lengthMs.toFloat())
        playback.seek(ms.floatValue.toLong())
        dragging = false
        hush = null
    }
}

/** The time under a finger that drags along the strip, and how fine its steps are. The strip itself speaks for who does not see it. */
@Composable
fun Aim(head: Head, long: Boolean, modifier: Modifier) {
    val pace = head.pace ?: return
    val c = Hed.colors
    val second by remember(head) { derivedStateOf { (head.ms.floatValue / 1000).toLong() } }
    Column(modifier.padding(8.dp).background(c.ink, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 6.dp).clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(clock(second), color = c.background, style = Hed.digits.merge(MaterialTheme.typography.titleLarge))
        if (long) Text(if (pace == 1f) stringResource(R.string.strip_hint) else stringResource(R.string.strip_finer, (1 / pace).roundToInt()), color = c.background, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    }
}

/** The running time. A tap opens the window that goes to another one. */
@Composable
fun Clock(text: String, onOpen: () -> Unit) {
    val label = stringResource(R.string.go_to)
    Box(
        Modifier.clip(Hed.buttonShape).clickable(role = Role.Button, onClick = onOpen).semantics(mergeDescendants = true) { contentDescription = "$text, $label" }.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, Modifier.background(Hed.colors.deck, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp).clearAndSetSemantics { },
            color = Hed.colors.ink, style = Hed.digits.merge(MaterialTheme.typography.titleMedium), maxLines = 1, softWrap = false,
        )
    }
}

/** One field for the whole time. The colons come by themselves, because many number keyboards have none. */
@Composable
fun TimeSheet(lengthMs: Long, onClose: () -> Unit, onGo: (Long) -> Unit) = Sheet(stringResource(R.string.go_to), onClose) {
    val field = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ms = typedTime(field.text)
    val far = ms != null && ms > lengthMs
    val whole = clock(lengthMs / 1000)
    fun go() {
        if (ms == null || far) return
        onClose()
        onGo(ms)
    }
    OutlinedTextField(
        field, Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp).focusRequester(focus), label = { Text(stringResource(R.string.go_to_label)) },
        supportingText = { Text(stringResource(if (far) R.string.go_to_far else R.string.go_to_hint, whole), Modifier.semantics { if (far) liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall) }, isError = far,
        textStyle = Hed.digits.merge(MaterialTheme.typography.headlineMedium).copy(textDirection = TextDirection.Ltr),
        inputTransformation = InputTransformation { if (asCharSequence().any { !it.isDigit() && it !in ":. " }) revertAllChanges() }.maxLength(8),
        outputTransformation = OutputTransformation { if (asCharSequence().all(Char::isDigit)) colons(length).forEach { replace(it, it, ":") } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), onKeyboardAction = { go() }, lineLimits = TextFieldLineLimits.SingleLine,
    )
    Button(
        ::go, Modifier.fillMaxWidth().padding(vertical = 8.dp).defaultMinSize(minHeight = 56.dp), enabled = ms != null && !far, shape = Hed.buttonShape, colors = ButtonDefaults.buttonColors(Hed.colors.tape, Hed.colors.background),
    ) { Text(if (ms == null || far) stringResource(R.string.go_to) else stringResource(R.string.go_to_at, clock(ms / 1000)), style = MaterialTheme.typography.labelLarge) }
}

/** After a long jump, for a while: one tap goes back to where the listening was. */
@Composable
fun WayBack(head: Head) {
    val trail = Tuning.trail.collectAsStateWithLifecycle().value ?: return
    LaunchedEffect(trail) {
        delay(trail.until - SystemClock.elapsedRealtime())
        Tuning.trail.compareAndSet(trail, null)
    }
    if (trail.until <= SystemClock.elapsedRealtime()) return
    AssistChip(
        { Tuning.trail.value = null; head.put(trail.ms) },
        { Text(stringResource(R.string.way_back, clock(trail.ms / 1000)), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 15.sp)) },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, leadingIcon = { Icon(painterResource(D.drawable.ic_restore), null, Modifier.size(18.dp), tint = Hed.colors.tape) },
    )
}

/** To the next marker or chapter and to the one before, with the name of the present one between them. */
@Composable
fun Hops(stops: List<Stop>, head: Head, speed: Float) {
    val around by remember(stops, head, speed) { derivedStateOf { stops.around(head.ms.floatValue.toLong(), graceMs(speed)) } }
    val marker = stringResource(R.string.marker)
    val (previous, here, next) = around
    @Composable
    fun name(way: Int, s: Stop) = stringResource(way, s.name ?: marker, clock(s.ms / 1000))
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ head.go(previous?.ms ?: 0) }) { Icon(painterResource(D.drawable.ic_previous), if (previous == null) stringResource(R.string.stop_first) else name(R.string.stop_previous, previous)) }
        Text(
            here?.let { it.name ?: marker }.orEmpty(), Modifier.weight(1f).padding(horizontal = 8.dp), color = Hed.colors.soft, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium.along(here?.name ?: marker),
        )
        IconButton({ next?.let { head.go(it.ms) } }, enabled = next != null) { Icon(painterResource(D.drawable.ic_next), if (next == null) stringResource(R.string.stop_last) else name(R.string.stop_next, next)) }
    }
}
