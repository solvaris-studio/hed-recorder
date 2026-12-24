package app.hed.recorder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** What the owner wants to find in a summary, in their own words. */
data class Template(val name: String, val wish: String)

object Templates {
    /** Before the name of a template, where a kind of recording can also stand. */
    const val KIND = "own:"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Template> = runCatching {
        JSONArray(prefs(ctx).getString("templates", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> Template(o.getString("name"), o.getString("wish")) } } }
    }.getOrDefault(emptyList())

    /** [old] is replaced, and an empty [new] only takes it away. */
    fun save(ctx: Context, old: Template?, new: Template?) {
        val left = all(ctx).filter { it.name != old?.name && it.name != new?.name }
        prefs(ctx).edit().putString("templates", JSONArray((left + listOfNotNull(new)).map { JSONObject().put("name", it.name).put("wish", it.wish) }).toString()).apply()
    }
}
