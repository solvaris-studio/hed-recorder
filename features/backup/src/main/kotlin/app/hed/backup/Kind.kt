package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Gate
import app.hed.text.Reply
import app.hed.text.Site
import app.hed.text.To
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

/**
 * A sort of service that can keep a backup, and how what the owner typed turns into a [Place]. There is one object for each, and it is named in [KINDS].
 * All of them are somebody else's computer: they get only an encrypted backup, and wait for a connection that costs nothing unless the owner said otherwise.
 */
interface Kind {
    /** Short, in small letters, and never changes: what is remembered about its places begins with it. */
    val name: String
    /** What has to be typed to sign in, by the names that [open] asks for. It is closed in the gate and kept nowhere else. */
    val secrets: List<String>
    /** What makes it the same place after its name, its password or its certificate changed: usually the address, the user and the folder. */
    fun same(settings: Map<String, String>): String
    /** Where its requests may go, or null when what was typed will not do. An address the owner typed is [site]. */
    fun to(settings: Map<String, String>): To?
    fun open(id: String, settings: Map<String, String>, line: Line): Place
}

/** Every kind but the computer at home, a folder and Google Drive, which are older than this list. */
val KINDS: List<Kind> = listOfNotNull(
    DropboxKind.takeIf { Dropbox.HERE },
    Dav,
    S3,
)

/** The names of settings that mean the same for every kind with an address of its own. */
const val ADDRESS = "address"
/** "1": the server is the owner's, inside the home network. */
const val AT_HOME = "home"
/** The fingerprint of a certificate that the owner saw and approved. */
const val PRINT = "print"

fun site(settings: Map<String, String>): Site? = Site.of(settings[ADDRESS].orEmpty(), settings[AT_HOME] == "1", settings[PRINT])

/**
 * All that a place gets from outside, so a test can give it something else.
 * [ask] sends one request, through the gate and only where [Kind.to] said. [secret] is what the owner typed, by its name. [keep] replaces one that the service renewed.
 */
class Line(val ask: (Ask) -> Reply, val secret: (String) -> String, val keep: (String, String) -> Unit = { _, _ -> })

/** The way out for a place, with the reasons of the gate turned into reasons for the owner. */
internal fun line(send: (Ask) -> Reply, secret: (String) -> String, keep: (String, String) -> Unit) = Line({ ask ->
    try {
        send(ask)
    } catch (e: IOException) {
        throw refused(e)
    }
}, secret, keep)

internal fun refused(e: IOException): IOException = when (e) {
    is Gate.Untrusted -> Place.Refused(if (e.clock) Place.Why.CLOCK else Place.Why.UNTRUSTED)
    is Gate.NotAllowed -> Place.Refused(Place.Why.NEARBY)
    is Gate.Inside -> Place.Refused(Place.Why.INSIDE)
    is Gate.Blocked -> Place.Refused(Place.Why.MOVED)
    else -> e
}

/** What an answer that is not yes means for every service alike. A place that knows better looks first, and one that asks for a file knows that 404 is no error. */
fun Reply.refusal(now: Long = System.currentTimeMillis()): IOException {
    val after = headers["retry-after"]?.trim()?.toLongOrNull()?.coerceIn(0, 86_400)?.times(1000) ?: 0
    return when (code) {
        in 300..399, 404, 405, 410 -> Place.Refused(Place.Why.MOVED)
        // Signatures and permits are good only for minutes, so a clock that is wrong looks like a wrong password.
        400, 401, 403 -> Place.Refused(if (late(now)) Place.Why.CLOCK else if (code == 400) Place.Why.BROKEN else Place.Why.SIGN_IN)
        408 -> IOException("place: $code")
        413 -> Place.Refused(Place.Why.TOO_LARGE)
        423, 425, 429, 503 -> Place.Refused(Place.Why.LATER, after)
        507 -> Place.Refused(Place.Why.FULL)
        else -> Place.Refused(Place.Why.BROKEN)
    }
}

/** The service says what time it is there. */
private fun Reply.late(now: Long): Boolean = headers["date"]?.let { d -> runCatching { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(d) }.getOrNull() }?.let { abs(it.time - now) > 300_000 } == true
