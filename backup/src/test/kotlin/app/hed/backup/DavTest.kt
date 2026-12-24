package app.hed.backup

import app.hed.text.Reply
import app.hed.text.Site
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.TreeMap

/** What servers do differently, against a small one that does as it is told. RealTest has a real one. */
class DavTest {
    private val v = "ab".repeat(16)
    private val file = "cd".repeat(12) + "-p00000-" + "ef".repeat(8)
    private val typed = mapOf(ADDRESS to "https://cloud.example/dav/me", Dav.USER to "dana", Dav.PASSWORD to "test-only")

    /** Keeps files the way WebDAV does. [says]: an answer instead of its own, or null. */
    private class Cloud(val nextcloud: Boolean = false, var says: (String, String) -> Reply? = { _, _ -> null }) : AutoCloseable {
        val files = TreeMap<String, ByteArray>()
        val folders = sortedSetOf("/dav/me/")
        var spoils = 0
        var age = 0L
        private val yes = byteArrayOf()
        private val local = Local { a ->
            val u = a.url
            val features = if (nextcloud) mapOf("DAV" to "1, 3, extended-mkcol, nextcloud-checksum-update") else mapOf("DAV" to "1, 2")
            fun parent(x: String) = x.trimEnd('/').substringBeforeLast('/') + "/"
            says(a.method, u) ?: if (a.headers["authorization"] != "Basic ZGFuYTp0ZXN0LW9ubHk=") Reply(401, yes) else when (a.method) {
                "PROPFIND" -> if (u !in folders) Reply(404, yes) else Reply(207, list(listOf(u) + if (a.headers["depth"] == "1") (folders + files.keys).filter { it != u && parent(it) == u } else emptyList()), features)
                "MKCOL" -> Reply(if (u in folders) 405 else if (parent(u) !in folders) 409 else 201.also { folders += u }, yes)
                "PUT" -> if (parent(u) !in folders) Reply(409, yes) else {
                    val b = if (spoils-- > 0) a.body!!.clone().also { it[0]++ } else a.body!!
                    files[u] = b
                    Reply(201, yes, if (nextcloud && a.headers["x-hash"] == "sha256") mapOf("X-Hash-SHA256" to Vault.sha(b)) else emptyMap())
                }
                "MOVE" -> { val to = a.headers.getValue("destination").removePrefix("https://cloud.example"); files[to] = files.remove(u)!!; Reply(201, yes) }
                "PATCH" -> if (!nextcloud || a.headers["x-recalculate-hash"] != "sha256") Reply(501, yes) else files[u]?.let { Reply(204, yes, mapOf("OC-Checksum" to "SHA256:" + Vault.sha(it))) } ?: Reply(404, yes)
                "DELETE" -> Reply(if (files.remove(u) == null) 404 else 204, yes)
                "GET" -> files[u]?.let { Reply(200, it) } ?: Reply(404, yes)
                else -> Reply(501, yes)
            }
        }
        val got get() = local.got.map { "${it.method} ${it.url.substringAfterLast('/')}" }
        fun forget() = local.got.clear()
        private fun date(ago: Long) = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(ago))
        private fun list(all: List<String>) = all.joinToString("", """<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">""", "</D:multistatus>") {
            val of = if (it in files) "<D:resourcetype/><D:getcontentlength>${files.getValue(it).size}</D:getcontentlength><D:getlastmodified>${date(age)}</D:getlastmodified>" else "<D:resourcetype><D:collection/></D:resourcetype><D:quota-available-bytes>5000</D:quota-available-bytes>"
            "<D:response><D:href>$it</D:href><D:propstat><D:prop>$of</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"
        }.toByteArray()
        val line = line(local.ask, mapOf(Dav.PASSWORD to "test-only")::getValue) { _, _ -> }
        override fun close() = local.close()
    }
    private fun Cloud.open(settings: Map<String, String> = typed) = Dav.open("dav-1", settings, line)
    private fun Cloud.here() = files.keys.map { it.substringAfterLast('/') }
    private fun why(what: () -> Unit) = try { what(); null } catch (e: Place.Refused) { e.why }

    @Test fun `every sort of server keeps the contract`() {
        for (nextcloud in listOf(false, true)) Cloud(nextcloud).use { c -> contract { c.open() } }
        for (no in listOf(403, 404, 405, 412, 501, 502, 207)) Cloud(says = { m, _ -> if (m == "MOVE") Reply(no, byteArrayOf()) else null }).use { c ->
            contract { c.open() }
            assertTrue("$no", c.here().none { it.startsWith("new-") })
        }
    }

    @Test fun `a file has its own name only when it is whole`() = Cloud().use { c ->
        c.spoils = 1
        val p = c.open()
        assertEquals(Place.Why.BROKEN, why { p.put(v, file, byteArrayOf(1, 2, 3)) })
        assertEquals("what is damaged does not stay", emptyList<String>(), c.here())
        assertFalse(c.got.any { it.startsWith("MOVE") })
        c.forget()
        assertEquals(Vault.sha(byteArrayOf(1, 2, 3)), p.put(v, file, byteArrayOf(1, 2, 3)))
        assertEquals(listOf("PUT new-$file", "GET new-$file", "MOVE new-$file"), c.got)
        // Without renaming there is no other way than to write it where it belongs.
        c.says = { m, _ -> if (m == "MOVE") Reply(405, byteArrayOf()) else null }
        c.forget()
        p.put(v, file, byteArrayOf(4))
        p.put(v, "about", byteArrayOf(5))
        assertEquals(listOf("PUT new-$file", "GET new-$file", "MOVE new-$file", "DELETE new-$file", "PUT $file", "GET $file", "PUT about", "GET about"), c.got)
    }

    @Test fun `Nextcloud counts by itself, and is never told what to say`() = Cloud(nextcloud = true).use { c ->
        val p = c.open()
        assertTrue("until it says otherwise", p.heavy)
        assertEquals(emptyMap<String, Long>(), p.list(v))
        assertFalse(p.heavy)
        c.forget()
        p.put(v, file, byteArrayOf(1, 2, 3))
        assertEquals("the two folders are made once", listOf("MKCOL ", "MKCOL ", "MKCOL ", "PUT $file"), c.got)
        c.forget()
        p.put(v, file, byteArrayOf(1, 2, 3))
        assertEquals(Vault.sha(byteArrayOf(1, 2, 3)), p.sha(v, file))
        assertEquals(listOf("PUT $file", "PATCH $file"), c.got)
        c.spoils = 1
        assertEquals(Place.Why.BROKEN, why { p.put(v, file, byteArrayOf(1, 2, 3)) })
        assertNull(p.sha(v, file))
        // One that repeats what it heard has heard nothing.
        c.says = { m, _ -> if (m == "PUT") Reply(201, byteArrayOf(), mapOf("OC-Checksum" to "SHA256:" + Vault.sha(byteArrayOf(9)))) else null }
        assertEquals(Place.Why.BROKEN, why { p.put(v, file, byteArrayOf(9)) })
        // One that stopped counting has to send it.
        c.files["/dav/me/Hed/$v/$file"] = byteArrayOf(7)
        c.says = { m, _ -> if (m == "PATCH") Reply(500, byteArrayOf()) else null }
        assertEquals(Vault.sha(byteArrayOf(7)), p.sha(v, file))
    }

    @Test fun `only what was left over long ago is cleaned up, and only while sending`() = Cloud().use { c ->
        val p = c.open()
        p.put(v, "about", byteArrayOf(1))
        c.files["/dav/me/Hed/$v/new-$file"] = byteArrayOf(1)
        assertEquals(setOf("about"), p.list(v).keys)
        p.put(v, "holder", byteArrayOf(1))
        assertTrue("new-$file" in c.here())
        c.age = 100_000
        assertEquals(setOf("about", "holder"), p.list(v).keys)
        assertTrue("new-$file" in c.here())
        c.says = { m, u -> if (m == "DELETE" && "new-" in u) Reply(423, byteArrayOf()) else null }
        p.put(v, "holder", byteArrayOf(2))
        c.says = { _, _ -> null }
        p.list(v)
        p.put(v, "holder", byteArrayOf(3))
        assertEquals(setOf("about", "holder"), c.here().toSet())
    }

    @Test fun `what a server answers is a reason that the owner can understand`() = Cloud().use { c ->
        c.open().put(v, file, byteArrayOf(1))
        fun put(code: Int, at: String = "PUT") = c.run { says = { m, _ -> if (m == at) Reply(code, byteArrayOf()) else null }; why { open().put(v, file, byteArrayOf(2)) } }
        assertEquals(Place.Why.FULL, put(507))
        assertEquals(Place.Why.TOO_LARGE, put(413))
        for (code in listOf(423, 429, 503)) assertEquals(Place.Why.LATER, put(code))
        for (code in listOf(401, 403)) {
            assertEquals(Place.Why.SIGN_IN, put(code))
            val late = Reply(code, byteArrayOf(), mapOf("date" to "Sun, 06 Nov 1994 08:49:37 GMT"))
            assertEquals("the clock has nothing to do with it", Place.Why.SIGN_IN, why { Dav.open("x", typed, line({ late }, { "" }) { _, _ -> }).vaults() })
        }
        for (code in listOf(404, 409)) assertEquals(Place.Why.NO_FOLDER, put(code))
        for (code in listOf(400, 500)) assertEquals(Place.Why.BROKEN, put(code))
        assertEquals(Place.Why.MOVED, put(301))
        for (at in listOf("MKCOL", "MOVE")) assertEquals(listOf(Place.Why.SIGN_IN, Place.Why.LATER, Place.Why.FULL), listOf(401, 423, 507).map { put(it, at) })
        assertNull("some say in another way that a folder is there", put(403, "MKCOL"))
        assertArrayEquals(byteArrayOf(2), c.open().get(v, file))
        // This is no WebDAV.
        for (r in listOf(Reply(405, byteArrayOf()), Reply(501, byteArrayOf()), Reply(200, "<!DOCTYPE html><html/>".toByteArray()), Reply(302, byteArrayOf()))) {
            c.says = { m, _ -> if (m == "PROPFIND") r else null }
            assertEquals("${r.code}", Place.Why.MOVED, why { c.open().vaults() })
        }
        c.says = { _, _ -> Reply(207, "<d:multistatus xmlns:d='DAV:'><d:resp".toByteArray()) }
        assertEquals("half of a list is not a list", Place.Why.BROKEN, why { c.open().list(v) })
    }

    @Test fun `a full disk does not cost a recording that is there`() = Cloud().use { c ->
        val p = c.open()
        p.put(v, "about", byteArrayOf(1))
        c.says = { m, _ -> if (m == "PUT") Reply(507, byteArrayOf()) else null }
        assertEquals(Place.Why.FULL, why { p.put(v, "about", byteArrayOf(2)) })
        assertArrayEquals(byteArrayOf(1), p.get(v, "about"))
        assertEquals(5000L, p.room())
    }

    // Lists

    private fun listed(xml: String): Map<String, Long> = Dav.open("x", typed, line({ Reply(207, xml.toByteArray()) }, { "" }) { _, _ -> }).list(v)
    private fun response(href: String, prop: String, ns: String = "d") = "<$ns:response><$ns:href>$href</$ns:href><$ns:propstat><$ns:prop>$prop</$ns:prop><$ns:status>HTTP/1.1 200 OK</$ns:status></$ns:propstat></$ns:response>"

    @Test fun `every server writes a list in its own way`() {
        val size = "<d:getcontentlength>12</d:getcontentlength><d:resourcetype/>"
        for (href in listOf("/dav/me/Hed/$v/$file", "https://cloud.example/dav/me/Hed/$v/$file", "http://inside:8080/x/$file", "/dav/%d7%90 b+c/$v/${file.replace("-", "%2D")}", "/not escaped/שם/100%/$file", "\n  /dav/$file\n", "$file"))
            assertEquals(href, mapOf(file to 12L), listed("""<?xml version="1.0" encoding="UTF-8"?><d:multistatus xmlns:d="DAV:">${response(href, size)}</d:multistatus>"""))
        // Other prefixes, none at all, and one that stands for something else.
        assertEquals(mapOf(file to 12L), listed("<multistatus xmlns='DAV:'>${response(file, size).replace("d:", "")}</multistatus>"))
        assertEquals(mapOf(file to 12L), listed("\uFEFF<a:multistatus xmlns:a='DAV:' xmlns:d='urn:x'><!-- d: --><a:response><a:href><![CDATA[/x/$file]]></a:href><a:propstat><a:prop><a:resourcetype/><a:getcontentlength xmlns:b='urn:b' b:dt='int'>1&#50;</a:getcontentlength></a:prop></a:propstat></a:response></a:multistatus>"))
        // What it does not know comes separately, and folders and other files are none of ours.
        val more = response("/x/$v/", "<d:resourcetype><d:collection/></d:resourcetype>") + response("/x/$v/Thumbs.db", size) + response("/x/$v/..%2f..%2fabout", size) + response("/x/about", "<d:resourcetype/>") +
            "<d:response><d:href>/x/holder</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response><d:response><d:href>/x/$file</d:href><d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat><d:propstat><d:prop>$size</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        assertEquals(mapOf("about" to -1L, file to 12L), listed("<d:multistatus xmlns:d='DAV:'>$more</d:multistatus>"))
    }

    @Test fun `a list cannot make the phone read something else`() {
        for (evil in listOf("<!DOCTYPE d [<!ENTITY a SYSTEM 'file:///etc/hosts'>]>", "<!DOCTYPE d SYSTEM 'https://evil.example/x.dtd'>", "<!DOCTYPE d [<!ENTITY a 'aaaaaaaaaa'><!ENTITY b '&a;&a;&a;&a;'>]>"))
            assertEquals(Place.Why.BROKEN, why { listed("<?xml version='1.0'?>$evil<d:multistatus xmlns:d='DAV:'>${response("/x/$file", "<d:getcontentlength>1</d:getcontentlength>")}</d:multistatus>") })
        assertEquals("one that nobody explained", Place.Why.BROKEN, why { listed("<d:multistatus xmlns:d='DAV:'>${response("/x/&a;", "")}</d:multistatus>") })
        try { Xml.read(ByteArray(0)); fail() } catch (_: org.xml.sax.SAXException) { }
    }

    // What the owner types

    @Test fun `what was typed is checked before anything is sent`() {
        assertEquals(emptySet<String>(), Dav.wrong(typed))
        assertEquals(setOf(ADDRESS, Dav.USER), Dav.wrong(emptyMap()))
        for (a in listOf("", "http://nas.example", "https://me:pw@nas.example")) assertEquals(a, setOf(ADDRESS), Dav.wrong(typed + (ADDRESS to a)))
        for (u in listOf("", " ", "a:b", "a\nb")) assertEquals(u, setOf(Dav.USER), Dav.wrong(typed + (Dav.USER to u)))
        for (f in listOf("..", "a/../b", "a\\b", "a\u0000", "x".repeat(301))) assertEquals(f, setOf(WITHIN), Dav.wrong(typed + (WITHIN to f)))
        for (f in listOf("", "/", "Hed", " a b / c ", "גיבוי/100%")) assertEquals(f, emptySet<String>(), Dav.wrong(typed + (WITHIN to f)))
        assertEquals(setOf(Dav.PASSWORD), Dav.wrong(typed + (Dav.PASSWORD to "")))
        assertNull(Dav.to(typed + (Dav.USER to "")))
        assertEquals("https://cloud.example/dav/me/", Dav.to(typed)!!.base)
    }

    @Test fun `the same place stays the same however it is typed, and another user is another place`() {
        fun same(vararg p: Pair<String, String>) = Dav.same(typed + p)
        assertEquals(same(), same(ADDRESS to "Cloud.Example/dav/me/", WITHIN to "/Hed/", Dav.USER to " dana ", PRINT to "ab".repeat(32), AT_HOME to "1"))
        assertEquals(same(), same(ADDRESS to "https://cloud.example/dav/me/Hed", WITHIN to ""))
        assertNotEquals(same(), same(Dav.USER to "dan"))
        assertNotEquals(same(), same(WITHIN to "other"))
        assertNotEquals(same(), same(ADDRESS to "https://cloud.example:444/dav/me"))
    }

    @Test fun `the address of Nextcloud comes from the one in the browser`() {
        val to = "https://cloud.example/remote.php/dav/files/dana%20b/"
        for (s in listOf("cloud.example", "https://cloud.example/", "https://cloud.example/index.php/apps/files/", "https://cloud.example/apps/dashboard/", " https://cloud.example/login ")) assertEquals(s, to, Site.of(Dav.nextcloud(s, "dana b"))!!.base)
        assertEquals("https://x.example/cloud/remote.php/dav/files/a/", Dav.nextcloud("https://x.example/cloud", "a"))
        assertEquals("https://x.example/remote.php/webdav/", Dav.nextcloud("https://x.example/remote.php/webdav/", "a"))
    }
}
