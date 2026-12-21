package fr.delaguila.sunoexporter

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile

/** One exported file in the destination folder. */
data class StoredFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String,
    val modified: Long
) {
    val baseName: String get() = name.substringBeforeLast('.')
    val ext: String get() = name.substringAfterLast('.', "").lowercase()
}

/**
 * File access for the SunoExport folder. Default: MediaStore Downloads
 * (no runtime permission on Q+). If the user picked a custom folder (SAF tree
 * URI persisted in Prefs), all operations go through that tree instead.
 */
object Store {
    const val REL_PATH = "Download/SunoExport/"
    private val KNOWN_EXT = setOf("m4a", "mp3", "txt", "lrc")

    private fun tree(ctx: Context): DocumentFile? =
        Prefs.exportTreeUri(ctx)?.let { u ->
            runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(u)) }.getOrNull()
        }?.takeIf { it.isDirectory && it.canWrite() }

    fun folderLabel(ctx: Context): String {
        val t = tree(ctx) ?: return "Téléchargements/SunoExport"
        val name = runCatching {
            ctx.contentResolver.query(t.uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return name ?: "Dossier personnalisé"
    }

    fun insert(ctx: Context, name: String, mime: String): Uri? {
        tree(ctx)?.let { t ->
            runCatching { t.findFile(name)?.delete() }
            val doc = t.createFile(mime, name) ?: return null
            if (doc.name != name) runCatching { doc.renameTo(name) }
            return doc.uri
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, REL_PATH)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    }

    fun finish(ctx: Context, uri: Uri) {
        if (tree(ctx) != null) return // SAF : pas de pending
        ctx.contentResolver.update(
            uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null
        )
    }

    fun delete(ctx: Context, uri: Uri) {
        try {
            if (tree(ctx) != null) {
                DocumentFile.fromSingleUri(ctx, uri)?.delete() ?: return
            } else {
                ctx.contentResolver.delete(uri, null, null)
            }
        } catch (_: Exception) {}
    }

    fun list(ctx: Context): List<StoredFile> {
        tree(ctx)?.let { t ->
            return t.listFiles()
                .filter { it.isFile && it.name?.substringAfterLast('.', "")?.lowercase() in KNOWN_EXT }
                .map {
                    StoredFile(
                        uri = it.uri,
                        name = it.name ?: "?",
                        size = runCatching { it.length() }.getOrDefault(0L),
                        mime = it.type ?: "",
                        modified = runCatching { it.lastModified() }.getOrDefault(0L)
                    )
                }
                .sortedByDescending { it.modified }
        }
        val out = ArrayList<StoredFile>()
        val proj = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.DATE_MODIFIED
        )
        val sel = "${MediaStore.Downloads.RELATIVE_PATH}=?"
        ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, arrayOf(REL_PATH),
            "${MediaStore.Downloads.DATE_MODIFIED} DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
            val iMod = c.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED)
            while (c.moveToNext()) {
                out.add(
                    StoredFile(
                        uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(iId)),
                        name = c.getString(iName) ?: "?",
                        size = c.getLong(iSize),
                        mime = c.getString(iMime) ?: "",
                        modified = c.getLong(iMod)
                    )
                )
            }
        }
        return out
    }

    /** Find the .txt sidecar matching an audio file's base name. */
    fun sidecarFor(ctx: Context, file: StoredFile): StoredFile? =
        list(ctx).firstOrNull { it.ext == "txt" && it.baseName == file.baseName }

    /** Optional .lrc companion (paroles synchronisées importées). */
    fun lrcFor(ctx: Context, file: StoredFile): StoredFile? =
        list(ctx).firstOrNull { it.ext == "lrc" && it.baseName == file.baseName }

    fun readText(ctx: Context, file: StoredFile): String? = try {
        ctx.contentResolver.openInputStream(file.uri)?.use { it.readBytes().decodeToString() }
    } catch (_: Exception) {
        null
    }

    fun sidecarText(ctx: Context, file: StoredFile): String? =
        sidecarFor(ctx, file)?.let { readText(ctx, it) }

    fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), " ").trim().take(100)
}
