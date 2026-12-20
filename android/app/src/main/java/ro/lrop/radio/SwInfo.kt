package ro.lrop.radio

import org.json.JSONObject
import ro.lrop.radio.kiwi.KiwiSession
import ro.lrop.radio.kiwi.KiwiTuner

/** Ce arată afișajul SW despre receptor și rețea (Bridge.rxInfo / Bridge.net). */
internal fun rxInfoJson(): String {
    val s = KiwiTuner.current?.takeIf { it.alive }
    // ascultătorii și locul din lista publică (actualizată la 6 ore), dacă receptorul e acolo
    val live = s?.let { cur -> ro.lrop.radio.kiwi.KiwiDirectory.byId(cur.rx.id) } ?: s?.rx
    return JSONObject()
        .put("name", s?.rx?.name ?: (Radio.rx ?: ""))
        .put("loc", live?.loc ?: "")
        .put("users", live?.users ?: -1)
        .put("role", if (s != null) KiwiTuner.role else "")
        .put("zone", KiwiTuner.currentPlace)
        .toString()
}

internal fun netJson(): String {
    val m = Net.metered()
    return JSONObject()
        .put("metered", m)
        .put("bufferMs", if (m) NetLoadControl.START_SLOW_MS else KiwiSession.PLAYER_START_MS)
        .toString()
}
