package app.hed.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hed.design.Hed
import app.hed.text.Gate
import app.hed.text.Serving
import app.hed.text.Site

/** The address and the code that a computer on the same network types into its browser, for as long as this screen is open. */
@Composable
fun TransferScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hed.colors
    val now by Transfer.now.collectAsStateWithLifecycle()
    // It starts when the screen comes into sight. MainActivity stops it.
    LifecycleStartEffect(Unit) {
        if (Gate(ctx).nearby()) Transfer.start(ctx)
        onStopOrDispose {}
    }
    val serving = now?.serving
    val status = now?.status ?: Serving.Status()
    val view = LocalView.current
    val running = serving != null && status.stopped == null
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }
    Page(stringResource(R.string.transfer_title), onBack) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            AllowNearby { Transfer.start(ctx) } // Android may ask first, and its window does not stop the activity
            val wrong = now?.wrong ?: status.stopped?.let(Transfer::why)
            when {
                wrong != null -> {
                    Text(stringResource(wrong), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = c.rec, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                    Main(stringResource(R.string.transfer_again)) { Transfer.again(ctx) }
                }
                serving != null -> {
                    Text(stringResource(R.string.transfer_open), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    Typed(serving.address, MaterialTheme.typography.titleLarge)
                    // The code is good once: after a computer joined with it, only a new start gives one that another browser can use.
                    if (!status.joined) {
                        Text(stringResource(R.string.transfer_code), Modifier.padding(top = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                        // Read out digit by digit, and not as one large number.
                        Typed(serving.code, MaterialTheme.typography.headlineMedium, serving.code.toList().joinToString(" "))
                    }
                    Column(Modifier.padding(vertical = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        Text(
                            stringResource(when { status.receiving -> R.string.transfer_receiving; status.sending -> R.string.transfer_sending; status.joined -> R.string.transfer_joined; else -> R.string.transfer_waiting }),
                            color = c.tape, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge,
                        )
                        if (status.sent > 0) Text(pluralStringResource(R.plurals.transfer_sent, status.sent, status.sent), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (status.joined) Main(stringResource(R.string.transfer_again)) { Transfer.again(ctx) }
                    Text(stringResource(R.string.transfer_warning), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.transfer_print), Modifier.padding(top = 12.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
                    Typed(Site.shown(serving.print).split(':').chunked(8).joinToString("\n") { it.joinToString(":") }, MaterialTheme.typography.bodyMedium)
                }
                now != null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp), color = c.tape, trackColor = c.deck)
            }
            Text(stringResource(R.string.transfer_keep), Modifier.padding(top = 16.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.transfer_trust), Modifier.padding(top = 8.dp), color = c.soft, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Something that is typed or compared on the computer: left to right also in Hebrew, and large enough to read from there. */
@Composable
private fun Typed(text: String, style: TextStyle, /** What is read out instead. */ said: String? = null) = SelectionContainer {
    Text(
        text, Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Hed.colors.deck, Hed.buttonShape).padding(16.dp).semantics { if (said != null) contentDescription = said },
        style = Hed.digits.merge(style).copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Center),
    )
}
