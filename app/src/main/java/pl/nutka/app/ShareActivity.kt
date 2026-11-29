package pl.nutka.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity

/**
 * Niewidoczny ekran wywoływany z menu „Udostępnij” (aplikacja YouTube, YouTube Music,
 * przeglądarka) lub z menu zaznaczonego tekstu. Dodaje utwór do kolejki i od razu się zamyka,
 * więc możesz dalej oglądać/słuchać w YouTube.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = when (intent?.action) {
            Intent.ACTION_SEND ->
                intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }.orEmpty()

        val urls = UrlUtils.extractUrls(text).map { url ->
            UrlUtils.videoId(url)?.let { UrlUtils.canonical(it) } ?: url
        }.distinct()

        if (urls.isNotEmpty() && Prefs(this).autoDownloadOnShare) {
            // Tytuł z udostępnienia (YouTube czasem dokleja go przed linkiem)
            val sharedTitle = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
                ?.removePrefix("Watch \"")?.removeSuffix("\" on YouTube")
                ?.takeIf { urls.size == 1 && it.isNotBlank() }
            urls.forEach { Downloads.enqueue(it, sharedTitle) }
            val msg = if (urls.size == 1) "Nutka: dodano do pobierania"
            else "Nutka: dodano ${urls.size} utworów do pobierania"
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
    }
}
