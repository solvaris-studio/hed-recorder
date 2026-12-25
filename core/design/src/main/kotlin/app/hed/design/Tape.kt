package app.hed.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 20 values a second, one byte each. Grows as the recording does. */
class Peaks {
    var size = 0
        private set
    private var data = ByteArray(4096)

    fun add(b: ByteArray, n: Int) {
        if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
        b.copyInto(data, size, 0, n)
        size += n
    }

    fun max(from: Int, to: Int): Int {
        var m = 0
        for (i in maxOf(from, 0) until minOf(to, size)) m = maxOf(m, data[i].toInt() and 0xFF)
        return m
    }

    /** The whole recording in [columns] values. Averages, because over half a minute the loudest moment is always loud. */
    fun overview(columns: Int): IntArray = IntArray(columns) { i ->
        val from = (i.toLong() * size / columns).toInt()
        val to = minOf(maxOf(from + 1, ((i + 1L) * size / columns).toInt()), size)
        var sum = 0L
        for (k in from until to) sum += data[k].toInt() and 0xFF
        if (to > from) (sum / (to - from)).toInt() else 0
    }

    companion object {
        const val PER_SECOND = 20
    }
}

/** A stretch in which nothing was heard, in peaks. [end] is null while it lasts. */
@Immutable
data class Gap(val start: Int, val end: Int?)

private const val COLUMN = 3 // peaks in one bar: 150 ms
private const val WINDOW_SECONDS = 12f

/** How solid the bars are that were not played yet: still easy to see on the screen, and still unlike the played ones. */
internal const val UNPLAYED = 0.72f

/**
 * The live wave. Time runs left to right in every language, and the red head stays in place while the tape moves.
 * [position] is read while drawing only, so a moving tape does not recompose anything.
 */
@Composable
fun LiveTape(
    peaks: Peaks, position: () -> Float, markers: List<Int>, gaps: List<Gap>, modifier: Modifier = Modifier, time: (Int) -> String,
) {
    val c = Hed.colors
    val wave = Hed.look.wave
    val measurer = rememberTextMeasurer()
    val label = remember(c) { Hed.digits.copy(color = c.soft, fontSize = 13.sp) }
    Canvas(modifier) {
        val ruler = 26.sp.toPx().coerceAtMost(size.height / 4)
        val deck = size.height - ruler
        val head = size.width * 0.8f
        val now = position()
        val perPeak = head / (WINDOW_SECONDS * Peaks.PER_SECOND)
        fun x(peak: Float) = head - (now - peak) * perPeak
        drawRect(c.deck, size = Size(size.width, deck))
        clipRect {
            for (g in gaps) {
                val a = x(g.start.toFloat())
                val b = if (g.end == null) head else x(g.end.toFloat())
                if (b > 0) {
                    drawRect(c.mark.copy(alpha = 0.22f), Offset(a, 0f), Size(b - a, deck))
                    // The band is faint, so a solid line under it shows where the stretch is.
                    drawRect(c.mark, Offset(a, deck - 2.dp.toPx()), Size(b - a, 2.dp.toPx()))
                }
            }
            val first = ((now - WINDOW_SECONDS * Peaks.PER_SECOND) / COLUMN).toInt() - 1
            val last = minOf(now.toInt(), peaks.size) / COLUMN
            val w = perPeak * COLUMN
            for (i in maxOf(first, 0)..last) {
                val left = x(i * COLUMN.toFloat())
                if (left + w * 0.6f <= head) bar(wave, peaks.max(i * COLUMN, (i + 1) * COLUMN), left, w * 0.6f, deck, c.tape)
            }
            markers.forEach { m ->
                val at = x(m.toFloat())
                if (at >= 0) drawRect(c.mark, Offset(at, 0f), Size(2.dp.toPx(), deck))
            }
            val step = 4 * Peaks.PER_SECOND
            var t = (now / step).toInt() * step
            while (t >= 0 && x(t.toFloat()) > -40.dp.toPx()) {
                val text = measurer.measure(time(t / Peaks.PER_SECOND), label)
                drawText(text, topLeft = Offset(x(t.toFloat()) - text.size.width / 2f, deck + 4.dp.toPx()))
                t -= step
            }
        }
        drawRect(c.rec, Offset(head, 0f), Size(3.dp.toPx(), deck))
    }
}

/**
 * The wave of a finished recording. The head stays in the middle and the tape is dragged under it.
 * [position] is in peaks and is read while drawing only. [onDrag] gets the distance dragged, in peaks.
 * [markers] and [removed] are in order, and only those in sight are looked at, so a long recording costs no more than a short one.
 */
@Composable
fun PlayTape(
    peaks: Peaks, position: () -> Float, markers: List<Pair<Int, String?>>, loopStart: Int?, loopEnd: Int?, modifier: Modifier = Modifier, removed: List<IntRange> = emptyList(),
    onDrag: (Float) -> Unit, onDragEnd: () -> Unit, time: (Int) -> String,
) {
    val c = Hed.colors
    val wave = Hed.look.wave
    val measurer = rememberTextMeasurer()
    val label = remember(c) { Hed.digits.copy(color = c.soft, fontSize = 13.sp) }
    val note = remember(c) { Hed.digits.copy(color = c.mark, fontSize = 13.sp, fontWeight = FontWeight.Bold, textDirection = TextDirection.Content) }
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val window = WINDOW_SECONDS * Peaks.PER_SECOND
    Canvas(
        modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = { end() }, onDragCancel = { end() }) { change, dx ->
                change.consume()
                drag(-dx / size.width * window)
            }
        },
    ) {
        val ruler = 26.sp.toPx().coerceAtMost(size.height / 4)
        val deck = size.height - ruler
        val head = size.width / 2
        val now = position()
        val perPeak = size.width / window
        fun x(peak: Float) = head + (peak - now) * perPeak
        drawRect(c.deck, size = Size(size.width, deck))
        clipRect {
            if (loopStart != null) {
                val a = x(loopStart.toFloat())
                val b = if (loopEnd == null) maxOf(head, a) else x(loopEnd.toFloat())
                drawRect(c.tape.copy(alpha = 0.16f), Offset(a, 0f), Size(b - a, deck))
            }
            val first = maxOf(((now - window / 2) / COLUMN).toInt() - 1, 0)
            val last = minOf(((now + window / 2) / COLUMN).toInt() + 1, (peaks.size - 1) / COLUMN)
            val w = perPeak * COLUMN
            var cut = removed.binarySearchBy(first * COLUMN) { it.last }.let { if (it < 0) -it - 1 else it }
            for (i in first..last) {
                val left = x(i * COLUMN.toFloat())
                val middle = i * COLUMN + COLUMN / 2
                while (cut < removed.size && removed[cut].last < middle) cut++
                if (cut < removed.size && middle in removed[cut]) bar(wave, 0, left, w * 0.6f, deck, c.soft.copy(alpha = 0.45f))
                else bar(wave, peaks.max(i * COLUMN, (i + 1) * COLUMN), left, w * 0.6f, deck, if (left < head) c.tape else c.tape.copy(alpha = UNPLAYED))
            }
            // The text of a marker is still in sight after its line has left.
            var m = markers.binarySearchBy((now - (head + 160.dp.toPx()) / perPeak).toInt()) { it.first }.let { if (it < 0) -it - 1 else it }
            while (m < markers.size) {
                val (at, text) = markers[m++]
                val left = x(at.toFloat())
                if (left > size.width) break
                drawRect(c.mark, Offset(left, 0f), Size(2.dp.toPx(), deck))
                if (text != null) drawText(measurer, text, Offset(left + 8.dp.toPx(), 6.dp.toPx()), note, TextOverflow.Ellipsis, maxLines = 1, size = Size(150.dp.toPx(), 24.sp.toPx()))
            }
            val step = 4 * Peaks.PER_SECOND
            var t = maxOf(((now - window / 2) / step).toInt() * step, 0)
            while (t <= peaks.size && x(t.toFloat()) < size.width + 40.dp.toPx()) {
                val text = measurer.measure(time(t / Peaks.PER_SECOND), label)
                drawText(text, topLeft = Offset(x(t.toFloat()) - text.size.width / 2f, deck + 4.dp.toPx()))
                t += step
            }
        }
        drawRect(c.rec, Offset(head - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), deck))
    }
}

private const val STEPS = 2000

/**
 * The whole recording in one line. A touch anywhere goes there. A finger that drags and moves away from the line, up or down, goes slower,
 * because in an hour every step of it is many seconds. [onDrag] gets the place and the [pace] of the finger.
 */
@Composable
fun SeekStrip(
    columns: IntArray, height: Dp, position: () -> Float, markers: List<Float>, modifier: Modifier = Modifier,
    removed: List<ClosedFloatingPointRange<Float>> = emptyList(), chosen: ClosedFloatingPointRange<Float>? = null,
    onDrag: (Float, Float) -> Unit, onDragEnd: () -> Unit, onSeek: (Float) -> Unit,
) {
    val c = Hed.colors
    val wave = Hed.look.wave
    val seek by rememberUpdatedState(onSeek)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val place by rememberUpdatedState(position)
    // In a long recording most frames change nothing here, and then nothing is drawn.
    val step by remember { derivedStateOf { (place() * STEPS).toInt() } }
    val cut = remember(columns, removed) { BooleanArray(columns.size) { i -> removed.any { (i + 0.5f) / columns.size in it } } }
    Canvas(
        modifier.fillMaxWidth().height(height)
            .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                // The head is under the finger until the first slow step. From then on it only follows the finger's steps.
                var slow = false
                detectHorizontalDragGestures({ slow = false; drag((it.x / size.width).coerceIn(0f, 1f), 1f) }, { end() }, { end() }) { change, dx ->
                    change.consume()
                    val pace = pace(maxOf(-change.position.y, change.position.y - size.height, 0f) / density)
                    slow = slow || pace < 1f
                    drag((if (slow) place() + dx / size.width * pace else change.position.x / size.width).coerceIn(0f, 1f), pace)
                }
            },
    ) {
        if (columns.isEmpty()) return@Canvas
        val w = size.width / columns.size
        val now = step * size.width / STEPS
        val soft = c.tape.copy(alpha = UNPLAYED)
        if (chosen != null) drawRect(c.tape.copy(alpha = 0.16f), Offset(chosen.start * size.width, 0f), Size((chosen.endInclusive - chosen.start) * size.width, size.height))
        columns.forEachIndexed { i, v ->
            if (cut[i]) bar(wave, 0, i * w, w * 0.6f, size.height, c.soft.copy(alpha = 0.45f))
            else bar(wave, v, i * w, w * 0.6f, size.height, if (i * w < now) c.tape else soft)
        }
        markers.forEach { drawRect(c.mark, Offset(it * size.width, 0f), Size(2.dp.toPx(), size.height)) }
        drawRect(c.rec, Offset((now - 1.5.dp.toPx()).coerceIn(0f, size.width - 3.dp.toPx()), 0f), Size(3.dp.toPx(), size.height))
    }
}

/** A finished strip, or the overview of a running one. */
@Composable
fun Strip(columns: IntArray, height: Dp, modifier: Modifier = Modifier, color: Color = Hed.colors.tape, markers: List<Float> = emptyList()) {
    val mark = Hed.colors.mark
    val wave = Hed.look.wave
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (columns.isEmpty()) return@Canvas
        val w = size.width / columns.size
        columns.forEachIndexed { i, v -> bar(wave, v, i * w, w * 0.6f, size.height, color) }
        markers.forEach { drawRect(mark, Offset(it * size.width, 0f), Size(2.dp.toPx(), size.height)) }
    }
}

private fun DrawScope.bar(wave: Wave, value: Int, left: Float, width: Float, height: Float, color: Color) {
    val h = maxOf(value / 255f * height * 0.86f, 3.dp.toPx())
    val top = (height - h) / 2
    when (wave) {
        Wave.BARS -> drawRoundRect(color, Offset(left, top), Size(width, h), CornerRadius(width / 2))
        Wave.BLOCKS -> drawRect(color, Offset(left, top), Size(width * 1.6f, h)) // no gap between them
        Wave.LINES -> drawRect(color, Offset(left + width / 2, top), Size(minOf(width, 1.5.dp.toPx()), h))
    }
}
