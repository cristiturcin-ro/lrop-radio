package ro.lrop.radio.uber

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import ro.lrop.radio.Radio
import ro.lrop.radio.kiwi.KiwiDirectory
import java.util.concurrent.TimeUnit

data class UberRx(
    val url: String, val name: String, val loc: String, val lat: Double = 0.0, val lon: Double = 0.0,
    val free: Int = -1, val max: Int = -1, val snr: Int = 0, val limitS: Int = 0,
) {
    val id get() = url.substringAfter("://").trimEnd('/')
    val km get() = KiwiDirectory.distKm(lat, lon)
}

/**
 * Receptoarele pentru unde scurte: câteva alese dinainte din rețeaua UberSDR (loc pentru mulți ascultători,
 * semnal bun, Europa centrală – acolo bat emisiunile din listă). Lista publică se cere doar când ții apăsat
 * pe BAND sau dacă toate cele alese pică.
 */
object UberDirectory {
    private const val LIST = "https://instances.ubersdr.org/api/instances"
    private const val MAX_AGE = 30 * 60_000L
    private const val EUROPE_KM = 2500.0

    val FIXED = listOf(
        UberRx("https://s55hh.tunnel.ubersdr.org", "S55HH", "Bakovci, Slovenia", 46.61, 16.14, max = 50),
        UberRx("https://airsdr.tunnel.ubersdr.org", "AIRSDR", "Bergamo, Italia", 45.82, 9.50, max = 200),
        UberRx("https://oe2xzr.tunnel.ubersdr.org", "OE2XZR", "Gaisberg, Austria", 47.805, 13.109, max = 100),
        UberRx("https://podravina-sdr.ddns.net", "9A4NZ", "Podravina, Croația", 46.0, 16.9, max = 20),
    )

    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS).build()

    @Volatile private var list: List<UberRx> = emptyList()
    @Volatile private var at = 0L
    private val busy = HashMap<String, Long>()
    private var ctx: Context? = null
    private fun prefs() = ctx?.getSharedPreferences("uber", Context.MODE_PRIVATE)
    fun init(c: Context) { ctx = c.applicationContext }

    /** receptorul ales de tine din listă; null = automat */
    var pinned: String?
        get() = prefs()?.getString("pin", null)
        set(v) { prefs()?.edit()?.putString("pin", v)?.apply() }

    fun markBusy(rx: UberRx, ms: Long = 10 * 60_000L) = synchronized(busy) { busy[rx.id] = System.currentTimeMillis() + ms }
    fun isBusy(rx: UberRx) = synchronized(busy) { (busy[rx.id] ?: 0) > System.currentTimeMillis() }
    fun clearBusy() = synchronized(busy) { busy.clear() }

    fun byId(id: String?) = id?.let { i -> FIXED.find { it.id == i } ?: list.find { it.id == i } ?: UberRx("https://$i", i.substringBefore('.').uppercase(), "") }

    /** rezervele din lista publică: Europa, cu loc, cele mai curate întâi */
    fun others(): List<UberRx> = all().filter { it.km < EUROPE_KM && it.free >= 3 && it.max >= 10 && it.snr >= 25 }
        .sortedByDescending { it.snr + minOf(it.free, 20) - (if (it.limitS in 1..3600) 8 else 0) }.take(4)

    @Synchronized fun all(): List<UberRx> {
        if (list.isNotEmpty() && System.currentTimeMillis() - at < MAX_AGE) return list
        runCatching {
            http.newCall(Request.Builder().url(LIST).header("User-Agent", UberSession.UA).build()).execute().use { r ->
                if (r.isSuccessful) parse(r.body?.string() ?: "").takeIf { it.isNotEmpty() }?.let { list = it; at = System.currentTimeMillis() }
            }
        }.onFailure { Radio.log("SDR: lista nu răspunde (${it.message})") }
        return list
    }

    fun parse(body: String): List<UberRx> {
        val a = runCatching { JSONObject(body).getJSONArray("instances") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("public_url").trimEnd('/')
            if (!u.startsWith("http")) return@mapNotNull null
            UberRx(u, o.optString("callsign").ifEmpty { o.optString("name") }.take(24), o.optString("location").take(60),
                o.optDouble("latitude", 0.0), o.optDouble("longitude", 0.0), o.optInt("available_clients"), o.optInt("max_clients"),
                o.optInt("snr_1_8_30_mhz"), o.optInt("max_session_time"))
        }
    }

    /** pentru lista din pagină (BAND ținut): cele alese întâi, apoi restul după distanță */
    fun toJson(): String {
        val pin = pinned
        val fixed = FIXED.map { f -> list.find { it.id == f.id }?.copy(name = f.name, loc = f.loc) ?: f }
        val rest = list.filter { l -> FIXED.none { it.id == l.id } }.sortedBy { it.km }
        return JSONArray((fixed + rest).map {
            JSONObject().put("id", it.id).put("name", it.name).put("loc", it.loc).put("free", it.free).put("max", it.max)
                .put("snr", it.snr).put("km", it.km.toInt()).put("pinned", it.id == pin).put("main", FIXED.any { f -> f.id == it.id })
        }).toString()
    }
}
