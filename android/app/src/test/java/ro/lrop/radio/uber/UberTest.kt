package ro.lrop.radio.uber

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import ro.lrop.radio.NetLoadControl
import ro.lrop.radio.Radio
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Clientul UberSDR față de receptoare false: antetul, fluxul Ogg, acordul, receptorul plin, căderile. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class UberTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.forAllSupportedMimeTypes()

    /** un receptor UberSDR fals */
    private class Fake(val name: String, val full: Boolean = false) {
        val timer = Executors.newSingleThreadScheduledExecutor()
        val asked = CopyOnWriteArrayList<String>()       // cererile WebSocket
        val said = CopyOnWriteArrayList<String>()        // mesajele primite (acord, ping)
        val agents = CopyOnWriteArrayList<String?>()
        @Volatile var closeAfter = 0L
        @Volatile var quiet = false
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    agents += request.getHeader("User-Agent")
                    if (request.path == "/connection") return if (full)
                        MockResponse().setResponseCode(503).setBody("""{"allowed":false,"reason":"Maximum unique users reached (50 of 50)"}""")
                    else MockResponse().setBody("""{"allowed":true,"max_session_time":0}""")
                    asked += request.path!!
                    return MockResponse().withWebSocketUpgrade(socket())
                }
            }
            start()
        }
        private fun socket() = object : WebSocketListener() {
            var job: ScheduledFuture<*>? = null
            override fun onOpen(webSocket: WebSocket, response: Response) {
                var n = 0
                job = timer.scheduleAtFixedRate({ if (!quiet) webSocket.send(packet(n++).toByteString()) }, 20, 60, TimeUnit.MILLISECONDS)
                if (closeAfter > 0) timer.schedule({ job?.cancel(false); webSocket.close(1000, "bye") }, closeAfter, TimeUnit.MILLISECONDS)
            }
            override fun onMessage(webSocket: WebSocket, text: String) { said += text }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { job?.cancel(false); webSocket.close(1000, null) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { job?.cancel(false) }
        }
        val rx get() = UberRx(server.url("/").toString(), name, "test")
        fun stop() { timer.shutdownNow(); runCatching { server.shutdown() } }
    }

    private val fakes = ArrayList<Fake>()
    private var player: ExoPlayer? = null
    private fun fake(name: String, full: Boolean = false) = Fake(name, full).also { fakes += it }
    private fun use(vararg f: Fake) = zones(*f.map { "" to it }.toTypedArray())
    /** receptoarele pe zone; zona goală = peste tot */
    private fun zones(vararg z: Pair<String, Fake>) {
        UberTuner.fixed = { want -> z.filter { it.first.isEmpty() || it.first == want }.map { it.second.rx } }
        UberTuner.others = { emptyList() }
    }

    @Before fun setUp() { UberDirectory.clearBusy(); UberTuner.openTimeout = 2000; UberTuner.drop() }
    @After fun tearDown() { player?.release(); UberTuner.drop(); fakes.forEach { it.stop() }; ro.lrop.radio.Net.forceMetered = null }

    private fun build(): ExoPlayer {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sink = PhoneSink(DefaultAudioSink.Builder(ctx).build())
        val audio = RenderersFactory { h, _, au, _, _ -> arrayOf(MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, h, au, sink)) }
        return ExoPlayer.Builder(ctx, audio).setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { UberDataSource() }))
            .setLoadControl(NetLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 20_000, 500, 3_000).build())).build().also {
                it.setMediaItems(listOf(5980, 7285, 7375).map { f -> MediaItem.Builder().setUri(Uri.parse("uber://sdr?f=$f&m=am&z=EU")).setMimeType(MimeTypes.AUDIO_OGG).build() })
                it.repeatMode = Player.REPEAT_MODE_ALL
                player = it
            }
    }
    /** AudioTrack-ul fals „redă” pe loc tot ce primește; pe telefon, sunetul scris așteaptă până pornește redarea */
    private class PhoneSink(s: AudioSink) : ForwardingAudioSink(s) {
        private var wrote = false
        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int) =
            super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount).also { wrote = true }
        override fun hasPendingData() = wrote
        override fun flush() { wrote = false; super.flush() }
        override fun reset() { wrote = false; super.reset() }
    }

    private fun until(maxMs: Long, cond: () -> Boolean): Long {
        val t0 = System.currentTimeMillis()
        while (!cond()) {
            if (System.currentTimeMillis() - t0 > maxMs) return -1
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(20)
        }
        return System.currentTimeMillis() - t0
    }

    @Test fun header_keeps_metadata_and_reads_signal() {
        val h = UberHeader()
        val first = packet(0)
        assertEquals(first.size - OPUS.size, h.parse(first))
        assertEquals(1, h.channels); assertEquals(-64.0, h.power!!, 0.01); assertEquals(-86.5, h.noise!!, 0.01)
        val later = packet(1)                                             // doar diferența de timp
        assertArrayEquals(OPUS, later.copyOfRange(h.parse(later), later.size))
        assertEquals(-64.0, h.power!!, 0.01)
    }

    @Test(expected = IOException::class) fun header_refuses_a_stream_without_metadata() { UberHeader().parse(packet(1)) }

    @Test fun ogg_pages_count_time_and_split_long_packets() {
        val o = OggOpus()
        o.header(1)
        val p = o.packet(ByteArray(600) { 0x18 })                         // SILK 60 ms, 600 octeți → 255 + 255 + 90
        val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2880L, b.getLong(6)); assertEquals(2, b.getInt(18)); assertEquals(3, p[26].toInt()); assertEquals(90, p[29].toInt())
        assertEquals(27 + 3 + 600, p.size)
        assertEquals(960, OggOpus.samples(byteArrayOf(0x08)))             // 20 ms
        assertEquals(2880, OggOpus.samples(byteArrayOf(0x0B, 3)))         // 3 × 20 ms
    }

    @Test fun plays_and_retunes_on_the_same_connection() {
        val a = fake("A"); use(a)
        val p = build(); p.playWhenReady = true; p.prepare()
        val start = until(8000) { p.playbackState == Player.STATE_READY }
        println("PORNIRE: $start ms"); assertTrue("pornirea: $start ms", start in 0..3000)
        assertTrue(a.asked[0], a.asked[0].contains("frequency=5980000&mode=am&bandwidthLow=-4500&bandwidthHigh=4500") && a.asked[0].contains("format=opus&version=4"))
        assertTrue(a.agents.all { it!!.startsWith("LROP-Radio/") }); assertEquals(1, a.agents.distinct().size)
        assertEquals(-64.0, Radio.dbm!!, 0.01); assertEquals(22.5, Radio.snr!!, 0.01)

        p.seekToDefaultPosition(1); p.prepare()
        assertTrue(until(4000) { a.said.any { it.contains("\"frequency\":7285000") } } >= 0)
        val tune = until(8000) { p.playbackState == Player.STATE_READY && p.currentMediaItemIndex == 1 }
        println("ACORD: $tune ms"); assertTrue("acordul: $tune ms", tune in 0..3000)
        assertEquals("s-a reconectat la schimbarea postului", 1, a.asked.size)
    }

    @Test fun each_zone_has_its_receiver_and_keeps_the_connection_inside_the_zone() {
        val eu = fake("Slovenia"); val jp = fake("Japonia"); zones("EU" to eu, "JP" to jp)
        assertEquals("Slovenia", UberTuner.acquire(5980.0, "am", "EU").first.rx.name)
        assertEquals("Slovenia", UberTuner.acquire(7285.0, "am", "EU").first.rx.name)
        assertEquals("s-a reconectat în aceeași zonă", 1, eu.asked.size)
        val (s, g) = UberTuner.acquire(9750.0, "am", "JP")
        assertEquals("Japonia", s.rx.name); assertEquals("", UberTuner.role(s.rx)); assertTrue(s.next(g)!!.isNotEmpty())
        assertTrue(jp.asked[0], jp.asked[0].contains("frequency=9750000"))
        assertEquals("Slovenia", UberTuner.acquire(5980.0, "am", "EU").first.rx.name)
    }

    @Test fun a_dead_zone_does_not_borrow_a_receiver_from_another() {
        val eu = fake("Slovenia"); val jp = fake("Japonia", full = true); zones("EU" to eu, "JP" to jp)
        assertTrue(runCatching { UberTuner.acquire(9750.0, "am", "JP") }.isFailure)
        assertEquals(0, eu.asked.size)
        assertEquals("Slovenia", UberTuner.acquire(5980.0, "am", "EU").first.rx.name)
    }

    @Test fun every_zone_in_the_station_list_has_receivers() {
        val js = java.io.File("../web/sw-list.js").readText()
        val zones = Regex("""(?m)^([A-Z]{2}) \d{4}-\d{4} [A-Z0-9]{3} """).findAll(js).map { it.groupValues[1] }.toSet()
        assertEquals(UberDirectory.ZONES.keys, zones)
        assertTrue(UberDirectory.ZONES.values.all { it.size >= 2 && it.all { r -> r.url.startsWith("https://") } })
    }

    @Test fun a_full_receiver_is_skipped() {
        val a = fake("Plin", full = true); val b = fake("Liber"); use(a, b)
        val (s, _) = UberTuner.acquire(5980.0, "am")
        assertEquals("Liber", s.rx.name); assertEquals("REZERVĂ", UberTuner.role(s.rx)); assertEquals(0, a.asked.size)
    }

    @Test fun a_silent_receiver_is_skipped() {
        val a = fake("Mut"); a.quiet = true; val b = fake("Bun"); use(a, b)
        assertEquals("Bun", UberTuner.acquire(5980.0, "am").first.rx.name)
    }

    @Test fun one_drop_reconnects_two_drops_move_to_the_reserve() {
        val a = fake("A"); a.closeAfter = 400; val b = fake("B"); use(a, b)
        fun listenUntilItFalls(): String {
            val (s, g) = UberTuner.acquire(5980.0, "am")
            if (s.rx.name == "A") try { while (true) s.next(g) } catch (_: IOException) {}
            return s.rx.name
        }
        assertEquals(listOf("A", "A", "B"), List(3) { listenUntilItFalls() })
    }

    @Test fun an_old_reader_stops_after_a_retune() {
        val a = fake("A"); use(a)
        val (s, g1) = UberTuner.acquire(5980.0, "am")
        val (s2, g2) = UberTuner.acquire(7285.0, "am")
        assertEquals(s, s2); assertNull(s.next(g1)); assertTrue(s.next(g2)!!.isNotEmpty())
    }

    @Test fun after_all_failed_the_next_try_starts_from_the_first() {
        val a = fake("A"); a.quiet = true; use(a)
        assertTrue(runCatching { UberTuner.acquire(5980.0, "am") }.isFailure)
        a.quiet = false                                                    // a revenit rețeaua
        assertEquals("A", UberTuner.acquire(5980.0, "am").first.rx.name)
    }

    @Test fun changing_station_while_connecting_does_not_blame_the_receiver() {
        val a = fake("A"); a.quiet = true; val b = fake("B"); use(a, b)
        val t = Thread { runCatching { UberTuner.acquire(5980.0, "am") } }.apply { start() }
        Thread.sleep(700); t.interrupt(); t.join(3000)
        assertTrue("încă încearcă", !t.isAlive); assertEquals(0, b.asked.size)
        a.quiet = false
        assertEquals("A", UberTuner.acquire(7285.0, "am").first.rx.name)
    }

    @Test fun directory_is_read_tolerantly() {
        val l = UberDirectory.parse("""{"count":2,"instances":[{"callsign":"X1","location":"Bakovci","latitude":46.6,"longitude":16.1,
            "public_url":"https://x1.example.org/","available_clients":49,"max_clients":50,"snr_1_8_30_mhz":36},{"name":"fără adresă"}]}""")
        assertEquals(1, l.size); assertEquals("x1.example.org", l[0].id); assertEquals(49, l[0].free)
        assertTrue(UberDirectory.parse("<html>").isEmpty())
    }

    companion object {
        /** 60 ms SILK mono, conținut oarecare. Decodorul fals din Robolectric dă mai departe exact octeții primiți,
         *  deci pachetul are mărimea sunetului decodat (60 ms la 48 kHz, 16 bit), ca playerul să numere timpul corect. */
        val OPUS = ByteArray(5760) { if (it == 0) 0x18 else (it * 7).toByte() }
        /** pachetul n: primul cu metadate și nivel (−64,00 / −86,50 dB), restul doar cu diferența de timp */
        fun packet(n: Int): ByteArray = ByteBuffer.allocate(OPUS.size + 40).order(ByteOrder.LITTLE_ENDIAN).run {
            if (n % 80 == 0) { put(3); putLong(1_700_000_000_000_000_000L + n); put(byteArrayOf(0xE0.toByte(), 0x5D)); put(1); putShort(-6400); putShort(-8650) }
            else { put(0); put(byteArrayOf(0x80.toByte(), 0x8E.toByte(), 0x9C.toByte(), 0x39)) }
            put(OPUS)
            array().copyOf(position())
        }
    }
}
