package app.hed.audio

import org.json.JSONObject

/** What a new file should be like. Zero means as it was recorded, or what suits the format. */
data class FileChoice(
    val container: Container = Container.M4A, val rate: Int = 0, val channels: Int = 0, val kbps: Int = 0,
    /** As loud as other recordings are. */
    val level: Boolean = false,
) {
    /** What it comes to for a sound like [from]: only what the format can hold. */
    fun of(from: AudioSpec): Profile {
        val rate = Choices.rates(container).let { all -> (if (rate == 0) from.rate else rate).let { r -> if (all.isEmpty()) r else all.sorted().firstOrNull { it >= r } ?: all.max() } }
        val spec = AudioSpec(rate, (if (channels == 0) from.channels else channels).coerceIn(1, 2))
        val all = Choices.kbps(container, spec)
        val bits = if (all.isEmpty()) 0 else if (kbps == 0) Render.bitrate(container, spec) else all.minBy { kotlin.math.abs(it - kbps) } * 1000
        return Profile(Profile.EDITED, spec, container, bits, Input.MIC)
    }

    fun toJson(): JSONObject = JSONObject().put("container", container.name).put("rate", rate).put("channels", channels).put("kbps", kbps).put("level", level)

    companion object {
        fun parse(s: String?): FileChoice = runCatching {
            val o = JSONObject(s!!)
            FileChoice(Container.valueOf(o.getString("container")), o.getInt("rate").coerceAtLeast(0), o.getInt("channels").coerceIn(0, 2), o.getInt("kbps").coerceAtLeast(0), o.optBoolean("level"))
        }.getOrDefault(FileChoice())
    }
}

/** Which rates and qualities go together with each format. */
object Choices {
    /** Samples in a second, the highest first. Empty when any will do. */
    fun rates(container: Container): List<Int> = when (container) {
        Container.OGG -> listOf(48_000) // whatever went in, Opus plays at this rate
        Container.MP3 -> listOf(48_000, 44_100, 32_000, 24_000, 22_050, 16_000)
        Container.M4A -> listOf(48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000)
        else -> emptyList()
    }

    /** What the owner chooses from. */
    fun offered(container: Container): List<Int> = rates(container).filter { it >= 16_000 && it != 24_000 }.ifEmpty { listOf(48_000, 44_100, 32_000, 22_050, 16_000) }

    /** Thousands of bits in a second, or nothing for a format that keeps everything. */
    fun kbps(container: Container, spec: AudioSpec): List<Int> = when (container) {
        // An AAC packet of one channel holds no more than six bits for a sample.
        Container.M4A -> listOf(24, 32, 48, 64, 96, 128, 160, 192, 256, 320).filter { it * 1000 <= minOf(6 * spec.rate, 192_000) * spec.channels && it >= (if (spec.rate >= 32_000) 32 else 24) * spec.channels }
        Container.OGG -> listOf(16, 24, 32, 48, 64, 96, 128, 192, 256).filter { it <= 128 * spec.channels && it >= 16 * spec.channels }
        // Below 32 kHz MP3 is another variant, with a lower limit.
        Container.MP3 -> if (spec.rate >= 32_000) listOf(48, 64, 96, 128, 160, 192, 256, 320).filter { it >= 48 * spec.channels } else listOf(32, 48, 64, 96, 128, 160)
        else -> emptyList()
    }

    /** What the recorder itself may use. Only encoders of the phone, and rates in which one column of the wave is a whole number of samples. */
    val recorded = listOf(Container.M4A, Container.OGG, Container.FLAC, Container.WAV)
    fun recordRates(container: Container): List<Int> = if (container == Container.OGG) listOf(48_000) else listOf(48_000, 44_100, 32_000, 16_000)

    /** The nearest thing to [p] that can be recorded. */
    fun fit(p: Profile): Profile {
        val container = p.container.takeIf { it in recorded } ?: Container.M4A
        val rate = recordRates(container).let { all -> if (p.spec.rate in all) p.spec.rate else 48_000 }
        val spec = AudioSpec(rate, p.spec.channels.coerceIn(1, 2))
        val all = kbps(container, spec)
        return p.copy(spec = spec, container = container, bitrate = if (all.isEmpty()) 0 else (if (p.bitrate == 0) Render.bitrate(container, spec) else all.minBy { kotlin.math.abs(it * 1000 - p.bitrate) } * 1000))
    }
}
