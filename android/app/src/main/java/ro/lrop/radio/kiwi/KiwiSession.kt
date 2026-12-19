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
    val rx: KiwiRx,
    @Volatile private var freqKhz: Double,
    @Volatile private var mode: String,    // am · usb · lsb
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
    @Volatile private var sam = true       // AM sincron (firmware Kiwi ≥ 1.380); altfel AM simplu
    val openedAt = System.currentTimeMillis()

    /** conexiunea e încă bună (poate primi un acord nou fără reconectare) */
    val alive get() = !closed && failure == null && got
    /** a dat sunet măcar o dată (deci receptorul merge; o cădere ulterioară se numără) */
    val worked get() = got
    /** de ce s-a oprit sunetul (pentru jurnal și pentru eroarea dată playerului) */
    val why: String get() = failure ?: if (closed) "conexiune închisă" else "?"
    val freq get() = freqKhz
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

    /**
     * Acord nou pe aceeași conexiune, ca butonul de acord al unui radio: fără reconectare.
     * Se cheamă de pe firul care citește (KiwiDataSource.open), deci `cur` se poate reseta aici.
     */
    fun retune(f: Double, m: String): Int {
        synchronized(rl) {
            gen++
            freqKhz = f; mode = m
            q.clear(); cur = null; curPos = 0        // nimic din postul vechi
            t0 = 0L; produced = 0L                   // ceasul redării pornește din nou
            pace()
        }
        tune()
        send("SET keepalive")
        return gen
    }

    /** fiecare acord are o generație: un cititor rămas de la postul vechi primește -1 */
    @Volatile var gen = 0; private set
    private val rl = Object()

    // Ceasul redării, pe acord: când s-a dat primul sunet și câte eșantioane s-au dat de atunci.
    // ExoPlayer citește cât de repede poate (nu în ritmul redării), deci golurile se judecă după
    // cât sunet are playerul în față, nu după cât a așteptat cititorul.
    private var t0 = 0L
    private var produced = 0L

    // Ritmul, după rețea (setat la fiecare acord): pe date mobile playerul pornește de la 2 s în buffer
    // (NetLoadControl), deci și sursa ține mai mult sunet în față înainte să umple un gol cu liniște.
    @Volatile private var playerStartMs = PLAYER_START_MS
    @Volatile private var lowMs = LOW_MS
    @Volatile private var maxAheadMs = MAX_AHEAD_MS
    @Volatile private var startMs = START_MS
    @Volatile private var maxLagS = MAX_LAG_S
    private fun pace() {
        val slow = ro.lrop.radio.Net.metered()
        playerStartMs = if (slow) ro.lrop.radio.NetLoadControl.START_SLOW_MS else PLAYER_START_MS
        lowMs = if (slow) 400L else LOW_MS
        maxAheadMs = if (slow) 4_500L else MAX_AHEAD_MS
        startMs = if (slow) 2_500L else START_MS
        maxLagS = if (slow) 4.5 else MAX_LAG_S
    }
    init { pace() }

    /** cât sunet are playerul în față (ms), ca limită de jos: dat − redat de când a pornit playerul */
    fun aheadMs(g: Int = gen): Long = synchronized(rl) {
        // playerul începe să cânte abia după ce are PLAYER_START_MS în buffer → are cu atât mai mult în față
        if (g != gen || t0 == 0L) 0L else produced * 1000 / rateOr() - (System.currentTimeMillis() - t0 - playerStartMs)
    }

    /** a trecut START_MS de la primul sunet: playerul cântă (pornește de la 0,5 s în buffer) */
    private fun started(g: Int) = synchronized(rl) { g == gen && t0 != 0L && System.currentTimeMillis() - t0 > startMs }

    private fun rateOr() = (if (rate > 0) rate else 12000.0).toLong()

    /** -1 = conexiunea s-a închis (receptorul a oprit sesiunea, limită de timp etc.) sau postul s-a schimbat */
    fun read(buf: ByteArray, off: Int, len: Int, g: Int = gen): Int {
        while (true) {
            synchronized(rl) {
                if (g != gen) return -1
                val c = cur
                if (c != null && curPos < c.size) {
                    val n = minOf(len, c.size - curPos)
                    System.arraycopy(c, curPos, buf, off, n); curPos += n
                    if (t0 == 0L) t0 = System.currentTimeMillis()
                    produced += n / 2
                    return n
                }
            }
            if (closed && q.isEmpty()) return -1
            // așteptăm pachetul cât timp playerul mai are sunet în față (peste LOW_MS)
            val wait = (aheadMs(g) - lowMs).coerceIn(GAP_MS, MAX_WAIT_MS)
            val got = q.poll(wait, TimeUnit.MILLISECONDS)
            val next = when {
                got != null -> {
                    // după un gol vine rafala: dacă playerul are deja prea mult în față, sărim ce e vechi
                    if (aheadMs(g) > maxAheadMs) { dropped++; continue }
                    got
                }
                failure != null || closed -> return -1
                aheadMs(g) > lowMs -> continue                 // încă e sunet în față: mai așteptăm
                !started(g) -> continue                          // playerul încă adună buffer: nu cântă nimic
                else -> ByteArray(fill()).also { gaps++ }       // gol real: liniște, nu rebuffer
            }
            synchronized(rl) {
                if (g != gen) return -1
                cur = next; curPos = 0
            }
        }
    }

    /** liniște de GAP_MS (număr par de octeți) */
    private fun fill() = (Math.round(rateOr() * GAP_MS / 1000.0).toInt()) * 2

    /** câte goluri am umplut / câte pachete am sărit (jurnal, teste) */
    @Volatile var gaps = 0; private set
    @Volatile var dropped = 0; private set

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

        // receptorul închide el (limită de timp, prea mulți utilizatori…): fără asta sesiunea rămânea agățată
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (!closed) fail("închis de receptor ($code${if (reason.isNotEmpty()) " $reason" else ""})")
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
                "version_maj", "version_min" -> version(k, v)
                "freq_offset" -> foff = v?.toDoubleOrNull() ?: 0.0
                "audio_rate" -> send("SET AR OK in=$v out=48000")
                "sample_rate" -> { rate = v?.toDoubleOrNull() ?: 12000.0; setup() }
            }
            is KiwiDecoder.Snd -> {
                if (rate <= 0) return
                if (got) { Radio.dbm = f.dbm }                    // primul pachet are un nivel vechi
                q.addLast(f.pcm)
                // deriva de ceas (receptorul dă puțin mai repede decât cântă telefonul) sau o rafală după un gol:
                // ținem în coadă cel mult ~1,5 s, ca sunetul să rămână „live”
                val max = maxQueued(f.pcm.size)
                while (q.size > max) q.pollFirst()
                val now = System.currentTimeMillis()
                if (now - lastKa > 2000) { send("SET keepalive"); lastKa = now }
                if (!got) synchronized(lock) { got = true; lock.notifyAll() }
            }
            else -> {}
        }
    }

    private var vMaj = -1
    private fun version(k: String, v: String?) {
        val n = v?.toIntOrNull() ?: return
        if (k == "version_maj") vMaj = n
        else if (vMaj == 1 && n < 380 && sam) { sam = false; if (rate > 0) tune() }   // firmware vechi, fără SAM
    }

    private fun tune() {
        val (m, lo, hi) = tuning(mode, sam)
        send("SET mod=$m low_cut=$lo high_cut=$hi freq=${"%.3f".format(java.util.Locale.US, freqKhz - foff)}")
    }

    private fun setup() {
        send("SET ident_user=LROP-radio")
        tune()
        send("SET agc=1 hang=0 thresh=-100 slope=6 decay=1000 manGain=50")
        send("SET squelch=0 max=0")
        send("SET compression=1")          // ADPCM, ca interfața web Kiwi: de 4 ori mai puține date (~50 kbit/s)
        send("SET keepalive")
    }

    private fun maxQueued(chunk: Int) = if (chunk <= 0) 400 else maxOf(4, ((rate * 2 * maxLagS) / chunk).toInt())

    companion object {
        const val GAP_MS = 100L
        /** sub atât sunet în față, un gol de rețea se umple cu liniște */
        const val LOW_MS = 250L
        /** peste atât (după o rafală), pachetele vechi se sar: radioul rămâne „live” */
        const val MAX_AHEAD_MS = 1500L
        private const val MAX_WAIT_MS = 1000L
        private const val START_MS = 1000L
        /** = bufferForPlaybackMs din RadioService: de la cât buffer pornește ExoPlayer */
        const val PLAYER_START_MS = 500L
        const val MAX_LAG_S = 1.5

        /**
         * Modul și filtrul trimise receptorului. Radiodifuziune (AM): AM sincron, ±4 kHz, ca filtrul
         * unui radio de buzunar; posturile SW stau la 5 kHz unul de altul, iar ±4,9 kHz lua și vecinul.
         */
        fun tuning(mode: String, sam: Boolean): Triple<String, Int, Int> = when (mode) {
            "usb" -> Triple("usb", 300, 2700)
            "lsb" -> Triple("lsb", -2700, -300)
            else -> Triple(if (sam) "sam" else "am", -4000, 4000)
        }
    }
}
