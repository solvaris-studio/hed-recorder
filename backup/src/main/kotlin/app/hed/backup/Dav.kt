package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import java.io.IOException
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

/** WebDAV: Nextcloud, a disk at home that has a server in it, and many services. */
object Dav : Kind {
    /** Not one of the [secrets], because the files of another user are another place. */
    const val USER = "user"
    const val PASSWORD = "password"

    override val name = "dav"
    override val secrets = listOf(PASSWORD)

    /** The names of what was typed that will not do. The secrets are looked at only when they are there. */
    fun wrong(typed: Map<String, String>): Set<String> = setOfNotNull(
        ADDRESS.takeIf { site(typed) == null },
        USER.takeIf { user(typed).let { u -> u.isEmpty() || u.length > 200 || ':' in u || u.any(Char::isISOControl) } },
        PASSWORD.takeIf { typed[it]?.isEmpty() == true },
        WITHIN.takeIf { within(typed) == null },
    )

    private fun user(settings: Map<String, String>) = settings[USER].orEmpty().trim()
    override fun same(settings: Map<String, String>) = site(settings)?.base + within(settings).orEmpty().joinToString("") { "$it/" } + "\n" + user(settings)
    override fun to(settings: Map<String, String>) = if (wrong(settings).isEmpty()) site(settings) else null
    override fun open(id: String, settings: Map<String, String>, line: Line): Place = DavPlace(id, site(settings)!!.base, within(settings)!!, user(settings), line)

    /** The address of the files of one [user] in Nextcloud, from the one that opens it in a browser. */
    fun nextcloud(server: String, user: String): String {
        val s = server.trim()
        return if ("/remote.php/" in s) s else listOf("/index.php", "/apps/", "/login").fold(s) { a, end -> a.substringBefore(end) }.trimEnd('/') + "/remote.php/dav/files/${escaped(user.trim())}/"
    }
}

/**
 * [address] ends with a slash and is there already. The [folder] under it is made when something is sent.
 *
 * WebDAV has no way to ask what a file is like now, so what was sent is read back and compared. Until then it has another name, and a file with its own name is always whole.
 * Nextcloud counts the fingerprint of what it got, and of what is on its disk, so nothing has to come back. Neither gets to know the right one, so nobody can only repeat it.
 */
internal class DavPlace(override val id: String, private val address: String, private val folder: List<String>, private val user: String, private val line: Line) : Place {
    /** It counts fingerprints when it is asked to. Nextcloud says so with every list, since 24. */
    private var counts = false
    /** It gives a file another name, as far as is known. */
    private var moves = true
    private val made = HashSet<String>()
    /** What is left of sending that was cut off a while ago. */
    private val torn = LinkedHashSet<String>()

    private fun at(path: List<String>, file: String = "") = address + path.joinToString("") { escaped(it) + "/" } + escaped(file)

    /** [fine]: answers that are not yes, and that the caller understands. */
    private fun ask(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null, fine: (Int) -> Boolean = { false }): Reply {
        val sign = "Basic " + Base64.getEncoder().encodeToString("$user:${line.secret(Dav.PASSWORD)}".toByteArray())
        val r = line.ask(Ask(method, url, mapOf("Authorization" to sign) + headers, body))
        if (r.headers["dav"]?.contains("nextcloud-checksum-update") == true) counts = true
        return if (r.code in 200..299 || fine(r.code)) r else throw no(r)
    }

    private fun no(r: Reply): IOException = when (r.code) {
        // Here the clock of the phone has nothing to do with signing in.
        400 -> Place.Refused(Place.Why.BROKEN)
        401, 403 -> Place.Refused(Place.Why.SIGN_IN)
        404, 409, 410 -> Place.Refused(Place.Why.NO_FOLDER)
        // It does not know how to list files, so it is a server for something else.
        501 -> Place.Refused(Place.Why.MOVED)
        else -> r.refusal()
    }

    private class Item(val name: String, val folder: Boolean, private val props: List<Xml>) {
        fun prop(name: String) = props.firstNotNullOfOrNull { it[name]?.text?.ifEmpty { null } }
    }

    /** [now]: what time it is there. */
    private class Seen(val items: List<Item>, val now: Long)

    /** The folder at [url], and with [inside] also what is in it. Null when there is no such folder. */
    private fun look(url: String, inside: Boolean, vararg props: String): Seen? {
        val what = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/>${props.joinToString("") { "<d:$it/>" }}</d:prop></d:propfind>"""
        val r = ask("PROPFIND", url, mapOf("Depth" to if (inside) "1" else "0", "Content-Type" to "application/xml; charset=utf-8"), what.toByteArray(), GONE::contains)
        if (r.code in GONE) return null
        val all = ArrayList<Item>()
        r.xml("multistatus", "response") { x ->
            // A whole address or only the end of it, escaped or not. The last name is always ours.
            val name = x["href"]?.text.orEmpty().trimEnd('/').substringAfterLast('/')
            val of = x.all("propstat").mapNotNull { it["prop"] }
            if (x["status"]?.text?.contains(" 2") != false) all += Item(unescaped(name), of.any { it["resourcetype"]?.get("collection") != null }, of)
        }
        return Seen(all, time(r.headers["date"]).takeIf { it > 0 } ?: System.currentTimeMillis())
    }

    /** Nothing of ours is there yet. That is fine as long as there is something at the address itself. */
    private fun <T> nothing(what: T): T = if (look(address, false) != null) what else throw Place.Refused(Place.Why.MOVED)

    override val heavy get() = !counts

    override fun vaults(): List<String> = look(at(folder), true)?.items?.filter { it.folder && it.name.matches(Vault.ID) }?.map { it.name } ?: nothing(emptyList())

    override fun list(vault: String): Map<String, Long> {
        val seen = look(at(folder + vault), true, "getcontentlength", "getlastmodified") ?: return nothing(emptyMap())
        val (new, whole) = seen.items.filter { !it.folder && it.name.matches(OURS) }.partition { it.name.startsWith(NEW) }
        // Only looking: somebody may be sending one of them right now.
        torn += new.filter { FolderPlace.torn(time(it.prop("getlastmodified")), seen.now) }.map { at(folder + vault, it.name) }
        return whole.associate { it.name to (it.prop("getcontentlength")?.toLongOrNull() ?: -1) }
    }

    override fun put(vault: String, name: String, data: ByteArray): String {
        val into = folder + vault
        if (vault !in made) {
            make(into)
            made += vault
        }
        while (torn.isNotEmpty()) torn.first().let { torn -= it; try { drop(it) } catch (_: Place.Refused) { } }
        val to = at(into, name)
        // Nextcloud does the same by itself.
        if (moves && !counts) {
            val new = at(into, NEW + name)
            val there = send(new, data)
            if (move(new, to)) return there
            moves = false
            drop(new)
        }
        return send(to, data)
    }

    /** Returns the fingerprint of what arrived. */
    private fun send(url: String, data: ByteArray): String {
        val r = ask("PUT", url, mapOf("Content-Type" to "application/octet-stream", "X-Hash" to "sha256"), data)
        val there = r.headers["x-hash-sha256"]?.lowercase() ?: Vault.sha(read(url) ?: throw Place.Refused(Place.Why.BROKEN))
        if (there == Vault.sha(data)) return there
        drop(url)
        throw Place.Refused(Place.Why.BROKEN)
    }

    /** Null when it is gone. No copy on the way will do, only what is there. */
    private fun read(url: String): ByteArray? = ask("GET", url, mapOf("Cache-Control" to "no-cache"), null, GONE::contains).takeIf { it.code !in GONE }?.body

    /** False when it does not do that, or not all of it. */
    private fun move(from: String, to: String): Boolean = ask("MOVE", from, mapOf("Destination" to to, "Overwrite" to "T")) { it !in NOT_NOW }.code.let { it in 200..299 && it != 207 }

    private fun make(path: List<String>) {
        fun one() = ask("MKCOL", at(path)) { it !in NOT_NOW }
        var r = one()
        if ((r.code == 404 || r.code == 409) && path.size > 1) {
            make(path.dropLast(1))
            r = one()
        }
        // 405 says that it is there. Some say it in another way.
        if (r.code in 200..299 || r.code == 405 || look(at(path), false) != null) return
        nothing(Unit)
        throw no(r)
    }

    override fun get(vault: String, name: String): ByteArray = read(at(folder + vault, name)) ?: throw Vault.Damaged()

    override fun sha(vault: String, name: String): String? {
        val url = at(folder + vault, name)
        if (counts) {
            val r = ask("PATCH", url, mapOf("X-Recalculate-Hash" to "sha256")) { it !in NOT_NOW }
            if (r.code in GONE) return null
            if (r.code in 200..299) r.headers["oc-checksum"]?.lowercase()?.takeIf { it.startsWith("sha256:") }?.let { return it.substringAfter(':') }
        }
        return read(url)?.let(Vault::sha)
    }

    override fun remove(vault: String, name: String) = drop(at(folder + vault, name))
    private fun drop(url: String) { ask("DELETE", url, fine = GONE::contains) }

    override fun room(): Long? = look(at(folder), false, "quota-available-bytes")?.items?.firstOrNull()?.prop("quota-available-bytes")?.toLongOrNull()?.takeIf { it >= 0 }

    private companion object {
        /** Before the name of a file that is not whole yet. */
        const val NEW = "new-"
        val GONE = setOf(404, 410)
        /** The same answer would come to anything else, so there is no other way to try. */
        val NOT_NOW = setOf(401, 408, 423, 425, 429, 503, 507)

        /** 0 when it does not say. */
        fun time(s: String?): Long = try { ZonedDateTime.parse(s.orEmpty().trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() } catch (_: DateTimeException) { 0 }
    }
}
