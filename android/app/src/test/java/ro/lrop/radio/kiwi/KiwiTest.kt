package ro.lrop.radio.kiwi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiwiTest {
    private fun snd(flags: Int, smeter: Int, data: ByteArray) =
        "SND".toByteArray() + byteArrayOf(flags.toByte(), 1, 0, 0, 0, (smeter shr 8).toByte(), (smeter and 0xff).toByte()) + data

    @Test fun pcmIsSwappedToLittleEndian() {
        val f = KiwiDecoder().decode(snd(0, 470, byteArrayOf(0x12, 0x34, 0xFF.toByte(), 0xFE.toByte()))) as KiwiDecoder.Snd
        assertEquals(-80.0, f.dbm, 1e-9)                      // 0.1·470 − 127
        assertEquals(listOf(0x34, 0x12, 0xFE, 0xFF), f.pcm.map { it.toInt() and 0xff })
    }

    @Test fun adpcmMatchesSdrJs() {
        // aceleași coduri ca în sdr.js: octetul 0x07 → codurile 7, apoi 0
        val f = KiwiDecoder().decode(snd(0x10, 0, byteArrayOf(0x07))) as KiwiDecoder.Snd
        val s = (0 until f.pcm.size / 2).map { (f.pcm[2 * it].toInt() and 0xff) or (f.pcm[2 * it + 1].toInt() shl 8) }
        // cod 7: diff = 0 + 1 + 3 + 7 = 11 → 11; index 0+8=8 (step 16); cod 0: diff = 2 → 13
        assertEquals(listOf(11, 13), s)
    }

    @Test fun msgPairs() {
        val m = KiwiDecoder().decode("MSG audio_rate=12000 sample_rate=12001.135 too_busy".toByteArray()) as KiwiDecoder.Msg
        assertEquals("12000", m.pairs["audio_rate"]); assertEquals("12001.135", m.pairs["sample_rate"])
        assertTrue(m.pairs.containsKey("too_busy")); assertNull(m.pairs["too_busy"])
    }

    @Test fun meterLikeSdrJs() {
        assertEquals(0.0, KiwiDecoder.meter(null), 0.0)
        assertEquals((8.5 + 1) / 16, KiwiDecoder.meter(-73.0), 1e-9)       // S9
        assertEquals(1.0, KiwiDecoder.meter(0.0), 0.0)
    }

    @Test fun parsesKiwisdrComHtml() {
        val html = """
            <div class='cl-entry cl-public'>
            <a href='http://rx1.example.ro:8073' target='_blank'>x</a>
            <!-- status=active --> <!-- offline=no --> <!-- name=Test RX <b>Brasov</b> -->
            <!-- bands=0-30000000 --> <!-- users=1 --> <!-- users_max=4 --> <!-- gps=(45.65, 25.60) --> <!-- snr=24,18 -->
            </div>
            <div class='cl-entry cl-public'>
            <a href='http://far.example.us:8073'>y</a>
            <!-- offline=no --> <!-- users=0 --> <!-- users_max=8 --> <!-- gps=(40.0, -75.0) -->
            </div>
            <div class='cl-entry'>
            <a href='http://down.example.de:8073'>z</a>
            <!-- offline=yes --> <!-- gps=(50.0, 8.0) -->
            </div>"""
        val l = KiwiDirectory.parse(html)
        assertEquals(2, l.size)
        val r = l[0]
        assertEquals("http://rx1.example.ro:8073", r.url); assertEquals("Test RX Brasov", r.name)
        assertEquals(1, r.users); assertEquals(4, r.max); assertEquals(24, r.snr)
        assertTrue(r.covers(5505.0))
        assertEquals(1, KiwiDirectory.europe(l).size)
        assertTrue(r.distKm in 100.0..200.0)
    }

    @Test fun parsesLinkfanelJs() {
        val js = """var kiwisdr_com = [
            {"name":"A","url":"http://a.example.it:8073","gps":"(41.9, 12.5)","users":"2","users_max":"4","snr":"20,15","offline":"no","status":"active"},
            {"name":"B","url":"http://b.example.nl:8073","gps":"(52.1, 5.1)","users":"4","users_max":"4","snr":"30","offline":"no"}
            ];"""
        val l = KiwiDirectory.parse(js)
        assertEquals(listOf("A", "B"), l.map { it.name })
        assertEquals(30, l[1].snr)
    }

    @Test fun wavHeader() {
        val h = KiwiDataSource.wav(12000)
        assertEquals("RIFF", String(h, 0, 4)); assertEquals("data", String(h, 36, 4))
        val rate = (h[24].toInt() and 0xff) or ((h[25].toInt() and 0xff) shl 8)
        assertEquals(12000, rate)
    }
}
