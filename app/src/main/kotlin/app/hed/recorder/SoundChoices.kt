package app.hed.recorder

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.hed.audio.AudioSpec
import app.hed.audio.Choices
import app.hed.audio.Container
import app.hed.audio.FileChoice
import app.hed.audio.Input
import app.hed.audio.Profile
import app.hed.audio.Store
import app.hed.design.Hed

/** What the owner chose the last time a file was made. */
object ExportChoice {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun get(ctx: Context): FileChoice = FileChoice.parse(prefs(ctx).getString("export", null))
    fun set(ctx: Context, c: FileChoice) = prefs(ctx).edit().putString("export", c.toJson().toString()).apply()
}

val Container.shown: String get() = if (this == Container.OGG) "Opus" else name

private fun formatAbout(c: Container) = when (c) {
    Container.M4A -> R.string.format_m4a
    Container.MP3 -> R.string.format_mp3
    Container.OGG -> R.string.format_opus
    Container.FLAC -> R.string.format_flac
    Container.WAV -> R.string.format_wav
}

/** Numbers with a unit in Latin letters keep their order inside Hebrew. */
private fun ltr(s: String) = "\u2066$s\u2069"
fun khz(rate: Int) = ltr((if (rate % 1000 == 0) "${rate / 1000}" else java.math.BigDecimal(rate).movePointLeft(3).stripTrailingZeros().toPlainString()) + " kHz")
private fun kbps(k: Int) = ltr("$k kbps")

/** Bytes that an hour of it takes, more or less. */
private fun hour(p: Profile): Long = 3600L * when (p.container) {
    Container.WAV -> p.spec.bytesPerSecond.toLong()
    Container.FLAC -> p.spec.bytesPerSecond * 55L / 100
    else -> p.bitrate / 8L
}

/** For one line: "M4A, 48 kHz, 96 kbps, mono". */
@Composable
fun shortly(p: Profile): String = listOfNotNull(
    p.container.shown, khz(p.spec.rate), if (p.bitrate > 0) kbps(p.bitrate / 1000) else null, stringResource(if (p.spec.channels == 1) R.string.sound_mono else R.string.sound_stereo),
).joinToString(", ", prefix = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u200F" else "\u200E") { "\u2068$it\u2069" } // it begins with Latin letters, and still follows the screen

@Composable
private fun <T> Pick(title: Int, options: List<Pair<T, String>>, now: T, about: String? = null, onPick: (T) -> Unit) = Column(Modifier.padding(vertical = 8.dp)) {
    val name = stringResource(title)
    Text(name, style = MaterialTheme.typography.bodyLarge)
    if (about != null) Text(about, color = Hed.colors.soft, style = MaterialTheme.typography.bodySmall)
    Chips(options, { it.first == now }, { it.second }, one = name) { onPick(it.first) }
}

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(vertical = 8.dp), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)

@Composable
fun FormatChoice(now: Container, all: List<Container>, onPick: (Container) -> Unit) = all.forEach { c -> Choice(now == c, c.shown, stringResource(formatAbout(c))) { onPick(c) } }

/** Everything about a new file except its format. [from]: the recording it is made from, where there is one. [seconds]: how long it is. */
@Composable
fun FileQuality(choice: FileChoice, from: AudioSpec?, seconds: Long, onChange: (FileChoice) -> Unit) {
    val ctx = LocalContext.current
    val c = choice.container
    val same = stringResource(R.string.sound_same)
    val will = choice.of(from ?: AudioSpec(48_000, 1))
    if (Choices.rates(c).size == 1) Hint(stringResource(R.string.sound_opus_rate, khz(48_000)))
    else Pick(R.string.sound_rate, listOf(0 to same) + Choices.offered(c).map { it to khz(it) }, choice.rate, stringResource(R.string.sound_rate_about)) { onChange(choice.copy(rate = it)) }
    val all = Choices.kbps(c, will.spec)
    if (all.isNotEmpty()) Pick(
        R.string.sound_quality, listOf(0 to stringResource(R.string.sound_usual)) + all.map { it to kbps(it) }, if (choice.kbps == 0) 0 else will.bitrate / 1000, stringResource(R.string.sound_quality_about),
    ) { onChange(choice.copy(kbps = it)) }
    Pick(R.string.sound_channels, listOf(0 to same, 1 to stringResource(R.string.sound_mono), 2 to stringResource(R.string.sound_stereo)), choice.channels) { onChange(choice.copy(channels = it)) }
    Option(choice.level, stringResource(R.string.sound_level), stringResource(R.string.sound_level_about)) { onChange(choice.copy(level = it)) }
    Hint(
        if (seconds > 0) stringResource(R.string.sound_size, shortly(will), Formatter.formatShortFileSize(ctx, hour(will) * seconds / 3600))
        else stringResource(R.string.sound_hour, shortly(will), Formatter.formatShortFileSize(ctx, hour(will))),
    )
}

/** How one kind of recording is recorded. A recording that already runs goes on the way it began. */
@Composable
fun KindSound(id: String, store: Store) {
    val ctx = LocalContext.current
    var p by remember(id) { mutableStateOf(store.profile(id)) }
    fun set(next: Profile) {
        p = Choices.fit(next)
        store.change(p)
    }
    Hint(stringResource(R.string.sound_kind_about))
    FormatChoice(p.container, Choices.recorded) { set(p.copy(container = it, bitrate = if (it.lossless == p.container.lossless) p.bitrate else 0)) }
    val rates = Choices.recordRates(p.container)
    if (rates.size == 1) Hint(stringResource(R.string.sound_opus_rate, khz(rates[0])))
    else Pick(R.string.sound_rate, rates.map { it to khz(it) }, p.spec.rate, stringResource(R.string.sound_rate_record)) { set(p.copy(spec = p.spec.copy(rate = it))) }
    val all = Choices.kbps(p.container, p.spec)
    if (all.isNotEmpty()) Pick(R.string.sound_quality, all.map { it to kbps(it) }, p.bitrate / 1000, stringResource(R.string.sound_quality_about)) { set(p.copy(bitrate = it * 1000)) }
    Pick(R.string.sound_channels, listOf(1 to stringResource(R.string.sound_mono), 2 to stringResource(R.string.sound_stereo)), p.spec.channels, stringResource(R.string.sound_channels_about)) { set(p.copy(spec = p.spec.copy(channels = it))) }
    Pick(
        R.string.sound_input, listOf(Input.MIC to stringResource(R.string.input_mic), Input.VOICE to stringResource(R.string.input_voice), Input.UNPROCESSED to stringResource(R.string.input_raw)), p.input,
        stringResource(when (p.input) { Input.MIC -> R.string.input_mic_about; Input.VOICE -> R.string.input_voice_about; Input.UNPROCESSED -> R.string.input_raw_about }),
    ) { set(p.copy(input = it)) }
    Hint(stringResource(R.string.sound_hour, shortly(p), Formatter.formatShortFileSize(ctx, hour(p))))
    if (p != Profile.byId(id)) TextButton({ set(Profile.byId(id)) }) { Text(stringResource(R.string.sound_reset), style = MaterialTheme.typography.bodyLarge) }
}
