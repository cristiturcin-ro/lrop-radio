package ro.lrop.radio.kiwi

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Un KiwiSDR fals (MockWebServer): numără conexiunile și reține comenzile primite. */
class KiwiTunerTest {
    private lateinit var server: MockWebServer
    private val conns = AtomicInteger()
    private val cmds = CopyOnWriteArrayList<String>()
    private val timer = Executors.newSingleThreadScheduledExecutor()

    private fun snd(v: Short): ByteArray {
        val b = ByteArray(3 + 7 + 512 * 2)
        "SND".toByteArray().copyInto(b)
        b[3 + 5] = 0x04; b[3 + 6] = 0xB0.toByte()                 // S-metru
        for (k in 0 until 512) { b[10 + 2 * k] = (v.toInt() shr 8).toByte(); b[11 + 2 * k] = v.toByte() }
        return b
    }

    private fun kiwi() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            conns.incrementAndGet()
            webSocket.send("MSG version_maj=1 version_min=560".toByteArray().toByteString())
            webSocket.send("MSG sample_rate=12000.000".toByteArray().toByteString())
            timer.scheduleAtFixedRate({ webSocket.send(snd(1000).toByteString()) }, 50, 40, TimeUnit.MILLISECONDS)
        }
        override fun onMessage(webSocket: WebSocket, text: String) { cmds += text }
    })

    private lateinit var near: KiwiRx
    private lateinit var far: KiwiRx

    @Before fun setUp() {
        server = MockWebServer()
        repeat(10) { server.enqueue(kiwi()) }
        server.start()
        val url = server.url("/").toString()
        near = KiwiRx(url, "KN6KEZ București", 44.45, 26.10, 1, 8, 28)
        far = KiwiRx("http://far.example:8073", "Departe", 47.19, 18.41, 1, 8, 32)
        KiwiTuner.linger = 300
        KiwiTuner.retryDelay = 10
        KiwiTuner.candidatesFor = { listOf(near) }
        KiwiTuner.drop()
    }

    @After fun tearDown() { KiwiTuner.drop(); timer.shutdownNow(); runCatching { server.shutdown() } }

    private fun drain(s: KiwiSession, g: Int): Int {
        val buf = ByteArray(4096)
        return s.read(buf, 0, buf.size, g)
    }

    @Test fun retune_keeps_one_connection() {
        val (s1, g1) = KiwiTuner.acquire(5955.0, "am")
        assertTrue(drain(s1, g1) > 0)
        KiwiTuner.release(s1)
        val (s2, g2) = KiwiTuner.acquire(6005.0, "am")
        assertSame(s1, s2)
        assertTrue(g2 != g1)
        assertEquals(1, conns.get())
        Thread.sleep(200)
        val tunes = cmds.filter { it.startsWith("SET mod=") }
        assertEquals(listOf("SET mod=sam low_cut=-4000 high_cut=4000 freq=5955.000",
                            "SET mod=sam low_cut=-4000 high_cut=4000 freq=6005.000"), tunes)
        // cititorul postului vechi nu mai primește nimic; cel nou da
        assertEquals(-1, drain(s1, g1))
        assertTrue(drain(s2, g2) > 0)
    }

    @Test fun old_source_closing_late_does_not_drop_new_one() {
        val (s1, _) = KiwiTuner.acquire(5955.0, "am")
        val (s2, _) = KiwiTuner.acquire(6005.0, "am")      // sursa nouă se deschide înaintea închiderii celei vechi
        KiwiTuner.release(s1)
        Thread.sleep(600)                                   // > linger
        assertSame(s2, KiwiTuner.current)
        assertTrue(s2.alive)
    }

    @Test fun released_session_closes_after_linger() {
        val (s1, _) = KiwiTuner.acquire(5955.0, "am")
        KiwiTuner.release(s1)
        Thread.sleep(700)
        assertEquals(null, KiwiTuner.current)
        val (s2, _) = KiwiTuner.acquire(5955.0, "am")
        assertNotSame(s1, s2)
        assertEquals(2, conns.get())
    }

    @Test fun usb_keeps_aviation_filter() {
        assertEquals(Triple("usb", 300, 2700), KiwiSession.tuning("usb", true))
        assertEquals(Triple("am", -4000, 4000), KiwiSession.tuning("am", false))
    }

    @Test fun nearest_receiver_first() {
        KiwiDirectory.setListForTest(listOf(far, near))
        assertEquals("KN6KEZ București", KiwiDirectory.candidates(5955.0).first().name)
    }

    @Test fun station_goes_to_the_receiver_where_it_sounds_best() {
        val other = KiwiRx(server.url("/").toString().replace("localhost", "127.0.0.1"), "Olanda", 52.2, 6.9, 1, 8, 30)
        KiwiTuner.rxFor = { id -> listOf(near, other).find { it.id == id } }
        val (a, _) = KiwiTuner.acquire(5955.0, "am", near.id)
        val (b, _) = KiwiTuner.acquire(6005.0, "am", near.id)
        assertSame(a, b)                                    // același receptor: doar acord
        val (c, _) = KiwiTuner.acquire(7220.0, "am", other.id)
        assertNotSame(a, c)                                 // alt receptor: conexiune nouă acolo
        assertEquals("Olanda", c.rx.name)
        assertEquals(2, conns.get())
        KiwiTuner.rxFor = { KiwiDirectory.byId(it) }
    }
}
