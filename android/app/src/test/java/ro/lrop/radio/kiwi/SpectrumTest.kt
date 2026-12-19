package ro.lrop.radio.kiwi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SpectrumTest {
    private val b49 = SpectrumScanner.Band(5900, 6200)

    @Test fun strongStationStandsOutWeakDoesNot() {
        // 1024 bini de câte 1 kHz de la 5500 kHz; zgomot -110 dB, post tare pe 6040 (-70), slab pe 6100 (-106)
        val db = DoubleArray(1024) { -110.0 + (it % 3) }
        db[540] = -70.0; db[600] = -106.0
        val l = SpectrumScanner.levels(SpectrumScanner.Frame(5500.0, 1.0, db), b49, listOf(6040, 6100, 6150))
        assertTrue("6040 = ${l[6040]}", l[6040]!! > 30)
        assertTrue("6100 = ${l[6100]}", l[6100]!! < 10)
        assertTrue(l[6150]!! < 10)
    }

    @Test fun decodesWaterfallFrame() {
        val data = ByteArray(1024) { 155.toByte() }                     // -100 dB peste tot
        val hdr = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("W/F".toByteArray()); hdr.put(0)
        val zoom = 4; val zmax = 14; val fft = 1024; val bw = 30000.0
        val startKhz = 5112.5
        hdr.putInt((startKhz / bw * fft * Math.pow(2.0, zmax.toDouble())).toLong().toInt()); hdr.putInt(zoom); hdr.putInt(7)
        val f = SpectrumScanner.decode(hdr.array() + data, bw, fft, zmax)
        assertNotNull(f)
        assertEquals(startKhz, f!!.startKhz, 0.01)
        assertEquals(bw / 16 / 1024, f.binKhz, 1e-9)                     // ≈ 1,83 kHz pe bin la zoom 4
        assertEquals(-100.0, f.db[0], 0.0)
    }

    @Test fun best_receiver_per_station_with_hysteresis() {
        val per = mapOf(
            "buc" to mapOf(5955 to 30.0, 6005 to 8.0, 7220 to 20.0),
            "nl" to mapOf(5955 to 12.0, 6005 to 25.0, 7220 to 22.0),
        )
        val (lv, rx) = SpectrumScanner.pick(per, emptyMap())
        assertEquals("buc", rx[5955]); assertEquals("nl", rx[6005]); assertEquals("nl", rx[7220])
        assertEquals(25.0, lv[6005]!!, 0.01)
        // 7220 era pe București: 20 vs 22 dB (< 3 dB) → rămâne acolo, nu sare degeaba
        val (lv2, rx2) = SpectrumScanner.pick(per, mapOf(7220 to "buc"))
        assertEquals("buc", rx2[7220]); assertEquals(20.0, lv2[7220]!!, 0.01)
        // receptorul de data trecută nu mai răspunde → cel mai bun
        assertEquals("nl", SpectrumScanner.pick(per, mapOf(6005 to "gone")).second[6005])
    }

    @Test fun measure_set_mixes_near_east_and_west() {
        fun rx(id: String, lat: Double, lon: Double, snr: Int, users: Int = 1) =
            KiwiRx("http://$id:8073", id, lat, lon, users, 8, snr)
        val l = listOf(
            rx("buc", 44.45, 26.10, 20), rx("dorohoi", 47.95, 26.40, 16), rx("szekes", 47.19, 18.41, 32),
            rx("edessa", 40.80, 22.05, 25), rx("full", 47.5, 19.0, 40, users = 8),
            rx("nl1", 52.2, 6.9, 30), rx("nl2", 52.0, 4.4, 28), rx("es", 40.4, -3.7, 10),
        )
        val set = KiwiDirectory.measureSet(5, l).map { it.name }
        assertEquals(5, set.size)
        assertEquals("buc", set[0])                         // cel mai apropiat primul
        assertTrue("szekes" in set && "nl1" in set && "nl2" in set)
        assertTrue("full" !in set)                          // plin = sărit
    }
}
