package app.hed.text

import app.hed.audio.Term
import app.hed.audio.Word
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException

class GateTest {
    private val print = "ab".repeat(32)
    private val secret = "s".repeat(43)
    private fun link(h: String = "192.168.1.7,pc.local", p: String = "47110", c: String = print, t: String = secret, n: String = "My-PC") = "hed://pair?h=$h&p=$p&c=$c&t=$t&n=$n"

    @Test fun `a good code is read`() {
        val p = Pairing.parse(link(h = "192.168.1.7%2Cpc.local"))!!
        assertEquals(listOf("192.168.1.7", "pc.local"), p.hosts)
        assertEquals(47110, p.port)
        assertEquals(p, Pairing.fromJson(p.toJson()))
        assertFalse(p.toString().contains(secret))
    }

    @Test fun `anything odd is refused`() {
        for (bad in listOf(
            "", "hed://pair", "https://pair?h=1.1.1.1", "hed://other?" + link().substringAfter('?'), link(h = ""), link(h = "a/b"), link(h = "a@b"), link(h = "a:80"),
            link(p = "0"), link(p = "70000"), link(p = "x"), link(c = "ab"), link(c = "zz".repeat(32)), link(t = "short"), link(t = secret + "%0d%0aX:1"), link(n = ""), link(n = "%E2%80%AE"),
        )) assertNull(bad, Pairing.parse(bad))
    }

    @Test fun `a name cannot play tricks on the screen`() = assertEquals("PCevil", Pairing.parse(link(n = "PC%E2%80%AE%0Aevil"))!!.name)

    @Test fun `only addresses inside a home are allowed`() {
        for (yes in listOf("192.168.1.7", "10.0.2.2", "172.16.0.1", "172.31.255.1", "fd00::1")) assertTrue(yes, Gate.atHome(InetAddress.getByName(yes)))
        for (no in listOf("8.8.8.8", "172.32.0.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "::1", "2001:4860::8888", "0.0.0.0", "::ffff:8.8.8.8")) assertFalse(no, Gate.atHome(InetAddress.getByName(no)))
    }

    @Test fun `addresses for rules`() {
        for (yes in listOf("https://example.com/a?key=1", " HTTPS://hooks.example.com ", "https://192.168.1.7:8443/x")) assertTrue(yes, Gate.hookAddress(yes) != null)
        for (no in listOf("", "http://example.com", "example.com", "https://", "https:///x", "https://me:pw@example.com", "https://example.com#x", "file:///etc", "https://exa mple.com", "javascript:1")) assertNull(no, Gate.hookAddress(no))
    }

    @Test fun `only a way that broke is called away`() {
        for (said in listOf(Gate.Refused(503), Gate.Refused(507), Gate.HomeFailed("x"), Gate.Untrusted(false), Gate.NotAllowed(), Gate.Stranger())) assertSame(said, Gate.whatFailed(said))
        val here = IOException("lock: damaged")
        assertSame("what could not be read on the phone", here, Gate.whatFailed(Gate.Unread(here)))
        for (broke in listOf(IOException(), SocketTimeoutException(), JSONException("cut"))) assertTrue("$broke", Gate.whatFailed(broke) is Gate.Away)
    }

    @Test fun `the backup hears that the certificate changed`() {
        for (said in listOf(Gate.Untrusted(false), Gate.NotAllowed())) assertSame(said, Gate.shelfFailed(said))
        assertTrue(Gate.shelfFailed(IOException("gate: SocketException")) is Gate.Away)
    }

    @Test fun `what the computer names as wrong is only a name`() {
        val kind = Gate.HomeFailed("Out of memory: C:\\my files\\talk.wav" + "x".repeat(100)).kind
        assertTrue(kind, kind.length <= 40 && kind.all { it.isLetterOrDigit() || it == '_' })
    }

    @Test fun `times that go back are straightened`() {
        val words = mutableListOf<Word>()
        HomeEngine.read(JSONArray("""[["א",100,300,0.9],["ב",50,40,2.0],["  ",60,70,1],["ג",400,500,0.5]]"""), words)
        assertEquals(listOf(100 to 300, 100 to 100, 400 to 500), words.map { it.from to it.to })
        assertEquals(1f, words[1].sure)
    }

    @Test fun `the hint keeps the newest names`() {
        assertEquals("", PhoneEngine.hint(emptyList()))
        val many = (1..200).map { Term("name$it") }
        val h = PhoneEngine.hint(many)
        assertTrue(h.length < 310 && h.endsWith("name200."))
    }

    private fun allows(to: To, url: String) = url.toHttpUrlOrNull()?.let { allows(to, it) } ?: false

    @Test fun `only the files of Drive are allowed in the cloud`() {
        for (yes in listOf("https://www.googleapis.com/drive/v3/files?q=a", "https://www.googleapis.com/drive/v3/files/abc?alt=media", "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&upload_id=x")) assertTrue(yes, allows(Service.DRIVE, yes))
        for (no in listOf(
            "http://www.googleapis.com/drive/v3/files", "https://www.googleapis.com.evil.com/drive/v3/files", "https://evil.com/drive/v3/files", "https://www.googleapis.com@evil.com/drive/v3/files", "https://www.googleapis.com:444/drive/v3/files",
            "https://www.googleapis.com/gmail/v1/users", "https://www.googleapis.com/drive/v3/files/../../../gmail/v1", "https://www.googleapis.com/drive/v3/files/%2e%2e/%2e%2e/x", "https://www.googleapis.com/drive/v3/about", "ftp://www.googleapis.com/drive/v3/files", "", "x",
        )) assertFalse(no, allows(Service.DRIVE, no))
    }
}
