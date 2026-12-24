package app.hed.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
import app.hed.text.Service
import app.hed.text.Site
import app.hed.text.Terms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What the owner decided about backups, and where each place stands. Whatever asks a place or reads the recordings takes its time, so it is not for the main thread. */
class Backups(private val ctx: Context, private val store: Store) {
    private val prefs = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val memory = File(ctx.filesDir, "backup")
    private val gate = Gate(ctx)
    private val safe = Safe("backup")
    private val list = Destinations(prefs) { gate.home?.let { Destination.home(it.print, it.name) } }
    private val standing = Standing(prefs)

    /** Set up. Without this nothing is ever sent or written. */
    val ready get() = prefs.contains("vault")
    val encrypted get() = prefs.contains("key")
    /** Null when there is none, or when the phone lost what closes it. */
    val key: String? get() = prefs.getString("key", null)?.let { runCatching { safe.open(it) }.getOrNull() }

    // The places

    /** On for the computer the phone is paired with. When it is paired with another one, the owner has to turn it on again, and until then [status] says so. */
    var home: Boolean
        get() = list.all().any { it.kind == Destination.HOME && it.on && shut(it) == null }
        set(value) {
            val now = gate.home
            list.all().filter { it.kind == Destination.HOME && it.settings[PRINT] != now?.print }.forEach { remove(it.id) }
            if (now != null) Destination.home(now.print, now.name).let { if (value || list[it.id] != null) switch(it, value) }
        }

    /** Off until the owner turns it on and Google has asked them. */
    var drive: Boolean
        get() = Drive.HERE && list[Destination.drive.id]?.on == true
        set(value) {
            // It may be another account now, and what is remembered is about the one before.
            if (value && !drive) {
                memory.listFiles().orEmpty().filter { it.name.startsWith("drive-") }.forEach { it.delete() }
                standing.forget(Destination.drive.id)
            }
            if (value || drive) switch(Destination.drive, value)
        }

    /** The owner agreed in the window of Google. If it was on already, it looks again at what is there. */
    fun agreed() {
        if (drive) standing.again(Destination.drive.id) else drive = true
    }

    /** The first one, when there are more. */
    var folder: Uri?
        get() = list.all().firstOrNull { it.kind == Destination.FOLDER && it.on }?.let(::tree)
        set(value) {
            val new = value?.let { Destination.folder(it.toString()) }
            list.all().firstOrNull { it.kind == Destination.FOLDER && it.on }?.let { if (it.id != new?.id) remove(it.id) }
            if (new != null) switch(new, true)
        }

    val google by lazy { Drive(ctx) }
    private fun tree(d: Destination) = Uri.parse(d.settings.getValue("tree"))
    /** Without Drive in a build that does not have it. */
    private fun all() = list.all().filter { it.kind != Destination.DRIVE || Drive.HERE }

    /** Why a place cannot even be asked, or null. */
    private fun shut(d: Destination): Place.Why? = if (d.kind == Destination.HOME) gate.home?.print.let { if (it == null) Place.Why.STRANGER else if (it != d.settings[PRINT]) Place.Why.OTHER else null } else if (d.outside && ready && !encrypted) Place.Why.OPEN else null

    /** Whether there is anywhere to go. */
    val somewhere get() = ready && all().any { it.on && shut(it) == null }

    private fun switch(d: Destination, on: Boolean) {
        val old = list[d.id]
        list.put((old ?: d).copy(on = on))
        if (on && old?.on != true) standing.begin(d.id)
    }

    /** Somewhere to look into, to try or to add: a place that is set up, or what was typed in and is kept nowhere yet. */
    class Source internal constructor(val place: Destination, internal val typed: MutableMap<String, String>?) {
        override fun toString() = "Source($place)"
    }

    /** One of the places that are set up. */
    fun source(id: String): Source? = list[id]?.let { Source(it, null) }

    /** One of the [KINDS]. What is not typed again of the sign-in stays as it was. Null when the address will not do, or when something is missing. */
    fun source(kind: String, name: String, settings: Map<String, String>, secrets: Map<String, String>): Source? {
        val k = KINDS.firstOrNull { it.name == kind } ?: return null
        if (k.to(settings) == null) return null
        val id = "${k.name}-" + Vault.sha(k.same(settings).toByteArray()).take(12)
        val all = HashMap(gate.kept(id).orEmpty() + secrets)
        return if (all.keys.containsAll(k.secrets)) Source(Destination(id, k.name, name.trim(), settings), all) else null
    }

    /** A folder, [DRIVE], or null for the computer at home. */
    fun source(from: Uri?): Source = Source(if (from == null) Destination.home(gate.home?.print.orEmpty(), gate.home?.name.orEmpty()) else if (from == DRIVE) Destination.drive else Destination.folder(from.toString()), null)

    /** From now on the backup goes there too. A place that is there already gets the new name, settings and sign-in, and nothing is sent again. */
    fun add(from: Source, mobile: Boolean = list[from.place.id]?.mobile == true): Destination {
        val old = list[from.place.id]
        // What was typed is newer. A folder or the computer keeps the name that the owner gave it.
        val d = (if (from.typed == null) old ?: from.place else from.place).copy(on = true, mobile = mobile)
        val was = old?.on == true
        val before = if (d.kind == Dropbox.KIND) gate.kept(d.id)?.get(DropboxSign.REFRESH) else null
        from.typed?.let { gate.keep(d.id, it) }
        // Signing in again leaves the earlier permission valid at Dropbox, unless it is taken back.
        if (before != null && from.typed != null) kotlin.concurrent.thread { Dropbox(ctx).spare(d.id, before) }
        list.put(d)
        if (was) standing.again(d.id) else standing.begin(d.id)
        changed.update { it + 1 }
        return d
    }

    fun rename(id: String, name: String) = list.change(id) { it.copy(name = name.trim()) }
    /** Also when the connection may cost money. */
    fun mobile(id: String, on: Boolean) = list.change(id) { it.copy(mobile = on) }
    /** What is there stays there. */
    fun turn(id: String, on: Boolean) = if (id == Destination.drive.id) drive = on else list[id]?.let { switch(it, on) } ?: Unit
    /** The password or the key was typed again. */
    fun sign(id: String, secrets: Map<String, String>) {
        gate.keep(id, gate.kept(id).orEmpty() + secrets)
        standing.again(id)
    }

    /** What is there stays there. The phone also remembers what that is, so choosing it again sends nothing twice. */
    fun remove(id: String) {
        list.remove(id)
        gate.drop(id)
        standing.forget(id)
    }

    /** Whether it works: a small file goes there and comes back. Null when all is well. */
    fun test(from: Source, cancelled: () -> Boolean = { false }): Place.Why? =
        shut(from.place) ?: probe(Patient(open(from.place, from.typed, cancelled), MINUTE, cancelled), vault()?.id)

    /** The fingerprint of the certificate that the server shows, for the owner to compare and to approve as the setting [PRINT]. Null when there is no answer. */
    fun print(from: Source, cancelled: () -> Boolean = { false }): String? =
        (KINDS.firstOrNull { it.name == from.place.kind }?.to(from.place.settings) as? Site)?.let { try { gate.print(it, cancelled) } catch (_: IOException) { null } }

    /** Another phone sends to the same backup there. From the next time on this phone does, and the other one is told. Instead of this, [begin] with a new key begins a backup of its own. */
    fun takeOver(id: String) = standing.take(id)

    /** One place and how it is doing. */
    data class Status(
        val place: Destination,
        /** What the owner calls it, or the name it has by itself. */
        val name: String,
        /** When everything was there the last time, or 0. */
        val at: Long,
        /** What stopped it since. */
        val why: Place.Why?,
        val waiting: Int,
        val damaged: Int,
        /** How many bytes it has room for, when it says. */
        val room: Long?,
        /** Another phone sends to the same backup, so this one only adds and never removes: see [takeOver]. */
        val held: Boolean,
        /** Not everything was there for a week, or it did not answer. */
        val late: Boolean,
    ) {
        /** The owner should hear about it without looking for it. What passes by itself is worth telling only after a week, and so is a disk that is not always connected. */
        val needs get() = place.on && (late || held || why != null && !why.passes && why != Place.Why.WIFI && why != Place.Why.NO_FOLDER)
    }

    /** Every place that is set up, also those that are off. */
    fun status(): List<Status> {
        val engine = engine()
        val lost = encrypted && key == null
        return apart(all().map { d ->
            val id = d.id
            standing.known(id)
            val why = if (lost) Place.Why.KEY else shut(d) ?: standing.why(id) ?: Place.Why.WIFI.takeIf { standing.late(id) && waits(d) }
            Status(d, name(d), standing.at(id), why, engine?.waiting(id) ?: store.all().count { it.isFinished }, standing.damaged(id), standing.room(id), standing.held(id), d.on && standing.late(id))
        })
    }

    /** Two places with one name cannot be told apart in a list or in a message: a server that is used twice says by which kind, and two of one kind also by where on it. */
    private fun apart(all: List<Status>): List<Status> {
        fun told(list: List<Status>, more: (Destination) -> String): List<Status> {
            val twice = list.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
            return list.map { if (it.name !in twice) it else it.copy(name = listOf(it.name, more(it.place)).filter(String::isNotEmpty).joinToString(" · ")) }
        }
        val kinds = told(all) { d -> when (d.kind) { Dav.name -> "WebDAV"; S3.name -> "S3"; else -> "" } }
        return told(kinds) { d -> d.settings[S3.BUCKET] ?: d.settings[ADDRESS].orEmpty().substringAfter("://").substringAfter('/', "").trim('/') }
    }

    /** Those that the first screen should tell about, because nobody looks after a backup that stopped. */
    fun needs(): List<Status> = if (ready) status().filter { it.needs } else emptyList()

    private fun name(d: Destination) = d.name.ifEmpty {
        when (d.kind) {
            Destination.HOME -> gate.home?.takeIf { it.print == d.settings[PRINT] }?.name.orEmpty()
            Destination.DRIVE -> Service.DRIVE.title
            Destination.FOLDER -> runCatching { DocumentsContract.getTreeDocumentId(tree(d)).substringAfter(':') }.getOrDefault("")
            else -> when (val to = KINDS.firstOrNull { it.name == d.kind }?.to(d.settings)) { is Site -> to.host; is Service -> to.title; else -> d.kind }
        }
    }

    // What goes there

    var charging by flag("charging")
    /** What people sound like goes along only if the owner said so apart from everything else. */
    var voices by flag("voices") { engine()?.let { e -> list.all().forEach { e.ledger(it.id).again() } } }

    private fun flag(name: String, then: () -> Unit = {}): kotlin.properties.ReadWriteProperty<Backups, Boolean> = object : kotlin.properties.ReadWriteProperty<Backups, Boolean> {
        override fun getValue(thisRef: Backups, property: kotlin.reflect.KProperty<*>) = prefs.getBoolean(name, false)
        override fun setValue(thisRef: Backups, property: kotlin.reflect.KProperty<*>, value: Boolean) {
            prefs.edit().putBoolean(name, value).apply()
            then()
        }
    }

    /** With [key], which the owner has written down and typed once, or null for a backup that everybody can read. When there is one already, a new one begins next to it. */
    fun begin(key: String?) = begin(key, if (key != null) Vault.of(key) else Vault.newOpen())

    private fun begin(key: String?, vault: Vault) {
        // What is remembered about the places is about the backup before.
        if (prefs.getString("vault", null) != vault.id) list.all().forEach { standing.forget(it.id); standing.begin(it.id) }
        prefs.edit().putString("vault", vault.id).putString("key", key?.let(safe::seal)).apply()
    }

    /** What was sent stays where it is. */
    fun stop() {
        list.all().forEach { gate.drop(it.id) }
        prefs.edit().clear().apply()
        safe.forget()
        memory.deleteRecursively()
        changed.update { it + 1 }
    }

    private fun vault(): Vault? = if (!ready) null else if (encrypted) key?.let(Vault::of) else Vault.open(prefs.getString("vault", null)!!)
    private fun engine(v: Vault? = vault()): Backup? = v?.let { Backup(store.root, memory, it, me(), voices, Keys.codes().map(Vault::of)) }

    /** The number of this phone. Android does not copy this folder when everything moves to a new phone, so the new one gets its own. */
    private fun me(): String = synchronized(lock) {
        val f = File(ctx.noBackupFilesDir, "phone")
        runCatching { f.readText() }.getOrNull()?.takeIf { it.matches(Vault.ID) } ?: Vault.newOpen().id.also(f::writeAtomically)
    }

    /** Those that are on. One that cannot be used now is there too, and says why when it is asked. */
    fun places(): List<Place> = places { false }
    private fun places(cancelled: () -> Boolean): List<Place> = all().filter { it.on }.map { d ->
        shut(d)?.let { Shut(d.id, it) } ?: open(d, null, cancelled) { if (list[d.id]?.let(::waits) != false) throw Place.Refused(Place.Why.WIFI) }
    }

    /** [before]: called before every request to somebody else's computer, and may refuse. */
    private fun open(d: Destination, typed: MutableMap<String, String>?, cancelled: () -> Boolean, before: () -> Unit = {}): Place = when (d.kind) {
        Destination.HOME -> shut(d)?.let { Shut(d.id, it) } ?: HomePlace(gate, cancelled)
        Destination.FOLDER -> try { FolderPlace(ctx, tree(d), cancelled) } catch (e: Exception) { Shut(d.id, reason(folderSaid(e))) }
        Destination.DRIVE -> google.place(cancelled, before)
        else -> KINDS.firstOrNull { it.name == d.kind }.let { k ->
            val to = k?.to(d.settings)
            val sign = typed ?: HashMap(gate.kept(d.id).orEmpty())
            if (k == null || to == null) Shut(d.id, Place.Why.MOVED) else if (!sign.keys.containsAll(k.secrets)) Shut(d.id, Place.Why.SIGN_AGAIN) else {
                val send = gate.door(to, cancelled)
                k.open(d.id, d.settings, line({ before(); send(it) }, sign::getValue) { name, value ->
                    sign[name] = value
                    if (typed == null) gate.keep(d.id, sign)
                })
            }
        }
    }

    private val costly get() = ctx.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
    private fun waits(d: Destination) = d.outside && !d.mobile && costly
    /** Whether it is worth asking while the owner is not there. */
    private fun byItself(d: Destination) = !waits(d) && !standing.rests(d.id)

    /** [at]: when everything was there the last time. [why]: what stopped it since. */
    data class State(val at: Long, val why: String?, val waiting: Int, val damaged: Int)

    fun state(place: Place): State = engine().let { e -> State(standing.at(place.id), if (e == null) Place.Why.KEY.name else standing.why(place.id)?.name, e?.waiting(place.id) ?: store.all().count { it.isFinished }, standing.damaged(place.id)) }

    /** Recordings that at least one of the places has, the way they are now. */
    fun there(): Set<String> = engine()?.let { e -> list.all().filter { it.on && shut(it) == null }.flatMapTo(HashSet()) { e.there(it.id) } }.orEmpty()

    enum class Trouble { /** It is on, and has nowhere to go. */ NOWHERE, /** The phone lost the key, so nothing is sent. */ KEY, /** Nothing got to one of the places for a week. */ LATE }

    /** In one word. [needs] says which place and why. */
    fun trouble(): Trouble? {
        if (!ready) return null
        if (!somewhere) return Trouble.NOWHERE
        if (encrypted && key == null) return Trouble.KEY
        return Trouble.LATE.takeIf { all().any { standing.known(it.id); it.on && standing.late(it.id) } }
    }

    /** One place that fails does not stop the others. Returns what each of them said, and throws nothing but a stop. */
    fun run(look: Backup.Look?, cancelled: () -> Boolean, progress: (Float) -> Unit): Map<Place, String?> {
        val all = places(cancelled).filter { p -> look != null || list[p.id]?.let(::byItself) != false }
        val engine = try { engine() } catch (_: Exception) { return all.associateWith { Place.Why.HERE.name } }
        if (engine == null) return if (ready) all.onEach { standing.stopped(it.id, Place.Why.KEY) }.associateWith { Place.Why.KEY.name } else emptyMap()
        try {
            return Round(standing, { changed.update { it + 1 } }) { Log.i("HED", it) }.go(
                all, engine, runCatching { Settings(ctx, store).read(voices) }.getOrNull(), runCatching { store.erased }.getOrDefault(emptySet()), look,
                { p -> ready && list[p.id]?.let { it.on && (p is Shut || shut(it) == null) } == true }, cancelled,
                { p, id, bytes -> if (p !is FolderPlace) gate.note(Sent(System.currentTimeMillis(), id, list[p.id]?.let(::name).orEmpty(), bytes, backup = true)) }, progress,
            ).mapValues { it.value?.name }
        } finally {
            if (!ready) memory.deleteRecursively()
        }
    }

    /** Whether there is anything to do that is worth waking a computer for. */
    fun due(): Boolean = ready && runCatching { engine().let { e -> all().any { it.on && byItself(it) && (!standing.fresh(it.id) || (e?.waiting(it.id) ?: 0) > 0) } } }.getOrDefault(true)

    // Bringing back

    /** A backup that was found. How many recordings are in it, and whether a key is needed. [unsure]: nothing there can tell, so the owner should be offered both. */
    data class Found(val vault: String, val recordings: Int, val encrypted: Boolean, val unsure: Boolean = false)

    fun place(from: Uri?): Place = source(from).let { open(it.place, null, { false }) }

    fun find(from: Source, cancelled: () -> Boolean = { false }): List<Found> = find(open(from.place, from.typed, cancelled), cancelled)
    fun find(place: Place, cancelled: () -> Boolean = { false }): List<Found> = Patient(place, MINUTE, cancelled).let { p ->
        p.vaults().mapNotNull { v ->
            val names = p.list(v).keys
            val n = names.count { "-d-" in it }
            if (n == 0) null else Backup.closed(p, v, names).let { Found(v, n, it ?: true, unsure = it == null) }
        }
    }

    /** From a folder, from [DRIVE], or from the computer at home. */
    fun restore(from: Uri?, key: String?, vault: String?, cancelled: () -> Boolean, progress: (Float) -> Unit): Backup.Restored = restore(source(from), key, vault, cancelled, progress)

    /** [vault] is only for a backup without a key. [had]: a backup was on when this was asked for, so one that was stopped since stays stopped. */
    fun restore(from: Source, key: String?, vault: String?, cancelled: () -> Boolean, progress: (Float) -> Unit, had: Boolean = ready): Backup.Restored {
        val v = if (key != null) Vault.of(key) else Vault.open(vault!!)
        val place = open(from.place, from.typed, cancelled)
        // What people sound like comes back only where recognizing speakers is on. Whoever never chose on this phone gets what the backup says.
        val app = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        val r = Round.alone(from.place.id, cancelled) {
            engine(v)!!.restore(place, cancelled, { bytes -> if (!hasRoom(ctx, store, bytes)) throw Backup.NoRoom() }, progress, { s -> if (!app.contains("voices") && s?.has("voices") == true) app.edit().putBoolean("voices", true).commit() }) { o, peaks, sound ->
                val user = o.getJSONObject("user")
                // The thirty days begin again, or it would be gone as soon as it came back.
                if (user.optLong("deletedAt") > 0) user.put("deletedAt", System.currentTimeMillis())
                val sounds = o.remove("voices")
                store.rebuild(ctx.cacheDir, o, peaks, sound) { d -> if (sounds != null && app.getBoolean("voices", false)) voices(d).writeAtomically(sounds.toString()) }
            }
        }
        r.settings?.let { Settings(ctx, store).write(it) }
        // From now on this phone goes on with the same backup. One that everybody can read is only begun by the owner.
        if (!had && !ready && key != null) {
            begin(key, v)
            add(from)
        }
        changed.update { it + 1 }
        Log.i("HED", "restored ${r.made}, here ${r.here}, damaged ${r.damaged}, closed ${r.closed}, unfinished ${r.unfinished}")
        return r
    }

    private fun voices(d: RecordingDir) = File(d.dir, "voices.json")

    companion object {
        /** Goes up when something about a backup changed, so a screen looks again. */
        val changed = MutableStateFlow(0)
        /** Where to bring back from, instead of a folder. */
        val DRIVE: Uri = Uri.parse("hed-drive:")
        private const val MINUTE = 90_000L
        private val lock = Any()
    }
}

/** What the owner chose in the app, apart from what belongs to this phone only: which computer it knows and where its copies are. */
class Settings(private val ctx: Context, private val store: Store) {
    private val app = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val player = ctx.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val people = File(ctx.filesDir, "voices.json")

    fun read(voices: Boolean): JSONObject = JSONObject().put("v", 1)
        .put("names", app.getString("names", null)).put("look", app.getString("look", null)).put("list", app.getString("list", null)).put("fileName", store.fileName.joinToString(" ")).put("headset", store.headset).put("templates", app.getString("templates", null)).put("autoSum", app.getBoolean("autoSum", true)).put("autoText", app.getLong("autoText", 0) > 0)
        .put("speed", player.getFloat("speed", 1f).toDouble()).put("skipSilence", player.getBoolean("skipSilence", false)).put("skip", player.getInt("skip", 10)).put("profile", store.lastProfile).put("profiles", store.profiles).put("export", app.getString("export", null))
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
        val skip = if (o.has("skip")) o.getInt("skip").coerceIn(1, 600) else null // seconds that a button jumps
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
            if ((over || !player.contains("skip")) && skip != null) putInt("skip", skip)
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
