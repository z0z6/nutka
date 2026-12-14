package pl.nutka.app

import android.content.Context

enum class AudioFormat(val label: String, val ext: String) {
    MP3_BEST("MP3 – najlepsza jakość (VBR ~245 kb/s)", "mp3"),
    MP3_192("MP3 – 192 kb/s (mniejsze pliki)", "mp3"),
    M4A("M4A (AAC) – oryginalny dźwięk z YouTube", "m4a"),
    OPUS("Opus – oryginalny dźwięk, najmniejsze pliki", "opus"),
}

/** Proste ustawienia aplikacji zapisane w SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("nutka", Context.MODE_PRIVATE)

    var format: AudioFormat
        get() = AudioFormat.entries.firstOrNull { it.name == sp.getString(K_FORMAT, null) }
            ?: AudioFormat.MP3_BEST
        set(v) = sp.edit().putString(K_FORMAT, v.name).apply()

    /** Nazwa podfolderu w katalogu Muzyka (gdy nie wybrano własnego folderu). */
    var folderName: String
        get() = sp.getString(K_FOLDER, null) ?: DEFAULT_FOLDER
        set(v) = sp.edit().putString(K_FOLDER, v).apply()

    /** Własny folder wybrany przez systemowy selektor (URI drzewa SAF) albo null. */
    var customTreeUri: String?
        get() = sp.getString(K_TREE, null)
        set(v) = sp.edit().putString(K_TREE, v).apply()

    var autoDownloadOnShare: Boolean
        get() = sp.getBoolean(K_AUTO_DL, true)
        set(v) = sp.edit().putBoolean(K_AUTO_DL, v).apply()

    var embedCover: Boolean
        get() = sp.getBoolean(K_COVER, true)
        set(v) = sp.edit().putBoolean(K_COVER, v).apply()

    var autoUpdateEngine: Boolean
        get() = sp.getBoolean(K_AUTO_UPD, true)
        set(v) = sp.edit().putBoolean(K_AUTO_UPD, v).apply()

    var lastEngineUpdateCheck: Long
        get() = sp.getLong(K_LAST_UPD, 0L)
        set(v) = sp.edit().putLong(K_LAST_UPD, v).apply()

    /** Wbudowany bloker reklam w zakładce YouTube (domyślnie włączony). */
    var adBlockEnabled: Boolean
        get() = sp.getBoolean(K_ADBLOCK, true)
        set(v) = sp.edit().putBoolean(K_ADBLOCK, v).apply()

    var lastAdListUpdate: Long
        get() = sp.getLong(K_ADLIST_UPD, 0L)
        set(v) = sp.edit().putLong(K_ADLIST_UPD, v).apply()

    var historyJson: String
        get() = sp.getString(K_HISTORY, null) ?: "[]"
        set(v) = sp.edit().putString(K_HISTORY, v).apply()

    companion object {
        const val DEFAULT_FOLDER = "Nutka"
        private const val K_FORMAT = "format"
        private const val K_FOLDER = "folder_name"
        private const val K_TREE = "tree_uri"
        private const val K_AUTO_DL = "auto_download_on_share"
        private const val K_COVER = "embed_cover"
        private const val K_AUTO_UPD = "auto_update_engine"
        private const val K_LAST_UPD = "last_engine_update"
        private const val K_HISTORY = "history"
        private const val K_ADBLOCK = "adblock_enabled"
        private const val K_ADLIST_UPD = "adblock_last_list_update"
    }
}
