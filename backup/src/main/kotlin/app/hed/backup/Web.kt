package app.hed.backup

import app.hed.text.Reply
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import javax.xml.parsers.SAXParserFactory

// What Dav and S3 have in common: names that become a part of an address, and answers in XML.

/** The setting that names the folder of the backups there. Without it they go into [DrivePlace.NAME], and when it is empty straight to the address. */
const val WITHIN = "folder"

/** That folder, one name after the other. Null when there is something in it that means more than a name. */
internal fun within(settings: Map<String, String>): List<String>? = (settings[WITHIN] ?: DrivePlace.NAME).takeIf { it.length <= 300 }?.split('/')?.map(String::trim)?.filter(String::isNotEmpty)
    ?.takeIf { all -> all.none { it == "." || it == ".." || '\\' in it || it.any(Char::isISOControl) } }

/** Names of files that can be ours. Whatever else is there is left alone. */
internal val OURS = Regex("[0-9a-z-]{1,100}")

/** Everything but plain letters and digits becomes numbers, so all servers understand the same. */
internal fun escaped(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
/** Some servers do not escape what they should, and then it is taken as it is. */
internal fun unescaped(name: String): String = try { URLDecoder.decode(name.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { name }

/** A part of an answer in XML. Every server calls the namespaces something else, so only the names count. */
internal class Xml private constructor(val name: String) {
    private var inside: ArrayList<Xml>? = null
    private var said: StringBuilder? = null
    val text get() = said?.trim()?.toString().orEmpty()
    operator fun get(name: String): Xml? = inside?.firstOrNull { it.name == name }
    fun all(name: String): List<Xml> = inside.orEmpty().filter { it.name == name }

    companion object {
        /** [take] gets the parts of the first level that are called [each], one after the other, and they are not kept: there may be many thousands. */
        fun read(b: ByteArray, each: String? = null, take: (Xml) -> Unit = {}): Xml {
            val s = String(b).removePrefix("\uFEFF")
            // No server has to say these, and with them an answer makes its reader open files or run out of memory.
            if ("<!DOCTYPE" in s || "<!ENTITY" in s) throw SAXException()
            var first: Xml? = null
            val open = ArrayDeque<Xml>()
            SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().parse(InputSource(StringReader(s)), object : DefaultHandler() {
                override fun startElement(uri: String?, local: String, full: String?, more: Attributes?) = open.addLast(Xml(local))
                override fun characters(c: CharArray, from: Int, n: Int) {
                    open.lastOrNull()?.run { (said ?: StringBuilder().also { said = it }).appendRange(c, from, from + n) }
                }
                override fun endElement(uri: String?, local: String?, full: String?) {
                    val x = open.removeLast()
                    val into = open.lastOrNull()
                    if (into == null) first = x else if (open.size == 1 && x.name == each) take(x) else (into.inside ?: ArrayList<Xml>().also { into.inside = it }) += x
                }
            })
            return first ?: throw SAXException()
        }
    }
}

/** An answer that begins with [name]. Anything else is a page for people, so the service is not at this address. */
internal fun Reply.xml(name: String, each: String? = null, take: (Xml) -> Unit = {}): Xml {
    val x = try { Xml.read(body, each, take) } catch (_: SAXException) { null }
    if (x?.name == name) return x
    throw Place.Refused(if (name in String(body, 0, minOf(body.size, 1000))) Place.Why.BROKEN else Place.Why.MOVED)
}
