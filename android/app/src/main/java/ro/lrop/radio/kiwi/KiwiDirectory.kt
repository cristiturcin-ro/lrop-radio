package ro.lrop.radio.kiwi

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import ro.lrop.radio.Radio
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class KiwiRx(
    val url: String, val name: String, val lat: Double, val lon: Double,
    val users: Int, val max: Int, val snr: Int, val loHz: Long = 0, val hiHz: Long = 30_000_000,
    /** limită de timp pe utilizator („⏳ Limits”): deconectează după un timp */
    val limits: Boolean = false, val uptimeDays: Double = 0.0,
    /** locul, cum îl scrie proprietarul (ex. „Sao Bernardo do Campo, SP (Brazil)”) */
    val loc: String = "",
) {
    val id get() = url.removePrefix("http://").removePrefix("https://").trimEnd('/')
    val distKm get() = KiwiDirectory.distKm(lat, lon)
    fun covers(fKhz: Double) = fKhz * 1000 in loHz.toDouble()..hiHz.toDouble()
}

/**
 * Receptoarele KiwiSDR publice din toată lumea (lista de pe kiwisdr.com, cu rezervă rx.linkfanel.net),
 * păstrată în cache 6 ore. Ordinea de încercare pe o zonă ([forZone]): pe EUROPA întâi cel mai apropiat
 * liber de București (sub 150 km) → receptoarele fixate ale zonei ([Fixed]) → restul din zonă, după
 * SNR, locuri, fără limită de timp și stabilitate. Cele ocupate sau căzute stau deoparte 10 minute.
 */
object KiwiDirectory {
    private const val HOME_LAT = 44.43; private const val HOME_LON = 26.10      // București
    private val SOURCES = listOf("http://kiwisdr.com/public/", "http://rx.linkfanel.net/kiwisdr_com.js")
    private const val MAX_AGE = 6 * 3600_000L

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS).build()

    @Volatile private var list: List<KiwiRx> = emptyList()
    @Volatile private var loadedAt = 0L
    private val busyUntil = HashMap<String, Long>()
    @Volatile var lastGood: String? = null
    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        lastGood = prefs()?.getString("kiwi_last", null)
    }

    private fun prefs() = appCtx?.getSharedPreferences("kiwi", Context.MODE_PRIVATE)
    var pinned: String?
        get() = prefs()?.getString("kiwi_pin", null)
        set(v) { prefs()?.edit()?.putString("kiwi_pin", v)?.apply() }

    fun markGood(rx: KiwiRx) { lastGood = rx.id; prefs()?.edit()?.putString("kiwi_last", rx.id)?.apply() }
    fun markBusy(rx: KiwiRx) = synchronized(busyUntil) { busyUntil[rx.id] = System.currentTimeMillis() + 10 * 60_000 }
    fun isBusy(rx: KiwiRx) = synchronized(busyUntil) { (busyUntil[rx.id] ?: 0) > System.currentTimeMillis() }

    /** blochează (rețea) – doar de pe firele de încărcare ale playerului */
    fun all(): List<KiwiRx> {
        if (list.isEmpty() || System.currentTimeMillis() - loadedAt > MAX_AGE) refresh()
        return list
    }

    @Synchronized private fun refresh() {
        if (list.isNotEmpty() && System.currentTimeMillis() - loadedAt < MAX_AGE) return
        val cache = appCtx?.let { File(it.filesDir, "kiwi_list.txt") }
        for (src in SOURCES) {
            val body = runCatching {
                http.newCall(Request.Builder().url(src).header("User-Agent", "LROP-Radio").build()).execute()
                    .use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull() ?: continue
            val parsed = parse(body)
            if (parsed.isNotEmpty()) {
                list = parsed; loadedAt = System.currentTimeMillis()
                runCatching { cache?.writeText(body) }
                Radio.log("KIWI listă: ${parsed.size} receptoare, ${europe(parsed).size} în Europa ($src)")
                return
            }
        }
        if (list.isEmpty() && cache?.exists() == true) {
            list = parse(cache.readText()); loadedAt = System.currentTimeMillis() - MAX_AGE + 600_000   // reîncearcă în 10 min
            Radio.log("KIWI listă din cache: ${list.size} receptoare")
        }
        if (list.isEmpty()) Radio.log("KIWI: nu am putut lua lista de receptoare")
    }

    private const val NEAR_KM = 150.0
    private fun free(r: KiwiRx) = r.users < r.max && !isBusy(r)

    /**
     * Receptoarele de încercat pentru zona [zone], în ordine: (EUROPA) cel mai apropiat de București,
     * principalul și rezervele fixate, apoi cel mai bun liber din zonă. Un receptor fixat care lipsește
     * din lista publică (încărcată) e offline: îl sărim.
     */
    fun forZone(zone: String, fKhz: Double, n: Int = 6): List<KiwiRx> {
        val l = all()
        val near = if (zone == "EU") l.filter { it.distKm < NEAR_KM && it.covers(fKhz) && free(it) }.sortedBy { it.distKm } else emptyList()
        val fixed = Fixed.zone(zone).mapNotNull { e ->
            val live = l.find { it.id == e.id }
            when {
                live != null -> live.takeIf { free(it) }
                l.isEmpty() -> e.rx().takeIf { !isBusy(it) }       // fără listă: încercăm oricum
                else -> null                                          // nu e în lista publică = offline
            }
        }.filter { it.covers(fKhz) }
        val rest = l.filter { Fixed.zoneOf(it.lat, it.lon) == zone && it.covers(fKhz) && free(it) }.sortedByDescending { score(it) }
        return (near + fixed + rest).distinctBy { it.id }.take(n)
    }

    /** receptoarele pentru un loc (lângă emițătorul unui post local sau în zona-țintă): cele mai apropiate întâi;
     *  SNR mic (< [MIN_SNR] dB) la coadă; la distanțe apropiate (aceeași treaptă de [TIE_KM] km) cei cu mai mulți
     *  ascultători; la urmă receptoarele fixate ale continentului */
    fun near(lat: Double, lon: Double, fKhz: Double, n: Int = 6): List<KiwiRx> {
        val l = all().filter { it.covers(fKhz) && free(it) }
        val best = l.sortedWith(compareBy<KiwiRx> { if (it.snr >= MIN_SNR) 0 else 1 }
            .thenBy { (km(lat, lon, it.lat, it.lon) / TIE_KM).toInt() }
            .thenByDescending { it.users }
            .thenBy { km(lat, lon, it.lat, it.lon) })
        val z = Fixed.zoneOf(lat, lon)
        return (best.take(n) + forZone(if (z == "?") "EU" else z, fKhz)).distinctBy { it.id }.take(n + 3)
    }
    const val MIN_SNR = 12
    const val TIE_KM = 25.0

    fun byId(id: String?): KiwiRx? = id?.let { i -> list.find { it.id == i } ?: Fixed.ZONES.values.flatten().find { it.id == i }?.rx() }

    /** doar pentru teste */
    fun setListForTest(l: List<KiwiRx>) { list = l; loadedAt = System.currentTimeMillis(); synchronized(busyUntil) { busyUntil.clear() } }

    /** pentru rezervele automate: sunet curat, locuri, fără limită de timp, stabil */
    fun score(r: KiwiRx) = r.snr + minOf(r.max, 8) + (r.max - r.users) * 0.5 - (if (r.limits) 6 else 0) + minOf(r.uptimeDays, 14.0) * 0.5

    /** pentru lista de ales (apăsare lungă pe BAND): receptoarele zonei, sau cu [all] toată lista publică
     *  (pentru căutarea după țară: cele cu locuri întâi, apoi scorul) */
    fun toJson(zone: String = "EU", all: Boolean = false): String {
        val pin = pinned
        val order = if (all) list.sortedWith(compareBy<KiwiRx> { if (it.users < it.max) 0 else 1 }.thenByDescending { score(it) })
        else {
            val here = list.filter { Fixed.zoneOf(it.lat, it.lon) == zone }
            if (zone == "EU") here.sortedBy { it.distKm } else here.sortedByDescending { score(it) }
        }
        return JSONArray(order.map {
            JSONObject().put("id", it.id).put("name", it.name).put("loc", it.loc).put("users", it.users).put("max", it.max)
                .put("full", it.users >= it.max).put("snr", it.snr).put("km", it.distKm.toInt())
                .put("pinned", it.id == pin).put("good", it.id == lastGood)
        }).toString()
    }

    fun europe(l: List<KiwiRx>) = l.filter { it.lat in 34.0..72.0 && it.lon in -25.0..45.0 }

    fun distKm(lat: Double, lon: Double): Double = km(HOME_LAT, HOME_LON, lat, lon)

    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = Math.PI / 180
        val a = sin((lat2 - lat1) * r / 2).pow(2) + cos(lat1 * r) * cos(lat2 * r) * sin((lon2 - lon1) * r / 2).pow(2)
        return 2 * 6371 * asin(sqrt(a))
    }

    // ---------------- parsere (toleranți: lista își mai schimbă formatul) ----------------

    fun parse(body: String): List<KiwiRx> =
        if (body.contains("<!--")) parseHtml(body) else parseJs(body)

    /** kiwisdr.com/public: blocuri cu un link și comentarii „<!-- cheie=valoare -->” */
    fun parseHtml(body: String): List<KiwiRx> {
        val out = ArrayList<KiwiRx>()
        val blocks = body.split(Regex("<div[^>]*class=['\"][^'\"]*cl-entry", RegexOption.IGNORE_CASE)).drop(1)
        for (b in blocks) {
            val kv = HashMap<String, String>()
            Regex("<!--\\s*([a-zA-Z_]+)\\s*=\\s*(.*?)\\s*-->").findAll(b).forEach { kv[it.groupValues[1].lowercase()] = it.groupValues[2] }
            val href = Regex("href=['\"](https?://[^'\"]+)['\"]").find(b)?.groupValues?.get(1)
            kv.putIfAbsent("url", href ?: continue)
            build(kv)?.let(out::add)
        }
        return out
    }

    /** rx.linkfanel.net/kiwisdr_com.js: „var kiwisdr_com = [ {…}, … ];” */
    fun parseJs(body: String): List<KiwiRx> {
        val a = body.indexOf('['); val z = body.lastIndexOf(']')
        if (a < 0 || z <= a) return emptyList()
        val arr = runCatching { JSONArray(body.substring(a, z + 1)) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val kv = HashMap<String, String>()
            o.keys().forEach { k -> kv[k.lowercase()] = o.opt(k)?.toString() ?: "" }
            build(kv)
        }
    }

    private fun build(kv: Map<String, String>): KiwiRx? {
        val url = kv["url"]?.trim() ?: return null
        if (kv["offline"].equals("yes", true)) return null
        val st = kv["status"]?.lowercase()
        if (st != null && st != "active" && st != "") return null
        val gps = Regex("-?\\d+(?:\\.\\d+)?").findAll(kv["gps"] ?: return null).map { it.value.toDouble() }.toList()
        if (gps.size < 2) return null
        val num = { k: String -> Regex("-?\\d+").find(kv[k] ?: "")?.value?.toIntOrNull() }
        val bands = Regex("(\\d+)\\s*-\\s*(\\d+)").find(kv["bands"] ?: "")
        return KiwiRx(
            url = url, name = (kv["name"] ?: url).replace(Regex("<[^>]+>"), "").trim().take(80),
            lat = gps[0], lon = gps[1],
            users = num("users") ?: 0, max = num("users_max") ?: 4, snr = num("snr") ?: 0,
            loHz = bands?.groupValues?.get(1)?.toLongOrNull() ?: 0,
            hiHz = bands?.groupValues?.get(2)?.toLongOrNull() ?: 30_000_000,
            limits = (kv["sdr_hw"] ?: "").contains("Limit", true),
            uptimeDays = (kv["uptime"]?.trim()?.toLongOrNull() ?: 0L) / 86400.0,
            loc = (kv["loc"] ?: "").replace(Regex("<[^>]+>"), "").trim().take(60),
        )
    }
}
