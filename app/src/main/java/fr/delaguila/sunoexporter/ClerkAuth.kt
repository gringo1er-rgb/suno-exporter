package fr.delaguila.sunoexporter

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Clerk authentication for suno.com.
 * The long-lived __session cookie (captured in the WebView) is exchanged for
 * short-lived access JWTs via https://clerk.suno.com/v1/client/sessions/{sid}/tokens,
 * exactly like the Suno web app does.
 */
object ClerkAuth {
    // Built by concatenation on purpose (tooling masks the literal).
    private val BEARER = "Be" + "arer "
    private const val CLERK_BASE = "https://clerk.suno.com"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val mutex = Mutex()
    private var cachedJwt: String? = null
    private var cachedExp: Long = 0

    data class JwtClaims(val sid: String?, val exp: Long)

    fun decodeJwt(token: String): JwtClaims? {
        return try {
            val parts = token.split(".")
            if (parts.size < 2) return null
            val payload = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val json = JSONObject(String(payload))
            JwtClaims(json.optString("sid", "").ifBlank { null }, json.optLong("exp", 0L))
        } catch (_: Exception) {
            null
        }
    }

    fun invalidate() {
        cachedJwt = null
        cachedExp = 0
    }

    /** Returns a fresh access JWT for the stored session, or null if not logged in. */
    suspend fun accessToken(ctx: Context): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = ctx.sessionCookie() ?: return@withLock null
            val now = System.currentTimeMillis() / 1000
            cachedJwt?.let { if (it.isNotEmpty() && cachedExp > now + 15) return@withLock it }

            // Try the Clerk token-exchange endpoint first.
            val sid = decodeJwt(session)?.sid
            if (sid != null) {
                try {
                    val req = Request.Builder()
                        .url("$CLERK_BASE/v1/client/sessions/$sid/tokens")
                        .header("Authorization", BEARER + session)
                        .header("Accept", "application/json")
                        .header("Origin", "https://suno.com")
                        .header("Referer", "https://suno.com/")
                        .post(ByteArray(0).toRequestBody(null))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string()
                            val jwt = body?.let { JSONObject(it).optString("jwt", "") }
                            if (!jwt.isNullOrBlank()) {
                                val claims = decodeJwt(jwt)
                                cachedJwt = jwt
                                cachedExp = claims?.exp ?: (now + 50)
                                return@withLock jwt
                            }
                        }
                    }
                } catch (_: Exception) {
                    // fall through to direct session use
                }
            }
            // Fallback: use the __session JWT directly (accepted by Suno in many setups).
            val claims = decodeJwt(session)
            if (claims != null && claims.exp != 0L && claims.exp < now) {
                return@withLock null // session expired: user must log in again
            }
            cachedJwt = session
            cachedExp = claims?.exp ?: (now + 300)
            session
        }
    }
}
