package ro.lrop.radio

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import ro.lrop.radio.uber.UberDirectory
import ro.lrop.radio.uber.UberTuner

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
    @JavascriptInterface fun setLevels(v: Float, squelch: Double) = svc { setLevels(v, squelch) }
    @JavascriptInterface fun setNoise(v: Float) = act.noise.setGain(v)

    @JavascriptInterface fun status(): String = Radio.status()
    @JavascriptInterface fun dbm(): Double = Radio.dbm ?: -999.0
    @JavascriptInterface fun rxName(): String = Radio.rx ?: ""
    /** semnal peste zgomot (dB), măsurat acum de receptor; -999 = nemăsurat */
    @JavascriptInterface fun snr(): Double = Radio.snr ?: -999.0
    /** pentru afișaj: receptorul care cântă, locul lui și dacă e rezervă / fixat */
    @JavascriptInterface fun rxInfo(): String = rxInfoJson()
    /** rețeaua: date mobile (în mașină) sau Wi-Fi, și cât sunet ține playerul în rezervă la pornire */
    @JavascriptInterface fun net(): String = netJson()

    /** receptoarele UberSDR (BAND ținut apăsat); lista publică se citește pe alt fir */
    @JavascriptInterface fun receivers(zone: String): String = UberDirectory.toJson(zone)
    @JavascriptInterface fun loadReceivers() { Thread { UberDirectory.all(); Radio.emit(org.json.JSONObject().put("type", "receivers")) }.start() }
    @JavascriptInterface fun pinReceiver(id: String, zone: String) {
        UberDirectory.pin(zone, id.ifEmpty { null }); UberDirectory.clearBusy()
        Thread { UberTuner.drop() }.start()
        Radio.log("SDR fixat ($zone): ${id.ifEmpty { "automat" }}")
    }
    @JavascriptInterface fun eibi(): String = EiBi.text(act)
    @JavascriptInterface fun refreshEibi(season: String) = EiBi.refresh(act.applicationContext, season)
    @JavascriptInterface fun scan(on: Boolean, dwellMs: Int) = svc { scan(on, dwellMs.toLong()) }
    @JavascriptInterface fun drainLog(): String = JSONArray(Radio.drainLog()).toString()
    @JavascriptInterface fun log(m: String) = Radio.log("[pagină] $m")
}
