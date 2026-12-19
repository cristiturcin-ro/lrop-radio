package ro.lrop.radio.kiwi

import ro.lrop.radio.Radio
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * „Tunerul” SW: o singură conexiune la receptorul Kiwi, care rămâne deschisă între posturi.
 * Schimbarea postului = un acord nou pe aceeași conexiune (sub o secundă), ca la un radio adevărat,
 * nu o reconectare. După pauză / oprire, conexiunea se eliberează în [linger] ms.
 */
object KiwiTuner {
    var linger = 20_000L
    var retryDelay = 2_000L
    /** după cât timp pe alt receptor ne întoarcem la cel preferat (de obicei București) */
    var backAfter = 120_000L
    /** în teste: lista de candidați fără rețea */
    var candidatesFor: (Double) -> List<KiwiRx> = { KiwiDirectory.candidates(it) }
    var rxFor: (String?) -> KiwiRx? = { KiwiDirectory.byId(it) }

    private var s: KiwiSession? = null
    private var users = 0                      // la schimbarea postului sursa nouă se poate deschide înaintea închiderii celei vechi
    private var pending: ScheduledFuture<*>? = null
    private val ex = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kiwi-tuner").apply { isDaemon = true } }

    val current: KiwiSession? get() = s

    /** sesiunea + generația acordului (cititorul o dă la read) */
    /** rxId: receptorul unde postul se aude cel mai bine acum (din SpectrumScanner); null = alegere obișnuită */
    @Synchronized fun acquire(f: Double, mode: String, rxId: String? = null): Pair<KiwiSession, Int> {
        val r = connect(f, mode, rxId)
        users++
        return r
    }

    private fun connect(f: Double, mode: String, rxId: String?): Pair<KiwiSession, Int> {
        pending?.cancel(false); pending = null
        // receptorul fixat de tine bate alegerea automată
        val want = if (KiwiDirectory.pinned == null) rxFor(rxId) else null
        val cands = (listOfNotNull(want) + candidatesFor(f)).distinctBy { it.id }
        val cur = s
        if (cur != null && cur.alive && cur.rx.covers(f)) {
            val best = cands.firstOrNull()
            val stay = best == null || best.id == cur.rx.id ||
                (want == null && System.currentTimeMillis() - cur.openedAt < backAfter)
            if (stay) {
                val g = cur.retune(f, mode)
                Radio.log("ACORD ${"%.3f".format(java.util.Locale.US, f).trimEnd('0').trimEnd('.')} kHz")
                return cur to g
            }
            Radio.log("KIWI: înapoi la ${best!!.name}")
        }
        cur?.close(); s = null; users = 0
        if (cands.isEmpty()) throw IOException("NO RX")
        var last: IOException? = null
        for ((i, rx) in cands.withIndex()) {
            for (attempt in 0..(if (i == 0) 1 else 0)) {        // pe cel preferat mai încercăm o dată
                if (attempt > 0) { Radio.log("KIWI ${rx.name}: reîncerc"); Thread.sleep(retryDelay) }
                val n = KiwiSession(rx, f, mode, KiwiDirectory.http)
                try {
                    Radio.log("KIWI → ${rx.name} (${rx.users}/${rx.max}, ${rx.distKm.toInt()} km)")
                    n.open()
                    KiwiDirectory.markGood(rx)
                    Radio.rx = rx.name
                    s = n
                    return n to n.gen
                } catch (e: KiwiSession.Busy) {
                    KiwiDirectory.markBusy(rx); last = e
                    Radio.log("KIWI ${rx.name}: ocupat → încerc altul")
                    break
                } catch (e: IOException) {
                    last = e
                    Radio.log("KIWI ${rx.name}: ${e.message}")
                }
            }
        }
        throw last ?: IOException("NO RX")
    }

    /** playerul a lăsat sesiunea: o ținem [linger] ms, poate vine imediat alt post */
    @Synchronized fun release(session: KiwiSession) {
        val cur = s ?: return
        if (session !== cur) return
        if (--users > 0) return
        users = 0
        pending?.cancel(false)
        pending = ex.schedule({
            synchronized(this) { if (s === cur) { cur.close(); s = null; Radio.log("KIWI eliberat") } }
        }, linger, TimeUnit.MILLISECONDS)
    }

    /** oprește tot acum (ex. receptorul fixat s-a schimbat) */
    @Synchronized fun drop() { pending?.cancel(false); pending = null; s?.close(); s = null; users = 0 }
}
