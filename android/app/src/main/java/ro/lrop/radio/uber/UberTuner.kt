package ro.lrop.radio.uber

import ro.lrop.radio.Radio
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * „Radioul” de unde scurte: un receptor o dată, cel al zonei postului (vezi [UberDirectory.ZONES]), aceeași
 * conexiune de la un post la altul din zonă. În altă zonă se conectează la receptorul ei. Trece pe rezervă doar dacă receptorul nu dă sunet, e plin, cade de două ori la rând sau i-a expirat limita de timp.
 * După oprire, conexiunea se eliberează în [linger] ms, ca să nu ținem degeaba un loc.
 */
object UberTuner {
    var linger = 15_000L
    var openTimeout = 8_000L
    var stableAfter = 120_000L
    /** în teste: alte receptoare */
    var fixed: (String) -> List<UberRx> = { UberDirectory.fixed(it) }
    var others: (String) -> List<UberRx> = { UberDirectory.others(it) }

    private var s: UberSession? = null
    private var users = 0
    private var drops = 0
    private var zone = UberDirectory.HOME
    private val works = HashMap<String, UberRx>()           // ce a mers ultima dată, pe zonă
    private var pending: ScheduledFuture<*>? = null
    private val ex = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "uber-tuner").apply { isDaemon = true } }

    val current: UberSession? get() = s
    fun role(rx: UberRx) = when {
        UberDirectory.pinned(zone) == rx.id -> "FIXAT"
        fixed(zone).firstOrNull()?.id == rx.id -> ""
        else -> "REZERVĂ"
    }

    @Synchronized fun acquire(f: Double, mode: String, zone: String = UberDirectory.HOME): Pair<UberSession, Int> {
        pending?.cancel(false); pending = null
        val cur = s
        if (cur != null && zone != this.zone) {                // altă parte a lumii, alt receptor
            cur.close(); s = null; users = 0; drops = 0
        } else if (cur != null && cur.alive) {
            users++
            Radio.log("ACORD ${Math.round(f)} kHz")
            return cur to cur.retune(f, mode)
        }
        if (s != null) after(cur!!)
        this.zone = zone
        s = null; users = 0
        val tried = HashSet<String>()
        var last: IOException? = null
        val first = (listOfNotNull(UberDirectory.byId(UberDirectory.pinned(zone)), works[zone]) + fixed(zone)).filter { !UberDirectory.isBusy(it) }
        for (rx in first.asSequence() + sequence { yieldAll(others(zone).filter { !UberDirectory.isBusy(it) }) }) {
            if (!tried.add(rx.id)) continue
            val n = UberSession(rx, f, mode, UberDirectory.http)
            try {
                Radio.log("SDR → ${rx.name} (${rx.loc})")
                n.open(openTimeout)
                works[zone] = rx; Radio.rx = rx.name
                s = n; users = 1
                return n to n.gen
            } catch (e: InterruptedException) {              // ai trecut la alt post cât se conecta: receptorul n-are nicio vină
                n.close(); throw e
            } catch (e: IOException) {
                n.close()
                if (Thread.currentThread().isInterrupted) throw e
                last = e
                UberDirectory.markBusy(rx)
                if (works[zone]?.id == rx.id) works.remove(zone)
                Radio.log("SDR ${rx.name}: ${e.message} → următorul")
            }
        }
        // toate au picat (de obicei n-avem noi rețea): data viitoare le încercăm din nou pe toate
        UberDirectory.clearBusy()
        throw last ?: IOException("niciun receptor")
    }

    /** conexiunea a căzut: același receptor din nou, dar nu la nesfârșit */
    private fun after(c: UberSession) {
        c.close()
        val up = System.currentTimeMillis() - c.openedAt
        val limit = c.maxSession > 0 && up > (c.maxSession - 60) * 1000L
        drops = if (up > stableAfter) 1 else drops + 1
        if (limit || drops >= 2) {
            drops = 0; works.remove(zone); UberDirectory.markBusy(c.rx)
            Radio.log("SDR ${c.rx.name}: ${if (limit) "limita de timp" else "a căzut de 2 ori"} → rezerva")
        }
    }

    @Synchronized fun release(session: UberSession) {
        val cur = s ?: return
        if (cur !== session || --users > 0) return
        users = 0
        pending?.cancel(false)
        pending = ex.schedule({ synchronized(this) { if (s === cur) { cur.close(); s = null; Radio.log("SDR eliberat") } } }, linger, TimeUnit.MILLISECONDS)
    }

    @Synchronized fun drop() { pending?.cancel(false); pending = null; s?.close(); s = null; users = 0; drops = 0; works.clear() }
}
