package pl.nutka.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.nutka.app.Downloads

enum class Tab(val label: String, val icon: ImageVector) {
    SEARCH("Szukaj", Icons.Filled.Search),
    YOUTUBE("YouTube", Icons.Filled.OndemandVideo),
    DOWNLOADS("Pobrane", Icons.Filled.Download),
    SETTINGS("Ustawienia", Icons.Filled.Settings),
}

@Composable
fun NutkaApp(
    incomingText: String?,
    onIncomingConsumed: () -> Unit,
    openDownloads: Boolean,
    onOpenDownloadsConsumed: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    val web = remember { WebHolder() }
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val active = tasks.count { it.isActive }

    LaunchedEffect(incomingText) {
        if (incomingText != null) {
            query = incomingText
            tab = Tab.SEARCH
            onIncomingConsumed()
        }
    }
    LaunchedEffect(openDownloads) {
        if (openDownloads) {
            tab = Tab.DOWNLOADS
            onOpenDownloadsConsumed()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            if (t == Tab.DOWNLOADS && active > 0) {
                                BadgedBox(badge = { Badge { Text("$active") } }) {
                                    Icon(t.icon, contentDescription = t.label)
                                }
                            } else {
                                Icon(t.icon, contentDescription = t.label)
                            }
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when (tab) {
                Tab.SEARCH -> SearchScreen(
                    query = query,
                    onQueryChange = { query = it },
                    onShowDownloads = { tab = Tab.DOWNLOADS },
                )
                Tab.YOUTUBE -> YoutubeScreen(web)
                Tab.DOWNLOADS -> DownloadsScreen(tasks)
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}
