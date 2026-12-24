package app.hed.audio

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The copy of a recording carries its own description: title, tags, markers and the wave. It sits in the place each format
 * keeps for private data, so players skip it, and a new installation can rebuild the library from the copies alone.
 */
object Embedded {
    /** [parts] of the file, one after the other, are the audio as it was. [fix] puts back what had to change in its first bytes. */
    class Found(val json: JSONObject, val peaks: ByteArray, val parts: List<Pair<Long, Long>>, val fix: (ByteArray) -> Unit = {})

    private const val NAME = "hed-recording-v1"
    private const val CHUNK = "hedr"
    private const val FLAC_HEAD = 42L // the marker and the first block, which describes the sound

    fun write(d: RecordingDir, info: Info, out: OutputStream) {
        val json = d.describe().toString().toByteArray()
        val peaks = if (d.peaks.exists()) d.peaks.readBytes() else ByteArray(0)
        val payload = ByteBuffer.allocate(4 + json.size + peaks.size).putInt(json.size).put(json).put(peaks).array()
        val audio = File(d.dir, info.file)
        FileInputStream(audio).use { input ->
            fun head(n: Int) = ByteArray(n).also { check(input.readFully(it, n) == n) { "header" } }
            fun rest() = input.copyTo(out, 1 shl 16)
            when (info.meta.profile.container) {
                Container.WAV -> {
                    val padded = payload.size + payload.size % 2
                    out.write(head(28).also { setRiffSize(it, audio.length() + padded) }) // the block's own 8 bytes, minus the 8 that are never counted
                    rest()
                    out.write(CHUNK.toByteArray())
                    out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array())
                    out.write(payload)
                    if (payload.size % 2 == 1) out.write(0)
                }
                Container.M4A -> {
                    rest()
                    out.write(ByteBuffer.allocate(24).putInt(24 + payload.size).put("uuid".toByteArray()).put(NAME.toByteArray()).array())
                    out.write(payload)
                }
                Container.FLAC -> {
                    val h = head(FLAC_HEAD.toInt())
                    val last = h[4].toInt() and 0x80
                    h[4] = (h[4].toInt() and 0x7F).toByte()
                    out.write(h)
                    check(payload.size + 4 < 1 shl 24) { "too long" }
                    out.write(ByteBuffer.allocate(8).putInt(((last or 2) shl 24) or (payload.size + 4)).put(CHUNK.toByteArray()).array())
                    out.write(payload)
                    rest()
                }
                Container.MP3 -> {
                    // A tag of its own before the others, with one frame of the kind meant for private data.
                    val frame = NAME.length + 1 + payload.size
                    out.write(ByteBuffer.allocate(20 + NAME.length + 1).put("ID3".toByteArray()).put(4).put(0).put(0).putInt(syncSafe(10 + frame))
                        .put("PRIV".toByteArray()).putInt(syncSafe(frame)).putShort(0).put(NAME.toByteArray()).put(0).array())
                    out.write(payload)
                    rest()
                }
                Container.OGG -> {
                    rest()
                    out.write(payload)
                    out.write(ByteBuffer.allocate(8).putLong(payload.size.toLong()).array())
                    out.write(NAME.toByteArray())
                }
            }
        }
    }

    /** null when the file was not made by this app. */
    fun read(ch: FileChannel): Found? {
        val size = ch.size()
        val start = bytes(ch, 0, 12) ?: return null
        when (String(start.array(), 0, 4, Charsets.ISO_8859_1)) {
            "fLaC" -> {
                val h = bytes(ch, FLAC_HEAD, 8) ?: return null
                val n = h.getInt(0) and 0xFFFFFF
                if (h.get(0).toInt() and 0x7F != 2 || String(h.array(), 4, 4, Charsets.ISO_8859_1) != CHUNK) return null
                val last = h.get(0).toInt() and 0x80
                return parse(ch, FLAC_HEAD + 8, n - 4, listOf(0L to FLAC_HEAD, FLAC_HEAD + 4 + n to size)) { it[4] = (it[4].toInt() or last).toByte() }
            }
            "OggS" -> {
                val end = bytes(ch, size - 24, 24) ?: return null
                if (String(end.array(), 8, 16, Charsets.ISO_8859_1) != NAME) return null
                val n = end.getLong(0)
                if (n !in 4..size - 24) return null
                return parse(ch, size - 24 - n, n.toInt(), listOf(0L to size - 24 - n))
            }
        }
        if (String(start.array(), 0, 3, Charsets.ISO_8859_1) == "ID3") {
            val h = bytes(ch, 0, 21 + NAME.length) ?: return null
            if (String(h.array(), 10, 4, Charsets.ISO_8859_1) != "PRIV" || String(h.array(), 20, NAME.length, Charsets.ISO_8859_1) != NAME) return null
            val frame = fromSyncSafe(h.getInt(14))
            return parse(ch, 21L + NAME.length, frame - NAME.length - 1, listOf(20L + frame to size))
        }
        var found: Found? = null
        walk(ch) { id, at, length, wav ->
            if (wav && id == CHUNK) {
                val n = bytes(ch, at + 4, 4)!!.order(ByteOrder.LITTLE_ENDIAN).getInt(0)
                found = parse(ch, at + 8, n, listOf(0L to at)) { setRiffSize(it, at - 8) }
            }
            if (!wav && id == "uuid" && bytes(ch, at + 8, 16)?.array().contentEquals(NAME.toByteArray())) found = parse(ch, at + 24, (length - 24).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), listOf(0L to at))
            found == null
        }
        return found
    }

    /** Whether a WAV or MP4 file from elsewhere is built so strictly that something can be added at its end and taken away again. */
    fun fits(ch: FileChannel): Boolean {
        var end = 0L
        walk(ch) { _, at, length, _ -> end = at + length; true }
        if (end != ch.size()) return false
        val h = bytes(ch, 0, 8) ?: return false
        return when (String(h.array(), 0, 4, Charsets.ISO_8859_1)) {
            "RIFF" -> h.order(ByteOrder.LITTLE_ENDIAN).getInt(4).toLong() and 0xFFFF_FFFFL == ch.size() - 8
            "RF64" -> false
            else -> true
        }
    }

    /** Every block of a WAV or MP4 file, until [each] returns false or the structure makes no sense. */
    private fun walk(ch: FileChannel, each: (id: String, at: Long, length: Long, wav: Boolean) -> Boolean) {
        val size = ch.size()
        val kind = String((bytes(ch, 0, 12) ?: return).array(), 0, 4, Charsets.ISO_8859_1)
        val wav = kind == "RIFF" || kind == "RF64"
        var at = if (wav) 12L else 0L
        var wideData = -1L
        while (at + 8 <= size) {
            val h = bytes(ch, at, 8) ?: return
            val id = String(h.array(), if (wav) 0 else 4, 4, Charsets.ISO_8859_1)
            val length: Long // of the whole block, with its header
            if (wav) {
                val n = h.order(ByteOrder.LITTLE_ENDIAN).getInt(4).toLong() and 0xFFFF_FFFFL
                if (id == "ds64") wideData = (bytes(ch, at + 16, 8) ?: return).order(ByteOrder.LITTLE_ENDIAN).getLong(0)
                length = 8 + if (id == "data" && kind == "RF64") wideData else n + n % 2
            } else {
                val n = h.getInt(0).toLong() and 0xFFFF_FFFFL
                length = when (n) {
                    1L -> bytes(ch, at + 8, 8)?.getLong(0) ?: return
                    0L -> return // "until the end", so nothing can follow it
                    else -> n
                }
            }
            if (length < 8 || !each(id, at, length, wav)) return
            at += length
        }
    }

    /** Writes the audio exactly as it was before the description was added. */
    fun restore(ch: FileChannel, found: Found, out: OutputStream) {
        val b = ByteBuffer.allocate(1 shl 16)
        var first = true
        for ((from, to) in found.parts) {
            var at = from
            while (at < to) {
                b.clear().limit(minOf(b.capacity().toLong(), to - at).toInt())
                val n = ch.read(b, at)
                check(n > 0) { "short copy" }
                if (first) found.fix(b.array())
                first = false
                out.write(b.array(), 0, n)
                at += n
            }
        }
    }

    fun setRiffSize(head: ByteArray, size: Long) {
        val b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        if (head[0] == 'R'.code.toByte() && head[1] == 'F'.code.toByte()) b.putLong(20, size) else b.putInt(4, minOf(size, 0xFFFF_FFFFL).toInt())
    }

    private fun syncSafe(n: Int): Int {
        check(n < 1 shl 28) { "too long" }
        return (n and 0x7F) or (n and 0x3F80 shl 1) or (n and 0x1FC000 shl 2) or (n and 0xFE00000 shl 3)
    }

    private fun fromSyncSafe(n: Int) = (n and 0x7F) or (n shr 1 and 0x3F80) or (n shr 2 and 0x1FC000) or (n shr 3 and 0xFE00000)

    private fun parse(ch: FileChannel, at: Long, n: Int, parts: List<Pair<Long, Long>>, fix: (ByteArray) -> Unit = {}): Found? {
        if (n !in 4..64_000_000) return null
        val b = bytes(ch, at, n) ?: return null
        val json = b.getInt(0)
        if (json !in 2..n - 4) return null
        return runCatching { Found(JSONObject(String(b.array(), 4, json)), b.array().copyOfRange(4 + json, n), parts, fix) }.getOrNull()
    }

    private fun bytes(ch: FileChannel, at: Long, n: Int): ByteBuffer? {
        if (at < 0) return null
        val b = ByteBuffer.allocate(n)
        while (b.hasRemaining()) if (ch.read(b, at + b.position()) <= 0) return null
        return b
    }
}
