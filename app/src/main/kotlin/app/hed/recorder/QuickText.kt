package app.hed.recorder

import android.content.ClipData
import android.content.Intent
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.hed.design.Hed
import app.hed.design.HedTheme
import app.hed.text.Gate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import app.hed.audio.copyIn
import app.hed.audio.isForeign
import app.hed.data.Library
import app.hed.design.R as D

/** A voice message from another app becomes text on the screen. It does not enter the library, and nothing of it is left when the screen closes. */
class QuickText : ComponentActivity() {
    /** Tells one process of the app from another. */
    private companion object { val RUN = System.nanoTime() }

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        Looks.scale(this, base)
    }

    private var id by mutableStateOf<String?>(null)
    private var unreadable by mutableStateOf(false)
    private var asked = false
    private var picked by mutableStateOf<Uri?>(null)
    private val uri get() = picked ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        picked = it
        if (it == null) finish() else begin()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The line of texts and the copy of the sound do not outlive the process. In a new one the message is read again.
        id = savedInstanceState?.getString("id")?.takeIf { savedInstanceState.getLong("run") == RUN }
        asked = savedInstanceState?.getBoolean("asked") == true
        picked = savedInstanceState?.let { BundleCompat.getParcelable(it, "picked", Uri::class.java) }
        if (id == null) begin()
        setContent { HedTheme(Looks.look.collectAsState().value) { Screen() } }
    }

    private fun begin() {
        if (!Texts.able(this)) return
        intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)?.let { getSystemService(ShortcutManager::class.java).reportShortcutUsed(it) } // keeps it in the first row
        if (uri == null) {
            if (!asked) pick.launch(arrayOf("audio/*", "video/*", "application/ogg"))
            asked = true
            return
        }
        lifecycleScope.launch {
            var f: File? = null
            var kept = false
            try {
                val copied = withContext(Dispatchers.IO) {
                    val store = Library.get(this@QuickText).store // the first time, it also clears what was left behind
                    f = File(File(noBackupFilesDir, "quick").apply { mkdirs() }, "${System.nanoTime()}")
                    runCatching {
                        check(isForeign(this@QuickText, uri!!))
                        copyIn(this@QuickText, store, uri!!, f!!, { !isActive })
                    }.isSuccess
                }
                if (!copied) { unreadable = true; return@launch }
                id = Texts.QUICK + f!!.path
                kept = true
                Texts.start(this@QuickText, listOf(id!!))
            } finally {
                if (!kept) f?.delete() // also when the screen closed in the middle
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("id", id)
        outState.putLong("run", RUN)
        outState.putParcelable("picked", picked)
        outState.putBoolean("asked", asked)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) id?.let(Texts::forget)
    }

    @OptIn(ExperimentalLayoutApi::class)
    @androidx.compose.runtime.Composable
    private fun Screen() {
        val c = Hed.colors
        val now by Texts.now.collectAsStateWithLifecycle()
        val waiting by Texts.waiting.collectAsStateWithLifecycle()
        val failed by Texts.failed.collectAsStateWithLifecycle()
        val ready by Texts.quick.collectAsStateWithLifecycle()
        val clipboard = LocalClipboard.current
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.quick_text), Modifier.weight(1f).semantics { heading() }, color = c.ink, style = MaterialTheme.typography.titleLarge)
                IconButton(::finish) { Icon(painterResource(D.drawable.ic_close), stringResource(R.string.done), tint = c.ink) }
            }
            val t = ready[id]
            val of = id
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (t != null) {
                    if (t.paragraphs.isEmpty()) Text(stringResource(R.string.quick_silent), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.soft, style = MaterialTheme.typography.bodyLarge)
                    // Announced when the text appears, and only when there is some.
                    val arrived = stringResource(R.string.quick_ready)
                    val pane = if (t.paragraphs.isEmpty()) Modifier else Modifier.semantics { paneTitle = arrived }
                    SelectionContainer {
                        Column(pane, verticalArrangement = Arrangement.spacedBy(12.dp)) { t.paragraphs.forEach { Text(it.text, Modifier.fillMaxWidth(), color = c.ink, style = MaterialTheme.typography.bodyLarge.along(it.text)) } }
                    }
                } else if (id == null && !unreadable && !Texts.able(this@QuickText)) {
                    Text(stringResource(R.string.model_missing), color = c.ink, style = MaterialTheme.typography.bodyLarge)
                    Button(
                        { startActivity(Intent(this@QuickText, MainActivity::class.java)); finish() }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape,
                        colors = ButtonDefaults.buttonColors(c.tape, c.background),
                    ) { Text(stringResource(R.string.quick_open), style = MaterialTheme.typography.labelLarge) }
                } else if (unreadable || id in failed) {
                    Text(stringResource(failed[id]?.takeIf { it != R.string.text_failed } ?: R.string.quick_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.ink, style = MaterialTheme.typography.bodyLarge)
                    // Once it is allowed, the failure is forgotten and the screen offers to start again.
                    if (!unreadable && remember { Gate(this@QuickText).active }) AllowNearby()
                } else if (of != null && of !in waiting && !Texts.holds(of)) {
                    // Cancelled on the notification, or Android ended it. The copy of the sound stays until this screen closes.
                    Text(stringResource(R.string.quick_stopped), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.ink, style = MaterialTheme.typography.bodyLarge)
                    Button(
                        { Texts.start(this@QuickText, listOf(of)) }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), shape = Hed.buttonShape,
                        colors = ButtonDefaults.buttonColors(c.tape, c.background),
                    ) { Text(stringResource(R.string.backup_look_again), style = MaterialTheme.typography.labelLarge) }
                } else Working(now?.takeIf { it.id == id }, stringResource(R.string.quick_about))
            }
            if (t != null && t.paragraphs.isNotEmpty()) {
                val text = t.paragraphs.joinToString("\n\n") { it.text }
                FlowRow(Modifier.fillMaxWidth().background(c.deck).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    TextButton({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text))) } }, Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.copy), style = MaterialTheme.typography.bodyLarge) }
                    TextButton({ startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }, Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(R.string.share), style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton({ uri?.let { Jobs.start(this@QuickText, Job.Import(listOf(it))) }; startActivity(Intent(this@QuickText, MainActivity::class.java)) }, Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(R.string.quick_keep), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
