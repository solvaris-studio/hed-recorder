package app.hed.audio

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The labels other players show for an exported file. The encoders of the phone write none. */
data class Tags(val title: String, val date: String) {
    /** [from] was made by our encoders, so only what they write is expected here. */
    fun write(from: File, out: File, container: Container) = FileOutputStream(out).use { file ->
        val o = file.buffered(1 shl 16)
        when (container) {
            Container.WAV -> wav(from, o)
            Container.FLAC -> flac(from, o)
            Container.OGG -> opus(from, o)
            Container.M4A -> mp4(from, o)
            Container.MP3 -> mp3(from, o)
        }
        o.flush()
        file.fd.sync()
    }

    private fun wav(from: File, o: OutputStream) {
        fun entry(id: String, text: String): ByteArray {
            val t = text.toByteArray() + 0
            return little(8 + t.size + t.size % 2).put(id.toByteArray()).putInt(t.size).put(t).array()
        }
        val list = "INFO".toByteArray() + entry("INAM", title) + entry("ICRD", date)
        FileInputStream(from).use { input ->
            o.write(ByteArray(Wav.HEADER).also { input.readFully(it); Embedded.setRiffSize(it, from.length() + list.size) })
            input.copyTo(o, 1 shl 16)
        }
        o.write(little(8).put("LIST".toByteArray()).putInt(list.size).array())
        o.write(list)
    }

    /** Version 2.3, which everything reads, and it knows no other way to write Hebrew than this one. */
    private fun mp3(from: File, o: OutputStream) {
        fun frame(id: String, text: String): ByteArray {
            val t = byteArrayOf(1, -1, -2) + text.toByteArray(Charsets.UTF_16LE)
            return ByteBuffer.allocate(10 + t.size).put(id.toByteArray()).putInt(t.size).putShort(0).put(t).array()
        }
        val frames = frame("TIT2", title) + frame("TYER", date.take(4))
        val n = frames.size
        o.write("ID3".toByteArray() + byteArrayOf(3, 0, 0, (n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte()) + frames)
        FileInputStream(from).use { it.copyTo(o, 1 shl 16) }
    }

    /** The same comment list is used by FLAC and by Opus. */
    private fun comments(vendor: ByteArray): ByteArray {
        val all = listOf("TITLE=$title", "DATE=$date").map { it.toByteArray() }
        val b = little(8 + vendor.size + all.sumOf { 4 + it.size }).putInt(vendor.size).put(vendor).putInt(all.size)
        all.forEach { b.putInt(it.size).put(it) }
        return b.array()
    }

    private fun flac(from: File, o: OutputStream) = FileInputStream(from).use { input ->
        val h = ByteArray(42).also { input.readFully(it) }
        h[4] = 0 // not the last block any more
        o.write(h)
        val c = comments("Hed".toByteArray())
        o.write(ByteBuffer.allocate(4).putInt((0x84 shl 24) or c.size).array())
        o.write(c)
        input.copyTo(o, 1 shl 16)
    }

    /** The second page of an Opus file holds the labels and nothing else, so it can be replaced alone. */
    private fun opus(from: File, o: OutputStream) = FileInputStream(from).use { input ->
        fun page(): Pair<ByteArray, ByteArray> {
            val h = input.next(27)
            check(String(h, 0, 4, Charsets.ISO_8859_1) == "OggS") { "ogg" }
            val lengths = input.next(h[26].toInt() and 0xFF)
            return h + lengths to input.next(lengths.sumOf { it.toInt() and 0xFF })
        }
        val (h1, b1) = page()
        o.write(h1)
        o.write(b1)
        val (h2, b2) = page()
        check(String(b2, 0, 8, Charsets.ISO_8859_1) == "OpusTags") { "opus tags" }
        val vendor = ByteBuffer.wrap(b2).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
        val body = "OpusTags".toByteArray() + comments(b2.copyOfRange(12, 12 + vendor))
        val segments = body.size / 255 + 1
        check(segments <= 255) { "title" }
        val head = little(27 + segments).put(h2, 0, 22).putInt(0).put(segments.toByte())
        repeat(segments - 1) { head.put(-1) }
        head.put((body.size % 255).toByte())
        head.putInt(22, crc(head.array() + body))
        o.write(head.array())
        o.write(body)
        input.copyTo(o, 1 shl 16)
    }

    private fun crc(b: ByteArray): Int {
        var c = 0
        for (v in b) {
            c = c xor (v.toInt() shl 24)
            repeat(8) { c = if (c < 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
        }
        return c
    }

    /** The index of the file is written again at the end with the labels in it, and the old one becomes free space. That way no sound moves. */
    private fun mp4(from: File, o: OutputStream) {
        fun box(type: ByteArray, vararg parts: ByteArray): ByteArray = ByteBuffer.allocate(8 + parts.sumOf { it.size }).putInt(8 + parts.sumOf { it.size }).put(type).also { b -> parts.forEach(b::put) }.array()
        fun box(type: String, vararg parts: ByteArray) = box(type.toByteArray(Charsets.ISO_8859_1), *parts)
        fun text(type: String, t: String) = box(type, box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0), t.toByteArray()))
        val handler = box("hdlr", ByteArray(8), "mdirappl".toByteArray(), ByteArray(9))
        val udta = box("udta", box("meta", ByteArray(4), handler, box("ilst", text("©nam", title), text("©day", date))))
        var index: ByteArray? = null
        FileInputStream(from).use { input ->
            val h = ByteArray(8)
            while (input.readFully(h, 8) == 8) {
                val short = ByteBuffer.wrap(h).getInt(0).toLong() and 0xFFFF_FFFFL
                if (String(h, 4, 4, Charsets.ISO_8859_1) == "moov" && index == null) {
                    val body = input.next((short - 8).toInt())
                    index = body
                    o.write(h.copyOf(4) + "free".toByteArray())
                    o.write(ByteArray(body.size))
                    continue
                }
                o.write(h)
                var left = short - 8
                if (short == 1L) {
                    val wide = input.next(8)
                    o.write(wide)
                    left = ByteBuffer.wrap(wide).getLong(0) - 16
                }
                check(short != 0L) { "mp4" }
                val b = ByteArray(1 shl 16)
                while (left > 0) {
                    val n = input.read(b, 0, minOf(left, b.size.toLong()).toInt())
                    check(n > 0) { "mp4" }
                    o.write(b, 0, n)
                    left -= n
                }
            }
        }
        o.write(box("moov", checkNotNull(index) { "mp4" }, udta))
    }

    private fun little(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
}
