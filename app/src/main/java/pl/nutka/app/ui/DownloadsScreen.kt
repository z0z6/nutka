package pl.nutka.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.nutka.app.DownloadTask
import pl.nutka.app.Downloads
import pl.nutka.app.History
import pl.nutka.app.Storage
import pl.nutka.app.TaskState
import java.text.DateFormat
import java.util.Date

@Composable
fun DownloadsScreen(tasks: List<DownloadTask>) {
    val context = LocalContext.current
    val history by History.items.collectAsStateWithLifecycle()
    val target = Storage.describeTarget(context)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pobieranie", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (tasks.any { !it.isActive }) {
                    TextButton(onClick = { Downloads.clearFinished() }) { Text("Wyczyść zakończone") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Folder: $target",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } }

        if (tasks.isEmpty()) {
            item {
                Text(
                    "Brak pobrań w tej sesji. Udostępnij film z YouTube do Nutki albo wyszukaj utwór.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }

        items(tasks.asReversed(), key = { it.id }) { task -> TaskCard(task) }

        if (history.isNotEmpty()) {
            item {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Historia", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { History.clear(context) }) { Text("Wyczyść historię") }
                }
            }
            itemsIndexed(history, key = { i, _ -> "h$i" }) { _, h ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.MusicNote, contentDescription = null,
                            modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(h.time)) +
                            " · " + h.where,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 26.dp),
                    )
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun TaskCard(task: DownloadTask) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (icon, tint) = when (task.state) {
                    TaskState.QUEUED -> Icons.Filled.Schedule to MaterialTheme.colorScheme.onSurfaceVariant
                    TaskState.RUNNING -> Icons.Filled.MusicNote to MaterialTheme.colorScheme.primary
                    TaskState.DONE -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
                    TaskState.FAILED -> Icons.Filled.Error to MaterialTheme.colorScheme.error
                    TaskState.CANCELED -> Icons.Filled.Block to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (task.state == TaskState.RUNNING) {
                Spacer(Modifier.height(8.dp))
                if (task.progress >= 0f) {
                    LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                task.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (task.state == TaskState.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (task.isActive) {
                    TextButton(onClick = { Downloads.cancel(task.id) }) { Text("Anuluj") }
                } else {
                    if (task.state == TaskState.FAILED || task.state == TaskState.CANCELED) {
                        TextButton(onClick = { Downloads.retry(task.id) }) { Text("Ponów") }
                    }
                    TextButton(onClick = { Downloads.remove(task.id) }) { Text("Usuń z listy") }
                }
            }
        }
    }
}
