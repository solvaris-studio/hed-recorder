package app.hed.recorder

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import app.hed.audio.Bytes
import app.hed.audio.Closed
import java.io.File
import java.io.IOException

/** Gives the player the sound of a recording from its file, locked or not. Nothing of a locked one is written anywhere on the way. */
@OptIn(UnstableApi::class)
class ClosedSource : BaseDataSource(false) {
    private var from: Uri? = null
    private var bytes: Bytes? = null
    private var at = 0L
    private var left = 0L

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        from = spec.uri
        try {
            val b = Closed.open(File(spec.uri.path!!)).also { bytes = it }
            if (spec.position > b.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            at = spec.position
            left = if (spec.length == C.LENGTH_UNSET.toLong()) b.size - at else minOf(spec.length, b.size - at)
        } catch (e: IOException) {
            throw e as? DataSourceException ?: DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        transferStarted(spec)
        return left
    }

    override fun read(to: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val n = try { bytes!!.read(at, to, offset, minOf(length.toLong(), left).toInt()) } catch (e: IOException) { throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED) }
        if (n < 0) return C.RESULT_END_OF_INPUT
        at += n
        left -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = from

    override fun close() {
        from = null
        val b = bytes ?: return
        bytes = null
        b.close()
        transferEnded()
    }
}
