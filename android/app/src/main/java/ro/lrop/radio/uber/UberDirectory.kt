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
 * Receptoarele pentru unde scurte, alese dinainte din rețeaua UberSDR (loc pentru mulți ascultători, semnal bun),
 * câteva pentru fiecare zonă din lista de posturi: fiecare stă acolo unde bat emisiunile zonei. Primul e cel
 * folosit, restul sunt rezerve. Lista publică se cere doar când ții apăsat pe BAND sau dacă toate cele alese pică.
 */
object UberDirectory {
    private const val LIST = "https://instances.ubersdr.org/api/instances"
    private const val MAX_AGE = 30 * 60_000L
    /** cât de departe de receptorul zonei mai are sens o rezervă din lista publică */
    private const val NEAR_KM = 1800.0
    const val HOME = "EU"

    private fun rx(host: String, name: String, loc: String, lat: Double, lon: Double, max: Int) =
        UberRx("https://$host", name, loc, lat, lon, max = max)
    val ZONES: Map<String, List<UberRx>> = linkedMapOf(
        "EU" to listOf(
            rx("s55hh.tunnel.ubersdr.org", "S55HH", "Bakovci, Slovenia", 46.61, 16.14, 50),
            rx("airsdr.tunnel.ubersdr.org", "AIRSDR", "Bergamo, Italia", 45.82, 9.50, 200),
            rx("oe2xzr.tunnel.ubersdr.org", "OE2XZR", "Gaisberg, Austria", 47.805, 13.109, 100),
            rx("podravina-sdr.ddns.net", "9A4NZ", "Podravina, Croația", 46.0, 16.9, 20)),
        "ME" to listOf(
            rx("sv1btl.tunnel.ubersdr.org", "SV1BTL", "Atena, Grecia", 38.01, 23.80, 50),
            rx("sardinia-sdr.ddns.net", "IS0/HB3XDC", "Sardinia, Italia", 40.83, 8.95, 30)),
        "AF" to listOf(
            rx("ea8-df4ue.tunnel.ubersdr.org", "EA8/DF4UE", "Fuerteventura, Canare", 28.65, -13.90, 100),
            rx("sardinia-sdr.ddns.net", "IS0/HB3XDC", "Sardinia, Italia", 40.83, 8.95, 30)),
        "NA" to listOf(
            rx("ubersdr.k3fef.com", "K3FEF", "Pennsylvania, SUA", 41.33, -74.92, 200),
            rx("websdr.lumpkinschools.com", "NY4Q", "Georgia, SUA", 34.52, -83.92, 500),
            rx("kh2r.tunnel.ubersdr.org", "KH2R", "New York, SUA", 41.76, -74.28, 40)),
        "SA" to listOf(
            rx("pp5rca.tunnel.ubersdr.org", "PP5RCA", "Itajaí, Brazilia", -26.94, -48.75, 50),
            rx("ubersdr.pt2fhc.org", "PT2FHC", "Brasília, Brazilia", -15.71, -47.82, 60)),
        "IN" to listOf(
            rx("vu2cpl.tunnel.ubersdr.org", "VU2CPL", "Bangalore, India", 13.19, 77.62, 20),
            rx("vu24dx.tunnel.ubersdr.org", "VU24DX", "Kozhikode, India", 11.33, 75.74, 20)),
        "JP" to listOf(
            rx("ubersdr.jl1edu.freeddns.org", "JL1EDU", "Yokohama, Japonia", 35.51, 139.60, 20),
            rx("ja7kbr.tunnel.ubersdr.org", "JA7KBR", "Tokyo, Japonia", 35.73, 139.88, 20),
            rx("7l4iou.tunnel.ubersdr.org", "7L4IOU", "Tokyo, Japonia", 35.73, 139.88, 20)),
    )
    fun fixed(zone: String) = ZONES[zone] ?: ZONES.getValue(HOME)

    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS).build()

    @Volatile private var list: List<UberRx> = emptyList()
    @Volatile private var at = 0L
    private val busy = HashMap<String, Long>()
    private var ctx: Context? = null
    private fun prefs() = ctx?.getSharedPreferences("uber", Context.MODE_PRIVATE)
    fun init(c: Context) { ctx = c.applicationContext }

    /** receptorul ales de tine din listă pentru o zonă; null = automat */
    fun pinned(zone: String): String? = prefs()?.getString("pin.$zone", null)
    fun pin(zone: String, id: String?) { prefs()?.edit()?.putString("pin.$zone", id)?.apply() }

    fun markBusy(rx: UberRx, ms: Long = 10 * 60_000L) = synchronized(busy) { busy[rx.id] = System.currentTimeMillis() + ms }
    fun isBusy(rx: UberRx) = synchronized(busy) { (busy[rx.id] ?: 0) > System.currentTimeMillis() }
    fun clearBusy() = synchronized(busy) { busy.clear() }

    fun byId(id: String?) = id?.let { i -> ZONES.values.flatten().find { it.id == i } ?: list.find { it.id == i } ?: UberRx("https://$i", i.substringBefore('.').uppercase(), "") }

    private fun near(zone: String, r: UberRx) = fixed(zone).first().let { KiwiDirectory.km(it.lat, it.lon, r.lat, r.lon) }

    /** rezervele din lista publică: aproape de receptorul zonei, cu loc, cele mai curate întâi */
    fun others(zone: String): List<UberRx> = all().filter { it.url.startsWith("https") && near(zone, it) < NEAR_KM && it.free >= 3 && it.max >= 10 && it.snr >= 20 }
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

    /** pentru lista din pagină (BAND ținut): cele alese pentru zonă întâi, apoi restul după distanța de zonă */
    fun toJson(zone: String): String {
        val pin = pinned(zone)
        val main = fixed(zone)
        val fixed = main.map { f -> list.find { it.id == f.id }?.copy(name = f.name, loc = f.loc) ?: f }
        val rest = list.filter { l -> main.none { it.id == l.id } }.sortedBy { near(zone, it) }
        return JSONArray((fixed + rest).map {
            JSONObject().put("id", it.id).put("name", it.name).put("loc", it.loc).put("free", it.free).put("max", it.max)
                .put("snr", it.snr).put("km", it.km.toInt()).put("pinned", it.id == pin).put("main", main.any { f -> f.id == it.id })
        }).toString()
    }
}
