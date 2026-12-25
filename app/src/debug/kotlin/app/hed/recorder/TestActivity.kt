package app.hed.recorder

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.util.Log
import app.hed.audio.Container
import app.hed.audio.Op
import app.hed.audio.RecorderService
import app.hed.backup.Backups
import app.hed.data.Library
import app.hed.rules.verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

/** adb shell am start -n io.github.solvaris_studio.hed/app.hed.recorder.TestActivity --es action START --es test_source pattern --es profile music */
class TestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getStringExtra("action") == "PIN_WIDGET") {
            getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(this, RecordWidget::class.java), null, null)
            return finish()
        }
        if (intent.getStringExtra("action") == "FILL") {
            Fill.run(this, intent.getIntExtra("count", 5000), intent.getIntExtra("words", 0))
            return finish()
        }
        // The transfer screen, with a server that answers this phone alone: `adb forward tcp:8765 tcp:8765`, then https://127.0.0.1:8765 on the computer.
        // With --ez here false the server is the real one. It stays so until the app's process ends.
        if (intent.getStringExtra("action") == "TRANSFER") {
            Transfer.here = intent.getBooleanExtra("here", true)
            Transfer.show = true
            startActivity(android.content.Intent(this, MainActivity::class.java))
            return finish()
        }
        // How long a search takes, from the words to the lines on the screen: ten times each, the first one apart.
        if (intent.getStringExtra("action") == "SEARCH") {
            val library = Library.get(this)
            val ctx = applicationContext
            MainScope().launch(Dispatchers.Default) {
                val t0 = System.nanoTime()
                library.refresh()
                Log.i("HEDTEST", "refresh ${(System.nanoTime() - t0) / 1_000_000} ms")
                val all = library.recordings.first()
                val index = SearchIndex(ctx)
                arrange(all, null, Filter(), index::text, library::find)
                all.forEach(index::text)
                for (q in intent.getStringExtra("words")!!.split('|')) {
                    val ms = List(10) { val t = System.nanoTime(); val n = arrange(all, q, Filter(), index::text, library::find).ids.size; (System.nanoTime() - t) / 1_000_000 to n }
                    Log.i("HEDTEST", "search \"$q\" in ${all.size}: found ${ms[0].second}, first ${ms[0].first} ms, median ${ms.map { it.first }.sorted()[5]} ms, worst ${ms.maxOf { it.first }} ms")
                }
            }
            return finish()
        }
        // Locks one recording or opens its lock, like the menu does, once there is a code.
        if (intent.getStringExtra("action") == "LOCK") {
            val library = Library.get(this)
            val on = intent.getBooleanExtra("on", true)
            MainScope().launch(Dispatchers.Default) {
                Log.i("HEDTEST", "lock $on begins")
                val r = library.lock(listOf(intent.getStringExtra("id")!!), on)
                Log.i("HEDTEST", "lock $on open=${r.open} damaged=${r.damaged}")
            }
            return finish()
        }
        // Brings in the speech model from a file the app can read, without the file picker.
        if (intent.getStringExtra("action") == "MODEL") {
            Jobs.start(this, Job.SpeechModel(android.net.Uri.fromFile(java.io.File(filesDir, "model.bin"))))
            return finish()
        }
        if (intent.getStringExtra("action") == "SUM") {
            Library.get(this).store.all().filter { it.isFinished && it.transcript.exists() && (intent.getStringExtra("id") ?: it.id) == it.id }.forEach { Texts.sum(this, it.id) }
            return finish()
        }
        // The questions in ask.txt, one in a line, asked like the screen asks them. The answers stay in a file, and only how many goes to the log.
        if (intent.getStringExtra("action") == "ASK") {
            val library = Library.get(this)
            val ctx = applicationContext
            val of = intent.getStringExtra("id").orEmpty()
            // One question, for the screen to show
            intent.getStringExtra("q")?.let { q ->
                MainScope().launch { Thoughts.ask(ctx, of, q, library.recordings.first()) }
                return finish()
            }
            MainScope().launch(Dispatchers.IO) {
                library.refresh()
                val all = library.recordings.first()
                val out = java.io.File(filesDir, "answers.txt").also { it.delete() }
                val found = java.io.File(filesDir, "ask.txt").readLines().filter { it.isNotBlank() }.count { q ->
                    val a = runCatching { Thoughts.answer(ctx, of, q, all) { false } }.getOrElse { Log.w("HEDTEST", "ask failed ${it.javaClass.simpleName}"); return@count false }
                    out.appendText(listOf(q, a.answer, a.quotes.joinToString(" / ") { "${it.recording} ${it.fromMs} ${it.text}" }).joinToString("\t") + "\n")
                    a.answer != ""
                }
                Log.i("HEDTEST", "asked, $found found")
            }
            return finish()
        }
        if (intent.getStringExtra("action") == "TRANSCRIBE") {
            Texts.start(this, intent.getStringExtra("id")?.let(::listOf) ?: Library.get(this).store.all().filter { it.isFinished && !it.transcript.exists() }.map { it.id })
            return finish()
        }
        // The same as the buttons on the backup screen. The key comes from a file, so it is in no log.
        if (intent.getStringExtra("action") == "BACKUP") {
            val b = Backups(this, Library.get(this).store)
            val key = java.io.File(filesDir, "test-key").takeIf { it.exists() }?.readText()?.trim()
            if (intent.getBooleanExtra("begin", false)) { b.begin(key); b.home = true; AutoBackup.schedule(this, again = true) }
            if (intent.getBooleanExtra("restore", false)) Jobs.start(this, Job.Restore(null, key, null, b.ready)) else Jobs.start(this, Job.Backup(app.hed.backup.Backup.Look.valueOf(intent.getStringExtra("look") ?: "SOME")))
            return finish()
        }
        // Rules from rules-test.json, saved like the editor saves them. {minute} in it becomes the minute that is [in] minutes away.
        if (intent.getStringExtra("action") == "RULES") {
            val ctx = applicationContext
            val at = java.time.LocalTime.now().plusMinutes(intent.getIntExtra("in", 1).toLong())
            MainScope().launch(Dispatchers.IO) {
                val text = java.io.File(filesDir, "rules-test.json").readText().replace("{minute}", (at.hour * 60 + at.minute).toString())
                val all = org.json.JSONArray(text)
                Automation.rules(ctx).run { all().forEach { remove(it.id) } }
                (0 until all.length()).forEach { Automation.save(ctx, app.hed.rules.Rule.parse(all.getJSONObject(it))!!) }
                Automation.wait(ctx, intent.getBooleanExtra("wait", false))
                val phone = Automation.phone(ctx)
                Automation.rules(ctx).all().forEach { r -> r.verdict(phone).let { Log.i("HEDTEST", "rule ${r.id} ${it.runs} ${it.why}") } }
                runOnUiThread { finish() }
            }
            return
        }
        // As if this Bluetooth device had connected. The emulator has none. A device with both kinds of link is imitated with --ei transport 1 and 2.
        if (intent.getStringExtra("action") == "BLUETOOTH") {
            Automation.bluetooth(applicationContext, intent.getStringExtra("address")!!, intent.getBooleanExtra("leaving", false), intent.getIntExtra("transport", 0))
            return finish()
        }
        if (intent.getStringExtra("action") == "HOOK") {
            app.hed.text.Gate(this).approve(java.io.File(filesDir, "test-hook").readText().trim(), true).let { Log.i("HEDTEST", "hook ${it?.id} ${it?.host}") }
            return finish()
        }
        // Every recording in every format. The files stay in the cache, for a script to check on the computer.
        if (intent.getStringExtra("action") == "EXPORT_ALL") {
            val ids = Library.get(this).store.all().filter { it.isFinished }.map { it.id }
            val only = intent.getStringExtra("format")
            FORMATS.filter { only == null || it.name == only }.forEach { f ->
                Jobs.start(this, Job.Export(ids, app.hed.audio.FileChoice(f, intent.getIntExtra("rate", 0), intent.getIntExtra("channels", 0), intent.getIntExtra("kbps", 0), intent.getBooleanExtra("level", false)), null))
            }
            return finish()
        }
        // A given number of random edits on one recording, one after the other, each saved like the screen saves it.
        if (intent.getStringExtra("action") == "EDIT") {
            val library = Library.get(this)
            val id = intent.getStringExtra("id")!!
            MainScope().launch {
                val (frames, _) = library.edits(id)!!
                val random = Random(5)
                repeat(intent.getIntExtra("count", 20)) { i ->
                    library.edit(this@TestActivity, id) { e ->
                        val from = random.nextLong(frames)
                        when (i % 5) {
                            3 -> e + Op(Op.Type.FADE, value = 0.5 + i / 10.0)
                            4 -> e + Op(Op.Type.LEVEL, value = i - 10.0)
                            else -> e + Op(Op.Type.CUT, from, minOf(frames, from + frames / 40))
                        }
                    }
                }
                Log.i("HEDTEST", "edited $id: " + library.edits(id))
            }
            return finish()
        }
        val service = RecorderService.intent(this, "app.hed." + intent.getStringExtra("action")).putExtras(intent)
        if (intent.getStringExtra("action") in setOf("START", "READY")) startForegroundService(service) else startService(service)
        finish()
    }
}
