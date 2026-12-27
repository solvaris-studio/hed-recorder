package app.hed.text

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.hed.audio.Closed
import app.hed.audio.Safe
import app.hed.audio.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CancellationException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.security.auth.x500.X500Principal

/** The computer at home, as its code described it: where it is, the fingerprint of its certificate, and the secret that lets this phone in. In a code that was just scanned the secret works once. */
data class Pairing(val name: String, val hosts: List<String>, val port: Int, val print: String, val secret: String) {
    fun toJson(): String = JSONObject().put("name", name).put("hosts", JSONArray(hosts)).put("port", port).put("print", print).put("secret", secret).toString()
    /** Not the secret, wherever this ends up. */
    override fun toString() = "Pairing($name)"

    companion object {
        internal val SECRET = Regex("[A-Za-z0-9_-]{32,100}")

        /** The code may come from anywhere, so everything in it is checked. Null when something is wrong. */
        fun parse(link: String): Pairing? = runCatching {
            val u = URI(link.trim())
            if (u.scheme != "hed" || u.host != "pair") return null
            val q = u.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            val name = q.getValue("n").filter { it.isLetterOrDigit() || it in " -_." }.trim().take(40)
            val hosts = q.getValue("h").split(',').distinct()
            Pairing(name, hosts, q.getValue("p").toInt(), q.getValue("c").lowercase(), q.getValue("t")).takeIf {
                name.isNotEmpty() && hosts.size in 1..12 && hosts.all { h -> h.matches(Regex("[A-Za-z0-9][A-Za-z0-9.-]{0,99}")) } && it.port in 1..65535 &&
                    it.print.matches(Regex("[0-9a-f]{64}")) && it.secret.matches(SECRET)
            }
        }.getOrNull()

        fun fromJson(s: String): Pairing = JSONObject(s).let { o ->
            Pairing(o.getString("name"), o.getJSONArray("hosts").let { a -> (0 until a.length()).map(a::getString) }, o.getInt("port"), o.getString("print"), o.getString("secret"))
        }
    }
}

/** One time that something left the phone: sound, or only [text]. [what] is the recording, or empty for a message that was not kept and for the words of a question. */
data class Sent(val at: Long, val what: String, val to: String, val bytes: Long, val text: Boolean = false, val backup: Boolean = false)

/**
 * The only place in the app that opens a connection. It goes to the computer the owner paired, inside the home network, to the places they chose for a backup,
 * and to addresses they approved one by one for a rule. Those get text and never sound.
 * It also fetches the models and asks for a newer version, from the page of this project and only on a tap. Nothing leaves then.
 * Whatever leaves is written down first.
 * It is also the only place that listens: a page for a computer in the same home, and only while the owner keeps it open.
 */
class Gate(private val ctx: Context) {
    /** The computer is off, elsewhere, or the connection broke in the middle. */
    class Away(cause: Throwable? = null) : IOException("home: away", cause)
    /** It is there and does not know this phone any more. */
    class Stranger : IOException("home: not paired")
    /** [thinks]: the model that summarizes and answers, or empty. [people]: it can tell who speaks. */
    data class Hello(val model: String, val phoneModel: Long, val thinks: String, val people: Boolean, /** Room for a backup, or less than zero when it keeps none. */ val backup: Long = -1, /** The sizes of the other models it has for the phone. */ val packs: Map<String, Long> = emptyMap())

    /** It answered, and said no. */
    class Refused(val code: Int) : IOException("home: $code")
    /** The certificate is not one that the phone trusts, or not the one the owner approved. [clock]: it begins only in the future, so the date of the phone is probably wrong. */
    class Untrusted(val clock: Boolean) : IOException("gate: not trusted")
    /** Android 17: the owner did not let the app talk to devices at home. */
    class NotAllowed : IOException("gate: no permission")
    /** The address is inside a home, and the owner did not say that this server is. */
    class Inside : IOException("gate: inside a home")
    /** The phone is on no Wi-Fi or cable of a home, so there is nowhere to listen. */
    class NoHome : IOException("gate: not at home")
    /** It is there, and says that it could not do what was asked. [kind] names what went wrong over there, never what was said. */
    class HomeFailed(kind: String) : IOException("home: failed") { val kind = kind.take(40).filter { it.isLetterOrDigit() || it == '_' } }
    /** What was to be sent could not be read on this phone. */
    internal class Unread(cause: Exception) : IOException(cause)

    private val safe = Safe(KEY)
    private val prefs = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)
    private val log = File(ctx.filesDir, "sent.jsonl")

    val home: Pairing? get() = prefs.getString("pairing", null)?.let { runCatching { Pairing.fromJson(safe.open(it)) }.getOrNull() }
    /** The owner can go on without the computer and stay paired. */
    var on: Boolean
        get() = prefs.getBoolean("on", true)
        set(value) = prefs.edit().putBoolean("on", value).apply()
    val active get() = on && prefs.contains("pairing")

    /** The code was on a screen, so it is exchanged for a secret that never was, and it stops working. */
    fun pair(p: Pairing) {
        val secret = JSONObject(read(p, "/pair")).getString("secret")
        if (!secret.matches(Pairing.SECRET)) throw IOException("home: bad secret")
        prefs.edit().putString("pairing", safe.seal(p.copy(secret = secret).toJson())).putBoolean("on", true).apply()
    }

    fun forget() {
        prefs.edit().clear().apply()
        safe.forget()
    }

    fun hello(): Hello = JSONObject(read(home ?: throw Away(), "/hello"))
        .let { Hello(it.getString("model").take(60), it.getLong("phoneModel"), it.optString("thinks").take(60), it.optBoolean("people"), it.optLong("backup", -1), it.optJSONObject("packs")?.let { p -> p.keys().asSequence().associateWith(p::getLong) }.orEmpty()) }
        .also { prefs.edit().putBoolean("thinks", it.thinks.isNotEmpty()).apply() }

    /** Whether the computer could summarize and answer the last time it was asked. */
    val thinks get() = active && prefs.getBoolean("thinks", false)

    private fun read(p: Pairing, path: String): String {
        val c = connect(p, path) {}
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** The model for the phone itself, which the computer already has. */
    fun model(cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val c = connect(home ?: throw Away(), "/model") {}
        try {
            val size = c.contentLengthLong
            if (size <= 0) throw IOException("home: no size")
            c.inputStream.use { Model(ctx).import(it, size, null, cancelled, progress) }
        } finally {
            c.disconnect()
        }
    }

    /** Another model that the computer has for the phone. [take] gets all of it, and says whether it is the right one. */
    fun pack(id: String, take: (java.io.InputStream, Long) -> Unit) {
        val c = connect(home ?: throw Away(), "/pack/$id") {}
        try {
            val size = c.contentLengthLong
            if (size <= 0) throw IOException("home: no size")
            c.inputStream.use { take(it, size) }
        } finally {
            c.disconnect()
        }
    }

    /** Sends one sound file, and hands over what comes back line by line. [voices]: also what each speaker sounds like. */
    fun transcribe(what: String, sound: File, hint: String, voices: Boolean, cancelled: () -> Boolean, sending: (Float) -> Unit, line: (JSONObject) -> Unit) {
        val headers = mapOf("X-Terms" to Base64.encodeToString(hint.toByteArray(), Base64.NO_WRAP), "X-People" to "1", "X-Voices" to if (voices) "1" else "0")
        val size = Closed.size(sound)
        send("/transcribe", headers, size, { Closed.stream(sound) }, { listOf(Sent(System.currentTimeMillis(), what, it, size)) }, cancelled, sending, line)
    }

    /** Sends text to be read, and returns what the computer made of it. [from]: how much of it came from which recording. */
    fun think(request: JSONObject, from: Map<String, Int>, cancelled: () -> Boolean, progress: (Float) -> Unit = {}): JSONObject {
        if (!active) throw Away() // turned off since it was asked for
        val body = request.toString().toByteArray()
        var result: JSONObject? = null
        var done = false
        send("/think", mapOf("Content-Type" to "application/json"), body.size.toLong(), { body.inputStream() }, { to ->
            val now = System.currentTimeMillis()
            from.ifEmpty { mapOf("" to body.size) }.map { (id, bytes) -> Sent(now, id, to, bytes.toLong(), text = true) }
        }, cancelled, {}) { o ->
            if (o.has("done")) progress(o.getDouble("done").toFloat())
            if (o.has("error")) throw HomeFailed(o.getString("error"))
            o.optJSONObject("result")?.let { result = it; done = true }
        }
        return result?.takeIf { done } ?: throw Away()
    }

    private fun send(
        path: String, headers: Map<String, String>, size: Long, body: () -> java.io.InputStream, notes: (String) -> List<Sent>, cancelled: () -> Boolean, sending: (Float) -> Unit, line: (JSONObject) -> Unit,
    ) {
        val p = home ?: throw Away()
        if (!nearby()) throw NotAllowed()
        var open: HttpsURLConnection? = null
        // A write to a computer that stopped taking has no time limit of its own.
        val stall = Stall(STILL)
        val stop = whenever({ cancelled() || stall.stuck() }) { open?.disconnect() }
        try {
            val c = connect(p, path) {
                open = it
                it.requestMethod = "POST"
                it.doOutput = true
                it.setFixedLengthStreamingMode(size)
                headers.forEach(it::setRequestProperty)
            }
            // What cannot be read or written here is not the fault of the computer, so it is told apart from a connection that broke.
            fun <T> here(what: () -> T): T = try { what() } catch (e: Exception) { throw Unread(e) }
            // Written down once the computer is there and is the one that was paired. Before that nothing is handed to anyone.
            here { notes(p.name).forEach(::note) }
            c.outputStream.use { o ->
                here(body).use { i ->
                    val b = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = here { i.read(b) }
                        if (n < 0) break
                        stall.during { o.write(b, 0, n) }
                        done += n
                        sending(done.toFloat() / size)
                    }
                    stall.begin() // closing sends what is left
                }
            }
            stall.end()
            answer(c)
            c.inputStream.bufferedReader().useLines { lines -> lines.filter { it.isNotBlank() }.forEach {
                    if (cancelled()) throw CancellationException() // the computer says something every five seconds, in case closing did not reach it
                    line(JSONObject(it))
                }
            }
        } catch (e: Stranger) {
            throw e
        } catch (e: Exception) {
            if (cancelled()) throw CancellationException()
            throw whatFailed(e)
        } finally {
            stop()
            open?.disconnect()
        }
    }

    /** It is a large file, and this connection may cost money. */
    class NotWifi : IOException("gate: not wifi")

    /** One of the models, from the project page. Only when the owner asked for it, and only over Wi-Fi or a cable that costs nothing. Nothing about the phone or the owner is sent. */
    fun download(file: Project.File, cancelled: () -> Boolean, take: (java.io.InputStream, Long) -> Unit) {
        val net = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        Steady(file.bytes, go = { if (cancelled()) throw java.util.concurrent.CancellationException(); if (net.activeNetwork != null && !free(net)) throw NotWifi() }) { asset(file.url, it, file.bytes) }.use { take(it, file.bytes) }
    }

    /** Android 17 asks the owner before an app may talk to other devices at home. */
    fun nearby() =Build.VERSION.SDK_INT < 37 || ctx.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Mobile data can be without a limit too, and still is not what the owner was told. */
    private fun free(net: android.net.ConnectivityManager) = !net.isActiveNetworkMetered && net.getNetworkCapabilities(net.activeNetwork).let {
        it == null || it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun asset(url: String, at: Long, size: Long): java.io.InputStream {
        var to = url
        repeat(4) {
            if (!Project.allows(to)) throw Blocked()
            val c = plain(to)
            if (at > 0) c.setRequestProperty("Range", "bytes=$at-")
            val code = c.responseCode
            if (code in 301..308) {
                to = c.getHeaderField("Location") ?: throw IOException("project: moved")
                c.disconnect()
                return@repeat
            }
            if (code >= 500) { c.disconnect(); throw IOException("project: $code") }
            if (code != (if (at > 0) 206 else 200)) { c.disconnect(); throw Refused(code) }
            if (c.contentLengthLong != size - at) { c.disconnect(); throw Refused(0) }
            val s = c.inputStream
            return object : java.io.FilterInputStream(s) { override fun close() = c.disconnect() }
        }
        throw Blocked()
    }

    /** Asks the project page once, when the owner taps. The number of a newer version, or null. */
    fun newer(mine: String): String? {
        val c = plain(Project.NEWEST)
        try {
            if (c.responseCode != 200) throw Refused(c.responseCode)
            val b = c.inputStream.use { i -> ByteArray(2 shl 20).let { b -> var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) } }
            val all = org.json.JSONArray(b.toString(Charsets.UTF_8))
            return Project.newer((0 until all.length()).map { all.getJSONObject(it) }.filter { !it.optBoolean("draft") }.map { it.getString("tag_name") }, mine)
        } finally {
            c.disconnect()
        }
    }

    private fun plain(url: String) = (URL(url).openConnection() as HttpsURLConnection).apply {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Hed")
        setRequestProperty("Accept-Encoding", "identity")
    }

    /**
     * A page for the browser of a computer on the same network: recordings go out and files come in, until the result is closed.
     * It listens on the Wi-Fi or the cable of a home and nowhere else, with a certificate of this phone, and only its own part of that network gets in.
     * [told] hears what happens. [here]: only this phone itself can connect, which is how the debug build is reached on an emulator.
     * Not for the main thread.
     */
    fun serve(shelf: Shelf, words: Words, told: (Serving.Status) -> Unit, here: Boolean = false): Serving {
        if (!nearby()) throw NotAllowed()
        val net = ctx.getSystemService(ConnectivityManager::class.java)
        val home = if (here) null else homeOf(net) ?: throw NoHome()
        val at = home?.second?.address ?: InetAddress.getByName("127.0.0.1")
        val keys = ownKey()
        val tls = SSLContext.getInstance("TLS").apply {
            init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, null) }.keyManagers, null, null)
        }.socketFactory
        val print = Door.printOf(keys.getCertificate(SERVE) as X509Certificate)
        val socket = listen(at)
        lateinit var serving: Serving
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (network == home?.first) serving.lost()
            }
            override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
                if (network == home?.first && props.linkAddresses.none { it.address == at }) serving.lost()
            }
        }
        serving = Serving(
            socket, { (tls.createSocket(it, it.inetAddress.hostAddress, it.port, true) as SSLSocket).apply { useClientMode = false } },
            "${at.hostAddress}:${socket.localPort}", shelf, words,
            { from -> if (home == null) from.isLoopbackAddress else atHome(from) && sameNet(from, at, home.second.prefixLength) },
            { id, bytes, to -> note(Sent(System.currentTimeMillis(), id, to.hostAddress.orEmpty(), bytes)) },
            { System.nanoTime() / 1_000_000 },
            { s ->
                if (s.stopped != null) runCatching { net.unregisterNetworkCallback(watch) }
                told(s)
            },
            print,
        )
        if (home != null) try {
            net.registerNetworkCallback(NetworkRequest.Builder().build(), watch)
            // It may have gone while all this was made, and a callback is not told of what went before it.
            if (net.getLinkProperties(home.first) == null) serving.lost()
        } catch (e: RuntimeException) {
            serving.close() // nothing listens that could not be stopped
            throw e
        }
        return serving
    }

    /** The network of the phone in a home, and its address there: over Wi-Fi or a cable, never over mobile data, never inside a VPN. */
    @Suppress("DEPRECATION") // there is no other way to ask for all of them at once
    private fun homeOf(net: ConnectivityManager): Pair<Network, LinkAddress>? = (listOfNotNull(net.activeNetwork) + net.allNetworks).firstNotNullOfOrNull { n ->
        net.getNetworkCapabilities(n)
            ?.takeIf { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) }
            ?.let { net.getLinkProperties(n)?.linkAddresses?.firstOrNull { a -> a.address is Inet4Address && atHome(a.address) } }
            ?.let { n to it }
    }

    /** A key that never leaves the secure part of the phone, and the certificate that it signs itself. Made once, so a browser that accepted it remembers it. */
    private fun ownKey(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply {
        load(null)
        if (!containsAlias(SERVE)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(SERVE, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    // TLS hashes by itself and asks for a signature with no digest.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=Hed Recorder"))
                    // Not the same number after a new install: a browser that kept the old certificate would refuse the new one outright.
                    .setCertificateSerialNumber(BigInteger(63, SecureRandom()).add(BigInteger.ONE))
                    .build(),
            )
        }.generateKeyPair()
    }

    /** The same port every time when it is free, so the address stays the one the browser knows. */
    private fun listen(at: InetAddress): ServerSocket {
        fun on(port: Int) = ServerSocket().also {
            try {
                it.reuseAddress = true
                it.bind(InetSocketAddress(at, port))
            } catch (e: IOException) {
                it.close()
                throw e
            }
        }
        return try { on(PORT) } catch (_: IOException) { on(0) }
    }

    /** Newest first. */
    fun sent(): List<Sent> = if (!log.exists()) emptyList() else synchronized(lock) { log.readLines() }.mapNotNull { l ->
        runCatching { JSONObject(l).let { Sent(it.getLong("at"), it.getString("what"), it.getString("to"), it.getLong("bytes"), it.optBoolean("text"), it.optBoolean("backup")) } }.getOrNull()
    }.asReversed()

    private var shelf: Pair<Pairing, Door>? = null

    /**
     * One request about the backup that the computer keeps. Whoever sends a recording this way calls [note] once before it.
     * [data] is already closed, unless the owner did not want that.
     */
    fun shelf(method: String, path: String, data: ByteArray? = null, sha: String? = null, cancelled: () -> Boolean = { false }): ByteArray {
        val p = home ?: throw Away()
        val door = shelf?.takeIf { it.first == p }?.second ?: Door(Paired(p), ::nearby, { if (atHome(it)) Where.HOME else Where.NEVER }).also { shelf = p to it }
        val r = try {
            door(Ask(method, "https://${Door.HOME}:${p.port}/shelf$path", mapOf("Authorization" to "Bearer ${p.secret}") + if (sha == null) emptyMap() else mapOf("X-Sha" to sha), data), cancelled)
        } catch (e: IOException) {
            throw shelfFailed(e)
        }
        return when (r.code) { 200 -> r.body; 401 -> throw Stranger(); else -> throw Refused(r.code) }
    }

    /** The way to a place that keeps a backup, and to nowhere else. Whoever sends a recording this way calls [note] once before it. */
    fun door(to: To, cancelled: () -> Boolean = { false }): (Ask) -> Reply = Door(to, ::nearby).let { d -> { ask -> d(ask, cancelled) } }

    /** The fingerprint of the certificate that a server shows, for the owner to compare. The server gets nothing. */
    fun print(site: Site, cancelled: () -> Boolean = { false }): String = Door(site, ::nearby).print(cancelled)

    private val signs = ctx.getSharedPreferences("places", Context.MODE_PRIVATE)
    private val signSafe = Safe("places")

    /** What signs in to one place, closed. */
    fun keep(id: String, what: Map<String, String>) = signs.edit().putString(id, signSafe.seal(JSONObject(what).toString())).apply()
    /** Null when there is nothing, or when it came from another phone and cannot be opened here. */
    fun kept(id: String): Map<String, String>? = signs.getString(id, null)?.let { s -> runCatching { JSONObject(signSafe.open(s)).let { o -> o.keys().asSequence().associateWith(o::getString) } }.getOrNull() }
    fun drop(id: String) = signs.edit().remove(id).apply()

    /** An address that the owner approved for a rule. Rules know only the [id], so the address, which often has a secret in it, stays closed in here. */
    data class Hook(val id: String, val host: String, /** The owner also agreed that what was said is sent there. */ val text: Boolean)

    private val hooks = ctx.getSharedPreferences("hooks", Context.MODE_PRIVATE)
    private val hookTexts = ctx.getSharedPreferences("hooks-text", Context.MODE_PRIVATE)
    private val hookSafe = Safe("hooks")

    fun hooks(): List<Hook> = hooks.all.keys.sorted().mapNotNull { id -> address(id)?.let { Hook(id, URI(it).host, hookTexts.getBoolean(id, false)) } }
    private fun address(id: String): String? = hooks.getString(id, null)?.let { runCatching { hookSafe.open(it) }.getOrNull() }

    /** Only the owner calls this, after seeing what will be sent. Null when the address will not do. */
    fun approve(address: String, text: Boolean): Hook? {
        val u = hookAddress(address) ?: return null
        hooks().firstOrNull { address(it.id) == u.toString() }?.let { return if (text) approveText(it) else it }
        val id = java.util.UUID.randomUUID().toString().take(8)
        hooks.edit().putString(id, hookSafe.seal(u.toString())).apply()
        return Hook(id, u.host, false).let { if (text) approveText(it) else it }
    }

    /** The address was approved for the details only, and now the owner saw what else will be sent. */
    fun approveText(h: Hook): Hook = h.copy(text = true).also { hookTexts.edit().putBoolean(h.id, true).apply() }

    fun forbid(id: String) {
        hooks.edit().remove(id).apply()
        hookTexts.edit().remove(id).apply()
    }

    /** Tells one approved address about a recording. */
    fun tell(id: String, what: String, body: JSONObject) {
        val to = address(id) ?: throw Blocked()
        if (body.has("text") && !hookTexts.getBoolean(id, false)) throw Blocked()
        val data = body.toString().toByteArray()
        note(Sent(System.currentTimeMillis(), what, URI(to).host, data.size.toLong(), text = true))
        post(to, data)
    }

    /** Something asked for an address that is not allowed. */
    class Blocked : IOException("gate: blocked")

    fun note(s: Sent) = synchronized(lock) {
        log.appendText(JSONObject().put("at", s.at).put("what", s.what).put("to", s.to).put("bytes", s.bytes).put("text", s.text).put("backup", s.backup).toString() + "\n")
        if (log.length() > 1 shl 20) log.writeAtomically(log.readLines().takeLast(4000).joinToString("\n", postfix = "\n"))
    }

    private fun connect(p: Pairing, path: String, prepare: (HttpsURLConnection) -> Unit): HttpsURLConnection {
        if (!nearby()) throw NotAllowed()
        var last: Exception? = null
        var changed = false // one of the addresses answered with another certificate
        for (a in Door.addresses(p).filter(::atHome)) {
            // Straight to the address that was checked, so a name cannot lead elsewhere in between, and never through a proxy.
            val at = if (a is Inet4Address) a.hostAddress else "[${a.hostAddress}]"
            val c = URL("https://$at:${p.port}$path").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
            c.sslSocketFactory = Door.secure(Door.only(p.print), "TLSv1.3")
            c.setHostnameVerifier { _, _ -> true } // the certificate itself was compared, which says more than a name
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 3_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer ${p.secret}")
            try {
                prepare(c)
                c.connect()
                if (!c.doOutput) answer(c)
                return c
            } catch (e: Exception) {
                c.disconnect()
                if (e is Stranger || e is Refused) throw e
                if (Door.mismatch(e)) changed = true
                last = e
            }
        }
        throw if (changed) Untrusted(clock = false) else Away(last)
    }

    private fun answer(c: HttpsURLConnection) = when (val code = c.responseCode) {
        200 -> {}
        401 -> throw Stranger()
        else -> throw Refused(code)
    }

    companion object {
        private const val KEY = "home"
        private const val SERVE = "transfer"
        private const val PORT = 8765
        private const val STILL = 60_000L
        private val lock = Any()

        /** A whole https address, with no name and password in it. Null for anything else. */
        fun hookAddress(s: String): URI? = runCatching { URI(s.trim()) }.getOrNull()?.takeIf { it.scheme.equals("https", true) && !it.host.isNullOrEmpty() && it.rawUserInfo == null && it.rawFragment == null && s.length <= 2000 }

        /** Sends, and reads nothing but whether it arrived. Nobody is sent on to another address. */
        internal fun post(url: String, data: ByteArray, secure: javax.net.ssl.SSLSocketFactory? = null) {
            val c = URL(url).openConnection() as HttpsURLConnection
            try {
                secure?.let { c.sslSocketFactory = it }
                c.requestMethod = "POST"
                c.instanceFollowRedirects = false
                c.useCaches = false
                c.connectTimeout = 10_000
                c.readTimeout = 30_000
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.setRequestProperty("User-Agent", "Hed")
                c.doOutput = true
                c.setFixedLengthStreamingMode(data.size)
                c.outputStream.use { it.write(data) }
                if (c.responseCode !in 200..299) throw Refused(c.responseCode)
            } finally {
                c.disconnect()
            }
        }

        /** What reaches the owner. Only a way that broke, or an answer that makes no sense, is [Away]. */
        internal fun whatFailed(e: Exception): Exception = when (e) {
            is Stranger, is Refused, is HomeFailed, is Untrusted, is NotAllowed, is Away -> e
            is Unread -> e.cause as Exception
            else -> Away(e)
        }

        /** The same for the backup. */
        internal fun shelfFailed(e: IOException): IOException = if (e is NotAllowed || e is Untrusted) e else Away(e)

        /** Whether [a] is in the part of the network where [b] is: the first [prefix] bits of the two are the same. */
        internal fun sameNet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
            val x = a.address
            val y = b.address
            return x.size == y.size && prefix in 1..x.size * 8 && (0 until prefix).all { (x[it / 8].toInt() xor y[it / 8].toInt()) and (0x80 ushr it % 8) == 0 }
        }

        /** Addresses that exist only inside a home or an office. Nothing on the internet has one. */
        fun atHome(a: InetAddress): Boolean = a is Inet4Address && a.isSiteLocalAddress || a.address.size == 16 && a.address[0].toInt() and 0xfe == 0xfc
    }
}

/** Tells when one write has waited longer than [limit] milliseconds to be taken. What happens between writes does not count. */
internal class Stall(private val limit: Long, private val clock: () -> Long = System::nanoTime) {
    @Volatile private var since: Long? = null
    fun begin() { since = clock() }
    fun end() { since = null }
    fun during(write: () -> Unit) {
        begin()
        write()
        end()
    }
    fun stuck() = since?.let { clock() - it > limit * 1_000_000 } == true
}

/** Runs [then] from the moment [asked] turns true, and again until the result is called: what has to stop may not have begun yet. */
internal fun whenever(asked: () -> Boolean, then: () -> Unit): () -> Unit {
    val t = Thread {
        try {
            while (true) {
                if (asked()) runCatching(then)
                Thread.sleep(200)
            }
        } catch (_: InterruptedException) {
        }
    }.apply { start() }
    return { t.interrupt() }
}
