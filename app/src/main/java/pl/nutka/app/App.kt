package pl.nutka.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DownloadService.createChannels(this)
        History.load(this)
        Downloads.init(this)
        AdBlock.init(this)
        // Rozgrzewka silnika w tle (rozpakowanie Pythona przy pierwszym uruchomieniu)
        // i ewentualna codzienna aktualizacja yt-dlp.
        appScope.launch {
            runCatching {
                Engine.ensureInit(this@App)
                Engine.autoUpdateIfDue(this@App)
            }
        }
        // Bloker reklam: wczytanie zapisanych list filtrów i ich codzienna aktualizacja w tle.
        appScope.launch {
            runCatching {
                AdBlock.loadLists(this@App)
                AdBlock.autoUpdateIfDue(this@App)
            }
        }
    }
}
