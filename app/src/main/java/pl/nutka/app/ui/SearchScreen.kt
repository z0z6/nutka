package pl.nutka.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pl.nutka.app.Downloads
import pl.nutka.app.Engine
import pl.nutka.app.SearchResult
import pl.nutka.app.UrlUtils

@Composable
fun SearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    onShowDownloads: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val engineStatus by Engine.status.collectAsStateWithLifecycle()

    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val added = remember { mutableStateListOf<String>() }

    val urls = remember(query) {
        UrlUtils.extractUrls(query).map { u -> UrlUtils.videoId(u)?.let { UrlUtils.canonical(it) } ?: u }.distinct()
    }
    val lines = remember(query) { query.lines().map { it.trim() }.filter { it.isNotEmpty() } }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun search() {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        focus.clearFocus()
        searching = true
        error = null
        scope.launch {
            try {
                results = Engine.search(context, q)
                if (results.isEmpty()) error = "Brak wyników dla „$q”."
            } catch (e: Throwable) {
                error = "Wyszukiwanie nie powiodło się. Sprawdź internet albo zaktualizuj silnik w Ustawieniach.\n" +
                    (e.message?.lineSequence()?.lastOrNull { it.isNotBlank() } ?: "")
            } finally {
                searching = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("Nutka", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Wpisz tytuł i wykonawcę, wklej link z YouTube albo listę utworów (jeden w linii).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Utwór, wykonawca lub link") },
            maxLines = 6,
            trailingIcon = {
                Row {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange(""); results = emptyList(); error = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Wyczyść")
                        }
                    }
                    IconButton(onClick = {
                        clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { onQueryChange(it) }
                            ?: toast("Schowek jest pusty")
                    }) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = "Wklej")
                    }
                }
            },
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (urls.isNotEmpty()) {
                Button(onClick = {
                    urls.forEach { Downloads.enqueue(it) }
                    toast(if (urls.size == 1) "Dodano do pobierania" else "Dodano ${urls.size} linków")
                    onQueryChange("")
                    onShowDownloads()
                }) {
                    Icon(Icons.Filled.Download, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (urls.size == 1) "Pobierz z linku" else "Pobierz ${urls.size} linki")
                }
            } else {
                Button(onClick = { search() }, enabled = query.isNotBlank() && !searching) {
                    Icon(Icons.Filled.Search, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Szukaj")
                }
                if (lines.size > 1) {
                    OutlinedButton(onClick = {
                        lines.forEach { Downloads.enqueueSearch(it) }
                        toast("Dodano ${lines.size} utworów (pierwszy wynik dla każdej linii)")
                        onQueryChange("")
                        onShowDownloads()
                    }) {
                        Icon(Icons.Filled.PlaylistAdd, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Pobierz listę (${lines.size})")
                    }
                }
            }
            if (searching) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }

        engineStatus?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }

        if (results.isEmpty() && !searching && error == null) {
            HelpCard()
        } else {
            LazyColumn(
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.id }) { r ->
                    ResultRow(
                        result = r,
                        added = r.id in added,
                        onDownload = {
                            Downloads.enqueue(r.url, r.title)
                            added += r.id
                            toast("Dodano: ${r.title}")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultRow(result: SearchResult, added: Boolean, onDownload: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = result.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(112.dp)
                .height(63.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                result.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(result.channel, formatDuration(result.durationSec)).filter { it.isNotBlank() }
            Text(
                meta.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FilledTonalIconButton(onClick = onDownload) {
            Icon(
                if (added) Icons.Filled.CheckCircle else Icons.Filled.Download,
                contentDescription = "Pobierz",
            )
        }
    }
}

@Composable
private fun HelpCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Jak pobierać", style = MaterialTheme.typography.titleMedium)
            Text("• Aplikacja YouTube / YouTube Music: pod filmem „Udostępnij” → „Pobierz w Nutce”. Pobieranie rusza w tle, możesz dalej oglądać.")
            Text("• Przeglądarka (Chrome, Firefox…): menu ⋮ → „Udostępnij” → „Pobierz w Nutce”, albo zaznacz link i wybierz „Pobierz w Nutce”.")
            Text("• Zakładka YouTube: przeglądaj YouTube w aplikacji i naciśnij „Pobierz” przy otwartym filmie.")
            Text("• Tutaj: wyszukaj utwór albo wklej kilka tytułów – po jednym w linii.")
            Text(
                "Pliki trafiają do folderu ustawionego w Ustawieniach (domyślnie Muzyka/Nutka).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatDuration(sec: Long): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
