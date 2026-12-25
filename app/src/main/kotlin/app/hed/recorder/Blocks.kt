package app.hed.recorder

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hed.design.Hed
import app.hed.design.R as D

/** The title of the row that a search leads to. The row comes into view, is lit for a moment, and clears it. */
val LocalSought = staticCompositionLocalOf { mutableStateOf<String?>(null) }

/** On what belongs to the row above it, so that no line comes between them. */
private const val JOINED = "joined"

/** One card of a page: rows that belong together, under a small heading. Everything directly inside is a row, and between two of them there is a line. */
@Composable
fun Block(title: String? = null, rows: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = if (title == null) 12.dp else 20.dp)) {
    if (title != null) Text(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics { heading() }, color = Hed.colors.soft, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    val line = Hed.colors.soft.copy(alpha = 0.22f)
    var lines by remember { mutableStateOf(emptyList<Int>()) }
    Layout(
        rows,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Hed.colors.deck).drawWithContent {
            drawContent()
            val side = 16.dp.toPx()
            for (y in lines) drawRect(line, Offset(side, y.toFloat()), Size(size.width - 2 * side, 1.dp.toPx()))
        },
    ) { all, within ->
        val placed = all.map { (it.layoutId == JOINED) to it.measure(within.copy(minHeight = 0)) }
        val between = ArrayList<Int>()
        var y = 0
        for ((joined, p) in placed) {
            if (y > 0 && p.height > 0 && !joined) between += y
            y += p.height
        }
        lines = between
        layout(within.maxWidth, y) {
            var top = 0
            for ((_, p) in placed) {
                p.placeRelative(0, top)
                top += p.height
            }
        }
    }
}

/**
 * A row of a [Block]. With [onClick] it leads to a page or a window, and has an arrow. [value]: what is chosen now.
 * [acts]: it does something right here, so its name has the color [tint] and there is no arrow.
 */
@Composable
fun Cell(
    title: String, about: String? = null, value: String? = null, icon: Int? = null, acts: Boolean = false, tint: Color = Hed.colors.tape, end: (@Composable () -> Unit)? = null,
    /** For a row that opens something right under itself: whether that is open now. */ opened: Boolean? = null, onClick: (() -> Unit)? = null,
) = Body(
    if (onClick == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.clickable(role = Role.Button, onClick = onClick)
        .semantics { if (opened == true) collapse { onClick(); true } else if (opened == false) expand { onClick(); true } },
    title, about, value, icon, tint, if (acts) tint else Hed.colors.ink, end ?: if (onClick == null || acts) null else ({ Icon(painterResource(D.drawable.ic_go), null, tint = Hed.colors.soft) }),
)

/** A row of a [Block] that is on or off. */
@Composable
fun Flip(title: String, about: String?, on: Boolean, icon: Int? = null, onChange: (Boolean) -> Unit) =
    Body(Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange), title, about, null, icon, Hed.colors.tape, Hed.colors.ink) { Switch(on, null) }

@Composable
private fun Body(modifier: Modifier, title: String, about: String?, value: String?, icon: Int?, tint: Color, ink: Color, end: (@Composable () -> Unit)?) {
    val c = Hed.colors
    val light = light(title)
    Row(
        Modifier.fillMaxWidth().bringIntoViewRequester(light.bring).drawBehind { if (light.alpha.value > 0) drawRect(c.tape, alpha = light.alpha.value) }.then(modifier).defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), null, tint = tint)
        Column(Modifier.weight(1f)) {
            // The value is on the other side, and under the name when there is no room for both.
            if (value == null) Text(title, color = ink, style = MaterialTheme.typography.bodyLarge)
            else FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.padding(end = 12.dp), color = ink, style = MaterialTheme.typography.bodyLarge)
                Text(value, color = c.soft, style = MaterialTheme.typography.bodyMedium)
            }
            if (about != null) Text(about, color = c.soft, style = MaterialTheme.typography.bodySmall)
        }
        end?.invoke()
    }
}

private class Light(val bring: BringIntoViewRequester = BringIntoViewRequester(), val alpha: Animatable<Float, *> = Animatable(0f))

@Composable
private fun light(title: String): Light {
    val light = remember { Light() }
    val sought = LocalSought.current
    val around = with(LocalDensity.current) { 120.dp.toPx() }
    LaunchedEffect(Unit) {
        if (sought.value != title) return@LaunchedEffect
        sought.value = null
        withFrameNanos { } // it has a place on the page only after the page was drawn
        light.alpha.snapTo(0.3f)
        light.bring.bringIntoView(Rect(0f, -around, 1f, 2 * around))
        light.alpha.animateTo(0f, tween(1800, 600))
    }
    return light
}

/**
 * A row of a [Block] with one choice out of a few. A tap opens all of them, with [about] above and with what each one [means].
 * [hint]: a line under the name in the row itself. [value]: what the row shows, when it is not the name of the choice. [sample] is drawn under each choice.
 */
@Composable
fun <T> Pick(
    title: String, options: List<Pair<T, String>>, now: T, about: String? = null, hint: String? = null, value: String? = null,
    means: (@Composable (T) -> String?)? = null, sample: (@Composable (T) -> Unit)? = null, onPick: (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    fun choose(o: T) {
        open = false
        onPick(o)
    }
    Cell(title, hint, value ?: options.firstOrNull { it.first == now }?.second) { open = true }
    if (open) Sheet(title, { open = false }) {
        if (about != null) Text(about, Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.selectableGroup()) {
            for ((o, name) in options) {
                Choice(o == now, name, means?.invoke(o)) { choose(o) }
                if (sample != null) Box(Modifier.fillMaxWidth().clickable(null, null) { choose(o) }.clearAndSetSemantics { }) { sample(o) }
            }
        }
    }
}

/** Which of several buttons that look alike: what it does, then to what, kept in its own direction. */
internal fun named(action: String, what: String) = "$action, \u2068$what\u2069"

/** A long explanation of the row above it, closed until it is asked for. [apart]: it is about the whole card, so a line comes before it. */
@Composable
fun Why(text: String, title: String = stringResource(R.string.what_means), apart: Boolean = false) {
    val c = Hed.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Column(
        (if (apart) Modifier else Modifier.layoutId(JOINED)).fillMaxWidth().clickable(role = Role.Button) { open = !open }
            .semantics { if (open) collapse { open = false; true } else expand { open = true; true } }.padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(D.drawable.ic_info), null, Modifier.size(20.dp), tint = c.soft)
            Text(title, Modifier.weight(1f), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            Icon(painterResource(if (open) D.drawable.ic_up else D.drawable.ic_down), null, Modifier.size(20.dp), tint = c.soft)
        }
        if (open) Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Words in a card or under one, which nobody has to tap. [live]: it is read aloud when it changes. */
@Composable
fun Note(text: String, color: Color = Hed.colors.soft, live: Boolean = false) =
    Text(text, Modifier.semantics { if (live) liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 12.dp), color = color, style = MaterialTheme.typography.bodyMedium)
