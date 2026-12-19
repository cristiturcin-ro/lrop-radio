package ro.lrop.radio

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray

/**
 * window.LropNative în pagină. Existența lui spune paginii că rulează în aplicație
 * (android/web/app-bridge.js preia atunci sunetul). Metodele vin pe un fir al WebView-ului,
 * comenzile pentru player trec pe firul principal.
 */
@UnstableApi
class Bridge(private val act: MainActivity) {
    private val main = Handler(Looper.getMainLooper())
    private fun svc(block: RadioService.() -> Unit) = main.post { act.withService(block) }

    @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME
    @JavascriptInterface fun keepScreenOn(on: Boolean) = act.keepScreenOn(on)
    @JavascriptInterface fun openExternal(url: String) = act.openExternal(url)

    @JavascriptInterface fun setPlaylist(json: String) = svc { setPlaylist(json) }
    @JavascriptInterface fun select(i: Int) = svc { select(i) }
    @JavascriptInterface fun pause() = svc { pause() }
    @JavascriptInterface fun stop() = svc { stopPlayback() }
    @JavascriptInterface fun powerOff() = svc { powerOff() }
    @JavascriptInterface fun setVolume(v: Float) = svc { setVolume(v) }
    @JavascriptInterface fun setNoise(v: Float) = act.noise.setGain(v)

    @JavascriptInterface fun status(): String = Radio.status()
    @JavascriptInterface fun drainLog(): String = JSONArray(Radio.drainLog()).toString()
    @JavascriptInterface fun log(m: String) = Radio.log("[pagină] $m")
}
