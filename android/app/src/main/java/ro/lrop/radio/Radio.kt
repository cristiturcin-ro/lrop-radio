package ro.lrop.radio

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Starea comună serviciu ↔ pagină (același proces). Serviciul scrie aici, pagina citește prin Bridge.
 * Evenimentele ajung în pagină ca window.LROP_onNative({type:...}); cât timp pagina nu e deschisă,
 * liniile de jurnal se adună și le ia la pornire (drainLog).
 */
object Radio {
    const val TAG = "LropRadio"
    private val main = Handler(Looper.getMainLooper())

    @Volatile var state = "OFF"
        private set         // OFF · CONNECT · LIVE · BUFFER · NO LINK · PAUSED · MUTED
    @Volatile var index = -1             // postul curent din lista trimisă de pagină
    @Volatile var url: String? = null    // adresa lui (pagina îl regăsește după ea, chiar dacă lista s-a schimbat)
    @Volatile var held = false           // pauză venită din afară (notificare, alt player, căști scoase)
    @Volatile var dbm: Double? = null    // nivelul măsurat de receptorul SDR (etapa 3)
    @Volatile var snr: Double? = null    // semnal peste zgomot (dB), măsurat de receptorul UberSDR
    @Volatile var rx: String? = null     // numele receptorului SDR

    /** setat de MainActivity cât timp pagina e încărcată; primește JSON-ul evenimentului */
    @Volatile var sink: ((String) -> Unit)? = null

    private val pending = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun emit(ev: JSONObject) = main.post { sink?.invoke(ev.toString()) }

    fun log(m: String) {
        Log.i(TAG, m)
        val at = fmt.format(Date())
        main.post {
            val s = sink          // ▸ = eveniment nativ; cele adunate cât pagina era închisă își păstrează ora
            if (s != null) s(JSONObject().put("type", "log").put("line", "▸ $m").toString())
            else synchronized(pending) { pending.addLast("▸ [$at] $m"); while (pending.size > 100) pending.removeFirst() }
        }
    }

    fun drainLog(): List<String> = synchronized(pending) { pending.toList().also { pending.clear() } }

    fun status(): String = JSONObject()
        .put("state", state).put("index", index).put("held", held).put("url", url ?: JSONObject.NULL)
        .put("dbm", dbm ?: JSONObject.NULL).put("rx", rx ?: JSONObject.NULL)
        .toString()

    fun update(s: String) {
        if (s == state) return
        state = s
        emit(JSONObject().put("type", "state").put("state", s))
    }
}
