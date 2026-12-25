package app.hed.backup

import app.hed.text.Ask
import app.hed.text.Reply

/** Sends with a permission that lives for hours at most. When it is over, a new one is asked for once. It is only in memory and never written down. [renew]: gets the one that did not do, or null when there was none. */
internal class Permit(private val ask: (Ask) -> Reply, private val renew: (old: String?) -> String) {
    private var token: String? = null

    fun send(a: Ask): Reply {
        val first = token ?: renew(null)
        token = first
        val r = with(a, first)
        if (r.code != 401) return r
        token = null
        return with(a, renew(first).also { token = it })
    }

    private fun with(a: Ask, token: String) = ask(Ask(a.method, a.url, a.headers + ("Authorization" to "Bearer $token"), a.body, a.most))
}
