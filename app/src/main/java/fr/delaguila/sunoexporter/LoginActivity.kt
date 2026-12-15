package fr.delaguila.sunoexporter

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * Opens suno.com in a WebView; the user logs in with their own credentials
 * (email/Google/2FA handled by Clerk). We watch for the __session cookie.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        status = findViewById(R.id.login_status)
        webView = findViewById(R.id.login_web)

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.userAgentString =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                checkCookies()
            }
        }
        webView.loadUrl("https://suno.com/sign-in")

        val poll = object : Runnable {
            override fun run() {
                checkCookies()
                if (!done) handler.postDelayed(this, 1500)
            }
        }
        handler.postDelayed(poll, 2000)
    }

    private fun checkCookies() {
        if (done) return
        val cookie = CookieManager.getInstance().getCookie("https://suno.com") ?: return
        val session = parseSessionCookie(cookie) ?: return
        done = true
        Prefs.setSessionCookie(this, session)
        ClerkAuth.invalidate()
        CookieManager.getInstance().flush()
        Toast.makeText(this, R.string.login_success, Toast.LENGTH_LONG).show()
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView.destroy()
        super.onDestroy()
    }
}
