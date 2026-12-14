package pl.nutka.app

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Wbudowany bloker reklam dla zakładki YouTube (WebView). Działa sam – bez konfiguracji:
 *
 *  - **filtr sieciowy** – [shouldBlock] odcina połączenia z serwerami reklam ([AdBlockRules]),
 *  - **skrypt na starcie strony** (assets/adblock.js) – usuwa reklamy z danych, które YouTube
 *    przesyła do odtwarzacza i listy filmów, ukrywa banery i automatycznie pomija reklamy,
 *    które mimo to się pojawią,
 *  - **listy filtrów** – pobierane z internetu w tle raz dziennie, bez udziału użytkownika.
 */
object AdBlock {
    /** Listy filtrów – każda zapisywana osobno, więc awaria jednego źródła nie kasuje pozostałych. */
    private val SOURCES = listOf(
        "easylist" to "https://easylist.to/easylist/easylist.txt",
        "pgl" to "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext",
        "polskie" to "https://raw.githubusercontent.com/MajkiIT/polish-ads-filter/master/polish-adblock-filters/adblock.txt",
    )
    private const val DIR = "adblock"
    private const val MAX_LIST = 12L * 1024 * 1024
    private const val MIN_DOMAINS = 50
    private const val UPDATE_INTERVAL = 24L * 60 * 60 * 1000

    /** Origins, na których działa skrypt (strona YouTube we wbudowanej przeglądarce). */
    private val SCRIPT_ORIGINS = setOf(
        "https://youtube.com", "https://*.youtube.com",
        "https://youtube-nocookie.com", "https://*.youtube-nocookie.com",
    )

    private val _enabled = MutableStateFlow(true)
    val enabledFlow: StateFlow<Boolean> = _enabled.asStateFlow()
    val enabled: Boolean get() = _enabled.value

    @Volatile private var listHosts: Set<String> = emptySet()
    private val _listSize = MutableStateFlow(0)
    val listSize: StateFlow<Int> = _listSize.asStateFlow()

    private val _blocked = MutableStateFlow(0)
    /** Liczba zablokowanych połączeń od uruchomienia aplikacji. */
    val blockedCount: StateFlow<Int> = _blocked.asStateFlow()

    private val updateLock = Mutex()
    @Volatile private var script: String? = null

    fun init(context: Context) {
        _enabled.value = Prefs(context).adBlockEnabled
    }

    fun setEnabled(context: Context, value: Boolean) {
        Prefs(context).adBlockEnabled = value
        _enabled.value = value
    }

    /** Wołane z wątku sieciowego WebView – musi być szybkie i bez blokad. */
    fun shouldBlock(url: String): Boolean {
        if (!_enabled.value) return false
        val blocked = AdBlockRules.isBlocked(url, listHosts)
        if (blocked) _blocked.update { it + 1 }
        return blocked
    }

    /** Pusta odpowiedź zamiast reklamy. */
    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    fun isYoutubePage(url: String?): Boolean {
        val host = url?.let { AdBlockRules.hostAndPath(it)?.first } ?: return false
        return AdBlockRules.matchesDomain(host, setOf("youtube.com", "youtube-nocookie.com"))
    }

    fun script(context: Context): String =
        script ?: context.applicationContext.assets.open("adblock.js").bufferedReader().use { it.readText() }
            .also { script = it }

    /** Czy WebView potrafi wstrzyknąć skrypt przed skryptami strony (WebView 85+). */
    val documentStartSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    /** Dodaje skrypt uruchamiany na początku każdej strony YouTube. Zwraca uchwyt do usunięcia. */
    @SuppressLint("RequiresFeature")
    fun installScript(webView: WebView): ScriptHandler? {
        if (!documentStartSupported) return null
        return runCatching {
            WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), SCRIPT_ORIGINS)
        }.getOrNull()
    }

    // ---------- listy filtrów ----------

    /** Wczytuje zapisane listy filtrów (wątek w tle). */
    suspend fun loadLists(context: Context) = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.filesDir, DIR)
        val all = HashSet<String>()
        SOURCES.forEach { (name, _) ->
            val f = File(dir, "$name.txt")
            if (f.isFile) runCatching { f.forEachLine { if (it.isNotBlank()) all += it.trim() } }
        }
        listHosts = all
        _listSize.value = all.size
    }

    suspend fun autoUpdateIfDue(context: Context) {
        val prefs = Prefs(context)
        if (!prefs.adBlockEnabled) return
        if (System.currentTimeMillis() - prefs.lastAdListUpdate < UPDATE_INTERVAL) return
        updateNow(context)
    }

    /** Pobiera wszystkie listy filtrów. Zwraca komunikat dla użytkownika. */
    suspend fun updateNow(context: Context): String = withContext(Dispatchers.IO) {
        updateLock.withLock {
            val app = context.applicationContext
            val dir = File(app.filesDir, DIR).apply { mkdirs() }
            var ok = 0
            SOURCES.forEach { (name, url) ->
                runCatching {
                    val domains = AdBlockRules.parseList(String(download(url), Charsets.UTF_8))
                    if (domains.size < MIN_DOMAINS) throw IOException("Za mało reguł w liście $name")
                    val tmp = File(dir, "$name.tmp")
                    tmp.bufferedWriter().use { w -> domains.forEach { w.write(it); w.newLine() } }
                    if (!tmp.renameTo(File(dir, "$name.txt"))) throw IOException("Nie można zapisać listy $name")
                    ok++
                }
            }
            if (ok > 0) Prefs(app).lastAdListUpdate = System.currentTimeMillis()
            loadLists(app)
            when (ok) {
                SOURCES.size -> "Zaktualizowano listy filtrów (${_listSize.value} domen reklamowych)"
                0 -> "Nie udało się pobrać list filtrów – sprawdź połączenie z internetem"
                else -> "Zaktualizowano $ok z ${SOURCES.size} list filtrów (${_listSize.value} domen)"
            }
        }
    }

    private fun download(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Nutka (Android)")
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}: $url")
            if (conn.url.protocol != "https") throw IOException("Przekierowanie bez HTTPS: $url")
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_LIST) throw IOException("Lista filtrów jest za duża: $url")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}
