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

    @Test fun brazil_station_gets_brazilian_receiver_with_most_listeners_not_chile() {
        KiwiDirectory.setListForTest(listOf(
            rx("chile", -33.4, -70.6, 7),                 // cel din Chile are mulți ascultători, dar e departe
            rx("saopaulo", -23.7, -46.6, 3),
            rx("brasilia", -15.8, -47.9, 5),
            rx("plin", -16.0, -48.0, 4, max = 4),         // plin: se sare
        ))
        val l = KiwiDirectory.near(-15.0, -48.0, 5940.0)
        assertEquals(listOf("brasilia", "saopaulo"), l.take(2).map { it.name })
        assertTrue(l.none { it.name == "plin" })
    }

    @Test fun widens_radius_when_nothing_close() {
        KiwiDirectory.setListForTest(listOf(rx("santiago", -33.4, -70.6, 1), rx("tokyo", 35.6, 139.7, 6)))
        assertEquals("santiago", KiwiDirectory.near(-15.0, -48.0, 5940.0).first().name)   // 3000 km: la a doua rază
    }

    @Test fun same_listeners_better_snr_first() {
        KiwiDirectory.setListForTest(listOf(rx("a", -15.0, -47.0, 2, snr = 15), rx("b", -15.5, -48.5, 2, snr = 30)))
        assertEquals("b", KiwiDirectory.near(-15.0, -48.0, 5940.0).first().name)
    }

    @Test fun place_key_parses() {
        assertEquals(-15.0 to -48.0, KiwiTuner.at("@-15,-48"))
        assertEquals(null, KiwiTuner.at("EU"))
    }
}
