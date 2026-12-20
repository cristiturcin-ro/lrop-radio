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

    @Test fun nearest_to_transmitter_wins_over_more_listeners() {
        KiwiDirectory.setListForTest(listOf(
            rx("chile", -33.4, -70.6, 7),
            rx("saopaulo", -23.7, -46.6, 6),              // mai mulți ascultători, dar la ~500 km
            rx("bh", -19.85, -43.95, 1),                  // lângă emițătorul din Belo Horizonte
            rx("plin", -19.9, -44.0, 4, max = 4),         // plin: se sare
        ))
        val l = KiwiDirectory.near(-19.9, -44.1, 6010.0)  // Rádio Inconfidência, Contagem
        assertEquals(listOf("bh", "saopaulo", "chile"), l.take(3).map { it.name })
        assertTrue(l.none { it.name == "plin" })
    }

    @Test fun far_receivers_still_found() {
        KiwiDirectory.setListForTest(listOf(rx("tokyo", 35.6, 139.7, 6), rx("santiago", -33.4, -70.6, 1)))
        assertEquals("santiago", KiwiDirectory.near(-15.0, -48.0, 5940.0).first().name)
    }

    @Test fun low_snr_goes_last() {
        KiwiDirectory.setListForTest(listOf(rx("aproape", -19.9, -44.0, 2, snr = 8), rx("departe", -23.7, -46.6, 1, snr = 25)))
        assertEquals(listOf("departe", "aproape"), KiwiDirectory.near(-19.9, -44.1, 6010.0).map { it.name })
    }

    @Test fun within_same_step_more_listeners_first() {
        KiwiDirectory.setListForTest(listOf(rx("a", -19.90, -44.12, 1), rx("b", -19.95, -44.15, 5)))   // ambele sub 25 km
        assertEquals("b", KiwiDirectory.near(-19.9, -44.1, 6010.0).first().name)
    }

    @Test fun place_key_parses() {
        assertEquals(-15.0 to -48.0, KiwiTuner.at("@-15,-48"))
        assertEquals(null, KiwiTuner.at("EU"))
    }
}
