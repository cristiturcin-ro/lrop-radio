package ro.lrop.radio.kiwi

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Măsurătoarea pe mai multe hub-uri: fiecare post se aude pe hub-ul lui, iar hub-ul își ține receptorul care a măsurat. */
class SweepTest {
    private val servers = mutableListOf<MockWebServer>()

    @After fun tearDown() {
        servers.forEach { runCatching { it.shutdown() } }
        SpectrumScanner.hubCandidates = { z -> KiwiTuner.hubOrder(z) }
        KiwiTuner.candidatesFor = { f, z -> KiwiDirectory.forZone(z, f) }
        KiwiTuner.rxFor = { KiwiDirectory.byId(it) }
        KiwiTuner.drop()
    }

    /** un KiwiSDR fals care trimite cascada: zgomot -100 dB, iar posturile din [strong] la -55 dB */
    private fun waterfall(strong: Set<Int>): MockWebServer {
        val s = MockWebServer()
        s.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            @Volatile var cf = -1.0
            @Volatile var open = true
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("MSG bandwidth=30000000 wf_fft_size=1024 zoom_max=14 wf_setup")
                Thread {
                    var seq = 0
                    while (open) {
                        val c = cf
                        if (c > 0) webSocket.send(frame(c, strong, seq++).toByteString())
                        Thread.sleep(80)
                    }
                }.apply { isDaemon = true }.start()
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                Regex("""SET zoom=4 cf=([\d.]+)""").find(text)?.let { cf = it.groupValues[1].toDouble() }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { open = false; webSocket.close(1000, null) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { open = false }
        }))
        s.start(); servers += s
        return s
    }

    private fun frame(cf: Double, strong: Set<Int>, seq: Int): ByteArray {
        val bw = 30000.0; val fft = 1024; val zmax = 14; val n = 1024
        val span = bw / 16; val start = cf - span / 2; val bin = span / n
        val xBin = (start * fft * Math.pow(2.0, zmax.toDouble()) / bw).toLong()
        val b = ByteBuffer.allocate(16 + n).order(ByteOrder.LITTLE_ENDIAN)
        b.put("W/F".toByteArray()); b.put(0); b.putInt(xBin.toInt()); b.putInt(4); b.putInt(seq)
        for (i in 0 until n) {
            val f = start + i * bin
            val db = if (strong.any { abs(it - f) < 1.5 }) -55 else -100 + (i % 3)
            b.put((db + 255).toByte())
        }
        return b.array()
    }

    private fun rxOf(s: MockWebServer, name: String) =
        KiwiRx(s.url("/").toString().replace("localhost", "127.0.0.1"), name, 0.0, 0.0, 0, 8, 25)

    @Test fun each_station_measured_on_its_hub_and_hub_keeps_that_receiver() {
        val eu = rxOf(waterfall(setOf(6000)), "EU-test")
        val af = rxOf(waterfall(setOf(9500)), "AF-test")
        KiwiTuner.candidatesFor = { _, z -> if (z == "AF") listOf(af) else listOf(eu) }
        KiwiTuner.rxFor = { id -> listOf(eu, af).find { it.id == id } }
        val res = SpectrumScanner.sweepAll(intArrayOf(6000, 9500), listOf("EU", "AF"))
        assertEquals(setOf("EU", "AF"), res.keys)
        val e = res.getValue("EU").levels; val a = res.getValue("AF").levels
        assertTrue("EU aude 6000: ${e[6000]}", e.getValue(6000) > 30)
        assertTrue("EU nu aude 9500: ${e[9500]}", e.getValue(9500) < 10)
        assertTrue("AF aude 9500: ${a[9500]}", a.getValue(9500) > 30)
        assertEquals("AF-test", KiwiTuner.hubOrder("AF").first().name)
        val ev = SpectrumScanner.toEvent(res)
        assertEquals("measure", ev.getString("type"))
        assertTrue(ev.getJSONObject("hubs").getJSONObject("AF").getJSONObject("levels").getDouble("9500") > 30)
    }

    @Test fun dead_receiver_goes_to_the_next_one() {
        val dead = KiwiRx("http://127.0.0.1:9", "mort", 0.0, 0.0, 0, 8, 25)
        val ok = rxOf(waterfall(setOf(7300)), "rezerva")
        KiwiTuner.candidatesFor = { _, _ -> listOf(dead, ok) }
        KiwiTuner.rxFor = { id -> listOf(dead, ok).find { it.id == id } }
        val res = SpectrumScanner.sweepAll(intArrayOf(7300), listOf("SA"))
        assertEquals("rezerva", res.getValue("SA").rx.name)
        assertTrue(res.getValue("SA").levels.getValue(7300) > 30)
    }
}
