package pl.nutka.app

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

/** Zapis gotowych plików do folderu docelowego widocznego dla odtwarzaczy muzyki. */
object Storage {

    fun sanitizeFolder(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().trim('.').ifBlank { Prefs.DEFAULT_FOLDER }

    fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "webm" -> "audio/webm"
        "flac" -> "audio/flac"
        "wav" -> "audio/x-wav"
        else -> "audio/*"
    }

    /** Czytelny opis miejsca zapisu, np. „Muzyka/Nutka”. */
    fun describeTarget(context: Context, prefs: Prefs = Prefs(context)): String {
        val tree = prefs.customTreeUri
        if (tree != null) return describeTree(context, Uri.parse(tree))
        return "Muzyka/" + sanitizeFolder(prefs.folderName)
    }

    fun describeTree(context: Context, uri: Uri): String {
        val doc = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
        val name = doc?.name
        // np. "primary:Music/Moje" → "Music/Moje"
        val path = uri.lastPathSegment?.substringAfter(':', "")
        return when {
            !path.isNullOrBlank() -> path
            !name.isNullOrBlank() -> name
            else -> "wybrany folder"
        }
    }

    /** Kopiuje plik do folderu docelowego. Zwraca opis lokalizacji. */
    fun save(context: Context, src: File, prefs: Prefs = Prefs(context)): String {
        val tree = prefs.customTreeUri
        return when {
            tree != null -> saveToTree(context, src, Uri.parse(tree))
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> saveToMediaStore(context, src, prefs)
            else -> saveLegacy(context, src, prefs)
        }
    }

    private fun saveToTree(context: Context, src: File, treeUri: Uri): String {
        val tree = DocumentFile.fromTreeUri(context, treeUri)
        if (tree == null || !tree.canWrite()) {
            throw IOException("Brak dostępu do wybranego folderu – wybierz go ponownie w Ustawieniach")
        }
        val base = src.nameWithoutExtension
        val ext = src.extension
        var name = src.name
        var i = 2
        while (tree.findFile(name) != null) {
            name = "$base ($i).$ext"
            i++
        }
        // application/octet-stream, żeby dostawca plików nie doklejał własnego rozszerzenia
        val mime = if (ext.equals("mp3", true)) "audio/mpeg" else "application/octet-stream"
        val doc = tree.createFile(mime, name)
            ?: throw IOException("Nie udało się utworzyć pliku w wybranym folderze")
        val out = context.contentResolver.openOutputStream(doc.uri)
            ?: throw IOException("Nie udało się zapisać pliku w wybranym folderze")
        out.use { o -> src.inputStream().use { it.copyTo(o) } }
        return describeTree(context, treeUri) + "/" + (doc.name ?: name)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(context: Context, src: File, prefs: Prefs): String {
        val folder = sanitizeFolder(prefs.folderName)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, src.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(src.extension))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values)
            ?: throw IOException("System nie pozwolił utworzyć pliku w folderze Muzyka")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Nie można zapisać pliku")
            out.use { o -> src.inputStream().use { it.copyTo(o) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return "Muzyka/$folder/${src.name}"
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, src: File, prefs: Prefs): String {
        val folder = sanitizeFolder(prefs.folderName)
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), folder)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Nie można utworzyć folderu ${dir.absolutePath} – sprawdź uprawnienie do pamięci")
        }
        var dest = File(dir, src.name)
        var i = 2
        while (dest.exists()) {
            dest = File(dir, "${src.nameWithoutExtension} ($i).${src.extension}")
            i++
        }
        src.copyTo(dest)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeFor(dest.extension)), null)
        return "Muzyka/$folder/${dest.name}"
    }
}
