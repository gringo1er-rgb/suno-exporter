package fr.delaguila.sunoexporter

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewCompat

/**
 * Opens suno.com in a WebView; the user logs in with their own credentials.
 * Google's OAuth page blocks WebViews ("application may not be secure"), so
 * we mask the WebView fingerprint (user-agent, client hints, navigator
 * properties) before any page script runs. Fallbacks: Clerk email/password,
 * or manual __session paste on the Account screen.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** navigator.userAgentData / plugins / window.chrome shims. */
        private const val SHIM = """
(function(){
  try {
    var brands=[{brand:'Google Chrome',version:'131'},{brand:'Chromium',version:'131'},{brand:'Not_A Brand',version:'24'}];
    var full=[{brand:'Google Chrome',version:'131.0.6778.85'},{brand:'Chromium',version:'131.0.6778.85'},{brand:'Not_A Brand',version:'24.0.0.0'}];
    var uad={
      brands:brands, mobile:false, platform:'Windows',
      getHighEntropyValues:function(h){
        var o={brands:brands,mobile:false,platform:'Windows',platformVersion:'15.0.0',
               architecture:'x86',bitness:'64',model:'',uaFullVersion:'131.0.6778.85',fullVersionList:full};
        var r={}; if(h&&h.forEach){h.forEach(function(k){ if(o[k]!==undefined) r[k]=o[k]; });}
        r.brands=brands; r.mobile=false; r.platform='Windows';
        return Promise.resolve(r);
      }
    };
    Object.defineProperty(navigator,'userAgentData',{get:function(){return uad;}});
    Object.defineProperty(navigator,'plugins',{get:function(){return {length:5,item:function(){return {};},refresh:function(){}};}});
    Object.defineProperty(navigator,'languages',{get:function(){return ['fr-FR','fr','en-US','en'];}});
    window.chrome=window.chrome||{runtime:{},loadTimes:function(){},csi:function(){},app:{}};
  } catch(e){}
})();
"""
    }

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
        webView.settings.userAgentString = UA
        webView.settings.javaScriptCanOpenWindowsAutomatically = true

        // Inject the fingerprint shims before any page JavaScript runs.
        try {
            WebViewCompat.addDocumentStartJavaScript(webView, SHIM, setOf("*"))
        } catch (_: Exception) {}

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                checkCookies()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                checkCookies()
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            // Clerk may window.open() for OAuth popups: accept the transport.
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?
            ): Boolean {
                val newWebView = WebView(applicationContext)
                (resultMsg?.obj as? WebView.WebViewTransport)?.webView = newWebView
                return true
            }
        }

        val headers = mapOf(
            "sec-ch-ua" to """"Google Chrome";v="131", "Chromium";v="131", "Not_A Brand";v="24"""",
            "sec-ch-ua-mobile" to "?0",
            "sec-ch-ua-platform" to """"Windows"""",
            "Accept-Language" to "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7"
        )
        webView.loadUrl("https://suno.com/sign-in", headers)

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
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}
