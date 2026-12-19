package ro.lrop.radio.kiwi

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * ExoPlayer adevărat + KiwiDataSource + un KiwiSDR fals: cât durează până se aude,
 * la pornire, la schimbarea postului și după un gol de rețea.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class KiwiPlayerTest {
    private lateinit var server: MockWebServer
    private val conns = AtomicInteger()
    private val timer = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var pauseUntil = 0L
    /** eșantioane într-un pachet: 512 (PCM) sau 2048 (~170 ms, cum trimite KN6KEZ comprimat) */
    @Volatile private var samples = 512
    /** > 0: receptorul închide prima conexiune după atâtea ms (limită de timp, „prea mulți”…) */
    @Volatile private var closeFirstAfter = 0L
    private lateinit var player: ExoPlayer

    private fun snd(): ByteArray {
        val n = samples
        val b = ByteArray(10 + n * 2)
        "SND".toByteArray().copyInto(b)
        b[8] = 0x04; b[9] = 0xB0.toByte()
        for (k in 0 until n) { val v = ((k % 24) - 12) * 500; b[10 + 2 * k] = (v shr 8).toByte(); b[11 + 2 * k] = v.toByte() }
        return b
    }

    private fun kiwi() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val nr = conns.incrementAndGet()
            if (nr == 1 && closeFirstAfter > 0) timer.schedule({ webSocket.close(1000, "bye") }, closeFirstAfter, TimeUnit.MILLISECONDS)
            webSocket.send("MSG version_maj=1 version_min=560".toByteArray().toByteString())
            webSocket.send("MSG sample_rate=12000.000".toByteArray().toByteString())
            // un pachet la fiecare samples/12000 s; când rețeaua „tace” (pauseUntil), pachetele se adună
            // și sosesc apoi toate odată, ca pe TCP
            var held = 0
            timer.scheduleAtFixedRate({
                if (System.currentTimeMillis() < pauseUntil) held++
                else { repeat(held + 1) { webSocket.send(snd().toByteString()) }; held = 0 }
            }, 20, samples * 1_000_000L / 12000, TimeUnit.MICROSECONDS)
        }
    })

    @Before fun setUp() {
        server = MockWebServer(); repeat(6) { server.enqueue(kiwi()) }; server.start()
        val rx = KiwiRx(server.url("/").toString(), "Fals", 44.45, 26.10, 0, 8, 28)
        KiwiTuner.candidatesFor = { _, _ -> listOf(rx) }
        KiwiDirectory.setListForTest(emptyList())
        KiwiTuner.linger = 20_000
        KiwiTuner.drop()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        player = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { KiwiDataSource() }))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 20_000, 500, 3_000).build())
            .build()
        val items = listOf(5955, 6005, 7220).map {
            MediaItem.Builder().setUri(Uri.parse("kiwi://sdr?f=$it&m=am")).setMimeType(MimeTypes.AUDIO_WAV).build()
        }
        player.setMediaItems(items)
        player.repeatMode = Player.REPEAT_MODE_ALL           // ca în RadioService
    }

    @After fun tearDown() {
        ro.lrop.radio.Net.forceMetered = null
        player.release(); KiwiTuner.drop(); timer.shutdownNow(); runCatching { server.shutdown() }
    }

    /** rulează bucla principală în timp real până la cond; întoarce ms */
    private fun until(maxMs: Long, cond: () -> Boolean): Long {
        val t0 = System.currentTimeMillis()
        while (!cond()) {
            if (System.currentTimeMillis() - t0 > maxMs) return -1
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
        return System.currentTimeMillis() - t0
    }

    private val ready get() = player.playbackState == Player.STATE_READY

    @Test fun starts_and_retunes_fast_without_rebuffer() {
        player.playWhenReady = true; player.prepare()
        val start = until(8000) { ready }
        println("PORNIRE: $start ms")
        assertTrue("pornirea a durat $start ms", start in 0..2000)

        // schimbarea postului ca în pagină: stop, apoi alt post
        player.stop(); player.seekToDefaultPosition(1); player.prepare()   // ca pagina: stop, apoi alt post
        val retune = until(8000) { ready }
        println("ACORD: $retune ms, conexiuni: ${conns.get()}")
        assertTrue("acordul a durat $retune ms", retune in 0..1500)
        assertEquals(1, conns.get())

        player.stop()
    }

    /** ca ExoPlayer: citește cât de repede poate; întoarce câte ms de sunet a primit în ms de ceas */
    private fun greedy(s: KiwiSession, g: Int, ms: Long): Long {
        val buf = ByteArray(4096); var bytes = 0L
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < ms) bytes += s.read(buf, 0, buf.size, g).coerceAtLeast(0)
        return bytes / 2 * 1000 / 12000
    }

    @Test fun big_packets_get_no_invented_silence() {
        // clipul 3: pachete de 170 ms → v1.0.13 băga 100 ms de liniște după fiecare
        samples = 2048
        val (s, g) = KiwiTuner.acquire(5955.0, "am")
        val got = greedy(s, g, 3000)
        println("PACHETE 170 ms: $got ms de sunet în 3000 ms, umpleri ${s.gaps}")
        assertEquals("liniște inventată între pachete", 0, s.gaps)
        KiwiTuner.release(s)
    }

    @Test fun burst_after_gap_keeps_latency_low() {
        val (s, g) = KiwiTuner.acquire(5955.0, "am")
        greedy(s, g, 500)
        pauseUntil = System.currentTimeMillis() + 2000
        greedy(s, g, 3500)                                  // golul de 2 s, apoi rafala de 2 s de sunet
        val lead = s.aheadMs(g)
        println("DUPĂ RAFALĂ: avans ${lead} ms, umpleri ${s.gaps}")
        assertTrue("latența a rămas $lead ms", lead in 0..1600)
        KiwiTuner.release(s)
    }

    @Test fun network_gap_is_filled_in_real_time() {
        // (Robolectric nu cântă în timp real, deci golul îl măsurăm direct pe sursa de date)
        val (s, g) = KiwiTuner.acquire(5955.0, "am")
        val buf = ByteArray(4096)
        var t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 1500) s.read(buf, 0, buf.size, g)     // playerul a pornit
        pauseUntil = System.currentTimeMillis() + 1000
        t0 = System.currentTimeMillis()
        var minAhead = Long.MAX_VALUE
        while (System.currentTimeMillis() - t0 < 1500) {
            s.read(buf, 0, buf.size, g)
            minAhead = minOf(minAhead, s.aheadMs(g))
        }
        println("GOL 1000 ms → minim ${minAhead} ms de sunet în fața playerului, umpleri ${s.gaps}")
        assertTrue("playerul a rămas fără sunet (minim $minAhead ms)", minAhead > 50)
        assertTrue("golul nu s-a umplut", s.gaps > 0)
        KiwiTuner.release(s)
    }

    @Test fun dropped_connection_stays_on_same_station() {
        // clipul 4: receptorul închidea conexiunea și ExoPlayer trecea singur pe postul următor
        closeFirstAfter = 2000
        player.playWhenReady = true; player.prepare()
        assertTrue(until(8000) { ready } >= 0)
        until(15000) { player.playerError != null || player.currentMediaItemIndex != 0 }
        println("DUPĂ ÎNCHIDERE: post ${player.currentMediaItemIndex}, stare ${player.playbackState}, eroare ${player.playerError?.message}")
        assertEquals("playerul a plecat singur pe alt post", 0, player.currentMediaItemIndex)
        // ce face Reconnector la eroare: același post, din nou
        player.prepare()
        assertTrue("nu s-a reconectat", until(8000) { ready } >= 0)
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals(2, conns.get())
        player.stop()
    }

    @Test fun mobile_data_starts_with_more_buffer_and_rides_out_a_gap() {
        // în mașină: playerul pornește de la ~2 s în buffer, iar un gol de rețea de 1,5 s nu se aude
        ro.lrop.radio.Net.forceMetered = true
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        player.release()
        player = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { KiwiDataSource() }))
            .setLoadControl(ro.lrop.radio.NetLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 20_000, 500, 3_000).build()))
            .build()
        player.setMediaItem(MediaItem.Builder().setUri(Uri.parse("kiwi://sdr?f=5955&m=am")).setMimeType(MimeTypes.AUDIO_WAV).build())
        player.playWhenReady = true; player.prepare()
        val start = until(8000) { ready }
        println("PORNIRE PE DATE MOBILE: $start ms")
        assertTrue("pornirea pe date mobile a durat $start ms", start in 1700..4000)
        player.stop()

        val (s, g) = KiwiTuner.acquire(6005.0, "am")
        val buf = ByteArray(4096)
        var t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 3000) s.read(buf, 0, buf.size, g)       // playerul a pornit
        pauseUntil = System.currentTimeMillis() + 1500
        t0 = System.currentTimeMillis()
        var minAhead = Long.MAX_VALUE
        while (System.currentTimeMillis() - t0 < 2000) { s.read(buf, 0, buf.size, g); minAhead = minOf(minAhead, s.aheadMs(g)) }
        println("DATE MOBILE, GOL 1500 ms → minim ${minAhead} ms în față, umpleri ${s.gaps}")
        assertTrue("playerul a rămas fără sunet (minim $minAhead ms)", minAhead > 50)
        assertEquals("gol umplut cu liniște, deși era sunet în rezervă", 0, s.gaps)
        KiwiTuner.release(s)
    }
}
