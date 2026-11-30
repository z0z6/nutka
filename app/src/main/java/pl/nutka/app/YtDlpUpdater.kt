package pl.nutka.app

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Aktualizacja yt-dlp z weryfikacją podpisu – zastępuje YoutubeDL.updateYoutubeDL().
 *
 * Biblioteka pobiera yt-dlp z GitHuba i uruchamia go bez żadnego sprawdzenia, więc jedyną ochroną
 * jest HTTPS. Kto podrobi certyfikat (np. po złamaniu RSA-2048 któregoś urzędu certyfikacji),
 * mógłby podsunąć własny kod do wykonania w aplikacji. Tu nowy yt-dlp trafia na miejsce starego
 * dopiero wtedy, gdy jego skrót SHA-256 jest na liście SHA2-256SUMS z ważnym podpisem autorów
 * yt-dlp (RSA-4096, klucz wbudowany w aplikację – patrz [YtDlpSignature]).
 *
 * Instalacja korzysta z tego samego miejsca i tych samych ustawień co biblioteka
 * (noBackupFilesDir/youtubedl-android/yt-dlp/yt-dlp, preferencje „youtubedl-android”),
 * więc YoutubeDL.version() i wykonywanie poleceń działają bez zmian.
 */
object YtDlpUpdater {
    enum class Status { DONE, ALREADY_UP_TO_DATE }

    private const val RELEASES_API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
    private const val DOWNLOAD_PREFIX = "https://github.com/yt-dlp/yt-dlp/releases/download/"
    private const val BINARY = "yt-dlp"
    private const val SUMS = "SHA2-256SUMS"
    private const val SUMS_SIG = "SHA2-256SUMS.sig"

    // Układ plików i preferencji biblioteki youtubedl-android.
    private const val LIB_BASE_DIR = "youtubedl-android"
    private const val LIB_YTDLP_DIR = "yt-dlp"
    private const val LIB_PREFS = "youtubedl-android"
    private const val LIB_VERSION_KEY = "dlpVersion"
    private const val LIB_VERSION_NAME_KEY = "dlpVersionName"

    private const val MAX_JSON = 2L * 1024 * 1024
    private const val MAX_SMALL = 256L * 1024
    private const val MAX_BINARY = 64L * 1024 * 1024

    /** Wywołuj po YoutubeDL.init() i pod blokadą, która wstrzymuje uruchamianie yt-dlp. */
    @Throws(IOException::class)
    fun update(context: Context): Status {
        val app = context.applicationContext
        val ytdlpDir = File(File(app.noBackupFilesDir, LIB_BASE_DIR), LIB_YTDLP_DIR)
        val target = File(ytdlpDir, BINARY)
        if (!target.isFile) throw IOException("Nie znaleziono yt-dlp – nieznany układ plików biblioteki")

        val release = JSONObject(String(download(RELEASES_API, MAX_JSON), Charsets.UTF_8))
        val tag = release.getString("tag_name")
        val name = release.optString("name", tag)
        val prefs = app.getSharedPreferences(LIB_PREFS, Context.MODE_PRIVATE)
        if (tag == prefs.getString(LIB_VERSION_KEY, null)) return Status.ALREADY_UP_TO_DATE

        val assets = release.getJSONArray("assets")
        fun assetUrl(asset: String): String {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == asset) {
                    val url = a.optString("browser_download_url")
                    if (!url.startsWith(DOWNLOAD_PREFIX)) throw IOException("Nieoczekiwany adres pliku $asset")
                    return url
                }
            }
            throw IOException("Brak pliku $asset w wydaniu $tag")
        }

        val sums = download(assetUrl(SUMS), MAX_SMALL)
        val signature = download(assetUrl(SUMS_SIG), MAX_SMALL)
        if (!YtDlpSignature.verifyDetached(sums, signature)) {
            throw IOException("Nieważny podpis wydania yt-dlp $tag – aktualizacja odrzucona")
        }

        val temp = File(ytdlpDir, "$BINARY.download")
        try {
            temp.outputStream().use { out -> download(assetUrl(BINARY), MAX_BINARY, out) }
            YtDlpSignature.requireVerified(temp, BINARY, sums, signature)
            if (!temp.renameTo(target)) throw IOException("Nie udało się podmienić yt-dlp")
        } catch (e: IllegalStateException) {
            throw IOException("${e.message} – aktualizacja odrzucona", e)
        } finally {
            temp.delete()
        }

        prefs.edit()
            .putString(LIB_VERSION_KEY, tag)
            .putString(LIB_VERSION_NAME_KEY, name)
            .apply()
        return Status.DONE
    }

    private fun download(url: String, limit: Long): ByteArray {
        val buf = ByteArrayOutputStream()
        download(url, limit, buf)
        return buf.toByteArray()
    }

    private fun download(url: String, limit: Long, out: OutputStream) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/octet-stream, application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Nutka")
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code: $url")
            // Przekierowania tylko po HTTPS (HttpURLConnection i tak nie zmienia protokołu).
            if (conn.url.protocol != "https") throw IOException("Połączenie bez HTTPS")
            copyLimited(conn.inputStream, out, limit)
        } finally {
            conn.disconnect()
        }
    }

    private fun copyLimited(input: InputStream, out: OutputStream, limit: Long) {
        input.use {
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                total += n
                if (total > limit) throw IOException("Plik jest za duży")
                out.write(buf, 0, n)
            }
        }
    }
}
