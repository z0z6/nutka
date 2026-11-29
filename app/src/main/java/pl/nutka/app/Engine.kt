package pl.nutka.app

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SearchResult(
    val id: String,
    val title: String,
    val channel: String,
    val durationSec: Long,
) {
    val url: String get() = UrlUtils.canonical(id)
    val thumbnail: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
}

/** Opakowanie na yt-dlp + ffmpeg (biblioteka youtubedl-android). */
object Engine {
    private val initLock = Mutex()

    /** Blokada na czas pobierania/aktualizacji, żeby aktualizacja nie podmieniła yt-dlp w trakcie pracy. */
    private val useLock = Mutex()

    @Volatile
    private var ready = false

    private val _status = MutableStateFlow<String?>(null)
    /** Komunikat o stanie silnika (np. pierwsze przygotowanie) – do pokazania w UI. */
    val status: StateFlow<String?> = _status.asStateFlow()

    private val AUDIO_EXT = setOf("mp3", "m4a", "opus", "ogg", "webm", "aac", "flac", "wav", "mka")

    suspend fun ensureInit(context: Context) {
        if (ready) return
        withContext(Dispatchers.IO) {
            initLock.withLock {
                if (ready) return@withLock
                _status.value = "Przygotowuję silnik pobierania… (pierwsze uruchomienie trwa kilkanaście sekund)"
                try {
                    val app = context.applicationContext
                    YoutubeDL.getInstance().init(app)
                    FFmpeg.getInstance().init(app)
                    ready = true
                    _status.value = null
                } catch (e: Throwable) {
                    _status.value = "Nie udało się uruchomić silnika: ${e.message}"
                    throw e
                }
            }
        }
    }

    /** Automatyczna aktualizacja yt-dlp najwyżej raz na dobę (gdy włączona w ustawieniach). */
    suspend fun autoUpdateIfDue(context: Context) {
        val prefs = Prefs(context)
        if (!prefs.autoUpdateEngine) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastEngineUpdateCheck < 24L * 60 * 60 * 1000) return
        runCatching { update(context) }
    }

    /**
     * Aktualizuje yt-dlp do najnowszej wersji. Zwraca komunikat dla użytkownika.
     * Nowa wersja jest instalowana tylko z ważnym podpisem autorów yt-dlp (patrz [YtDlpUpdater]).
     */
    suspend fun update(context: Context): String = withContext(Dispatchers.IO) {
        ensureInit(context)
        useLock.withLock {
            try {
                val status = YtDlpUpdater.update(context.applicationContext)
                Prefs(context).lastEngineUpdateCheck = System.currentTimeMillis()
                when (status) {
                    YtDlpUpdater.Status.DONE -> "Zaktualizowano silnik do wersji ${version(context)} (podpis sprawdzony)"
                    YtDlpUpdater.Status.ALREADY_UP_TO_DATE -> "Masz już najnowszą wersję silnika"
                }
            } catch (e: Throwable) {
                "Nie udało się zaktualizować: ${e.message?.lineSequence()?.firstOrNull() ?: e.javaClass.simpleName}"
            }
        }
    }

    fun version(context: Context): String? =
        runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()

    /** Wyszukiwanie w YouTube bez klucza API (przez yt-dlp „ytsearch”). */
    suspend fun search(context: Context, query: String, count: Int = 15): List<SearchResult> =
        withContext(Dispatchers.IO) {
            ensureInit(context)
            val request = YoutubeDLRequest("ytsearch$count:$query")
            request.addOption("--flat-playlist")
            request.addOption("--dump-single-json")
            request.addOption("--no-warnings")
            val response = YoutubeDL.getInstance().execute(request, null, false, null)
            parseSearch(response.out)
        }

    private fun JSONObject.str(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "")

    private fun parseSearch(out: String): List<SearchResult> {
        val start = out.indexOf('{')
        if (start < 0) return emptyList()
        val json = JSONObject(out.substring(start))
        val entries = json.optJSONArray("entries") ?: JSONArray()
        val list = ArrayList<SearchResult>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val id = e.str("id")
            if (id.isBlank()) continue
            val duration = e.optDouble("duration", 0.0)
            list += SearchResult(
                id = id,
                title = e.str("title").ifBlank { id },
                channel = e.str("channel").ifBlank { e.str("uploader") },
                durationSec = if (duration.isNaN()) 0L else duration.toLong(),
            )
        }
        return list
    }

    /**
     * Pobiera dźwięk do katalogu [workDir] i zwraca gotowy plik.
     * [onProgress] dostaje postęp 0..100 oraz bieżącą linię z yt-dlp.
     */
    suspend fun downloadAudio(
        context: Context,
        url: String,
        format: AudioFormat,
        embedCover: Boolean,
        processId: String,
        workDir: File,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        ensureInit(context)
        useLock.withLock {
            val withCover = embedCover && format != AudioFormat.OPUS
            var result = attempt(url, format, withCover, processId, workDir, onProgress)
            if (result.first == null && withCover) {
                // Druga próba bez okładki – na wypadek, gdyby to przetwarzanie miniatury zawiodło.
                workDir.listFiles()?.forEach { it.deleteRecursively() }
                onProgress(0f, "Ponawiam bez okładki…")
                result = attempt(url, format, false, processId, workDir, onProgress)
            }
            result.first ?: throw (result.second ?: IllegalStateException("yt-dlp nie utworzył pliku audio"))
        }
    }

    private fun attempt(
        url: String,
        format: AudioFormat,
        withCover: Boolean,
        processId: String,
        workDir: File,
        onProgress: (Float, String) -> Unit,
    ): Pair<File?, Throwable?> {
        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("--no-mtime")
        request.addOption("--newline")
        request.addOption("-o", File(workDir, "%(title).150B.%(ext)s").absolutePath)
        request.addOption("-x")
        when (format) {
            AudioFormat.MP3_BEST -> {
                request.addOption("--audio-format", "mp3")
                request.addOption("--audio-quality", "0")
            }
            AudioFormat.MP3_192 -> {
                request.addOption("--audio-format", "mp3")
                request.addOption("--audio-quality", "192K")
            }
            AudioFormat.M4A -> {
                request.addOption("-f", "bestaudio[ext=m4a]/bestaudio")
                request.addOption("--audio-format", "m4a")
            }
            AudioFormat.OPUS -> {
                request.addOption("-f", "bestaudio[acodec=opus]/bestaudio")
                request.addOption("--audio-format", "opus")
            }
        }
        request.addOption("--embed-metadata")
        if (withCover) {
            request.addOption("--embed-thumbnail")
            request.addOption("--convert-thumbnails", "jpg")
            // kwadratowa okładka (przycięcie miniatury 16:9)
            request.addOption(
                "--ppa",
                "ThumbnailsConvertor:-qmin 1 -q:v 1 -vf crop=\"'if(gt(ih,iw),iw,ih)':'if(gt(iw,ih),ih,iw)'\""
            )
        }

        var failure: Throwable? = null
        try {
            YoutubeDL.getInstance().execute(request, processId, false) { progress, _, line ->
                onProgress(progress, line)
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: Throwable) {
            failure = e
        }

        // Nawet gdy np. osadzanie okładki się nie uda, plik audio zwykle jest gotowy – ratujemy go.
        val audio = workDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in AUDIO_EXT }
            ?.maxByOrNull { it.length() }
        return Pair(audio, failure)
    }
}
