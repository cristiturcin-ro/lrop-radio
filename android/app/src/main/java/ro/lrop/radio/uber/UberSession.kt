package ro.lrop.radio.uber

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import ro.lrop.radio.Radio
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * O conexiune la un receptor UberSDR (ubersdr.org): se cere voie (POST /connection), apoi sunetul vine
 * prin WebSocket ca pachete Opus, fiecare cu nivelul semnalului. Alt post = un acord nou pe aceeași
 * conexiune, ca la un radio cu buton.
 */
class UberSession(val rx: UberRx, @Volatile private var freqKhz: Double, @Volatile private var mode: String, private val http: OkHttpClient) {
    /** receptorul e plin sau nu ne primește acum: se trece pe următorul */
    class Busy(msg: String) : IOException(msg)

    private val q = LinkedBlockingDeque<ByteArray>()
    private val hdr = UberHeader()
    private val lock = Object()
    private var ws: WebSocket? = null
    private var pinger: Thread? = null
    @Volatile private var got = false
    @Volatile private var closed = false
    @Volatile private var failure: String? = null
    @Volatile private var muteUntil = 0L
    val openedAt = System.currentTimeMillis()
    /** limita de timp a receptorului pe sesiune (s), 0 = fără */
    @Volatile var maxSession = 0; private set

    val alive get() = got && !closed && failure == null
    val worked get() = got
    val why: String get() = failure ?: if (closed) "conexiune închisă" else "?"
    val channels get() = hdr.channels.coerceIn(1, 2)
    /** fiecare acord are un număr: un cititor rămas de la postul vechi se oprește */
    @Volatile var gen = 0; private set

    private fun tuning() = when (mode) {
        "usb" -> "usb" to (300 to 2700)
        "lsb" -> "lsb" to (-2700 to -300)
        else -> "am" to (-BW to BW)
    }

    fun open(timeoutMs: Long = 8000) {
        val base = rx.url.trimEnd('/')
        val id = UUID.randomUUID().toString()
        val ask = Request.Builder().url("$base/connection").header("User-Agent", UA)
            .post(JSONObject().put("user_session_id", id).toString().toRequestBody("application/json".toMediaType())).build()
        http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build().newCall(ask).execute().use { r ->
            val j = runCatching { JSONObject(r.body?.string() ?: "") }.getOrNull()
            if (j == null) throw IOException("HTTP ${r.code}")
            if (!j.optBoolean("allowed")) throw Busy(j.optString("reason").ifEmpty { "HTTP ${r.code}" })
            maxSession = j.optInt("max_session_time")
        }
        val (m, bw) = tuning()
        val u = base.replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") +
            "/ws?frequency=${hz()}&mode=$m&bandwidthLow=${bw.first}&bandwidthHigh=${bw.second}&user_session_id=$id&format=opus&version=4&packet_ms=60"
        ws = http.newWebSocket(Request.Builder().url(u).header("User-Agent", UA).build(), listener)
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (!got && failure == null && !closed) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) break
                lock.wait(left)
            }
        }
        failure?.let { close(); throw IOException(it) }
        if (!got) { close(); throw IOException("fără sunet în ${timeoutMs / 1000} s") }
        // receptorul ne ține locul cât timp ascultăm
        pinger = Thread({ runCatching { while (!closed) { Thread.sleep(PING_MS); ws?.send("{\"type\":\"ping\"}") } } }, "uber-ping").apply { isDaemon = true; start() }
    }

    private fun hz() = Math.round(freqKhz * 1000)

    fun retune(f: Double, m: String): Int {
        gen++
        freqKhz = f; mode = m
        muteUntil = System.currentTimeMillis() + SETTLE_MS          // ce e pe drum e încă postul vechi
        q.clear()
        val (md, bw) = tuning()
        ws?.send(JSONObject().put("type", "tune").put("frequency", hz()).put("mode", md)
            .put("bandwidthLow", bw.first).put("bandwidthHigh", bw.second).toString())
        return gen
    }

    /** următorul pachet Opus; null = alt post a preluat conexiunea. Fără sunet prea mult timp → eroare (reconectare). */
    fun next(g: Int): ByteArray? {
        val end = System.currentTimeMillis() + STALL_MS
        while (true) {
            if (g != gen) return null
            q.poll(200, TimeUnit.MILLISECONDS)?.let { return if (g == gen) it else null }
            if (failure != null || closed) throw IOException("${rx.name}: $why")
            if (System.currentTimeMillis() > end) { fail("fără sunet de ${STALL_MS / 1000} s"); throw IOException("${rx.name}: $why") }
        }
    }

    fun close() {
        closed = true
        runCatching { ws?.close(1000, null) }
        ws = null
        pinger?.interrupt()
        synchronized(lock) { lock.notifyAll() }
    }

    private fun fail(why: String) {
        if (closed) return
        if (failure == null) { failure = why; Radio.log("SDR ${rx.name}: $why") }
        close()
    }

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val b = bytes.toByteArray()
            val at = runCatching { hdr.parse(b) }.getOrElse { fail(it.message ?: "pachet greșit"); return }
            if (System.currentTimeMillis() < muteUntil) return
            Radio.dbm = hdr.power
            Radio.snr = hdr.power?.let { p -> hdr.noise?.let { p - it } }
            if (b.size - at < 3) return                              // pachet gol (squelch)
            q.addLast(b.copyOfRange(at, b.size))
            while (q.size > MAX_QUEUE) q.pollFirst()
            if (!got) synchronized(lock) { got = true; lock.notifyAll() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val j = runCatching { JSONObject(text) }.getOrNull() ?: return
            if (j.optString("type") != "error") return
            // „prea repede” (429) refuză doar comanda, nu sesiunea
            if (j.optInt("status") == 429 && got) Radio.log("SDR ${rx.name}: ${j.optString("error")}") else fail(j.optString("error"))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail(response?.let { "HTTP ${it.code}" } ?: "fără legătură")
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = fail("închis de receptor ($code${if (reason.isNotEmpty()) " $reason" else ""})")
    }

    companion object {
        const val UA = "LROP-Radio/${ro.lrop.radio.BuildConfig.VERSION_NAME} (Android; github.com/cristiturcin-ro/lrop-radio)"
        /** filtrul AM: ±4,5 kHz – plin, dar fără fluieratul de 5 kHz al vecinului */
        const val BW = 4500
        const val SETTLE_MS = 250L
        const val STALL_MS = 10_000L
        const val PING_MS = 30_000L
        private const val MAX_QUEUE = 500                          // ~30 s la 60 ms pe pachet
    }
}
