package ro.lrop.radio.kiwi

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receptorul pentru un post ascultat „la el acasă” (&at=lat,lon): în țara lui, cel cu cei mai mulți ascultători. */
class KiwiNearTest {
    private fun rx(id: String, lat: Double, lon: Double, users: Int, max: Int = 8, snr: Int = 20) =
        KiwiRx("http://$id:8073", id, lat, lon, users, max, snr)

    @After fun tearDown() = KiwiDirectory.setListForTest(emptyList())

    @Test fun all_receivers_for_country_search() {
        KiwiDirectory.setListForTest(listOf(
            rx("bucuresti", 44.4, 26.1, 1).copy(loc = "Bucharest, Romania"),
            rx("saopaulo", -23.7, -46.6, 2).copy(loc = "Sao Paulo, SP (Brazil)"),
            rx("plin", -19.9, -44.0, 4, max = 4).copy(loc = "Belo Horizonte (Brazil)"),
        ))
        val eu = org.json.JSONArray(KiwiDirectory.toJson("EU"))
        assertEquals(1, eu.length())                                   // fără căutare: doar Europa
        val all = org.json.JSONArray(KiwiDirectory.toJson(all = true))
        val names = (0 until all.length()).map { all.getJSONObject(it).getString("name") }
        assertEquals(3, names.size)
        assertEquals("plin", names.last())                             // cele pline la coadă
        val sp = (0 until all.length()).map { all.getJSONObject(it) }.first { it.getString("name") == "saopaulo" }
        assertEquals("Sao Paulo, SP (Brazil)", sp.getString("loc"))
        assertTrue(all.getJSONObject(2).getBoolean("full"))
    }
}
