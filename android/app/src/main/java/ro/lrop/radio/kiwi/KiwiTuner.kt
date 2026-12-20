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
 *
 * Receptorul: pe fiecare zonă unul fixat dinainte ([Fixed]), cu rezerve. Rămânem pe cel care merge;
 * trecem pe următorul doar dacă nu dă sunet în [openTimeout] ms, e plin sau cade de două ori la rând.
 */
object KiwiTuner {
    var linger = 20_000L
    /** fără sunet în atât timp → rezerva */
    var openTimeout = 5_000L
    /** o cădere după atât timp de mers bine nu se mai socotește „la rând” */
    var stableAfter = 120_000L
    /** în teste: lista de candidați fără rețea */
    var candidatesFor: (Double, String) -> List<KiwiRx> = { f, z -> KiwiDirectory.forZone(z, f) }
    var rxFor: (String?) -> KiwiRx? = { KiwiDirectory.byId(it) }

    /** zona aleasă în pagină (EU, AF, AS, NA, SA, OC) – pentru măsurătoare și lista de receptoare */
    @Volatile var zone = "EU"
    /** rolul receptorului care cântă acum: FIXAT (ales de tine), PRINCIPAL, REZERVA n, AUTOMAT (lista publică) */
    @Volatile var role = ""
        private set
    /** receptoarele fixate ale unei zone (în teste: altele) */
    var fixedFor: (String) -> List<String> = { z -> Fixed.zone(z).map { it.id } }

    private var s: KiwiSession? = null
    private var sZone = "EU"
    private var users = 0                      // la schimbarea postului sursa nouă se poate deschide înaintea închiderii celei vechi
    private var pending: ScheduledFuture<*>? = null
    private val works = HashMap<String, String>()   // zonă → receptorul care merge
    private val drops = HashMap<String, Int>()      // receptor → căderi la rând
    private val ex = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kiwi-tuner").apply { isDaemon = true } }

    val current: KiwiSession? get() = s
    /** locul conexiunii de acum („EU” sau „@lat,lon”) */
    val currentPlace: String get() = sZone

    /** ordinea receptoarelor pentru o zonă: fixat de tine → cel care merge → principal → rezerve → lista publică */
    @Synchronized fun order(z: String, f: Double = 9000.0): List<KiwiRx> {
        val pin = KiwiDirectory.pinned?.let(rxFor)
        val list = candidatesFor(f, z)
        val ok = works[z]?.let { id -> list.find { it.id == id } ?: rxFor(id) }
        return (listOfNotNull(pin, ok) + list).distinctBy { it.id }
    }

    /** receptoarele de măsurat pentru un hub: cel care merge / a măsurat ultima dată, apoi principalul și
     *  rezervele (fără cel fixat de mână: măsurătoarea e pentru alegerea automată) */
    @Synchronized fun hubOrder(z: String): List<KiwiRx> {
        val list = candidatesFor(9000.0, z)
        val ok = works[z]?.let { id -> list.find { it.id == id } ?: rxFor(id) }
        return (listOfNotNull(ok) + list).distinctBy { it.id }
    }

    /** receptorul care a măsurat hub-ul [z] trece primul (sunetul vine de unde s-a măsurat);
     *  nu schimbă o conexiune care merge acum pe alt receptor al zonei */
    @Synchronized fun prefer(z: String, id: String) {
        val cur = s
        if (cur != null && cur.alive && sZone == z && cur.rx.id != id) return
        works[z] = id
    }

    /** sesiunea + generația acordului (cititorul o dă la read) */
    @Synchronized fun acquire(f: Double, mode: String, z: String = "EU"): Pair<KiwiSession, Int> {
        val r = connect(f, mode, z)
        users++
        return r
    }

    private fun connect(f: Double, mode: String, z: String): Pair<KiwiSession, Int> {
        pending?.cancel(false); pending = null
        val cur = s
        if (cur != null && cur.alive && sZone == z && cur.rx.covers(f)) {
            val g = cur.retune(f, mode)
            Radio.log("ACORD ${"%.3f".format(java.util.Locale.US, f).trimEnd('0').trimEnd('.')} kHz")
            return cur to g
        }
        // a căzut receptorul care mergea: a doua oară la rând → trecem pe rezervă
        if (cur != null && sZone == z && cur.worked && !cur.alive) {
            val id = cur.rx.id
            val n = if (System.currentTimeMillis() - cur.openedAt > stableAfter) 1 else (drops[id] ?: 0) + 1
            drops[id] = n
            if (n >= 2) {
                drops.remove(id); works.remove(z); KiwiDirectory.markBusy(cur.rx)
                Radio.log("KIWI ${cur.rx.name}: a căzut de 2 ori → rezerva")
            }
        }
        cur?.close(); s = null; users = 0
        val cands = order(z, f).filter { it.covers(f) }
        if (cands.isEmpty()) throw IOException("NO RX")
        var last: IOException? = null
        for ((i, rx) in cands.withIndex()) {
            val n = KiwiSession(rx, f, mode, KiwiDirectory.http)
            try {
                Radio.log("KIWI → ${rx.name}${if (i > 0) " (rezerva $i)" else ""}")
                n.open(openTimeout)
                KiwiDirectory.markGood(rx)
                works[z] = rx.id
                Radio.rx = rx.name
                role = roleOf(rx, z)
                s = n; sZone = z
                return n to n.gen
            } catch (e: KiwiSession.Busy) {
                KiwiDirectory.markBusy(rx); last = e
                Radio.log("KIWI ${rx.name}: plin → următorul")
            } catch (e: IOException) {
                KiwiDirectory.markBusy(rx); last = e
                Radio.log("KIWI ${rx.name}: ${e.message} → următorul")
            }
        }
        throw last ?: IOException("NO RX")
    }

    private fun roleOf(rx: KiwiRx, z: String): String {
        if (KiwiDirectory.pinned == rx.id) return "FIXAT"
        return when (val i = fixedFor(z).indexOf(rx.id)) { -1 -> "AUTOMAT"; 0 -> "PRINCIPAL"; else -> "REZERVA $i" }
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
    @Synchronized fun drop() { pending?.cancel(false); pending = null; s?.close(); s = null; users = 0; works.clear(); drops.clear(); role = "" }
}
