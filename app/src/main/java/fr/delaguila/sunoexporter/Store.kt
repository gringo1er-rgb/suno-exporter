package fr.delaguila.sunoexporter

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** One exported file in Download/SunoExport. */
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

/** MediaStore access to the shared SunoExport folder (no runtime permission on Q+). */
object Store {
    const val REL_PATH = "Download/SunoExport/"

    fun insert(ctx: Context, name: String, mime: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, REL_PATH)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    }

    fun finish(ctx: Context, uri: Uri) {
        ctx.contentResolver.update(
            uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null
        )
    }

    fun delete(ctx: Context, uri: Uri) {
        try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
    }

    fun list(ctx: Context): List<StoredFile> {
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
    fun sidecarText(ctx: Context, file: StoredFile): String? {
        val match = list(ctx).firstOrNull { it.ext == "txt" && it.baseName == file.baseName }
            ?: return null
        return try {
            ctx.contentResolver.openInputStream(match.uri)?.use { it.readBytes().decodeToString() }
        } catch (_: Exception) {
            null
        }
    }

    fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), " ").trim().take(100)
}
