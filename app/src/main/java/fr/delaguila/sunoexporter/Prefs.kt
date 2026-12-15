package fr.delaguila.sunoexporter

import android.content.Context
import java.util.UUID

/** Persisted session state: Clerk __session cookie, stable device id. */
object Prefs {
    private const val FILE = "sunoexp"
    private const val KEY_SESSION = "clerk_session"
    private const val KEY_DEVICE = "device_id"
    private const val KEY_NAME_PATTERN = "filename_pattern"
    private const val KEY_TREE_URI = "export_tree_uri"
    private const val KEY_DELETE_SOURCES = "delete_sources_after_convert"

    private fun get(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun sessionCookie(ctx: Context): String? = get(ctx).getString(KEY_SESSION, null)

    fun setSessionCookie(ctx: Context, v: String?) {
        get(ctx).edit().putString(KEY_SESSION, v).apply()
    }

    fun filenamePattern(ctx: Context): String =
        get(ctx).getString(KEY_NAME_PATTERN, "title_artist") ?: "title_artist"

    fun exportTreeUri(ctx: Context): String? = get(ctx).getString(KEY_TREE_URI, null)

    fun deleteSourcesAfterConvert(ctx: Context): Boolean =
        get(ctx).getBoolean(KEY_DELETE_SOURCES, true)

    fun setDeleteSourcesAfterConvert(ctx: Context, v: Boolean) {
        get(ctx).edit().putBoolean(KEY_DELETE_SOURCES, v).apply()
    }

    fun setExportTreeUri(ctx: Context, v: String?) {
        get(ctx).edit().putString(KEY_TREE_URI, v).apply()
    }

    fun setFilenamePattern(ctx: Context, v: String) {
        get(ctx).edit().putString(KEY_NAME_PATTERN, v).apply()
    }

    fun deviceId(ctx: Context): String {
        val p = get(ctx)
        var id = p.getString(KEY_DEVICE, null)
        if (id == null) {
            id = UUID.randomUUID().toString()
            p.edit().putString(KEY_DEVICE, id).apply()
        }
        return id
    }
}

fun Context.sessionCookie(): String? = Prefs.sessionCookie(this)
fun Context.deviceId(): String = Prefs.deviceId(this)

/** Extract the __session cookie value from a CookieManager cookie string. */
fun parseSessionCookie(cookieHeader: String?): String? {
    if (cookieHeader.isNullOrBlank()) return null
    for (part in cookieHeader.split(";")) {
        val kv = part.trim()
        if (kv.startsWith("__session=")) {
            return kv.removePrefix("__session=").ifBlank { null }
        }
    }
    return null
}
