package ro.lrop.radio.kiwi

import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import ro.lrop.radio.Radio
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * Cât de tare se aude fiecare post de pe scala SW, măsurat din cascada (W/F) a până la 5 receptoare
 * KiwiSDR în paralel (KiwiDirectory.measureSet); pentru fiecare post câștigă receptorul unde se aude
 * cel mai bine acum. Pe receptorul care cântă, cascada se deschide cu aceeași marcă de timp ca
 * sunetul, deci e aceeași sesiune (nu ocupă încă un loc).
 * Mută centrul cascadei pe rând pe fiecare bandă (zoom 4 ≈ 1,8 kHz/bin) și, pentru fiecare post din
 * program, compară vârful pe ±2,5 kHz cu zgomotul benzii (percentila 30). Rezultatul (dB peste
 * zgomot) ajunge în pagină ca {type:'measure', levels:{f:dB}, rx:{f:id}, names:{id:nume}};
 * un post e „aprins” de la 10 dB.
 */
object SpectrumScanner {
    data class Band(val lo: Int, val hi: Int) { val center get() = (lo + hi) / 2 }
    val BANDS = listOf(Band(5900, 6200), Band(7200, 7450), Band(9400, 9900), Band(11600, 12100),
        Band(13570, 13870), Band(15100, 15800), Band(17480, 17900))
    private const val ZOOM = 4
    private const val EVERY_MS = 10 * 60_000L
    /** sub atâția dB diferență rămânem pe receptorul ales data trecută (nu sărim degeaba) */
    const val HYST_DB = 3.0

    @Volatile private var freqs: IntArray = IntArray(0)
    @Volatile private var wanted = false
    @Volatile private var kick = false
    private var thread: Thread? = null

    /** sesiunea audio KiwiSDR deschisă acum (o setează KiwiSession) */
    @Volatile var audio: Pair<KiwiRx, Long>? = null

    /** f → receptorul ales la ultima măsurătoare */
    @Volatile private var choice: Map<Int, String> = emptyMap()

    /** frecvențele posturilor din program (kHz) și dacă pagina e pe SW */
    /** ultima măsurătoare trimisă (o pagină reîncărcată o primește din nou, nu așteaptă 10 minute) */
    @Volatile private var lastEvent: Pair<Long, JSONObject>? = null

    /** ultima măsurătoare, dacă e proaspătă (pentru o pagină reîncărcată) */
    fun lastJson(): String = lastEvent?.takeIf { System.currentTimeMillis() - it.first < EVERY_MS + 60_000 }?.second?.toString() ?: ""

    @Synchronized fun configure(fs: IntArray, active: Boolean) {
        freqs = fs; wanted = active && fs.isNotEmpty()
        if (wanted && thread == null) { kick = true; thread = Thread(::loop, "spectrum").also { it.isDaemon = true; it.start() } }
    }

    fun measureNow() { kick = true }

    private fun loop() {
        var last = 0L
        try {
            while (wanted) {
                if (kick || System.currentTimeMillis() - last > EVERY_MS) {
                    kick = false
                    val res = runCatching { sweep() }.onFailure { Radio.log("SPECTRU: ${it.message}") }.getOrNull()
                    if (res != null) {
                        last = System.currentTimeMillis()
                        val (levels, rx, names) = res
                        choice = rx
                        val lv = JSONObject(); levels.forEach { (f, db) -> lv.put(f.toString(), Math.round(db * 10) / 10.0) }
                        val rj = JSONObject(); rx.forEach { (f, id) -> rj.put(f.toString(), id) }
                        val nj = JSONObject(); names.forEach { (id, n) -> nj.put(id, n) }
                        val ev = JSONObject().put("type", "measure").put("levels", lv).put("rx", rj).put("names", nj)
                        lastEvent = System.currentTimeMillis() to ev
                        Radio.emit(ev)
                        val heard = levels.filter { it.value >= 10 }.keys
                        val per = heard.groupingBy { rx[it] }.eachCount().entries.joinToString { "${names[it.key] ?: it.key} ${it.value}" }
                        Radio.log("SPECTRU: ${heard.size}/${levels.size} posturi se aud, pe ${names.size} receptoare ($per)")
                    } else last = System.currentTimeMillis() - EVERY_MS + 30_000   // reîncearcă în 30 s
                }
                Thread.sleep(1000)
            }
        } catch (_: InterruptedException) {
        } finally { synchronized(this) { thread = null } }
    }

    data class Result(val levels: Map<Int, Double>, val rx: Map<Int, String>, val names: Map<String, String>)

    /** o trecere prin toate benzile, pe toate receptoarele în paralel; null dacă n-a mers niciunul */
    private fun sweep(): Result? {
        val aud = audio
        val set = (listOfNotNull(aud?.first) + KiwiDirectory.measureSet()).distinctBy { it.id }.take(5)
        if (set.isEmpty()) return null
        val per = java.util.concurrent.ConcurrentHashMap<String, Map<Int, Double>>()
        val threads = set.mapIndexed { i, rx ->
            val ts = if (aud != null && aud.first.id == rx.id) aud.second else System.currentTimeMillis() + i
            Thread({ runCatching { sweepOne(rx, ts) }.getOrNull()?.let { per[rx.id] = it } }, "spectrum-${rx.id}").apply { isDaemon = true; start() }
        }
        threads.forEach { it.join(90_000) }
        if (per.isEmpty()) return null
        val (levels, rx) = pick(per, choice)
        return Result(levels, rx, set.filter { per.containsKey(it.id) }.associate { it.id to it.name })
    }

    /** un receptor: toate benzile cu posturi; null dacă nu s-a putut deschide cascada */
    private fun sweepOne(rx: KiwiRx, ts: Long): Map<Int, Double>? {
        val wf = Waterfall(rx, ts)
        try {
            if (!wf.open()) return null
            val out = HashMap<Int, Double>()
            for (b in BANDS) {
                val here = freqs.filter { it in b.lo..b.hi }
                if (here.isEmpty()) continue
                val frame = wf.capture(b.center.toDouble(), 1800) ?: continue
                out.putAll(levels(frame, b, here))
            }
            return out.ifEmpty { null }
        } finally { wf.close() }
    }

    /**
     * Pentru fiecare post: receptorul cu cel mai mare semnal peste zgomot. Dacă receptorul ales data
     * trecută e la mai puțin de HYST_DB de cel mai bun, rămânem pe el.
     */
    fun pick(per: Map<String, Map<Int, Double>>, prev: Map<Int, String>): Pair<Map<Int, Double>, Map<Int, String>> {
        val levels = HashMap<Int, Double>(); val rx = HashMap<Int, String>()
        for (f in per.values.flatMap { it.keys }.toSet()) {
            val best = per.entries.filter { f in it.value }.maxBy { it.value[f]!! }
            val old = prev[f]?.let { id -> per[id]?.get(f)?.let { id to it } }
            val (id, db) = if (old != null && old.second >= best.value[f]!! - HYST_DB) old else best.key to best.value[f]!!
            levels[f] = db; rx[f] = id
        }
        return levels to rx
    }

    /** un cadru = puterea pe benzi de frecvență: start (kHz), lățimea unui bin (kHz), dB */
    class Frame(val startKhz: Double, val binKhz: Double, val db: DoubleArray)

    fun levels(fr: Frame, b: Band, stations: List<Int>): Map<Int, Double> {
        val bin = { f: Double -> ((f - fr.startKhz) / fr.binKhz).toInt() }
        val a = bin(b.lo.toDouble()).coerceIn(0, fr.db.size - 1); val z = bin(b.hi.toDouble()).coerceIn(0, fr.db.size - 1)
        if (z - a < 10) return emptyMap()
        val band = fr.db.copyOfRange(a, z + 1).sorted()
        val noise = band[(band.size * 0.3).toInt()]
        return stations.associateWith { f ->
            val i0 = bin(f - 2.5).coerceIn(0, fr.db.size - 1); val i1 = bin(f + 2.5).coerceIn(0, fr.db.size - 1)
            (i0..i1).maxOf { fr.db[it] } - noise
        }
    }

    /** cadrul W/F: "W/F" + 1 octet + x_bin(4) + flags|zoom(4) + seq(4), apoi câte un octet pe bin (dB = valoare − 255) */
    fun decode(b: ByteArray, bwKhz: Double, fft: Int, zoomMax: Int): Frame? {
        if (b.size < 3 + 1 + 12 + 16 || String(b, 0, 3, Charsets.ISO_8859_1) != "W/F") return null
        val bb = ByteBuffer.wrap(b, 4, 12).order(ByteOrder.LITTLE_ENDIAN)
        val xBin = bb.int.toLong() and 0xffffffffL
        val zoom = bb.int and 0xffff
        val data = b.copyOfRange(16, b.size)
        val start = xBin * bwKhz / (fft * 2.0.pow(zoomMax))
        val binKhz = bwKhz / 2.0.pow(zoom) / data.size
        return Frame(start, binKhz, DoubleArray(data.size) { (data[it].toInt() and 0xff) - 255.0 })
    }

    /** conexiunea W/F (cascada) la un receptor */
    private class Waterfall(val rx: KiwiRx, val ts: Long) : WebSocketListener() {
        private var ws: WebSocket? = null
        private val lock = Object()
        @Volatile private var ready = false
        @Volatile private var dead = false
        @Volatile private var bw = 30000.0
        @Volatile private var fft = 1024
        @Volatile private var zmax = 14
        @Volatile private var want: Double? = null
        private var acc: DoubleArray? = null
        private var accStart = 0.0
        private var accBin = 0.0
        private var frames = 0

        fun open(): Boolean {
            val u = rx.url.trimEnd('/').replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") + "/kiwi/$ts/W/F"
            ws = KiwiDirectory.http.newWebSocket(Request.Builder().url(u).header("User-Agent", "LROP-Radio").build(), this)
            val end = System.currentTimeMillis() + 9000
            synchronized(lock) { while (!ready && !dead && System.currentTimeMillis() < end) lock.wait(500) }
            return ready && !dead
        }

        /** centrează pe cf și ține maximul pe cadrele din următoarele ms milisecunde */
        fun capture(cfKhz: Double, ms: Long): Frame? {
            synchronized(lock) { acc = null; frames = 0; want = cfKhz }
            ws?.send("SET zoom=$ZOOM cf=${"%.3f".format(java.util.Locale.US, cfKhz)}")
            Thread.sleep(600)                                  // cadrele vechi (alt centru) trec
            synchronized(lock) { acc = null; frames = 0 }
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end && !dead) Thread.sleep(100)
            return synchronized(lock) { acc?.let { if (frames > 0) Frame(accStart, accBin, it) else null } }
        }

        fun close() { dead = true; runCatching { ws?.close(1000, null) } }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("SET auth t=kiwi p=")
        }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(webSocket, bytes.toByteArray())
        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text.toByteArray())
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { dead = true; synchronized(lock) { lock.notifyAll() } }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { dead = true; synchronized(lock) { lock.notifyAll() } }

        private fun handle(w: WebSocket, b: ByteArray) {
            if (b.size >= 3 && String(b, 0, 3, Charsets.ISO_8859_1) == "MSG") {
                val kv = KiwiDecoder.parseMsg(String(b, 4.coerceAtMost(b.size), (b.size - 4).coerceAtLeast(0)))
                if ("too_busy" in kv || (kv["badp"] ?: "0") != "0" || "down" in kv) { dead = true; synchronized(lock) { lock.notifyAll() }; return }
                kv["bandwidth"]?.toDoubleOrNull()?.let { bw = it / 1000 }
                kv["wf_fft_size"]?.toIntOrNull()?.let { fft = it }
                kv["zoom_max"]?.toIntOrNull()?.let { zmax = it }
                if ("wf_setup" in kv || "wf_fft_size" in kv) if (!ready) {
                    w.send("SET ident_user=LROP-radio-scan")
                    w.send("SET maxdb=0 mindb=-100")
                    w.send("SET wf_speed=4")
                    w.send("SET wf_comp=0")
                    w.send("SET zoom=0 start=0")
                    w.send("SET keepalive")
                    synchronized(lock) { ready = true; lock.notifyAll() }
                }
                return
            }
            val fr = decode(b, bw, fft, zmax) ?: return
            w.send("SET keepalive")
            synchronized(lock) {
                val c = want ?: return
                if (c < fr.startKhz || c > fr.startKhz + fr.binKhz * fr.db.size) return     // cadru dintr-o poziție veche
                val a = acc
                if (a == null || a.size != fr.db.size || accStart != fr.startKhz) { acc = fr.db.copyOf(); accStart = fr.startKhz; accBin = fr.binKhz; frames = 1 }
                else { for (i in a.indices) if (fr.db[i] > a[i]) a[i] = fr.db[i]; frames++ }
            }
        }
    }
}
