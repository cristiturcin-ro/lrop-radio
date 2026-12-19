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
    private lateinit var player: ExoPlayer

    private fun snd(): ByteArray {
        val b = ByteArray(10 + 512 * 2)
        "SND".toByteArray().copyInto(b)
        b[8] = 0x04; b[9] = 0xB0.toByte()
        for (k in 0 until 512) { val v = ((k % 24) - 12) * 500; b[10 + 2 * k] = (v shr 8).toByte(); b[11 + 2 * k] = v.toByte() }
        return b
    }

    private fun kiwi() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            conns.incrementAndGet()
            webSocket.send("MSG version_maj=1 version_min=560".toByteArray().toByteString())
            webSocket.send("MSG sample_rate=12000.000".toByteArray().toByteString())
            // 512 eșantioane la 12 kHz = 42,7 ms; uneori rețeaua „tace” (pauseUntil)
            timer.scheduleAtFixedRate({
                if (System.currentTimeMillis() >= pauseUntil) webSocket.send(snd().toByteString())
            }, 20, 42_667, TimeUnit.MICROSECONDS)
        }
    })

    @Before fun setUp() {
        server = MockWebServer(); repeat(6) { server.enqueue(kiwi()) }; server.start()
        val rx = KiwiRx(server.url("/").toString(), "Fals", 44.45, 26.10, 0, 8, 28)
        KiwiTuner.candidatesFor = { listOf(rx) }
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
    }

    @After fun tearDown() {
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

    @Test fun network_gap_is_filled_in_real_time() {
        // (Robolectric nu cântă în timp real, deci golul îl măsurăm direct pe sursa de date)
        val (s, g) = KiwiTuner.acquire(5955.0, "am")
        val buf = ByteArray(4096)
        var t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 500) s.read(buf, 0, buf.size, g)      // pornit, coada golită
        pauseUntil = System.currentTimeMillis() + 1000
        t0 = System.currentTimeMillis()
        var bytes = 0L
        while (System.currentTimeMillis() - t0 < 1000) bytes += s.read(buf, 0, buf.size, g).coerceAtLeast(0)
        val ms = bytes / 2 * 1000 / 12000
        println("GOL 1000 ms → $ms ms de sunet, umpleri ${s.gaps}")
        assertTrue("în golul de 1 s sursa a dat doar $ms ms", ms in 850..1300)
        KiwiTuner.release(s)
    }
}
