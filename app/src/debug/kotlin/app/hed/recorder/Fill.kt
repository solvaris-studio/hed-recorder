package app.hed.recorder

import android.content.Context
import android.util.Log
import app.hed.audio.Container
import app.hed.audio.Paragraph
import app.hed.audio.Profile
import app.hed.audio.RecordingDir
import app.hed.audio.Store
import app.hed.audio.Transcript
import app.hed.audio.UserMeta
import app.hed.audio.Wav
import app.hed.audio.Word
import org.json.JSONArray
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** Made-up recordings, to measure and look at a full library. The sound is one second of silence, whatever the length says. */
object Fill {
    private val titles = listOf("תכנון השקת האתר", "שיחה עם הקבלן", "מבוא לסטטיסטיקה, שיעור 7", "רעיון לפתיחה של ההרצאה", "ראיון עם סבתא רחל", "Weekly sync עם הצוות", "פגישת הורים", null, null)
    private val folders = listOf("עבודה", "לימודים", "משפחה", null, null)

    private val spoken = ("אנחנו צריכים לסגור את התאריך של ההשקה לפני סוף החודש ואז לעבור על התקציב עם הלקוח כי הוא ביקש שינויים בעיצוב של הדף הראשי " +
        "ואני חושב שכדאי לדבר על זה עם המפתחים מחר בבוקר לפני שמתחילים את ה deployment החדש של המערכת אבל קודם נבדוק מה המצב בשטח").split(' ')

    /** About [words] made-up words. Every fiftieth recording has "בפגישה" in it, once. */
    private fun transcript(random: Random, i: Int, words: Int, seconds: Long): Transcript {
        val step = (seconds * 1000 / words).toInt()
        val all = List(words) { k -> Word(if (i % 50 == 0 && k == words / 2) "בפגישה" else spoken[random.nextInt(spoken.size)], k * step, k * step + step * 3 / 4, 0.9f) }
        return Transcript("made-up", 1, all.chunked(60).map { Paragraph(it) })
    }

    fun run(ctx: Context, count: Int, words: Int) = thread {
        val store = Store(ctx)
        store.copyTarget = Store.COPY_NONE
        val random = Random(7)
        var at = System.currentTimeMillis() - 3_600_000
        val names = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())
        repeat(count) { i ->
            at -= random.nextLong(600_000, 30_000_000)
            val d = RecordingDir(File(store.root, names.format(Instant.ofEpochMilli(at))).apply { mkdirs() })
            val profile = Profile.byId("music")
            check(profile.container == Container.WAV)
            val bytes = profile.spec.rate * profile.spec.channels * 2
            File(d.dir, "audio.wav").outputStream().use { it.write(Wav.header(profile.spec, bytes.toLong())); it.write(ByteArray(bytes)) }
            val seconds = random.nextLong(20, if (i % 4 == 0) 5400 else 1500)
            d.peaks.writeBytes(ByteArray((seconds * 20).toInt()) { k -> (30 + abs(sin(k / 37.0) * sin(k / 311.0)) * 150 + random.nextInt(50)).toInt().toByte() })
            val meta = RecordingDir.Meta(Profile.byId(listOf("meeting", "lecture", "note", "interview")[i % 4]), at, "Asia/Jerusalem", null)
            val marks = JSONArray()
            if (i % 3 == 0) marks.put(org.json.JSONObject().put("frame", meta.profile.spec.rate * seconds / 3).put("text", "תאריך ההשקה"))
            d.meta.writeText(meta.toJson().toString())
            val tags = if (i % 5 == 0) listOf("חשוב") else emptyList()
            d.user.writeText(UserMeta(titles[i % titles.size], folders[i % folders.size], tags, i % 11 == 0).toJson().toString())
            if (words > 0) d.transcript.writeText(transcript(random, i, random.nextInt(words / 2, words * 3 / 2), seconds).toJson().toString())
            d.done.writeText(
                meta.toJson().put("file", "audio.wav").put("frames", meta.profile.spec.rate * seconds).put("sha256", "made-up").put("bytes", seconds * 12_000)
                    .put("recovered", i % 40 == 3).put("markers", marks).toString(),
            )
        }
        Log.i("HEDFILL", "made $count")
    }
}
