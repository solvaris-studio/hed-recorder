package app.hed.backup

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import java.io.IOException

/** This build has no Google in it. The real one is in src/drive, and is built with hed.drive=true in local.properties. */
class Drive(@Suppress("unused") private val ctx: Context) {
    class NotSetUp : IOException("drive: not set up")

    fun question(): IntentSender? = throw NotSetUp()
    fun agreed(@Suppress("unused") answer: Intent?): Boolean = false
    fun place(@Suppress("unused") cancelled: () -> Boolean = { false }, before: () -> Unit = {}) = DrivePlace { before(); throw Place.Refused(Place.Why.STRANGER) }
    fun leave(): Boolean = true

    companion object {
        const val HERE = false
    }
}
