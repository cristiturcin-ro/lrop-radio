package ro.lrop.radio.kiwi

/**
 * Receptoarele KiwiSDR fixate pe zone: principalul și rezervele, alese o dată după datele publice
 * (kiwisdr.com, 19 dec 2026): SNR mare pe unde scurte, fără limită de timp, 8 locuri, stabile
 * (uptime mare), firmware cu SAM. Aplicația merge direct pe primul; trece pe următorul doar dacă
 * acela nu dă sunet în 5 s, e plin sau cade de două ori la rând. Abia după ele caută în lista publică.
 *
 * EUROPA: înaintea lor vine receptorul cel mai apropiat de București (sub 150 km), când e online.
 * Zonele = spre ce zonă emite postul (EiBi „Target”); receptorul e în zona aceea, ca să-l audă bine.
 */
object Fixed {
    data class Entry(val url: String, val name: String, val lat: Double, val lon: Double) {
        val id get() = url.removePrefix("http://").removePrefix("https://").trimEnd('/')
        fun rx() = KiwiRx(url, name, lat, lon, users = 0, max = 8, snr = 30)
    }

    val ZONES: Map<String, List<Entry>> = mapOf(
        "EU" to listOf(
            Entry("http://22355.proxy.kiwisdr.com", "Rudolstadt DE (DH8WR)", 50.7183, 11.3337),
            Entry("http://178.115.248.93:8073", "Mehrnbach AT (OE5SLN)", 48.2033, 13.4425),
            Entry("http://sk5sm.proxy.kiwisdr.com", "SK5SM Suedia", 58.55, 15.04),
        ),
        "AF" to listOf(
            Entry("http://kiwisdr.r7d.xyz:8075", "Centurion, Africa de Sud", -25.85, 28.21),
            Entry("http://il38.ddns.net:8073", "Fuerteventura, Canare", 28.6465, -13.9048),
            Entry("http://nbo.twrmon.net:8073", "TWR Nairobi, Kenya", -1.3, 36.8),
        ),
        "AS" to listOf(
            Entry("http://jplin53z.proxy.kiwisdr.com", "BM2KVV Taiwan", 25.106, 121.82),
            Entry("http://22299.proxy.kiwisdr.com", "Chiba, Japonia", 35.45, 140.06),
            Entry("http://midskiwi.ddns.net:8073", "Doha, Qatar", 25.2854, 51.531),
        ),
        "NA" to listOf(
            Entry("http://kb2faf.org:8073", "Cortland NY, SUA", 42.5746, -76.0115),
            Entry("http://21383.proxy.kiwisdr.com", "Quebec, Canada", 46.12, -73.59),
            Entry("http://n4jjs.com:8073", "N4JJS Carolina de Nord, SUA", 35.5509, -78.7403),
        ),
        "SA" to listOf(
            Entry("http://22560.proxy.kiwisdr.com", "San Carlos, Chile", -36.4266, -71.9789),
            Entry("http://hk4rau.proxy.kiwisdr.com", "HK4RAU Columbia", 5.6751, -75.7237),
            Entry("http://ce3pbr.proxy.kiwisdr.com", "Santiago, Chile", -33.4572, -70.6710),
        ),
        "OC" to listOf(
            Entry("http://sdr.ironstonerange.com:8076", "VK5PH Australia de Sud", -34.9644, 138.7624),
            Entry("http://21996.proxy.kiwisdr.com", "Hawke's Bay, Noua Zeelandă", -39.5129, 176.8901),
            Entry("http://zl2ba.proxy.kiwisdr.com", "ZL2BA Masterton, Noua Zeelandă", -40.95, 175.68),
        ),
    )

    fun zone(z: String): List<Entry> = ZONES[z] ?: ZONES.getValue("EU")

    /** zona unui receptor după coordonate (continentul; Orientul Mijlociu intră la Asia) */
    fun zoneOf(lat: Double, lon: Double): String = when {
        lat in 34.0..72.0 && lon in -25.0..45.0 -> "EU"
        lat in -36.0..37.0 && lon in -20.0..52.0 && !(lat > 12 && lon > 35) -> "AF"
        lat >= 15 && lon in -170.0..-50.0 -> "NA"
        lat < 15 && lon in -120.0..-30.0 -> "SA"
        lat < -10 && lon >= 110 -> "OC"
        lon > 25 -> "AS"
        else -> "?"
    }
}
