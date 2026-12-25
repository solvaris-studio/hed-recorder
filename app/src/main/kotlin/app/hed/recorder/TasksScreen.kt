package app.hed.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hed.audio.Task
import app.hed.data.Recording
import app.hed.data.Todo
import app.hed.design.Hed
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import app.hed.design.R as D

fun Recording.day(): LocalDate = Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault()).toLocalDate()

/** The tasks from all the recordings, by the day they were said. */
@Composable
fun TasksScreen(todos: List<Todo>, all: List<Recording>, actions: Actions, onOpen: (Recording, Long) -> Unit) {
    val c = Hed.colors
    val ctx = LocalContext.current
    var whole by rememberSaveable { mutableStateOf(false) }
    val any = todos.any { it.state != Task.State.REJECTED }
    val lines = remember(todos, all, whole) {
        val by = all.associateBy { it.id }
        buildList<Any> {
            todos.filter { it.state == Task.State.SUGGESTED || it.state == Task.State.ACCEPTED || whole && it.state == Task.State.DONE }.mapNotNull { t -> by[t.recording]?.let { it to t } }
                .groupBy { it.first.day() }.toSortedMap(reverseOrder()).forEach { (day, of) ->
                    add(day)
                    addAll(of)
                }
        }
    }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Text(stringResource(R.string.tasks), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            if (any) Row(Modifier.padding(horizontal = 20.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val one = Modifier.semantics { role = Role.RadioButton }
                FilterChip(!whole, { whole = false }, { Text(stringResource(R.string.tasks_open), style = MaterialTheme.typography.bodyMedium) }, one)
                FilterChip(whole, { whole = true }, { Text(stringResource(R.string.tasks_with_done), style = MaterialTheme.typography.bodyMedium) }, one)
            }
            if (lines.isEmpty()) Text(stringResource(if (any) R.string.tasks_none_open else R.string.tasks_none), Modifier.padding(20.dp), color = c.soft, style = MaterialTheme.typography.bodyLarge)
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                items(lines) { l ->
                    if (l is LocalDate) Text(dayName(l), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    else {
                        @Suppress("UNCHECKED_CAST")
                        val (r, t) = l as Pair<Recording, Todo>
                        TaskLine(t, isolated(ctx.titleOf(r)), { onOpen(r, t.atMs.toLong()) }) { actions.mark(t, it) }
                    }
                }
            }
        }
    }
}
