package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TreeMap

/** What servers do differently, against a small one that does as it is told. RealTest has a real one, which also checks the signatures. */
class S3Test {
    private val v = "ab".repeat(16)
    private val typed = mapOf(ADDRESS to "https://s3.example", S3.BUCKET to "voice", S3.REGION to "here-1", S3.KEY_ID to "TESTONLY1", S3.KEY to "test-only")
    private val none = byteArrayOf()
    private fun error(code: Int, name: String, more: String = "") = Reply(code, "<?xml version='1.0'?><Error><Code>$name</Code><Message>x</Message>$more</Error>".toByteArray())

    /** Keeps files the way S3 does. [says]: an answer instead of its own, or null. */
    private inner class Cloud(var says: (Ask) -> Reply? = { null }) : AutoCloseable {
        val files = TreeMap<String, ByteArray>()
        private val local = Local { a ->
            val name = unescaped(a.url.substringBefore('?').removePrefix("/voice/"))
            says(a) ?: when (a.method) {
                "PUT" -> { files[name] = a.body!!; Reply(200, none) }
                "DELETE" -> { files.remove(name); Reply(204, none) }
                else -> if (name.isNotEmpty()) files[name]?.let { Reply(200, it) } ?: error(404, "NoSuchKey") else {
                    val q = a.url.substringAfter('?').split('&').associate { it.substringBefore('=') to unescaped(it.substringAfter('=')) }
                    val all = files.keys.filter { it.startsWith(q.getValue("prefix")) && it > q["continuation-token"].orEmpty() }
                    val inside = if (q["delimiter"] == null) all.take(7).joinToString("") { "<Contents><Key>${it.replace("&", "&amp;")}</Key><Size>${files.getValue(it).size}</Size></Contents>" }
                    else all.map { q.getValue("prefix") + it.removePrefix(q.getValue("prefix")).substringBefore('/') + "/" }.distinct().joinToString("") { "<CommonPrefixes><Prefix>${it.replace("&", "&amp;")}</Prefix></CommonPrefixes>" }
                    val more = q["delimiter"] == null && all.size > 7
                    Reply(200, "<?xml version='1.0'?><ListBucketResult xmlns='http://s3.amazonaws.com/doc/2006-03-01/'><IsTruncated>$more</IsTruncated>${if (more) "<NextContinuationToken>${all[6].replace("&", "&amp;")}</NextContinuationToken>" else ""}$inside</ListBucketResult>".toByteArray())
                }
            }
        }
        val got get() = local.got
        val line = line(local.ask, typed::getValue) { _, _ -> }
        fun open(settings: Map<String, String> = typed) = S3.open("s3-1", settings, line)
        override fun close() = local.close()
    }
    private fun why(what: () -> Unit) = try { what(); null } catch (e: Place.Refused) { e.why }

    @Test fun `it keeps the contract`() {
        for (folder in listOf("Hed", "", "גיבוי & עוד/100%+")) Cloud().use { c -> contract { c.open(typed + (WITHIN to folder)) } }
    }

    /** The examples of Amazon itself, with the made-up key of its guide: "Authenticating Requests: Using the Authorization Header". */
    @Test fun `the signature is the one in the guide`() {
        fun sign(method: String, path: String, headers: Map<String, String> = emptyMap(), body: String? = null) =
            signed(Ask(method, "https://examplebucket.s3.amazonaws.com/$path", headers, body?.toByteArray()), "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", "us-east-1", 1_369_353_600_000).headers
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request,SignedHeaders=host;range;x-amz-content-sha256;x-amz-date,Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41",
            sign("GET", "test.txt", mapOf("Range" to "bytes=0-9"))["Authorization"],
        )
        fun only(h: Map<String, String>) = h.getValue("Authorization").substringAfterLast('=')
        val put = sign("PUT", "test%24file.text", mapOf("Date" to "Fri, 24 May 2013 00:00:00 GMT", "x-amz-storage-class" to "REDUCED_REDUNDANCY"), "Welcome to Amazon S3.")
        assertEquals("98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd", only(put))
        assertEquals("44ce7dd67c959e0d3524ffac1771dfbba87d2b6b4b4e99e42034a8b803f8b072", put["x-amz-content-sha256"])
        assertEquals("20130524T000000Z", put["x-amz-date"])
        assertEquals("the same however it is escaped", only(put), only(sign("PUT", "test\$file.text", mapOf("Date" to "Fri, 24 May 2013 00:00:00 GMT", "x-amz-storage-class" to "REDUCED_REDUNDANCY"), "Welcome to Amazon S3.")))
        assertEquals("fea454ca298b7da1c68078a5d1bdbfbbe0d65c699e0f91ac7a200a0136783543", only(sign("GET", "?lifecycle")))
        assertEquals("34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7", only(sign("GET", "?max-keys=2&prefix=J")))
        assertEquals("34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7", only(sign("GET", "?prefix=J&max-keys=2")))
    }

    @Test fun `two fingerprints go along and none of the newer ones`() = Cloud().use { c ->
        c.open().put(v, "about", byteArrayOf(1, 2, 3))
        val put = c.got.single { it.method == "PUT" }
        assertEquals(Vault.sha(byteArrayOf(1, 2, 3)), put.headers["x-amz-content-sha256"])
        assertEquals("Uonfc331cyb83SJZevsfrA==", put.headers["content-md5"])
        assertTrue(c.got.none { a -> a.headers.keys.any { "checksum" in it } })
        assertTrue("host;x-amz-content-sha256;x-amz-date" in put.headers.getValue("authorization") && "content-md5;" in put.headers.getValue("authorization"))
        assertEquals("and it is read back", listOf("PUT", "GET"), c.got.map { it.method })
        assertTrue(c.open().heavy)
    }

    @Test fun `a file that arrived damaged is not left there`() = Cloud().use { c ->
        c.says = { a -> if (a.method == "PUT") { c.files["Hed/$v/about"] = byteArrayOf(7); Reply(200, none) } else null }
        assertEquals(Place.Why.BROKEN, why { c.open().put(v, "about", byteArrayOf(1)) })
        assertTrue(c.files.isEmpty())
        c.says = { a -> if (a.method == "PUT") Reply(200, none) else null }
        assertEquals("it says yes and keeps nothing", Place.Why.BROKEN, why { c.open().put(v, "about", byteArrayOf(1)) })
    }

    @Test fun `a wrong region is taken from the answer`() = Cloud().use { c ->
        fun of(a: Ask) = a.headers.getValue("authorization").substringAfter('/').split('/')[1]
        c.says = { a -> if (of(a) != "garage") error(400, "AuthorizationHeaderMalformed", "<Region>garage</Region>") else null }
        val p = c.open()
        p.put(v, "about", byteArrayOf(1))
        assertArrayEquals(byteArrayOf(1), p.get(v, "about"))
        assertEquals("it asks only once", listOf("here-1", "garage", "garage", "garage"), c.got.map(::of))
        c.got.clear()
        for (bad in listOf("", "<Region>here-1</Region>", "<Region>a/b,c</Region>")) {
            c.says = { error(400, "AuthorizationHeaderMalformed", bad) }
            assertEquals(Place.Why.SIGN_IN, why { c.open().list(v) })
        }
        assertEquals(3, c.got.size)
        c.says = { error(301, "PermanentRedirect", "<Endpoint>s3.eu-west-1.amazonaws.com</Endpoint>") }
        assertEquals("another address is for the owner to type", Place.Why.MOVED, why { c.open().list(v) })
    }

    @Test fun `what a server answers is a reason that the owner can understand`() = Cloud().use { c ->
        fun said(r: Reply) = c.run { says = { r }; why { open().put(v, "about", byteArrayOf(1)) }.also { w -> assertEquals(w, why { open().list(v) }) } }
        for (n in listOf("InvalidAccessKeyId", "SignatureDoesNotMatch", "AccessDenied")) assertEquals(n, Place.Why.SIGN_IN, said(error(403, n)))
        assertEquals(Place.Why.SIGN_IN, said(error(400, "ExpiredToken")))
        assertEquals(Place.Why.SIGN_IN, said(Reply(400, "<Error><Code>InvalidArgument</Code><Message>Credential access key has length 9, should be 32</Message></Error>".toByteArray())))
        assertEquals(Place.Why.BROKEN, said(error(400, "InvalidArgument")))
        assertEquals(Place.Why.NO_FOLDER, said(error(400, "InvalidBucketName")))
        assertEquals(Place.Why.CLOCK, said(error(403, "RequestTimeTooSkewed")))
        assertEquals("also when it does not say so", Place.Why.CLOCK, why { S3.open("x", typed, line({ Reply(403, none, mapOf("date" to "Sun, 06 Nov 1994 08:49:37 GMT")) }, { "x" }) { _, _ -> }).vaults() })
        assertEquals(Place.Why.NO_FOLDER, said(error(404, "NoSuchBucket")))
        assertEquals(Place.Why.FULL, said(error(403, "QuotaExceeded")))
        assertEquals(Place.Why.FULL, said(error(507, "XMinioStorageFull")))
        assertEquals(Place.Why.FULL, said(Reply(403, "<Error><Code>AccessDenied</Code><Message>Cannot upload files, storage cap exceeded.</Message></Error>".toByteArray())))
        assertEquals(Place.Why.TOO_LARGE, said(error(400, "EntityTooLarge")))
        assertEquals("sent again", Place.Why.BROKEN, said(error(400, "BadDigest")))
        assertEquals(Place.Why.LATER, said(error(503, "SlowDown")))
        assertEquals(Place.Why.BROKEN, said(error(500, "InternalError")))
        c.says = { error(404, "NoSuchBucket") }
        assertEquals("not a file that is gone", Place.Why.NO_FOLDER, why { c.open().get(v, "about") })
        assertEquals(Place.Why.NO_FOLDER, why { c.open().remove(v, "about") })
        c.says = { Reply(200, "<!DOCTYPE html><html></html>".toByteArray()) }
        assertEquals("a page for people", Place.Why.MOVED, why { c.open().vaults() })
    }

    @Test fun `half a list is not a list`() = Cloud().use { c ->
        fun page(more: String) = { _: Ask -> Reply(200, "<ListBucketResult><IsTruncated>true</IsTruncated>$more</ListBucketResult>".toByteArray()) }
        c.says = page("")
        assertEquals(Place.Why.BROKEN, why { c.open().list(v) })
        c.says = page("<NextContinuationToken></NextContinuationToken>")
        assertEquals(Place.Why.BROKEN, why { c.open().list(v) })
        c.says = page("<NextContinuationToken>a</NextContinuationToken>")
        assertEquals("round and round", Place.Why.BROKEN, why { c.open().list(v) })
        assertEquals(4, c.got.size)
        c.says = { Reply(200, "<ListBucketResult><IsTruncated>false</IsTruncated><Contents>".toByteArray()) }
        assertEquals(Place.Why.BROKEN, why { c.open().list(v) })
    }

    // What the owner types

    @Test fun `what was typed is checked before anything is sent`() {
        assertEquals(emptySet<String>(), S3.wrong(typed))
        assertEquals(setOf(ADDRESS, S3.BUCKET), S3.wrong(emptyMap()))
        for (b in listOf("", "a", "a/b", "../x", "a..b", "x y", "-ab", "דלי", "a?b")) assertEquals(b, setOf(S3.BUCKET), S3.wrong(typed + (S3.BUCKET to b)))
        for (r in listOf("a/b", "a b", "אזור")) assertEquals(r, setOf(S3.REGION), S3.wrong(typed + (S3.REGION to r)))
        for (i in listOf("", "a/b", "a,b", "a b", "מפתח")) assertEquals(i, setOf(S3.KEY_ID), S3.wrong(typed + (S3.KEY_ID to i)))
        assertEquals(setOf(S3.KEY), S3.wrong(typed + (S3.KEY to " ")))
        assertEquals(setOf(WITHIN), S3.wrong(typed + (WITHIN to "../a")))
        assertEquals("they often come with a space from where they were copied", emptySet<String>(), S3.wrong(typed + mapOf(S3.KEY_ID to " TESTONLY1 ", S3.BUCKET to "voice ", S3.REGION to "")))
        assertNull(S3.to(typed + (S3.BUCKET to "a/b")))
    }

    @Test fun `the address goes down to the bucket, before or after the name of the server`() {
        fun to(vararg p: Pair<String, String>) = S3.to(typed + p)!!.base
        val host = S3.STYLE to S3.HOST
        assertEquals("https://s3.example/voice/", to())
        assertEquals("https://voice.s3.example/", to(host))
        assertEquals("https://voice.s3.example:9000/x/", to(host, ADDRESS to "https://s3.example:9000/x"))
        assertEquals("a dot would break the certificate", "https://s3.example/my.voice/", to(host, S3.BUCKET to "my.voice"))
        for (n in listOf("192.168.1.5:9000", "[fd00::1]:9000")) assertEquals("https://$n/voice/", to(host, ADDRESS to n))
        assertTrue(S3.to(typed + (AT_HOME to "1"))!!.home)
        assertEquals("ab".repeat(32), S3.to(typed + (PRINT to "ab".repeat(32)))!!.print)
        // Another way to write it, or another key, is not another place.
        assertEquals(S3.same(typed), S3.same(typed + mapOf(host, S3.REGION to "x", S3.KEY_ID to "OTHER", ADDRESS to "S3.example/")))
        for (o in listOf(S3.BUCKET to "other", WITHIN to "other", ADDRESS to "https://s4.example")) assertNotEquals(S3.same(typed), S3.same(typed + o))
    }

    @Test fun `for a service that is known one word is enough`() {
        fun of(s: S3.Known, t: String) = s.settings(t, "voice")
        for (t in listOf("eu-central-003", " EU-central-003 ", "s3.eu-central-003.backblazeb2.com", "https://s3.eu-central-003.backblazeb2.com/", "voice.s3.eu-central-003.backblazeb2.com"))
            assertEquals(t, mapOf(ADDRESS to "https://s3.eu-central-003.backblazeb2.com", S3.REGION to "eu-central-003", S3.BUCKET to "voice", WITHIN to "Hed"), of(S3.Known.B2, t))
        val account = "0123456789abcdef".repeat(2)
        assertEquals("https://$account.r2.cloudflarestorage.com" to "auto", of(S3.Known.R2, "https://$account.r2.cloudflarestorage.com/voice")!!.let { it[ADDRESS] to it[S3.REGION] })
        assertEquals("https://$account.eu.r2.cloudflarestorage.com", of(S3.Known.R2, "$account.eu")!![ADDRESS])
        assertEquals("https://s3.eu-west-1.wasabisys.com", of(S3.Known.WASABI, "eu-west-1")!![ADDRESS])
        assertEquals("https://voice.s3.il-central-1.amazonaws.com/", S3.to(of(S3.Known.AWS, "il-central-1")!!)!!.base)
        for ((s, t) in listOf(S3.Known.B2 to "", S3.Known.B2 to "s3", S3.Known.AWS to "s3.amazonaws.com", S3.Known.R2 to "voice", S3.Known.WASABI to "s3.eu-west-1.amazonaws.com", S3.Known.AWS to "a b")) assertNull(t, of(s, t))
        S3.Known.entries.forEach { s -> assertFalse(s.title.isEmpty()) }
    }
}
