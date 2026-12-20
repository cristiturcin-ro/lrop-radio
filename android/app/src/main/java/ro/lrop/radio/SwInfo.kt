package ro.lrop.radio

import org.json.JSONObject
import ro.lrop.radio.kiwi.KiwiSession
import ro.lrop.radio.kiwi.KiwiTuner

/** Ce arată afișajul SW despre receptor și rețea (Bridge.rxInfo / Bridge.net). */
internal fun rxInfoJson(): String {
    val s = KiwiTuner.current
    return JSONObject()
        .put("name", if (s != null && s.alive) s.rx.name else (Radio.rx ?: ""))
        .put("role", if (s != null && s.alive) KiwiTuner.role else "")
        .put("zone", KiwiTuner.zone)
        .toString()
}

internal fun netJson(): String {
    val m = Net.metered()
    return JSONObject()
        .put("metered", m)
        .put("bufferMs", if (m) NetLoadControl.START_SLOW_MS else KiwiSession.PLAYER_START_MS)
        .toString()
}
