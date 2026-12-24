package app.hed.backup

import app.hed.audio.Closed
import app.hed.audio.Info
import app.hed.audio.Keys
import app.hed.audio.RecordingDir
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Keeps one place the same as the recordings here. For every recording there is one file that tells everything about it, and the sound in parts.
 * There is no list of what is inside, so nothing that breaks can take the rest with it.
 *
 *   about                     what this is, readable by everybody
 *   <recording>-p00000-<sound>  the sound, eight megabytes each
 *   <recording>-d-<content>     title, tags, markers, edits, transcript, summary, the wave
 *   settings-<content>
 *
 * The description goes last and the one before it is removed only then. Whoever finds a description finds the whole recording.
 * Nothing here ever changes or deletes a recording on the phone.
 */
class Backup(private val recordings: File, private val memory: File, private val vault: Vault, private val voices: Boolean = false, /** What closes locked recordings in a backup that everybody can read. The first one closes, and all of them open. */ private val locks: List<Vault> = emptyList(), private val part: Int = PART, private val wait: (Long) -> Unit = Thread::sleep) {
    /** The connection broke, and did not come back after a few tries. What was sent stays there, and the next time goes on from it. */
    class Lost(cause: Throwable) : IOException("backup: lost", cause)

    enum class Look { /** Trust what is remembered. */ NOTHING, /** Compare names and sizes, and the content of a few. */ SOME, /** Compare the content of everything. */ ALL }

    /** [repaired]: missing or damaged there, and sent again. [damaged]: recordings whose file here is not what was recorded. The good copy is left alone. */
    data class Done(val recordings: Int, val sent: Int, val repaired: Int, val damaged: Int)

    private var reached = false

    fun ledger(place: Place) = Ledger(File(memory, "${place.id}-${vault.id}"))
    private fun finished() = recordings.listFiles(File::isDirectory).orEmpty().map(::RecordingDir).filter { it.isFinished }.sortedByDescending { it.id }

    /** Recordings that changed since they were last there, or never were. */
    fun waiting(place: Place): Int = ledger(place).let { l -> finished().count { l.stamp(it.id) != stamp(it) } }

    /** [erased]: what the owner deleted for good. Only that is deleted there, never what is merely missing here. [note]: something is about to leave. */
    fun run(
        place: Place, settings: JSONObject?, erased: Set<String>, look: Look, cancelled: () -> Boolean = { false }, note: (id: String, bytes: Long) -> Unit = { _, _ -> }, progress: (Float) -> Unit = {},
    ): Done {
        reached = false
        val l = ledger(place)
        var there = emptySet<String>()
        var repaired = 0
        if (look != Look.NOTHING || l.isEmpty) {
            val sizes = steady(cancelled) { place.list(vault.id) }
            there = sizes.keys
            val lost = l.names.filter { sizes[it] != l[it]!!.size }.toMutableSet()
            val check = (l.names - lost).let { if (look == Look.ALL) it.toList() else it.shuffled().take(FEW) }
            check.forEachIndexed { i, name ->
                if (steady(cancelled) { place.sha(vault.id, name) } != l[name]!!.sha) lost += name
                progress(0.3f * (i + 1) / check.size)
            }
            if (lost.isNotEmpty()) {
                lost.forEach(l::drop)
                l.again()
                repaired = lost.size
            }
        }
        val before = if (look == Look.NOTHING) 0f else 0.3f

        fun put(name: String, data: ByteArray) {
            val sha = Vault.sha(data)
            steady(cancelled) { if (place.put(vault.id, name, data) != sha) throw IOException("backup: arrived damaged") }
            l.add(name, data.size.toLong(), sha)
        }
        /** Everything that begins with [of] and is not in [keep]. */
        fun tidy(of: String, keep: Set<String>) = (l.names + there).filter { it.startsWith("$of-") && it !in keep }.forEach { name ->
            steady(cancelled) { place.remove(vault.id, name) }
            l.drop(name)
        }

        if (ABOUT !in l.names) put(ABOUT, JSONObject().put("v", 1).put("what", "Hed backup").put("encrypted", vault.encrypted).toString().toByteArray())
        val all = finished()
        // Unless it is here again, for example because it was brought back.
        (erased - all.map { it.id }.toSet()).forEach { tidy(prefix(it), emptySet()) }
        val changed = all.filter { l.stamp(it.id) != stamp(it) }
        val total = changed.sumOf { it.dir.listFiles().orEmpty().sumOf(File::length) }.coerceAtLeast(1)
        var done = 0L
        var sent = 0
        var damaged = 0
        for (d in changed) {
            if (cancelled()) throw CancellationException()
            try {
                val stamp = stamp(d)
                val info = d.readInfo()
                val body = describe(d)
                val own = if (vault.encrypted) null else if (d.isShut) locks.firstOrNull() ?: throw Keys.Missing() else if (d.readUser().locked) locks.firstOrNull() else null
                val with = own ?: vault
                val name = "${prefix(d.id)}-d-${with.mark("content ${Vault.sha(body.toString().toByteArray())}", 24)}"
                val sound = parts(d.id, info, part, with)
                val missing = sound.withIndex().filter { it.value !in l.names }
                val file = File(d.dir, info.file)
                if (Closed.size(file) != info.bytes || missing.isNotEmpty() && sha(file, cancelled) != info.sha256) {
                    damaged++
                    continue
                }
                if (missing.isNotEmpty() || name !in l.names) {
                    val what = with.seal(name, zip(body.put("part", part).put("at", System.currentTimeMillis()).toString().toByteArray()))
                    note(d.id, missing.sumOf { (i, _) -> minOf(part.toLong(), info.bytes - i.toLong() * part) } + what.size)
                    Closed.open(file).use { f ->
                        for ((i, n) in missing) {
                            val b = ByteArray(minOf(part.toLong(), info.bytes - i.toLong() * part).toInt())
                            if (f.read(i.toLong() * part, b, 0, b.size) != b.size) throw IOException("backup: short")
                            put(n, with.seal(n, b))
                            progress(before + (1 - before) * (done + (i + 1L) * part).coerceAtMost(total) / total)
                        }
                    }
                    put(name, what)
                    sent++
                }
                tidy(prefix(d.id), sound.toSet() + name)
                l.stamp(d.id, stamp)
            } catch (e: Exception) {
                if (e is Lost || e is Place.Refused || e is CancellationException) throw e
                damaged++ // this one could not be read. The others still go
            } finally {
                done += d.dir.listFiles().orEmpty().sumOf(File::length)
                progress(before + (1 - before) * done.coerceAtMost(total) / total)
            }
        }
        if (settings != null) {
            val body = settings.toString().toByteArray()
            val name = "$SETTINGS-${vault.mark("content ${Vault.sha(body)}", 24)}"
            if (name !in l.names) {
                val what = vault.seal(name, zip(body))
                note("", what.size.toLong())
                put(name, what)
            }
            tidy(SETTINGS, setOf(name))
        }
        return Done(all.size - damaged, sent, repaired, damaged)
    }

    /** A locked recording, closed with a code that this phone does not have. */
    private class NeedsCode : IOException("backup: code")

    /** [unfinished]: their sound was still on the way when the phone was lost. */
    data class Restored(val made: Int, val here: Int, val damaged: Int, val unfinished: Int, val settings: JSONObject?, /** Locked, and their code is not known here. */ val closed: Int = 0)

    /** Brings back everything that is not here already. [first] gets the settings, before any recording. [build] gets a description, the wave and something that writes the sound, and answers whether the recording is whole. */
    fun restore(place: Place, cancelled: () -> Boolean = { false }, room: (Long) -> Unit = {}, progress: (Float) -> Unit = {}, first: (JSONObject?) -> Unit = {}, build: (JSONObject, ByteArray, (OutputStream) -> Unit) -> Boolean): Restored {
        reached = false
        val l = ledger(place)
        val there = steady(cancelled) { place.list(vault.id) }
        fun fetch(name: String): ByteArray {
            if ((there[name] ?: 0) > MOST_FILE) throw Vault.Damaged()
            val b = steady(cancelled) { place.get(vault.id, name) }
            val data = if (vault.encrypted || !Vault.isClosed(b)) vault.open(name, b) else locks.firstNotNullOfOrNull { try { it.open(name, b) } catch (_: Vault.Damaged) { null } } ?: throw NeedsCode()
            l.add(name, b.size.toLong(), Vault.sha(b))
            return data
        }
        val settings = there.keys.filter { it.startsWith("$SETTINGS-") }.firstNotNullOfOrNull { n -> try { JSONObject(String(unzip(fetch(n)))) } catch (e: Exception) { if (e is Lost || e is Place.Refused || e is CancellationException) throw e; null } }
        first(settings)
        val groups = there.keys.filter { it.matches(OF_RECORDING) }.groupBy { it.substringBefore('-') }
        val whole = groups.filterValues { g -> g.any { "-d-" in it } }
        val total = there.values.sum().coerceAtLeast(1)
        var done = 0L
        var made = 0
        var here = 0
        var damaged = 0
        var closed = 0
        for ((of, files) in whole) {
            if (cancelled()) throw CancellationException()
            try {
                // Two of them when the phone stopped between the new one and removing the old one.
                val o = files.filter { "-d-" in it }.mapNotNull { n -> try { JSONObject(String(unzip(fetch(n)))) } catch (_: Vault.Damaged) { null } }.maxByOrNull { it.optLong("at") } ?: throw Vault.Damaged()
                val id = o.getString("id")
                if (prefix(id) != of) throw Vault.Damaged()
                if (RecordingDir(File(recordings, id)).isFinished) {
                    here++
                    continue
                }
                val info = Info.parse(o.toString())
                room(info.bytes)
                val peaks = Base64.getDecoder().decode(o.remove("peaks") as String)
                o.remove("at")
                val size = o.remove("part") as Int
                if (size !in 1..MOST_PART || (info.bytes + size - 1) / size > files.size) throw Vault.Damaged()
                val sound = (listOf(vault) + locks).map { parts(id, info, size, it) }.firstOrNull { p -> p.all(there::containsKey) } ?: throw Vault.Damaged()
                var got = 0L
                if (build(o, peaks) { out -> sound.forEach { n -> out.write(fetch(n)); got += there[n] ?: 0; progress(((done + got).toFloat() / total).coerceAtMost(1f)) } }) made++ else damaged++
            } catch (e: Exception) {
                if (e is Lost || e is Place.Refused || e is CancellationException || e is NoRoom) throw e
                if (e is NeedsCode) closed++ else damaged++
            } finally {
                done += files.sumOf { there[it] ?: 0 }
                progress((done.toFloat() / total).coerceAtMost(1f))
            }
        }
        return Restored(made, here, damaged, groups.size - whole.size, settings, closed)
    }

    class NoRoom : IOException("backup: no room")

    private fun prefix(id: String) = vault.mark("recording $id", 24)

    private fun parts(id: String, info: Info, part: Int, with: Vault): List<String> {
        val sound = with.mark("sound $id ${info.sha256} $part", 16)
        return (0 until ((info.bytes + part - 1) / part).toInt()).map { "${prefix(id)}-p${it.toString().padStart(5, '0')}-$sound" }
    }

    private fun describe(d: RecordingDir): JSONObject {
        val o = d.describe()
        o.put("user", d.readUser().copy(positionMs = 0).toJson()) // what is in the trash comes back in the trash
        o.put("peaks", Base64.getEncoder().encodeToString(d.readPeaks()))
        if (voices) File(d.dir, "voices.json").takeIf { it.exists() }?.let { o.put("voices", JSONObject(Closed.text(it))) }
        return o
    }

    private fun stamp(d: RecordingDir) = listOf(d.done, d.user, d.transcript, d.insight, d.written, File(d.dir, "voices.json")).joinToString(",") { it.lastModified().toString(36) }

    private fun sha(f: File, cancelled: () -> Boolean): String {
        val m = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(1 shl 16)
        Closed.stream(f).use { while (true) { val n = it.read(b); if (n < 0) break; if (cancelled()) throw CancellationException(); m.update(b, 0, n) } }
        return Vault.hex(m.digest())
    }

    /** Networks break and come back. A place that did not answer even once is probably not there, and is not waited for. */
    private fun <T> steady(cancelled: () -> Boolean, what: () -> T): T {
        var tries = 0
        while (true) {
            if (cancelled()) throw CancellationException()
            try {
                return what().also { reached = true }
            } catch (e: Place.Refused) {
                throw e
            } catch (e: Vault.Damaged) {
                throw e
            } catch (e: IOException) {
                if (cancelled()) throw CancellationException()
                if (!reached || ++tries > PAUSES.size) throw Lost(e)
                wait(PAUSES[tries - 1])
            }
        }
    }

    companion object {
        /** Small enough that a break costs seconds, and that it fits in memory. */
        const val PART = 8 shl 20
        const val ABOUT = "about"
        const val SETTINGS = "settings"
        private const val MOST_PART = 64 shl 20
        private const val FEW = 20
        private const val MOST_TEXT = 64 shl 20
        /** No file of ours is larger, with what the encryption adds. A larger one would only fill the memory. */
        const val MOST_FILE = MOST_PART + 4096
        private val PAUSES = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
        private val OF_RECORDING = Regex("[0-9a-f]{24}-(p[0-9]{5}-[0-9a-f]{16}|d-[0-9a-f]{24})")

        internal fun zip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
        internal fun unzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { i ->
            val o = ByteArrayOutputStream()
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = i.read(buffer)
                if (n < 0) break
                o.write(buffer, 0, n)
                if (o.size() > MOST_TEXT) throw Vault.Damaged()
            }
            o.toByteArray()
        }
    }
}
