package app.hed.backup

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Somewhere the owner chose for the backup. Nothing here is a secret: what signs in is closed in the gate, under the same [id]. */
data class Destination(
    /** What this phone remembers about the place goes by it, so it does not change with the name. */
    val id: String,
    val kind: String,
    /** What the owner calls it, or empty when it has a name of its own. */
    val name: String,
    val settings: Map<String, String> = emptyMap(),
    val on: Boolean = true,
    /** Also over a connection that may cost money. */
    val mobile: Boolean = false,
) {
    /** Without the address, wherever this ends up. */
    override fun toString() = "Destination($id)"

    /** Somebody else's computer. */
    val outside get() = kind != HOME && kind != FOLDER

    companion object {
        const val HOME = "home"
        const val FOLDER = "folder"
        const val DRIVE = "drive"

        fun home(print: String, name: String) = Destination("home-" + print.take(12), HOME, name, mapOf(PRINT to print))
        fun folder(tree: String) = Destination("folder-" + Vault.sha(tree.toByteArray()).take(12), FOLDER, "", mapOf("tree" to tree))
        val drive = Destination("drive", DRIVE, "")
    }
}

/** The list of them, in the order they were added. */
internal class Destinations(private val prefs: SharedPreferences, /** The computer the phone is paired with now. */ private val paired: () -> Destination?) {
    private var read: Pair<String, List<Destination>>? = null

    fun all(): List<Destination> {
        val s = prefs.getString(LIST, null) ?: return move()
        read?.takeIf { it.first == s }?.let { return it.second }
        return JSONArray(s).let { a -> (0 until a.length()).map { of(a.getJSONObject(it)) } }.also { read = s to it }
    }

    operator fun get(id: String) = all().firstOrNull { it.id == id }

    /** Instead of the one with the same id, or at the end. */
    fun put(d: Destination) = write { all -> if (all.any { it.id == d.id }) all.map { if (it.id == d.id) d else it } else all + d }
    fun change(id: String, how: (Destination) -> Destination) = write { all -> all.map { if (it.id == id) how(it) else it } }
    fun remove(id: String) = write { all -> all.filter { it.id != id } }

    private fun write(how: (List<Destination>) -> List<Destination>) = synchronized(lock) { save(how(all())) }

    private fun save(all: List<Destination>) = prefs.edit().putString(LIST, JSONArray(all.map(::json)).toString()).apply()

    /** Until 0.11 there was at most one of each sort, each with settings of its own. Their ids stay, so nothing is sent again. */
    private fun move(): List<Destination> = synchronized(lock) {
        if (prefs.contains(LIST)) return all()
        val now = paired()
        val home = if (prefs.getBoolean("home", false)) prefs.getString("homePrint", null)?.let { p -> now?.takeIf { it.settings[PRINT] == p } ?: Destination.home(p, "") } ?: now else null
        val all = listOfNotNull(home, prefs.getString("folder", null)?.let(Destination::folder), if (prefs.getBoolean("drive", false)) Destination.drive else null)
        if (all.isEmpty()) return all
        save(all)
        prefs.edit().remove("home").remove("homePrint").remove("folder").remove("drive").remove("since").apply()
        all
    }

    private fun json(d: Destination) = JSONObject().put("id", d.id).put("kind", d.kind).put("name", d.name).put("settings", JSONObject(d.settings)).put("on", d.on).put("mobile", d.mobile)
    private fun of(o: JSONObject) = Destination(o.getString("id"), o.getString("kind"), o.getString("name"), o.getJSONObject("settings").let { s -> s.keys().asSequence().associateWith(s::getString) }, o.getBoolean("on"), o.getBoolean("mobile"))

    private companion object {
        const val LIST = "places"
        val lock = Any()
    }
}
