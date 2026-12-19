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

    @Test fun zone_of_receiver_by_coordinates() {
        assertEquals("EU", Fixed.zoneOf(44.45, 26.10))       // București
        assertEquals("AF", Fixed.zoneOf(-25.85, 28.21))      // Centurion
        assertEquals("AF", Fixed.zoneOf(28.65, -13.90))      // Fuerteventura
        assertEquals("AS", Fixed.zoneOf(25.29, 51.53))       // Doha
        assertEquals("AS", Fixed.zoneOf(25.11, 121.82))      // Taiwan
        assertEquals("NA", Fixed.zoneOf(42.57, -76.01))      // New York
        assertEquals("SA", Fixed.zoneOf(-36.43, -71.98))     // Chile
        assertEquals("OC", Fixed.zoneOf(-39.51, 176.89))     // Noua Zeelandă
        // fiecare receptor fixat e chiar în zona lui
        for ((z, l) in Fixed.ZONES) for (e in l) assertEquals(e.name, z, Fixed.zoneOf(e.lat, e.lon))
    }
}
