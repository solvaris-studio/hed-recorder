package app.hed.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Wav {
    /** Plain WAV up to 4 GB, RF64 above it. Same header size, so readers of one can read the other. */
    fun header(spec: AudioSpec, dataBytes: Long): ByteArray {
        val large = dataBytes + 80 > 0xFFFF_FFFFL
        val b = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
        b.put((if (large) "RF64" else "RIFF").toByteArray()).putInt(if (large) -1 else (HEADER - 8 + dataBytes).toInt())
        b.put("WAVE".toByteArray())
        b.put((if (large) "ds64" else "JUNK").toByteArray()).putInt(28)
        if (large) b.putLong(HEADER - 8 + dataBytes).putLong(dataBytes).putLong(dataBytes / spec.bytesPerFrame).putInt(0) else b.put(ByteArray(28))
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(spec.channels.toShort()).putInt(spec.rate)
            .putInt(spec.bytesPerSecond).putShort(spec.bytesPerFrame.toShort()).putShort(16)
        b.put("data".toByteArray()).putInt(if (large) -1 else dataBytes.toInt())
        return b.array()
    }

    /** Bytes of audio the header promises, or -1 if this is not a file we wrote. */
    fun dataBytes(f: File): Long = Closed.open(f).use { r ->
        if (r.size < HEADER) return -1
        val b = ByteBuffer.wrap(ByteArray(HEADER).also { if (r.read(0, it, 0, HEADER) != HEADER) return -1 }).order(ByteOrder.LITTLE_ENDIAN)
        when (String(b.array(), 0, 4)) {
            "RIFF" -> b.getInt(HEADER - 4).toLong() and 0xFFFF_FFFFL
            "RF64" -> b.getLong(28)
            else -> -1
        }
    }

    const val HEADER = 80
}
