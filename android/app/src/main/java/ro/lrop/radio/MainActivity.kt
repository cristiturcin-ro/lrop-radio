package ro.lrop.radio

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.webkit.WebViewAssetLoader
import com.google.common.util.concurrent.ListenableFuture

/** Interfața = mobile.html din repo, servit din APK la https://appassets.androidplatform.net/web/. */
@UnstableApi
class MainActivity : ComponentActivity() {
    lateinit var web: WebView
        private set
    val noise = NoisePlayer()

    // legătura cu RadioService: MediaController îl pornește și îl ține viu cât e deschisă aplicația
    private var controller: ListenableFuture<MediaController>? = null
    private val waiting = ArrayDeque<RadioService.() -> Unit>()

    fun withService(block: RadioService.() -> Unit) {
        RadioService.instance?.let { it.block(); return }
        waiting.addLast(block)
        connectService()
    }

    private fun connectService() {
        if (controller != null) return
        val f = MediaController.Builder(this, SessionToken(this, android.content.ComponentName(this, RadioService::class.java))).buildAsync()
        controller = f
        f.addListener({
            val s = RadioService.instance
            if (s == null) { controller = null; if (waiting.isNotEmpty()) web.postDelayed(::connectService, 1000); return@addListener }
            while (waiting.isNotEmpty()) waiting.removeFirst().invoke(s)
        }, mainExecutor)
    }

    private val loader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fullscreen()
        ro.lrop.radio.kiwi.KiwiDirectory.init(this)

        WebView.setWebContentsDebuggingEnabled(true)        // chrome://inspect pe laptop, cu telefonul pe USB
        web = WebView(this).apply {
            setBackgroundColor(0xFF16171A.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setSupportZoom(false)
            isHapticFeedbackEnabled = true
            addJavascriptInterface(Bridge(this@MainActivity), "LropNative")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(req.url)

                // paginile radioului rămân în aplicație; orice alt link (ex. receptor web) se deschide în browser
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    if (req.url.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, req.url)) }
                    return true
                }
            }
            // window.open(...) din pagină (▶ WEB SDR) → browserul telefonului
            settings.setSupportMultipleWindows(true)
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onCreateWindow(view: WebView, dialog: Boolean, user: Boolean, msg: android.os.Message): Boolean {
                    val tmp = WebView(this@MainActivity)
                    tmp.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                            v.destroy(); return true
                        }
                    }
                    (msg.obj as WebView.WebViewTransport).webView = tmp
                    msg.sendToTarget()
                    return true
                }
            }
        }
        setContentView(web)
        // evenimentele serviciului → window.LROP_onNative(...) în pagină
        Radio.sink = { json -> web.evaluateJavascript("window.LROP_onNative&&LROP_onNative($json)", null) }
        connectService()
        if (savedInstanceState == null) web.loadUrl(START_URL) else web.restoreState(savedInstanceState)

        // Înapoi: închide jurnalul / ajutorul dacă sunt deschise; altfel aplicația trece în fundal (radioul nu se oprește)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript(
                    "(()=>{const l=document.getElementById('logbox');if(l&&l.classList.contains('show')){l.classList.remove('show');return 1}return 0})()"
                ) { r -> if (r != "1") moveTaskToBack(true) }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) fullscreen()
    }

    override fun onStart() { super.onStart(); noise.setVisible(true) }
    override fun onStop() { noise.setVisible(false); super.onStop() }

    override fun onDestroy() {
        Radio.sink = null
        noise.setGain(0f)
        controller?.let(MediaController::releaseFuture)
        web.destroy()
        super.onDestroy()
    }

    /** Ca PWA-ul (display: fullscreen): fără bara de sus și cea de jos; apar trăgând de margine. */
    private fun fullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    fun keepScreenOn(on: Boolean) = runOnUiThread {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun openExternal(url: String) = runOnUiThread {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    companion object {
        const val START_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/web/mobile.html"
    }
}
