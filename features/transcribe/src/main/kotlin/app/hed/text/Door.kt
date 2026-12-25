package app.hed.text

import android.annotation.SuppressLint
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager

/** One request about a backup. [most]: a longer answer is not read. */
class Ask(val method: String, val url: String, val headers: Map<String, String> = emptyMap(), val body: ByteArray? = null, val most: Long = MOST) {
    companion object {
        const val MOST = 80L shl 20
    }
}

/** What came back, also when it is a refusal. The names of the [headers] are in lower case. */
class Reply(val code: Int, val body: ByteArray, val headers: Map<String, String> = emptyMap())

/** Where requests about a backup may go: to one of these, and from there to nowhere else. */
sealed interface To

/** Services with addresses of their own. Everything has to be under one of the [roots]. */
enum class Service(val title: String, internal vararg val roots: String) : To {
    /** The files that this app made, and nothing else of Google. */
    DRIVE("Google Drive", "https://www.googleapis.com/drive/v3/files", "https://www.googleapis.com/upload/drive/v3/files"),
    /** The folder of this app, and the permission for it. The page where the owner agrees is opened by their browser and not from here. */
    DROPBOX("Dropbox", "https://api.dropboxapi.com/2/files", "https://content.dropboxapi.com/2/files", "https://api.dropboxapi.com/oauth2/token", "https://api.dropboxapi.com/2/auth/token/revoke"),
}

/**
 * An address that the owner typed, and what they said about it. Everything has to be under it.
 * [home]: a server of their own, inside the home network. [print]: the fingerprint of its own certificate, which they saw and approved.
 */
class Site private constructor(internal val url: HttpUrl, val home: Boolean, val print: String?) : To {
    /** With a slash at the end. */
    val base = url.toString()
    val host: String get() = url.host

    companion object {
        private val PRINT = Regex("[0-9a-f]{64}")

        /** Null when it will not do: only https, and no name, password or question inside it. */
        fun of(typed: String, home: Boolean = false, print: String? = null): Site? {
            val s = typed.trim()
            val u = (if ("://" in s) s else "https://$s").takeIf { it.length <= 1000 }?.toHttpUrlOrNull() ?: return null
            if (!u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() || u.query != null || u.fragment != null || !u.pathSegments.all(::plain)) return null
            val p = print?.lowercase()?.filter(Char::isLetterOrDigit)
            if (p != null && !p.matches(PRINT)) return null
            return Site(if (u.pathSegments.last().isEmpty()) u else u.newBuilder().addPathSegment("").build(), home, p)
        }

        /** The way other devices show a fingerprint, so the two can be compared. */
        fun shown(print: String) = print.uppercase().chunked(2).joinToString(":")
    }
}

/** The computer at home. It is known by its fingerprint and not by a name. */
internal class Paired(val with: Pairing) : To

internal enum class Where { /** On the internet. */ OUT, /** Inside a home or an office, or in a private network of the owner. */ HOME, /** This phone itself, or nothing that could be a server. */ NEVER }

internal fun where(a: InetAddress): Where {
    val b = a.address
    // Where there is only IPv6, an IPv4 address comes wrapped in one.
    if (b.size == 16 && b.copyOf(12).contentEquals(WRAPPED)) return where(InetAddress.getByAddress(b.copyOfRange(12, 16)))
    fun first(n: Int) = b[n].toInt() and 0xff
    return when {
        a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isMulticastAddress -> Where.NEVER
        b.size == 4 && (first(0) == 0 || first(0) >= 240) || b.size == 16 && b.copyOf(12).all { it.toInt() == 0 } -> Where.NEVER
        // The last one belongs to private networks between devices, like Tailscale, and Android counts it as a local network too.
        a.isSiteLocalAddress || b.size == 16 && first(0) and 0xfe == 0xfc || b.size == 4 && first(0) == 100 && first(1) and 0xc0 == 64 -> Where.HOME
        else -> Where.OUT
    }
}

private val WRAPPED = byteArrayOf(0, 0x64, 0xff.toByte(), 0x9b.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)

/** A part of a path that no server can read as a way up or down. */
private fun plain(part: String) = part != "." && part != ".." && '/' !in part && '\\' !in part

internal fun allows(to: To, url: HttpUrl): Boolean {
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || !url.pathSegments.all(::plain)) return false
    fun under(root: HttpUrl): Boolean {
        val r = root.pathSegments.dropLastWhile(String::isEmpty)
        return url.host == root.host && url.port == root.port && url.pathSegments.take(r.size) == r
    }
    return when (to) {
        is Site -> under(to.url)
        is Service -> to.roots.any { under(it.toHttpUrlOrNull()!!) }
        is Paired -> url.host == Door.HOME && url.port == to.with.port
    }
}

/**
 * The way to one place that keeps a backup. Nobody is sent on to another address, what takes too long ends, and it can be stopped in the middle.
 * [nearby]: the owner lets the app talk to devices at home. [where], [resolve] and [trust] are only for tests.
 */
internal class Door(
    private val to: To, private val nearby: () -> Boolean = { true }, private val where: (InetAddress) -> Where = ::where,
    private val resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }, private val trust: X509TrustManager? = null, private val still: Long = 60_000, whole: Long = 600_000,
) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .connectTimeout(if (to is Paired) 3 else 10, TimeUnit.SECONDS).readTimeout(still, TimeUnit.MILLISECONDS).writeTimeout(still, TimeUnit.MILLISECONDS).callTimeout(whole, TimeUnit.MILLISECONDS)
        .apply {
            // Only for addresses that could be anything. A proxy would look the name up by itself.
            if (to !is Service) proxy(Proxy.NO_PROXY).dns(::reach)
            val print = (to as? Site)?.print ?: (to as? Paired)?.with?.print
            if (print != null) only(print).let { t -> sslSocketFactory(secure(t), t).hostnameVerifier { _, _ -> true } } // the certificate itself was compared, which says more than a name
            else trust?.let { sslSocketFactory(secure(it), it) }
        }.build()

    /** Every connection goes to an address that was just checked, so a name cannot lead elsewhere in between. */
    private fun reach(host: String): List<InetAddress> {
        if (to is Paired) return addresses(to.with, resolve).filter { where(it) == Where.HOME }.ifEmpty { throw UnknownHostException() }
        val all = resolve(host)
        val may = all.filter { a -> where(a).let { it == Where.OUT || it == Where.HOME && (to as Site).home } }
        return may.ifEmpty { throw if (all.any { where(it) == Where.HOME }) Gate.Inside() else Gate.Blocked() }
    }

    operator fun invoke(ask: Ask, cancelled: () -> Boolean = { false }): Reply {
        val url = ask.url.toHttpUrlOrNull()?.takeIf { allows(to, it) } ?: throw Gate.Blocked()
        // Where a file moves to is an address too.
        ask.headers.entries.filter { it.key.equals("Destination", true) }.forEach { h -> if (h.value.toHttpUrlOrNull()?.let { allows(to, it) } != true) throw Gate.Blocked() }
        if ((ask.body?.size ?: 0) > Ask.MOST) throw TooMuch()
        val request = try {
            Request.Builder().url(url).header("User-Agent", "Hed").header("Accept-Encoding", "identity").apply { ask.headers.forEach(::header) }
                .method(ask.method, (ask.body ?: ByteArray(0).takeIf { ask.method in WITH_BODY })?.let(::Body)).build()
        } catch (_: IllegalArgumentException) {
            throw Gate.Blocked() // its text may repeat what was in there
        }
        return send(client, request, cancelled) { r ->
            if (ask.method != "HEAD" && r.body.contentLength() > ask.most) throw TooMuch()
            val b = Buffer()
            while (r.body.source().read(b, 1 shl 16) >= 0) if (b.size > ask.most) throw TooMuch()
            Reply(r.code, b.readByteArray(), r.headers.toMultimap().mapValues { it.value.first() })
        }
    }

    /** The fingerprint of the certificate that the server shows. It is asked for nothing more, and gets nothing. */
    fun print(cancelled: () -> Boolean = { false }): String {
        var seen: X509Certificate? = null
        val look = Trust { seen = it; throw CertificateException() }
        val site = to as Site
        try {
            send(client.newBuilder().sslSocketFactory(secure(look), look).build(), Request.Builder().url(site.url).build(), cancelled) {}
        } catch (e: Gate.Untrusted) {
            seen?.let { return printOf(it) }
            throw e
        }
        throw Gate.Untrusted(false)
    }

    private fun <T> send(with: OkHttpClient, request: Request, cancelled: () -> Boolean, read: (okhttp3.Response) -> T): T {
        if (cancelled()) throw CancellationException()
        if ((to is Paired || (to as? Site)?.home == true) && !nearby()) throw Gate.NotAllowed()
        val call = with.newCall(request)
        // The client has a limit for writing too, but closing a connection politely may wait for the very thing that is stuck.
        val stop = whenever({ cancelled() || (request.body as? Body)?.let { it.since != 0L && System.nanoTime() - it.since > still * 1_000_000 } == true }) { call.cancel() }
        try {
            // Numbers are not looked up, so they are checked here.
            if (to is Site && request.url.host.let { ':' in it || it.all { c -> c.isDigit() || c == '.' } }) reach(request.url.host)
            return call.execute().use(read)
        } catch (e: IOException) {
            if (cancelled()) throw CancellationException()
            throw said(e)
        } finally {
            stop()
        }
    }

    /** Without the text of the error, which has the address in it. */
    private fun said(e: IOException): IOException {
        val all = generateSequence<Throwable>(e) { it.cause }.take(20).toList()
        all.firstOrNull { it is Gate.Blocked || it is Gate.Inside || it is TooMuch }?.let { return it as IOException }
        if (all.any { it is CertificateNotYetValidException || it is CertPathValidatorException && it.reason == CertPathValidatorException.BasicReason.NOT_YET_VALID }) return Gate.Untrusted(true)
        if (all.any { it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException }) return Gate.Untrusted(false)
        return IOException("gate: ${e.javaClass.simpleName}")
    }

    /** Goes out in pieces, and knows since when the last one is waiting to be taken. */
    private class Body(private val data: ByteArray) : RequestBody() {
        @Volatile var since = 0L
        override fun contentType() = null
        override fun contentLength() = data.size.toLong()
        override fun writeTo(sink: BufferedSink) {
            for (at in data.indices step PIECE) {
                since = System.nanoTime()
                sink.write(data, at, minOf(PIECE, data.size - at))
            }
            sink.flush()
            since = 0
        }
    }

    private class TooMuch : IOException("gate: too much")

    companion object {
        /** Stands for the computer at home, whatever its address is. */
        const val HOME = "home.invalid"
        private const val PIECE = 1 shl 16
        private val WITH_BODY = setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")

        fun addresses(p: Pairing, resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): List<InetAddress> =
            p.hosts.flatMap { h -> runCatching { resolve(h) }.getOrDefault(emptyList()) }.distinct()

        /** Accepts exactly one certificate. */
        fun only(print: String): X509TrustManager = Trust { if (printOf(it) != print) throw CertificateException("another computer") }
        /** Whether it failed because of the certificate, and not because nothing answered. */
        fun mismatch(e: Throwable) = generateSequence(e) { it.cause }.take(20).any { it is CertificateException }
        fun secure(trust: X509TrustManager, protocol: String = "TLS") = SSLContext.getInstance(protocol).apply { init(null, arrayOf(trust), null) }.socketFactory
        internal fun printOf(c: X509Certificate) = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) }
    }

    @SuppressLint("CustomX509TrustManager")
    private class Trust(private val check: (X509Certificate) -> Unit) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = check(chain[0])
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException()
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
}
