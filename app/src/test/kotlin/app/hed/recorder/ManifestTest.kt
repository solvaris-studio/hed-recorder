package app.hed.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** What Android reads in the manifest and no other test on the computer would notice. */
class ManifestTest {
    private class Receiver(val name: String, val exported: String, val actions: Set<String>)

    private fun Element.attribute(name: String) = getAttributeNS("http://schemas.android.com/apk/res/android", name)
    private fun Element.all(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }

    private fun parse(f: File) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(f).documentElement

    private val manifest = parse(File("src/main/AndroidManifest.xml"))
    private val receivers = manifest.all("receiver")
        .map { r -> Receiver(r.attribute("name"), r.attribute("exported"), r.all("action").mapTo(HashSet()) { it.attribute("name") }) }

    private val acl = setOf("android.bluetooth.device.action.ACL_CONNECTED", "android.bluetooth.device.action.ACL_DISCONNECTED")

    /** Bluetooth is not the system, and a closed receiver never hears from it. */
    @Test fun `bluetooth reaches a receiver that is open and hears nothing else`() {
        val heard = receivers.filter { r -> r.actions.any { it in acl } }
        assertEquals(listOf(".BluetoothRules"), heard.map { it.name })
        assertEquals("true", heard.single().exported)
        assertEquals(acl, heard.single().actions)
    }

    /** The jobs that stay over a restart need the permission, and the receiver sets them again after one and after an update. */
    @Test fun `a restart and an update are heard`() {
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        val heard = receivers.single { it.name == ".RuleReceiver" }.actions
        assertTrue(heard.containsAll(setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED")))
    }

    /** The recorder's process calls it by this name. Elsewhere it would clear while a job writes, and open it would let any app make us clear. */
    @Test fun `what clears leftovers lives in the app's process and is closed to others`() {
        val p = manifest.all("provider").single { it.attribute("name") == ".LeftoversProvider" }
        assertEquals("\${applicationId}.leftovers", p.attribute("authorities"))
        assertEquals("false", p.attribute("exported"))
        assertEquals("", p.attribute("process"))
    }

    /** A job whose service is not declared this way is refused by Android only when it is asked for, on a phone. */
    @Test fun `every job has a service that only Android can bind`() {
        val jobs = File("src/main/kotlin").walk().filter { it.extension == "kt" }.map { it.readText() }.filter { "import android.app.job.JobService" in it }
            .flatMap { Regex("""class (\w+) : JobService\(\)""").findAll(it).map { m -> "." + m.groupValues[1] } }.toList()
        assertTrue(jobs.containsAll(listOf(".AutoText", ".LineJob")))
        val services = manifest.all("service").associate { it.attribute("name") to it.attribute("permission") }
        jobs.forEach { assertEquals(it, "android.permission.BIND_JOB_SERVICE", services[it]) }
    }

    /** The privacy pages say what each permission is for: a change to this list also changes public/PRIVACY.md and public/docs. */
    @Test fun `no permission is asked that the privacy pages do not know`() {
        // Gradle says where the manifests of the modules are.
        val asked = System.getProperty("hed.manifests").split(File.pathSeparator).map(::File).filter { it.isFile }
            .flatMap { parse(it).all("uses-permission") }.mapTo(sortedSetOf()) { it.attribute("name").removePrefix("android.permission.") }
        assertEquals(
            sortedSetOf(
                "ACCESS_LOCAL_NETWORK", "ACCESS_NETWORK_STATE", "BLUETOOTH_CONNECT", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "FOREGROUND_SERVICE_MEDIA_PLAYBACK",
                "FOREGROUND_SERVICE_MEDIA_PROCESSING", "FOREGROUND_SERVICE_MICROPHONE", "INTERNET", "POST_NOTIFICATIONS", "READ_CALENDAR", "READ_EXTERNAL_STORAGE",
                "READ_MEDIA_AUDIO", "RECEIVE_BOOT_COMPLETED", "RECORD_AUDIO", "SCHEDULE_EXACT_ALARM", "USE_BIOMETRIC", "VIBRATE", "WAKE_LOCK",
            ),
            asked,
        )
    }

    @Test fun `what only the app says reaches only closed receivers`() {
        val own = receivers.filter { r -> r.actions.any { it.startsWith("app.hed.") } }
        assertTrue(own.isNotEmpty())
        own.forEach { assertEquals(it.name, "false", it.exported) }
    }
}
