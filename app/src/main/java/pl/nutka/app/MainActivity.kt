package pl.nutka.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import pl.nutka.app.ui.NutkaApp
import pl.nutka.app.ui.NutkaTheme

class MainActivity : ComponentActivity() {

    /** Tekst przekazany z „Udostępnij” (gdy automatyczne pobieranie jest wyłączone). */
    private val incomingText = mutableStateOf<String?>(null)
    private val openDownloads = mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        askPermissions()
        setContent {
            NutkaTheme {
                NutkaApp(
                    incomingText = incomingText.value,
                    onIncomingConsumed = { incomingText.value = null },
                    openDownloads = openDownloads.value,
                    onOpenDownloadsConsumed = { openDownloads.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { incomingText.value = it }
        if (intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true) openDownloads.value = true
    }

    private fun askPermissions() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
    }

    companion object {
        const val EXTRA_TEXT = "pl.nutka.app.TEXT"
        const val EXTRA_OPEN_DOWNLOADS = "pl.nutka.app.OPEN_DOWNLOADS"
    }
}
