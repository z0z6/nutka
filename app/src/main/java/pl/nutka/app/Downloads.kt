package pl.nutka.app

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class TaskState { QUEUED, RUNNING, DONE, FAILED, CANCELED }

data class DownloadTask(
    val id: String,
    val url: String,
    val title: String,
    val state: TaskState = TaskState.QUEUED,
    /** 0..1, wartość ujemna = postęp nieokreślony */
    val progress: Float = -1f,
    val message: String = "W kolejce",
    val finishedAt: Long = 0L,
) {
    val isActive: Boolean get() = state == TaskState.QUEUED || state == TaskState.RUNNING
}

/** Kolejka pobrań – działa w tle (utrzymywana przy życiu przez [DownloadService]). */
object Downloads {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val canceled: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val destinationRegex = Regex("""Destination:\s*(.+)$""")

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        scope.launch {
            for (id in queue) runTask(id)
        }
    }

    /**
     * Dodaje do kolejki link (YouTube lub inny obsługiwany przez yt-dlp)
     * albo frazę „ytsearch1:…” (pierwszy wynik wyszukiwania).
     */
    fun enqueue(url: String, title: String? = null): String {
        val id = UUID.randomUUID().toString()
        _tasks.update { it + DownloadTask(id = id, url = url, title = title ?: url) }
        queue.trySend(id)
        DownloadService.start(app)
        return id
    }

    /** Pobierz pierwszy wynik wyszukiwania dla podanej frazy (np. „Wykonawca – Tytuł”). */
    fun enqueueSearch(phrase: String): String =
        enqueue("ytsearch1:" + phrase.trim(), phrase.trim())

    fun cancel(id: String) {
        val task = find(id) ?: return
        if (!task.isActive) return
        canceled += id
        if (task.state == TaskState.RUNNING) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        set(id) { it.copy(state = TaskState.CANCELED, message = "Anulowano", finishedAt = System.currentTimeMillis()) }
    }

    fun retry(id: String) {
        val task = find(id) ?: return
        if (task.isActive) return
        canceled -= id
        set(id) { it.copy(state = TaskState.QUEUED, progress = -1f, message = "W kolejce", finishedAt = 0L) }
        queue.trySend(id)
        DownloadService.start(app)
    }

    fun remove(id: String) {
        cancel(id)
        _tasks.update { list -> list.filterNot { it.id == id } }
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.isActive } }
    }

    private fun find(id: String) = _tasks.value.firstOrNull { it.id == id }

    private fun set(id: String, change: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private suspend fun runTask(id: String) {
        val task = find(id) ?: return
        if (task.state != TaskState.QUEUED || id in canceled) return
        set(id) { it.copy(state = TaskState.RUNNING, progress = -1f, message = "Przygotowanie…") }

        val prefs = Prefs(app)
        val work = File(app.cacheDir, "dl/$id")
        work.deleteRecursively()
        work.mkdirs()
        try {
            val file = Engine.downloadAudio(
                context = app,
                url = task.url,
                format = prefs.format,
                embedCover = prefs.embedCover,
                processId = id,
                workDir = work,
            ) { progress, line -> onLine(id, progress, line) }

            if (id in canceled) return
            set(id) { it.copy(progress = -1f, message = "Zapisuję do folderu…") }
            val where = Storage.save(app, file, prefs)
            val title = file.nameWithoutExtension
            set(id) {
                it.copy(
                    state = TaskState.DONE, progress = 1f, title = title,
                    message = "Zapisano: $where", finishedAt = System.currentTimeMillis(),
                )
            }
            History.add(app, title, where)
        } catch (e: Throwable) {
            if (id in canceled || e is YoutubeDL.CanceledException) {
                set(id) { it.copy(state = TaskState.CANCELED, message = "Anulowano", finishedAt = System.currentTimeMillis()) }
            } else {
                set(id) {
                    it.copy(
                        state = TaskState.FAILED, message = friendlyError(e),
                        finishedAt = System.currentTimeMillis(),
                    )
                }
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private fun onLine(id: String, progress: Float, line: String) {
        val dest = destinationRegex.find(line)?.groupValues?.get(1)?.trim()
        val newTitle = dest?.let { File(it).nameWithoutExtension.replace(Regex("""\.f\d+$"""), "") }
        val msg = when {
            line.contains("[download]") && progress > 0f -> "Pobieranie… ${progress.toInt()}%"
            line.contains("[ExtractAudio]") -> "Konwersja dźwięku…"
            line.contains("[EmbedThumbnail]") -> "Dodawanie okładki…"
            line.contains("[Metadata]") -> "Dodawanie tagów…"
            line.isNotBlank() -> line.take(120)
            else -> null
        }
        set(id) { cur ->
            if (cur.state != TaskState.RUNNING) cur
            else cur.copy(
                progress = if (progress > 0f) (progress / 100f).coerceIn(0f, 1f) else cur.progress,
                message = msg ?: cur.message,
                title = newTitle?.takeIf { it.isNotBlank() } ?: cur.title,
            )
        }
    }

    private fun friendlyError(e: Throwable): String {
        val text = (e.message ?: e.javaClass.simpleName)
        val errLine = text.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("ERROR") }
            ?: text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?: "Nieznany błąd"
        val hint = when {
            text.contains("Sign in to confirm", true) ->
                "YouTube chwilowo blokuje pobieranie (wymaga potwierdzenia, że nie jesteś botem). Spróbuj później lub zaktualizuj silnik."
            text.contains("Video unavailable", true) || text.contains("Private video", true) ->
                "Ten film jest niedostępny lub prywatny."
            text.contains("Unable to resolve host", true) || text.contains("Network is unreachable", true) ->
                "Brak połączenia z internetem."
            text.contains("No video results", true) || text.contains("returned no entries", true) ->
                "Nic nie znaleziono dla tej frazy."
            else -> "Jeśli błąd się powtarza: Ustawienia → Aktualizuj silnik."
        }
        return "$hint\n${errLine.take(200)}"
    }
}

data class HistoryItem(val title: String, val where: String, val time: Long)

/** Historia pobranych utworów (ostatnie 200), zachowywana między uruchomieniami. */
object History {
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val items: StateFlow<List<HistoryItem>> = _items.asStateFlow()

    fun load(context: Context) {
        val list = ArrayList<HistoryItem>()
        runCatching {
            val arr = JSONArray(Prefs(context).historyJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += HistoryItem(o.optString("t"), o.optString("w"), o.optLong("d"))
            }
        }
        _items.value = list
    }

    @Synchronized
    fun add(context: Context, title: String, where: String) {
        val list = (listOf(HistoryItem(title, where, System.currentTimeMillis())) + _items.value).take(200)
        _items.value = list
        save(context, list)
    }

    @Synchronized
    fun clear(context: Context) {
        _items.value = emptyList()
        save(context, emptyList())
    }

    private fun save(context: Context, list: List<HistoryItem>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.title).put("w", it.where).put("d", it.time)) }
        Prefs(context).historyJson = arr.toString()
    }
}
