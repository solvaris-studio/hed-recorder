package app.hed.audio

import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.time.ZoneId

/** No description that this app writes is longer. What a file from outside promises beyond this is not even read. */
internal const val INCOMING_MOST = 32 shl 20

/**
 * The description in a file that somebody else may have made, written again from what this app understands of it. No key of it is kept as it came,
 * least of all one that says its content is closed. Everything the owner made stays. Null when it is not taken for a recording of ours.
 */
internal fun incoming(found: Embedded.Found): JSONObject? = runCatching {
    val json = found.json
    val info = Info.parse(json.toString())
    val spec = info.meta.profile.spec
    require(spec.rate in 8_000..384_000 && spec.channels in 1..8 && info.frames >= 1)
    require(info.file == "audio.${info.meta.profile.container.extension}")
    require(info.bytes == found.parts.sumOf { it.second - it.first })
    ZoneId.of(info.meta.zone) // the name of its file is made with it
    val user = UserMeta.parse(json.getJSONObject("user").toString()).copy(locked = false, deletedAt = 0)
    val out = recording(info, spans(json.optJSONArray("spans"))).put("id", json.getString("id")).put("user", user.toJson())
    // A text that cannot be read is left out, and the recording comes all the same.
    fun take(key: String, anew: (String) -> JSONObject?) {
        json.optJSONObject(key)?.let { o -> runCatching { anew(o.toString()) }.getOrNull() }?.let { out.put(key, it) }
    }
    take("transcript") { Transcript.parse(it).toJson() }
    take("insight") { s ->
        // Another app may have written this file. What the owner agreed to do is not taken from it.
        val i = Insight.parse(s)
        i.copy(tasks = i.tasks.map { if (it.state == Task.State.ACCEPTED || it.state == Task.State.DONE) it.copy(state = Task.State.SUGGESTED) else it }).toJson()
    }
    take("written") { s -> Written.parse(s).takeIf { it.isNotEmpty() }?.let { Written.toJson(it) } }
    out
}.getOrNull()

/**
 * One of our own files, of a recording that is [here]. One that is here without its sound gets it back from the file, when [sound] writes the very bytes that it was.
 * Then it is also out of the trash: whoever takes in its file asks for it, and what stays in the trash is erased in time, from the backups too.
 * Null when the file is to be taken in as any other.
 * [byItself]: a rule brought the file and nobody asked for it, so one in the trash stays as it is.
 */
internal fun takenBack(store: Store, cache: File, here: RecordingDir, byItself: Boolean = false, sound: (OutputStream) -> Unit): Making.Imported? {
    if (here.hasSound || byItself && runCatching { here.readUser().deletedAt > 0 }.getOrDefault(true)) return Making.Imported.Here(here.id)
    if (runCatching { store.bringBack(cache, here.id, sound) }.getOrDefault(false)) {
        // Only once its sound is here. One that cannot be written stays in the trash, with thirty days from now, and is told as before.
        val out = runCatching { here.readUser().let { if (it.deletedAt > 0) here.writeUser(it.copy(deletedAt = 0)) } }.isSuccess
        return if (out) Making.Imported.Done(here.id, back = true) else Making.Imported.Here(here.id)
    }
    // Another sound under the same name comes as a file of its own. Never into a locked one.
    return if (here.isShut || runCatching { here.readUser().locked }.getOrDefault(true)) Making.Imported.Here(here.id) else null
}
