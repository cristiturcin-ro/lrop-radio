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
    @JavascriptInterface fun setLevels(v: Float, squelch: Double) = svc { setLevels(v, squelch) }
    @JavascriptInterface fun setNoise(v: Float) = act.noise.setGain(v)

    @JavascriptInterface fun status(): String = Radio.status()
    @JavascriptInterface fun dbm(): Double = Radio.dbm ?: -999.0
    @JavascriptInterface fun rxName(): String = Radio.rx ?: ""
    /** pentru afișajul SW: receptorul care cântă și rolul lui (PRINCIPAL, REZERVA n, FIXAT, AUTOMAT) */
    @JavascriptInterface fun rxInfo(): String = rxInfoJson()
    /** rețeaua: date mobile (în mașină) sau Wi-Fi, și cât sunet ține playerul în rezervă la pornire */
    @JavascriptInterface fun net(): String = netJson()

    /** receptoarele KiwiSDR din zona aleasă (JSON); citirea listei poate dura – o face pe alt fir */
    @JavascriptInterface fun receivers(): String = ro.lrop.radio.kiwi.KiwiDirectory.toJson(ro.lrop.radio.kiwi.KiwiTuner.zone)
    /** toate receptoarele publice din lume (căutarea după țară în listă) */
    @JavascriptInterface fun receiversAll(): String = ro.lrop.radio.kiwi.KiwiDirectory.toJson(all = true)
    /** zona aleasă pe SW (EU, AF, AS, NA, SA, OC): receptorul fixat al zonei + măsurătoare nouă */
    @JavascriptInterface fun setZone(z: String) {
        if (ro.lrop.radio.kiwi.KiwiTuner.zone == z) return
        ro.lrop.radio.kiwi.KiwiTuner.zone = z
        ro.lrop.radio.kiwi.SpectrumScanner.measureNow()
        Radio.log("ZONA $z")
    }
    @JavascriptInterface fun loadReceivers() { Thread { ro.lrop.radio.kiwi.KiwiDirectory.all(); Radio.emit(org.json.JSONObject().put("type", "receivers")) }.start() }
    @JavascriptInterface fun pinReceiver(id: String) { ro.lrop.radio.kiwi.KiwiDirectory.pinned = id.ifEmpty { null }; ro.lrop.radio.kiwi.KiwiTuner.drop(); Radio.log("KIWI fixat: ${id.ifEmpty { "automat" }}") }
    @JavascriptInterface fun eibi(): String = EiBi.text(act)
    @JavascriptInterface fun refreshEibi(season: String) = EiBi.refresh(act.applicationContext, season)
    /** posturile SW din program (kHz) – măsurate din spectru cât timp pagina e pe SW */
    @JavascriptInterface fun setSchedule(json: String, active: Boolean) {
        val a = org.json.JSONArray(json)
        ro.lrop.radio.kiwi.SpectrumScanner.configure(IntArray(a.length()) { a.getInt(it) }, active)
    }
    @JavascriptInterface fun lastMeasure(): String = ro.lrop.radio.kiwi.SpectrumScanner.lastJson()
    @JavascriptInterface fun measureNow() = ro.lrop.radio.kiwi.SpectrumScanner.measureNow()
    @JavascriptInterface fun scan(on: Boolean, dwellMs: Int) = svc { scan(on, dwellMs.toLong()) }
    @JavascriptInterface fun drainLog(): String = JSONArray(Radio.drainLog()).toString()
    @JavascriptInterface fun log(m: String) = Radio.log("[pagină] $m")
}
