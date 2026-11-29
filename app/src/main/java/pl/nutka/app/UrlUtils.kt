package pl.nutka.app

import android.net.Uri

object UrlUtils {
    private val urlRegex = Regex("""https?://[^\s<>"']+""")
    private val idRegex = Regex("""^[A-Za-z0-9_-]{11}$""")

    /** Wyciąga wszystkie linki http(s) z udostępnionego/wklejonego tekstu. */
    fun extractUrls(text: String): List<String> =
        urlRegex.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ';', '!', '?') }
            .distinct()
            .toList()

    private fun isYoutubeHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "youtu.be" || h == "youtube.com" || h.endsWith(".youtube.com")
    }

    /** Zwraca identyfikator filmu z linku YouTube (watch, shorts, youtu.be, music) albo null. */
    fun videoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (!isYoutubeHost(host)) return null
        val segments = uri.pathSegments ?: emptyList()
        val id = when {
            host.equals("youtu.be", ignoreCase = true) -> segments.firstOrNull()
            uri.path == "/watch" -> uri.getQueryParameter("v")
            segments.size >= 2 && segments[0] in listOf("shorts", "live", "embed") -> segments[1]
            else -> null
        }
        return id?.takeIf { idRegex.matches(it) }
    }

    /** Czysty link do filmu (bez parametrów śledzących i list odtwarzania). */
    fun canonical(id: String) = "https://www.youtube.com/watch?v=$id"
}
