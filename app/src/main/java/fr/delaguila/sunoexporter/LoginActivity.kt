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
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import fr.delaguila.sunoexporter.ui.theme.SunoExporterTheme

/**
 * Opens suno.com in a WebView; the user logs in with their own credentials.
 * Google's OAuth page blocks WebViews ("application may not be secure"), so
 * we mask the WebView fingerprint (user-agent, client hints, navigator
 * properties) before any page script runs. Fallbacks: Clerk email/password,
 * or manual __session paste on the Account screen.
 */
class LoginActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

        /** navigator.userAgentData / plugins / window.chrome shims. */
        private const val SHIM = """
(function(){
  try {
    var brands=[{brand:'Google Chrome',version:'136'},{brand:'Chromium',version:'136'},{brand:'Not.A/Brand',version:'99'}];
    var full=[{brand:'Google Chrome',version:'136.0.7103.92'},{brand:'Chromium',version:'136.0.7103.92'},{brand:'Not.A/Brand',version:'99.0.0.0'}];
    var uad={
      brands:brands, mobile:false, platform:'Windows',
      getHighEntropyValues:function(h){
        var o={brands:brands,mobile:false,platform:'Windows',platformVersion:'15.0.0',
               architecture:'x86',bitness:'64',model:'',uaFullVersion:'136.0.7103.92',fullVersionList:full};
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val themeMode = Prefs.themeMode(this)
        setContent {
            SunoExporterTheme(themeMode = themeMode) {
                LoginScreen(
                    onBack = { finish() },
                    onReload = { webViewRef?.reload() },
                    onWebViewCreated = { wv -> webViewRef = wv },
                    onCheckCookies = { checkCookies() }
                )
            }
        }

        val poll = object : Runnable {
            override fun run() {
                checkCookies()
                if (!done) handler.postDelayed(this, 1500)
            }
        }
        handler.postDelayed(poll, 2000)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun LoginScreen(
        onBack: () -> Unit,
        onReload: () -> Unit,
        onWebViewCreated: (WebView) -> Unit,
        onCheckCookies: () -> Unit
    ) {
        var progress by remember { mutableIntStateOf(0) }
        var showHint by remember { mutableStateOf(true) }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.login_title),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "suno.com/sign-in",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onReload) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.reload)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }

                AnimatedVisibility(visible = showHint) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.login_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { showHint = false },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Masquer",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = UA
                            settings.javaScriptCanOpenWindowsAutomatically = true

                            try {
                                WebViewCompat.addDocumentStartJavaScript(this, SHIM, setOf("*"))
                            } catch (_: Exception) {}

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    onCheckCookies()
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    onCheckCookies()
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    val newWebView = WebView(context.applicationContext)
                                    (resultMsg?.obj as? WebView.WebViewTransport)?.webView = newWebView
                                    return true
                                }
                            }

                            val headers = mapOf(
                                "sec-ch-ua" to """"Google Chrome";v="136", "Chromium";v="136", "Not.A/Brand";v="99"""",
                                "sec-ch-ua-mobile" to "?0",
                                "sec-ch-ua-platform" to """"Windows"""",
                                "Accept-Language" to "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7"
                            )
                            loadUrl("https://suno.com/sign-in", headers)
                            onWebViewCreated(this)
                        }
                    }
                )
            }
        }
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
        webViewRef?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webViewRef = null
        super.onDestroy()
    }
}
