package app.hed.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hed.design.Hed

@Composable
fun Welcome(onContinue: () -> Unit) {
    var agreed by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Hed.colors.background).safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.widthIn(max = 560.dp).weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(R.string.welcome_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            listOf(R.string.welcome_local, R.string.welcome_visible).forEach {
                Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
            }
            Column {
                Text(stringResource(R.string.welcome_law_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.welcome_law), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
                Option(agreed, stringResource(R.string.welcome_agree), null) { agreed = it }
            }
            Text(stringResource(R.string.welcome_permissions), color = Hed.colors.soft, style = MaterialTheme.typography.bodyMedium)
        }
        Button(onContinue, Modifier.widthIn(max = 560.dp).fillMaxWidth().defaultMinSize(minHeight = 64.dp), enabled = agreed, shape = Hed.buttonShape) {
            Text(stringResource(R.string.welcome_continue), style = MaterialTheme.typography.labelLarge)
        }
    }
}
