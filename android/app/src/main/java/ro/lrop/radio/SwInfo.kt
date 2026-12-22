package ro.lrop.radio

import org.json.JSONObject
import ro.lrop.radio.kiwi.KiwiSession
import ro.lrop.radio.kiwi.KiwiTuner
import ro.lrop.radio.uber.UberTuner

/** Ce arată afișajul despre receptor și rețea (Bridge.rxInfo / Bridge.net). */
internal fun rxInfoJson(): String {
    val u = UberTuner.current?.takeIf { it.alive }
    val k = KiwiTuner.current?.takeIf { it.alive }
    return JSONObject()
        .put("name", u?.rx?.name ?: k?.rx?.name ?: (Radio.rx ?: ""))
        .put("loc", u?.rx?.loc ?: "")
        .put("role", u?.let { UberTuner.role(it.rx) } ?: "")
        .toString()
}

internal fun netJson(): String {
    val m = Net.metered()
    return JSONObject()
        .put("metered", m)
        .put("bufferMs", when {
            m -> NetLoadControl.START_SLOW_MS
            Radio.url?.startsWith("uber:") == true -> NetLoadControl.SW_START_MS
            else -> KiwiSession.PLAYER_START_MS
        })
        .toString()
}
