package app.hed.audio

import java.io.EOFException
import java.io.InputStream

// Android has these only from version 13 and 14, and the app runs on 12.

/** Reads until [n] bytes are in, or the stream ends. Says how many came. */
internal fun InputStream.readFully(b: ByteArray, n: Int = b.size): Int {
    var done = 0
    while (done < n) {
        val k = read(b, done, n - done)
        if (k < 0) break
        done += k
    }
    return done
}

/** The next [n] bytes, or less at the end of the stream. */
internal fun InputStream.next(n: Int): ByteArray {
    val b = ByteArray(n)
    val k = readFully(b)
    return if (k == n) b else b.copyOf(k)
}

internal fun InputStream.skipFully(n: Long) {
    var left = n
    while (left > 0) {
        val k = skip(left)
        if (k > 0) left -= k else if (read() >= 0) left-- else throw EOFException()
    }
}
