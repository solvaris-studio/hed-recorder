package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import app.hed.text.Site
import org.xml.sax.SAXException
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/** Storage that speaks like Amazon S3. The bucket has to be there already: the app never makes one. */
object S3 : Kind {
    const val BUCKET = "bucket"
    /** Without it, or when it is wrong, the server says what it should have been. */
    const val REGION = "region"
    /** [HOST]: the name of the bucket goes in front of the address. Otherwise it goes after it, which every server of one's own understands. */
    const val STYLE = "style"
    const val HOST = "host"
    /** Both are made at the service, best for this bucket only. */
    const val KEY_ID = "id"
    const val KEY = "key"

    override val name = "s3"
    override val secrets = listOf(KEY_ID, KEY)

    /** Services where one word tells the whole address. For any other the owner types the address. */
    enum class Known(val title: String, private val before: String, private val after: String, private val word: Regex) {
        B2("Backblaze B2", "s3.", ".backblazeb2.com", AREA),
        /** The word is the number of the account. */
        R2("Cloudflare R2", "", ".r2.cloudflarestorage.com", Regex("[0-9a-f]{32}(\\.[a-z]+)?")),
        WASABI("Wasabi", "s3.", ".wasabisys.com", AREA),
        AWS("Amazon S3", "s3.", ".amazonaws.com", AREA);

        /** What was typed is the word, or the whole address the way the service shows it. Null when it is neither. */
        fun settings(typed: String, bucket: String, folder: String = DrivePlace.NAME): Map<String, String>? {
            val host = typed.trim().lowercase().substringAfter("://").substringBefore('/')
            val w = if (host.endsWith(after)) host.removeSuffix(after).let { if (before.isEmpty()) it else it.substringAfterLast(before) } else host
            if (!w.matches(word)) return null
            return mapOf(ADDRESS to "https://$before$w$after", REGION to if (this == R2) "auto" else w, BUCKET to bucket.trim(), WITHIN to folder) + if (this == AWS) mapOf(STYLE to HOST) else emptyMap()
        }
    }

    /** The names of what was typed that will not do. The secrets are looked at only when they are there. */
    fun wrong(typed: Map<String, String>): Set<String> = setOfNotNull(
        ADDRESS.takeIf { site(typed) == null },
        BUCKET.takeIf { !bucket(typed).matches(NAME) || ".." in bucket(typed) },
        REGION.takeIf { !region(typed).matches(PLAIN) },
        WITHIN.takeIf { within(typed) == null },
        KEY_ID.takeIf { typed[it]?.trim()?.matches(ID) == false },
        KEY.takeIf { typed[it]?.isBlank() == true },
    )

    private fun bucket(settings: Map<String, String>) = settings[BUCKET].orEmpty().trim()
    private fun region(settings: Map<String, String>) = settings[REGION]?.trim()?.ifEmpty { null } ?: "us-east-1"

    override fun same(settings: Map<String, String>) = site(settings)?.base + bucket(settings) + "/" + within(settings).orEmpty().joinToString("") { "$it/" }

    /** Down to the bucket, so a request to another one does not leave the phone. */
    override fun to(settings: Map<String, String>): Site? {
        if (wrong(settings).isNotEmpty()) return null
        val s = site(settings)!!
        val b = bucket(settings)
        // A dot would make it another name than the certificate has, and there is nothing in front of a number.
        val front = settings[STYLE] == HOST && b.matches(LABEL) && ':' !in s.host && s.host.any(Char::isLetter)
        return Site.of(if (front) "https://$b." + s.base.removePrefix("https://") else s.base + b, s.home, s.print)
    }

    override fun open(id: String, settings: Map<String, String>, line: Line): Place = S3Place(id, to(settings)!!.base, within(settings)!!, region(settings), line)

    private val AREA = Regex("[a-z]+(-[a-z0-9]+)+")
    private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{1,253}[A-Za-z0-9]")
    private val LABEL = Regex("[a-z0-9-]{3,63}")
    private val ID = Regex("[!-+.0-~-]{1,200}") // no comma and no slash
    /** What the server says about the region is used only when it looks like one. */
    internal val PLAIN = Regex("[A-Za-z0-9_-]{1,64}")
}

/**
 * [root] is the bucket, with a slash at the end. The names of the [folder] are only the beginning of every name, because there are no folders in here.
 *
 * A file is there whole or not at all, and the server compares it with two fingerprints that go along. It is read back all the same, because not every server really looks.
 * The newer kinds of checksums (x-amz-checksum) are not sent: some services refuse them, and others take a wrong one.
 */
internal class S3Place(override val id: String, private val root: String, folder: List<String>, private var region: String, private val line: Line, private val now: () -> Long = System::currentTimeMillis) : Place {
    private val folder = folder.joinToString("") { "$it/" }

    override val heavy get() = true

    private fun ask(method: String, name: String, query: Map<String, String> = emptyMap(), body: ByteArray? = null): Reply {
        val url = root + name.split('/').joinToString("/", transform = ::escaped) + if (query.isEmpty()) "" else query.entries.joinToString("&", "?") { "${it.key}=${escaped(it.value)}" }
        val headers = if (body == null) emptyMap() else mapOf("Content-Type" to "application/octet-stream", "Content-MD5" to Base64.getEncoder().encodeToString(MessageDigest.getInstance("MD5").digest(body)))
        fun send() = line.ask(signed(Ask(method, url, headers, body), line.secret(S3.KEY_ID).trim(), line.secret(S3.KEY).trim(), region, now()))
        val r = send()
        val other = said(r)?.takeIf { it["Code"]?.text == "AuthorizationHeaderMalformed" }?.get("Region")?.text
        if (other == null || other == region || !other.matches(S3.PLAIN)) return r
        region = other
        return send()
    }

    /** What it says about an error, or null when it is no error or says nothing. */
    private fun said(r: Reply): Xml? = if (r.code < 300) null else try { Xml.read(r.body).takeIf { it.name == "Error" } } catch (_: SAXException) { null }

    private fun Reply.ok() = also { if (code !in 200..299) throw no(this) }
    private fun no(r: Reply): IOException {
        val x = said(r)
        val code = x?.get("Code")?.text.orEmpty()
        val why = when {
            code == "RequestTimeTooSkewed" || code == "RequestExpired" -> Place.Why.CLOCK
            // Backblaze has no code for it.
            "QuotaExceeded" in code || "StorageFull" in code || "cap exceeded" in x?.get("Message")?.text.orEmpty() -> Place.Why.FULL
            // Cloudflare says the last one about a key that is not as long as its own.
            code in NOT_YOU || code == "InvalidArgument" && "access key" in x?.get("Message")?.text.orEmpty() -> Place.Why.SIGN_IN
            code == "EntityTooLarge" -> Place.Why.TOO_LARGE
            code == "InvalidBucketName" -> Place.Why.NO_FOLDER
            r.code == 404 -> Place.Why.NO_FOLDER // there is no such bucket
            else -> return r.refusal(now())
        }
        return Place.Refused(why)
    }

    /** All pages of a list. */
    private fun pages(prefix: String, only: Map<String, String> = emptyMap()): List<Xml> {
        val all = ArrayList<Xml>()
        var next: String? = null
        do {
            val x = ask("GET", "", mapOf("list-type" to "2", "prefix" to prefix) + only + (next?.let { mapOf("continuation-token" to it) } ?: emptyMap())).ok().xml("ListBucketResult")
            all += x
            val more = x["IsTruncated"]?.text.equals("true", true)
            val token = x["NextContinuationToken"]?.text?.ifEmpty { null }
            // A list that stops in the middle would look like files that are gone.
            if (more && (token == null || token == next)) throw Place.Refused(Place.Why.BROKEN)
            next = token.takeIf { more }
        } while (next != null)
        return all
    }

    override fun vaults(): List<String> = pages(folder, mapOf("delimiter" to "/")).flatMap { it.all("CommonPrefixes") }.mapNotNull { it["Prefix"]?.text?.removePrefix(folder)?.removeSuffix("/") }.filter { it.matches(Vault.ID) }

    override fun list(vault: String): Map<String, Long> = pages("$folder$vault/").flatMap { it.all("Contents") }
        .associate { it["Key"]?.text.orEmpty().removePrefix("$folder$vault/") to (it["Size"]?.text?.toLongOrNull() ?: -1) }.filterKeys { it.matches(OURS) }

    override fun put(vault: String, name: String, data: ByteArray): String {
        ask("PUT", "$folder$vault/$name", body = data).ok()
        val there = sha(vault, name)
        if (there == Vault.sha(data)) return there
        if (there != null) remove(vault, name)
        throw Place.Refused(Place.Why.BROKEN)
    }

    override fun get(vault: String, name: String): ByteArray {
        val r = ask("GET", "$folder$vault/$name")
        if (r.code == 404 && said(r)?.get("Code")?.text != "NoSuchBucket") throw Vault.Damaged()
        return r.ok().body
    }

    override fun sha(vault: String, name: String): String? = try { Vault.sha(get(vault, name)) } catch (_: Vault.Damaged) { null }

    override fun remove(vault: String, name: String) {
        val r = ask("DELETE", "$folder$vault/$name")
        if (r.code != 404 || said(r)?.get("Code")?.text == "NoSuchBucket") r.ok()
    }

    private companion object {
        val NOT_YOU = setOf("InvalidAccessKeyId", "SignatureDoesNotMatch", "AuthorizationHeaderMalformed", "ExpiredToken", "InvalidToken")
    }
}
