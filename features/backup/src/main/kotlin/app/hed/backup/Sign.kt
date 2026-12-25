package app.hed.backup

import app.hed.text.Ask
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val AT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

/** The request with the signature that S3 asks for (version 4). It is over all of the headers and the fingerprint of the whole body, and good for a few minutes. The key itself is never sent. */
internal fun signed(ask: Ask, id: String, key: String, region: String, now: Long): Ask {
    val at = AT.format(Instant.ofEpochMilli(now))
    val body = Vault.sha(ask.body ?: ByteArray(0))
    val headers = ask.headers + mapOf("x-amz-content-sha256" to body, "x-amz-date" to at)

    val url = ask.url.substringAfter("://")
    val host = url.substringBefore('/')
    val (path, query) = url.removePrefix(host).let { it.substringBefore('?') to it.substringAfter('?', "") }
    val all = (headers.mapKeys { it.key.lowercase() } + ("host" to host)).toSortedMap()
    val names = all.keys.joinToString(";")
    val request = listOf(
        ask.method,
        path.split('/').joinToString("/") { escaped(unescaped(it)) },
        query.split('&').filter(String::isNotEmpty).map { it.substringBefore('=') to it.substringAfter('=', "") }.sortedWith(compareBy({ it.first }, { it.second })).joinToString("&") { "${it.first}=${it.second}" },
        all.entries.joinToString("") { "${it.key}:${it.value.trim()}\n" },
        names,
        body,
    ).joinToString("\n")

    val scope = listOf(at.take(8), region, "s3", "aws4_request")
    val what = listOf("AWS4-HMAC-SHA256", at, scope.joinToString("/"), Vault.sha(request.toByteArray())).joinToString("\n")
    val signature = Vault.hex(mac(scope.fold("AWS4$key".toByteArray(), ::mac), what))
    return Ask(ask.method, ask.url, headers + ("Authorization" to "AWS4-HMAC-SHA256 Credential=$id/${scope.joinToString("/")},SignedHeaders=$names,Signature=$signature"), ask.body, ask.most)
}

private fun mac(key: ByteArray, what: String): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(what.toByteArray())
