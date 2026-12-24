package app.hed.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.Term
import app.hed.audio.hasRoom
import app.hed.audio.writeAtomically
import app.hed.rules.Rules
import app.hed.text.Gate
import app.hed.audio.Keys
import app.hed.audio.Safe
import app.hed.text.Sent
import app.hed.text.Terms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** What the owner decided about backups, and where each place stands. */
class Backups(private val ctx: Context, private val store: Store) {
    private val prefs = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val memory = File(ctx.filesDir, "backup")
    private val gate = Gate(ctx)
    private val safe = Safe("backup")

    /** Set up. Without this nothing is ever sent or written. */
    val ready get() = prefs.contains("vault")
    val encrypted get() = prefs.contains("key")
    /** Null when there is none, or when the phone lost what closes it. */
    val key: String? get() = prefs.getString("key", null)?.let { runCatching { safe.open(it) }.getOrNull() }

    /** On for one computer. When the phone is paired with another one, the owner has to turn it on again. */
    var home: Boolean
        get() {
            if (!prefs.getBoolean("home", false)) return false
            val now = gate.home?.print ?: return false
            val agreed = prefs.getString("homePrint", null) ?: now.also { prefs.edit().putString("homePrint", it).apply() } // from before this was kept
            return agreed == now
        }
        set(value) = prefs.edit().putBoolean("home", value).putString("homePrint", if (value) gate.home?.print else null).apply()
    /** Off until the owner turns it on and Google has asked them. */
    var drive: Boolean
        get() = Drive.HERE && prefs.getBoolean("drive", false)
        set(value) {
            // It may be another account now, and what is remembered is about the one before.
            if (value && !drive) {
                memory.listFiles().orEmpty().filter { it.name.startsWith("drive-") }.forEach { it.delete() }
                prefs.edit().apply { for (k in listOf("at", "looked", "why", "damaged")) remove("$k-drive") }.apply()
            }
            prefs.edit().putBoolean("drive", value).apply()
        }

    /** The owner agreed in the window of Google. If it was on already, it looks again at what is there. */
    fun agreed() {
        if (drive) prefs.edit().remove("looked-drive").remove("why-drive").apply() else drive = true
    }

    /** Whether there is anywhere to go. */
    val somewhere get() = ready && (home || folder != null || drive)
    private fun on(p: Place) = ready && when (p) { is DrivePlace -> drive; is FolderPlace -> folder != null; else -> home }
    val google by lazy { Drive(ctx) }
    var charging by flag("charging")
    /** What people sound like goes along only if the owner said so apart from everything else. */
    var voices by flag("voices") { if (ready) places().forEach { p -> engine()?.ledger(p)?.again() } }
    var folder: Uri?
        get() = prefs.getString("folder", null)?.let(Uri::parse)
        set(value) = prefs.edit().putString("folder", value?.toString()).apply()

    private fun flag(name: String, then: () -> Unit = {}): kotlin.properties.ReadWriteProperty<Backups, Boolean> = object : kotlin.properties.ReadWriteProperty<Backups, Boolean> {
        override fun getValue(thisRef: Backups, property: kotlin.reflect.KProperty<*>) = prefs.getBoolean(name, false)
        override fun setValue(thisRef: Backups, property: kotlin.reflect.KProperty<*>, value: Boolean) {
            prefs.edit().putBoolean(name, value).apply()
            then()
        }
    }

    /** With [key], which the owner has written down and typed once, or null for a backup that everybody can read. */
    fun begin(key: String?) = begin(key, if (key != null) Vault.of(key) else Vault.newOpen())

    private fun begin(key: String?, vault: Vault) = prefs.edit().putString("vault", vault.id).putString("key", key?.let(safe::seal)).putLong("since", System.currentTimeMillis()).apply()

    /** What was sent stays where it is. */
    fun stop() {
        prefs.edit().clear().apply()
        safe.forget()
        memory.deleteRecursively()
        changed.update { it + 1 }
    }

    private fun vault(): Vault? = if (!ready) null else if (encrypted) key?.let(Vault::of) else Vault.open(prefs.getString("vault", null)!!)
    private fun engine(v: Vault? = vault()): Backup? = v?.let { Backup(store.root, memory, it, voices, Keys.codes().map(Vault::of)) }

    fun places(): List<Place> = listOfNotNull(if (home) HomePlace(gate) else null, folder?.let { FolderPlace(ctx, it) }, if (drive) google.place { if (costly) throw Place.Refused(Place.Why.WIFI) } else null)

    private val costly get() = ctx.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
    /** Without what has to wait for another connection anyway. */
    private fun now(): List<Place> = places().filter { it !is DrivePlace || !costly }

    /** [at]: when everything was there the last time. [why]: what stopped it since. */
    data class State(val at: Long, val why: String?, val waiting: Int, val damaged: Int)

    fun state(place: Place): State = State(prefs.getLong("at-${place.id}", 0), prefs.getString("why-${place.id}", null), (engine() ?: return State(prefs.getLong("at-${place.id}", 0), "KEY", store.all().count { it.isFinished }, 0)).waiting(place), prefs.getInt("damaged-${place.id}", 0))

    enum class Trouble { /** It is on, and has nowhere to go. */ NOWHERE, /** The phone lost the key, so nothing is sent. */ KEY, /** Recordings have been waiting for a week. */ LATE }

    /** For the screen that opens first, because nobody looks after a backup that stopped. */
    fun trouble(now: Long = System.currentTimeMillis()): Trouble? = if (!ready) null else places().let { all ->
        if (all.isEmpty()) Trouble.NOWHERE else if (encrypted && key == null) Trouble.KEY else Trouble.LATE.takeIf { all.any { p -> now - maxOf(prefs.getLong("at-${p.id}", 0), prefs.getLong("since", now)) > WEEK && state(p).waiting > 0 } }
    }

    /** One place that does not answer does not stop the others. Returns what each of them said. */
    fun run(look: Backup.Look?, cancelled: () -> Boolean, progress: (Float) -> Unit): Map<Place, String?> = synchronized(one) {
        val engine = engine() ?: return if (ready) places().associateWith { "KEY" } else emptyMap()
        val all = if (look == null) now() else places()
        val settings = Settings(ctx, store).read(voices)
        val erased = store.erased
        val said = LinkedHashMap<Place, String?>()
        for ((i, p) in all.withIndex()) {
            if (!on(p)) continue
            val looked = System.currentTimeMillis() - prefs.getLong("looked-${p.id}", 0) < DAY
            val how = look ?: if (looked) Backup.Look.NOTHING else Backup.Look.SOME
            val why = try {
                val done = engine.run(p, settings, erased, how, { cancelled() || !on(p) }, { id, bytes -> if (p !is FolderPlace) gate.note(Sent(System.currentTimeMillis(), id, if (p is DrivePlace) "Google Drive" else gate.home?.name.orEmpty(), bytes, backup = true)) }) { progress((i + it) / all.size) }
                prefs.edit().putLong("at-${p.id}", System.currentTimeMillis()).putInt("damaged-${p.id}", done.damaged).apply()
                if (how != Backup.Look.NOTHING) prefs.edit().putLong("looked-${p.id}", System.currentTimeMillis()).apply()
                Log.i("HED", "backup ${p.id.take(6)}: ${done.recordings} recordings, ${done.sent} sent, ${done.repaired} repaired, ${done.damaged} damaged")
                null
            } catch (e: CancellationException) {
                changed.update { it + 1 }
                if (cancelled()) throw e
                // The owner turned this place off in the middle. The others go on.
                if (!ready) memory.deleteRecursively()
                continue
            } catch (e: Place.Refused) {
                e.why.name
            } catch (e: IOException) {
                "AWAY"
            }
            if (why != null) Log.i("HED", "backup ${p.id.take(6)}: $why")
            prefs.edit().putString("why-${p.id}", why).apply()
            changed.update { it + 1 }
            said[p] = why
        }
        said
    }

    /** Whether there is anything to do that is worth waking a computer for. */
    fun due(): Boolean = ready && now().any { p -> System.currentTimeMillis() - prefs.getLong("looked-${p.id}", 0) > DAY || (engine()?.waiting(p) ?: 0) > 0 }

    // Bringing back

    /** A backup that was found. How many recordings are in it, and whether a key is needed. */
    data class Found(val vault: String, val recordings: Int, val encrypted: Boolean)

    fun place(from: Uri?): Place = if (from == null) HomePlace(gate) else if (from == DRIVE) google.place() else FolderPlace(ctx, from)

    fun find(place: Place): List<Found> = place.vaults().map { v ->
        val names = place.list(v).keys
        val about = runCatching { JSONObject(String(place.get(v, Backup.ABOUT))) }.getOrNull()
        Found(v, names.count { "-d-" in it }, about?.optBoolean("encrypted", true) ?: true)
    }.filter { it.recordings > 0 }

    /** From [from], or from the computer at home. [vault] is only for a backup without a key. */
    fun restore(from: Uri?, key: String?, vault: String?, cancelled: () -> Boolean, progress: (Float) -> Unit): Backup.Restored = synchronized(one) {
        val v = if (key != null) Vault.of(key) else Vault.open(vault!!)
        val place = place(from)
        // What people sound like comes back only where recognizing speakers is on. Whoever never chose on this phone gets what the backup says.
        val app = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        val r = engine(v)!!.restore(place, cancelled, { bytes -> if (!hasRoom(ctx, store, bytes)) throw Backup.NoRoom() }, progress, { s -> if (!app.contains("voices") && s?.has("voices") == true) app.edit().putBoolean("voices", true).commit() }) { o, peaks, sound ->
            val user = o.getJSONObject("user")
            // The thirty days begin again, or it would be gone as soon as it came back.
            if (user.optLong("deletedAt") > 0) user.put("deletedAt", System.currentTimeMillis())
            val sounds = o.remove("voices")
            store.rebuild(ctx.cacheDir, o, peaks, sound) { d -> if (sounds != null && app.getBoolean("voices", false)) voices(d).writeAtomically(sounds.toString()) }
        }
        r.settings?.let { Settings(ctx, store).write(it) }
        // From now on this phone goes on with the same backup. One that everybody can read is only begun by the owner.
        if (!ready && key != null) {
            begin(key, v)
            if (from == null) home = true else if (from == DRIVE) prefs.edit().putBoolean("drive", true).apply() else folder = from // past the setter, which would forget what was just learned about the files there
        }
        changed.update { it + 1 }
        Log.i("HED", "restored ${r.made}, here ${r.here}, damaged ${r.damaged}, closed ${r.closed}, unfinished ${r.unfinished}")
        r
    }

    private fun voices(d: RecordingDir) = File(d.dir, "voices.json")

    companion object {
        /** Goes up when something about a backup changed, so a screen looks again. */
        val changed = MutableStateFlow(0)
        /** Where to bring back from, instead of a folder. */
        val DRIVE: Uri = Uri.parse("hed-drive:")
        private val one = Any()
        private const val DAY = 86_400_000L
        private const val WEEK = 7 * DAY
    }
}

/** What the owner chose in the app, apart from what belongs to this phone only: which computer it knows and where its copies are. */
class Settings(private val ctx: Context, private val store: Store) {
    private val app = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val player = ctx.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val people = File(ctx.filesDir, "voices.json")

    fun read(voices: Boolean): JSONObject = JSONObject().put("v", 1)
        .put("names", app.getString("names", null)).put("look", app.getString("look", null)).put("list", app.getString("list", null)).put("fileName", store.fileName.joinToString(" ")).put("headset", store.headset).put("templates", app.getString("templates", null)).put("autoSum", app.getBoolean("autoSum", true)).put("autoText", app.getLong("autoText", 0) > 0)
        .put("speed", player.getFloat("speed", 1f).toDouble()).put("skipSilence", player.getBoolean("skipSilence", false)).put("profile", store.lastProfile).put("profiles", store.profiles).put("export", app.getString("export", null))
        .put("terms", Term.toJson(Terms(ctx).all())).put("rules", Rules.forBackup(ctx.filesDir))
        .also { o -> if (voices && app.getBoolean("voices", false)) o.put("voices", runCatching { JSONObject(people.readText()) }.getOrDefault(JSONObject())) }

    /** What was already chosen on this phone stays, unless [over]. Words in the dictionary come together. */
    fun write(o: JSONObject, over: Boolean = false) {
        // Everything is read before anything is changed, so a wrong file changes nothing.
        for (k in listOf("look", "list")) if (!o.isNull(k)) JSONObject(o.getString(k))
        if (!o.isNull("names")) o.getString("names")
        for (k in listOf("profiles", "export")) if (!o.isNull(k)) JSONObject(o.getString(k))
        if (!o.isNull("templates")) JSONArray(o.getString("templates")).let { a -> for (i in 0 until a.length()) a.getJSONObject(i).run { getString("name"); getString("wish") } }
        for (k in listOf("autoSum", "skipSilence", "headset")) if (o.has(k)) o.getBoolean(k)
        val speed = if (o.has("speed")) o.getDouble("speed").toFloat().takeIf { it.isFinite() }?.coerceIn(0.5f, 3f) else null
        val parts = if (o.isNull("fileName")) emptyList() else o.getString("fileName").split(' ').filter { it in Store.NAME_PARTS }.distinct()
        app.edit().apply {
            for (k in listOf("names", "templates", "look", "list", "export")) if ((over || !app.contains(k)) && !o.isNull(k)) putString(k, o.getString(k))
            if ((over || !app.contains("autoSum")) && o.has("autoSum")) putBoolean("autoSum", o.getBoolean("autoSum"))
            if ((over || !app.contains("autoText")) && o.optBoolean("autoText") && app.getLong("autoText", 0) == 0L) putLong("autoText", System.currentTimeMillis())
            if (over && o.has("autoText") && !o.optBoolean("autoText")) putLong("autoText", 0)
            if (!app.contains("voices") && o.has("voices")) putBoolean("voices", true)
        }.commit()
        o.optJSONObject("voices")?.let { if (!people.exists() && app.getBoolean("voices", false)) people.writeAtomically(it.toString()) }
        player.edit().apply {
            if ((over || !player.contains("speed")) && speed != null) putFloat("speed", speed)
            if ((over || !player.contains("skipSilence")) && o.has("skipSilence")) putBoolean("skipSilence", o.getBoolean("skipSilence"))
        }.apply()
        // Nothing marks these as chosen, so on a phone that has recordings they stay.
        if (over || store.all().none { it.isFinished && !it.restored.exists() }) {
            if (parts.isNotEmpty()) store.fileName = parts
            if (o.has("headset")) store.headset = o.getBoolean("headset")
            if (!o.isNull("profiles")) store.profiles = o.getString("profiles")
        }
        if (o.has("profile")) store.lastProfile = o.getString("profile")
        o.optJSONArray("rules")?.let { runCatching { Rules.fromBackup(ctx.filesDir, it) } }
        runCatching {
            val here = Terms(ctx).all()
            Terms(ctx).save(here + Term.parse(o.getString("terms")).filter { t -> here.none { it.term == t.term } })
        }
    }
}
