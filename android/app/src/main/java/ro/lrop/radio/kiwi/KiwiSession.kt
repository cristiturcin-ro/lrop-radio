package ro.lrop.radio.kiwi

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import ro.lrop.radio.Radio
import java.io.IOException
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * O conexiune audio la un receptor KiwiSDR (portat din KiwiPlayer, sdr.js).
 * open() așteaptă până vine primul sunet; read() dă PCM 16 bit little-endian, blocând cât e nevoie.
 */
class KiwiSession(
    private val rx: KiwiRx,
    private val freqKhz: Double,
    private val mode: String,              // am · usb · lsb
    private val http: OkHttpClient,
) {
    class Busy(msg: String) : IOException(msg)

    private val dec = KiwiDecoder()
    private val q = LinkedBlockingDeque<ByteArray>()
    private var cur: ByteArray? = null
    private var curPos = 0
    private var ws: WebSocket? = null
    @Volatile private var failure: String? = null
    @Volatile private var closed = false
    @Volatile private var rate = 0.0
    @Volatile private var foff = 0.0
    @Volatile private var got = false
    @Volatile private var lastKa = 0L
    private val lock = Object()

    val sampleRate get() = rate
    private val ts = System.currentTimeMillis()      // aceeași marcă leagă cascada (SpectrumScanner) de sesiunea asta

    fun open(timeoutMs: Long = 9000): Int {
        val u = rx.url.trimEnd('/')
        val wsUrl = u.replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") + "/kiwi/$ts/SND"
        ws = http.newWebSocket(Request.Builder().url(wsUrl).header("User-Agent", "LROP-Radio").build(), listener)
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (!got && failure == null && !closed) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) { close(); throw IOException("TIMEOUT") }
                lock.wait(left)
            }
        }
        failure?.let { close(); throw if (it == "BUSY") Busy(it) else IOException(it) }
        if (closed) throw IOException("NO LINK")
        SpectrumScanner.audio = rx to ts
        return Math.round(rate).toInt()
    }

    /** -1 = conexiunea s-a închis (receptorul a oprit sesiunea, limită de timp etc.) */
    fun read(buf: ByteArray, off: Int, len: Int): Int {
        while (true) {
            val c = cur
            if (c != null && curPos < c.size) {
                val n = minOf(len, c.size - curPos)
                System.arraycopy(c, curPos, buf, off, n); curPos += n
                return n
            }
            if (closed && q.isEmpty()) return -1
            cur = q.poll(500, TimeUnit.MILLISECONDS); curPos = 0
            if (cur == null && failure != null) return -1
        }
    }

    fun close() {
        closed = true
        if (SpectrumScanner.audio?.second == ts) SpectrumScanner.audio = null
        runCatching { ws?.close(1000, null) }
        ws = null
        synchronized(lock) { lock.notifyAll() }
    }

    private fun send(s: String) { ws?.send(s) }

    private fun fail(why: String) {
        if (failure == null) failure = why
        Radio.log("KIWI ${rx.name}: $why")
        close()
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("SET auth t=kiwi p=")
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.toByteArray())
        override fun onMessage(webSocket: WebSocket, text: String) = handle(text.toByteArray())

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!closed) fail(if (response?.code == 404) "DOWN" else "NO LINK")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!closed) { Radio.log("KIWI ${rx.name}: închis ($code)"); close() }
        }
    }

    private fun handle(b: ByteArray) {
        when (val f = dec.decode(b)) {
            is KiwiDecoder.Msg -> for ((k, v) in f.pairs) when (k) {
                "too_busy" -> return fail("BUSY")
                "badp" -> if (v != "0") return fail("BUSY")       // receptor cu parolă / fără loc liber
                "down", "redirect" -> return fail("DOWN")
                "inactivity_timeout", "kick" -> Radio.log("KIWI ${rx.name}: $k")
                "freq_offset" -> foff = v?.toDoubleOrNull() ?: 0.0
                "audio_rate" -> send("SET AR OK in=$v out=48000")
                "sample_rate" -> { rate = v?.toDoubleOrNull() ?: 12000.0; setup() }
            }
            is KiwiDecoder.Snd -> {
                if (rate <= 0) return
                if (got) { Radio.dbm = f.dbm }                    // primul pachet are un nivel vechi
                q.addLast(f.pcm)
                // ExoPlayer e în urmă (ex. receptorul dă puțin mai repede decât 12000/s): nu lăsăm coada să crească
                while (q.size > 400) q.pollFirst()
                val now = System.currentTimeMillis()
                if (now - lastKa > 2000) { send("SET keepalive"); lastKa = now }
                if (!got) synchronized(lock) { got = true; lock.notifyAll() }
            }
            else -> {}
        }
    }

    private fun setup() {
        val (lo, hi) = when (mode) { "usb" -> 300 to 2700; "lsb" -> -2700 to -300; else -> -4900 to 4900 }
        send("SET ident_user=LROP-radio")
        send("SET mod=$mode low_cut=$lo high_cut=$hi freq=${"%.3f".format(java.util.Locale.US, freqKhz - foff)}")
        send("SET agc=1 hang=0 thresh=-100 slope=6 decay=1000 manGain=50")
        send("SET squelch=0 max=0")
        send("SET compression=0")
        send("SET keepalive")
    }
}
