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
        KiwiTuner.openTimeout = 600
        KiwiTuner.candidatesFor = { _, _ -> listOf(near) }
        KiwiTuner.rxFor = { KiwiDirectory.byId(it) }
        KiwiDirectory.setListForTest(emptyList())
        KiwiTuner.drop()
    }

    @After fun tearDown() {
        KiwiTuner.drop(); KiwiTuner.openTimeout = 5000; KiwiTuner.fixedFor = { z -> Fixed.zone(z).map { it.id } }; timer.shutdownNow(); runCatching { server.shutdown() }
        extra.forEach { runCatching { it.shutdown() } }
    }

    private val extra = ArrayList<MockWebServer>()
    /** un receptor care acceptă conexiunea dar nu dă sunet (sau spune că e plin) */
    private fun bad(name: String, busy: Boolean): KiwiRx {
        val srv = MockWebServer(); extra += srv
        repeat(4) {
            srv.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (busy) webSocket.send("MSG too_busy=4".toByteArray().toByteString())
                }
            }))
        }
        srv.start()
        return KiwiRx(srv.url("/").toString(), name, 50.0, 10.0, 0, 8, 30)
    }
    /** același server ca `near`, dar alt id (alt „receptor”) */
    private fun twin(name: String) = KiwiRx(server.url("/").toString().replace("localhost", "127.0.0.1"), name, 52.2, 6.9, 1, 8, 30)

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

    @Test fun zone_order_nearest_then_fixed_then_best_of_zone() {
        val fixedEu = Fixed.zone("EU").first()
        val fixed = KiwiRx(fixedEu.url, fixedEu.name, fixedEu.lat, fixedEu.lon, 1, 8, 20)
        val other = KiwiRx("http://other.example:8073", "Alt EU", 48.0, 16.0, 1, 8, 40)
        val africa = KiwiRx("http://af.example:8073", "Africa", -1.0, 36.0, 1, 8, 35)
        val full = KiwiRx("http://full.example:8073", "Plin", 46.0, 20.0, 8, 8, 50)
        KiwiDirectory.setListForTest(listOf(far, other, africa, fixed, near, full))
        assertEquals(listOf("KN6KEZ București", fixedEu.name, "Alt EU", "Departe"), KiwiDirectory.forZone("EU", 5955.0).map { it.name })
        assertEquals(listOf("Africa"), KiwiDirectory.forZone("AF", 5955.0).map { it.name })   // nimic din Europa
    }

    @Test fun silent_primary_goes_to_reserve_and_stays_there() {
        val silent = bad("Mut", busy = false)
        KiwiTuner.candidatesFor = { _, _ -> listOf(silent, near).filter { !KiwiDirectory.isBusy(it) } }
        val (a, _) = KiwiTuner.acquire(5955.0, "am")
        assertEquals("KN6KEZ București", a.rx.name)
        val (b, _) = KiwiTuner.acquire(6005.0, "am")
        assertSame(a, b)                                    // schimbarea postului: doar acord
        assertEquals(1, conns.get())
    }

    @Test fun busy_primary_goes_to_reserve() {
        val busy = bad("Plin", busy = true)
        KiwiTuner.candidatesFor = { _, _ -> listOf(busy, near).filter { !KiwiDirectory.isBusy(it) } }
        assertEquals("KN6KEZ București", KiwiTuner.acquire(5955.0, "am").first.rx.name)
    }

    @Test fun role_shows_principal_reserve_or_automatic() {
        val busy = bad("Plin", busy = true)
        KiwiTuner.fixedFor = { listOf(busy.id, near.id) }
        KiwiTuner.candidatesFor = { _, _ -> listOf(busy, near).filter { !KiwiDirectory.isBusy(it) } }
        KiwiTuner.acquire(5955.0, "am")
        assertEquals("REZERVA 1", KiwiTuner.role)            // principalul era plin
        KiwiTuner.drop(); KiwiDirectory.setListForTest(emptyList())
        KiwiTuner.fixedFor = { listOf(near.id) }
        KiwiTuner.candidatesFor = { _, _ -> listOf(near) }
        KiwiTuner.acquire(5955.0, "am")
        assertEquals("PRINCIPAL", KiwiTuner.role)
        KiwiTuner.drop()
        KiwiTuner.fixedFor = { emptyList() }
        KiwiTuner.acquire(5955.0, "am")
        assertEquals("AUTOMAT", KiwiTuner.role)               // din lista publică
        KiwiTuner.drop()
        KiwiTuner.drop()
        assertEquals("", KiwiTuner.role)
    }

    @Test fun two_drops_in_a_row_go_to_reserve() {
        val other = twin("Rezerva")
        KiwiTuner.candidatesFor = { _, _ -> listOf(near, other).filter { !KiwiDirectory.isBusy(it) } }
        val (a, _) = KiwiTuner.acquire(5955.0, "am")
        assertEquals("KN6KEZ București", a.rx.name)
        a.close()                                           // cade o dată → tot pe el
        val (b, _) = KiwiTuner.acquire(5955.0, "am")
        assertEquals("KN6KEZ București", b.rx.name)
        b.close()                                           // a doua oară la rând → rezerva
        val (c, _) = KiwiTuner.acquire(5955.0, "am")
        assertEquals("Rezerva", c.rx.name)
    }

    @Test fun zone_change_goes_to_that_zones_receiver() {
        val other = twin("Africa de Sud")
        KiwiTuner.candidatesFor = { _, z -> if (z == "AF") listOf(other) else listOf(near) }
        val (a, _) = KiwiTuner.acquire(5955.0, "am", "EU")
        val (b, _) = KiwiTuner.acquire(6005.0, "am", "AF")
        assertEquals("KN6KEZ București", a.rx.name)
        assertEquals("Africa de Sud", b.rx.name)
        assertEquals(2, conns.get())
    }

    @Test fun measured_receiver_goes_first_in_its_zone() {
        val other = twin("Masurat AF")
        KiwiTuner.candidatesFor = { _, z -> if (z == "AF") listOf(near, other) else listOf(near) }
        KiwiTuner.rxFor = { id -> listOf(near, other).find { it.id == id } }
        KiwiTuner.prefer("AF", other.id)
        assertEquals("Masurat AF", KiwiTuner.hubOrder("AF").first().name)
        val (a, _) = KiwiTuner.acquire(9500.0, "am", "AF")
        assertEquals("Masurat AF", a.rx.name)
        val (b, _) = KiwiTuner.acquire(9600.0, "am", "AF")             // același hub: doar acord
        assertEquals(a, b)
    }
}
