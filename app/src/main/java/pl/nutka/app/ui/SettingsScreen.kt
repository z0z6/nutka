package pl.nutka.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pl.nutka.app.AdBlock
import pl.nutka.app.AudioFormat
import pl.nutka.app.Engine
import pl.nutka.app.Prefs
import pl.nutka.app.Storage

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()

    var format by remember { mutableStateOf(prefs.format) }
    var folderName by remember { mutableStateOf(prefs.folderName) }
    var treeUri by remember { mutableStateOf(prefs.customTreeUri) }
    var autoDownload by remember { mutableStateOf(prefs.autoDownloadOnShare) }
    var embedCover by remember { mutableStateOf(prefs.embedCover) }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateEngine) }
    var engineVersion by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    val adBlockEnabled by AdBlock.enabledFlow.collectAsStateWithLifecycle()
    val adListSize by AdBlock.listSize.collectAsStateWithLifecycle()
    val adBlocked by AdBlock.blockedCount.collectAsStateWithLifecycle()
    var adUpdating by remember { mutableStateOf(false) }
    var adMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { engineVersion = Engine.version(context) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                prefs.customTreeUri = uri.toString()
                treeUri = uri.toString()
            } catch (e: SecurityException) {
                Toast.makeText(context, "Nie można użyć tego folderu – wybierz inny", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Ustawienia", style = MaterialTheme.typography.headlineSmall)

        SectionTitle("Format dźwięku")
        AudioFormat.entries.forEach { f ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = format == f,
                        onClick = { format = f; prefs.format = f },
                        role = Role.RadioButton,
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = format == f, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(f.label, style = MaterialTheme.typography.bodyLarge)
            }
        }

        SectionTitle("Folder na telefonie")
        val currentTree = treeUri
        if (currentTree == null) {
            OutlinedTextField(
                value = folderName,
                onValueChange = { folderName = it; prefs.folderName = it },
                label = { Text("Nazwa folderu w katalogu Muzyka") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Hint("Pliki trafią do: Muzyka/${Storage.sanitizeFolder(folderName)} – widzą je wszystkie odtwarzacze muzyki.")
        } else {
            Text("Wybrany folder: " + Storage.describeTree(context, Uri.parse(currentTree)))
            TextButton(onClick = { prefs.customTreeUri = null; treeUri = null }) {
                Text("Wróć do folderu w katalogu Muzyka")
            }
        }
        OutlinedButton(onClick = { folderPicker.launch(null) }) {
            Text(if (currentTree == null) "Wybierz dowolny inny folder…" else "Zmień folder…")
        }

        SectionTitle("Udostępnianie i tagi")
        SwitchRow(
            title = "Pobieraj od razu po udostępnieniu",
            subtitle = "„Udostępnij → Pobierz w Nutce” w YouTube od razu dodaje utwór do kolejki. " +
                "Wyłącz, jeśli wolisz najpierw zobaczyć aplikację.",
            checked = autoDownload,
            onChange = { autoDownload = it; prefs.autoDownloadOnShare = it },
        )
        SwitchRow(
            title = "Okładka i tagi",
            subtitle = "Dodaje miniaturę jako okładkę albumu oraz tytuł i wykonawcę (MP3, M4A).",
            checked = embedCover,
            onChange = { embedCover = it; prefs.embedCover = it },
        )

        SectionTitle("Blokowanie reklam")
        SwitchRow(
            title = "Blokuj reklamy w zakładce YouTube",
            subtitle = "Usuwa reklamy przed filmem i w jego trakcie, banery oraz promowane pozycje na liście. " +
                "Reklama, która mimo to się pojawi, jest wyciszana i pomijana automatycznie.",
            checked = adBlockEnabled,
            onChange = { AdBlock.setEnabled(context, it) },
        )
        if (adBlockEnabled) {
            Hint(
                "Listy filtrów: " + (if (adListSize > 0) "$adListSize domen reklamowych" else "wbudowane (pełne pobiorą się automatycznie)") +
                    " – aktualizowane same raz dziennie.\nZablokowane połączenia od uruchomienia: $adBlocked"
            )
            OutlinedButton(
                enabled = !adUpdating,
                onClick = {
                    adUpdating = true
                    adMessage = null
                    scope.launch {
                        adMessage = AdBlock.updateNow(context)
                        adUpdating = false
                    }
                },
            ) { Text(if (adUpdating) "Aktualizuję listy…" else "Aktualizuj listy filtrów teraz") }
            adMessage?.let { Hint(it) }
        }

        SectionTitle("Silnik pobierania (yt-dlp)")
        Text("Wersja: " + (engineVersion ?: "wbudowana w aplikację"))
        Hint("YouTube często zmienia swoją stronę. Jeśli pobieranie przestanie działać, zaktualizuj silnik – nie trzeba instalować nowej wersji aplikacji.")
        Button(
            enabled = !updating,
            onClick = {
                updating = true
                updateMessage = null
                scope.launch {
                    updateMessage = Engine.update(context)
                    engineVersion = Engine.version(context)
                    updating = false
                }
            },
        ) { Text(if (updating) "Aktualizuję…" else "Aktualizuj silnik teraz") }
        updateMessage?.let { Hint(it) }
        SwitchRow(
            title = "Aktualizuj automatycznie",
            subtitle = "Sprawdza nową wersję yt-dlp najwyżej raz dziennie, przy uruchomieniu aplikacji.",
            checked = autoUpdate,
            onChange = { autoUpdate = it; prefs.autoUpdateEngine = it },
        )

        SectionTitle("Informacje")
        Hint(
            "Nutka korzysta z otwartego oprogramowania yt-dlp i FFmpeg. Pobieraj tylko materiały, " +
                "do których masz prawo (np. własne nagrania, utwory na wolnych licencjach) – " +
                "regulamin YouTube nie zezwala na pobieranie bez zgody autora."
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(16.dp))
    HorizontalDivider()
    Spacer(Modifier.height(12.dp))
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
