package ro.lrop.radio

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import org.json.JSONArray

/**
 * Sunetul radioului: serviciu în prim-plan cu notificare media (Media3/ExoPlayer).
 * Lista de posturi o trimite pagina (setPlaylist); ◀ ▶ din notificare, de pe ecranul blocat
 * și de la căștile Bluetooth merg prin ea și fără pagină. Wake lock + Wi-Fi lock cât cântă.
 */
@UnstableApi
class RadioService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var reconnector: Reconnector
    private var session: MediaSession? = null
    private var playlistSig: String? = null
    private var quiet = 0                       // > 0: comanda vine din pagină, nu e „pauză din afară”
    private val h = Handler(Looper.getMainLooper())
    private val artwork by lazy { runCatching { resources.openRawResource(R.mipmap.ic_launcher).readBytes() }.getOrNull() }

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        val sources = DefaultMediaSourceFactory(RadioDataSource.Factory(this, DefaultDataSource.Factory(this, http)))
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(sources)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true)      // apel / alt player → pauză; după apel reia singur
            .setHandleAudioBecomingNoisy(true)      // căștile scoase → pauză
            .setWakeMode(C.WAKE_MODE_NETWORK)       // CPU + Wi-Fi treze cât cântă, și cu ecranul stins
            .setLoadControl(NetLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 20_000, 500, 3_000).build()))
            .build()
        player.repeatMode = Player.REPEAT_MODE_ALL
        reconnector = Reconnector(this, player)
        player.addListener(reconnector)
        player.addListener(listener)

        // Notificarea arată numele postului (nu titlul trimis de stream), iar ◀ ▶ schimbă mereu postul.
        val shown = object : ForwardingPlayer(player) {
            override fun getMediaMetadata(): MediaMetadata = currentMediaItem?.mediaMetadata ?: MediaMetadata.EMPTY
            override fun seekToPrevious() = seekToPreviousMediaItem()
            override fun seekToNext() = seekToNextMediaItem()
            override fun play() { if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) prepare(); super.play() }
        }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, shown).setSessionActivity(open).build()
        ro.lrop.radio.kiwi.KiwiDirectory.init(this)
        ro.lrop.radio.uber.UberDirectory.init(this)
        Net.init(this)
        h.post(gate)
        instance = this
        Radio.log("SERVICE START")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // aplicația închisă din lista de aplicații: dacă nu cântă, oprim tot; dacă cântă, rămâne în notificare
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        Radio.log("SERVICE STOP")
        instance = null
        h.removeCallbacks(gate); h.removeCallbacks(scanStep)
        reconnector.release()
        session?.release(); session = null
        player.release()
        Radio.update("OFF"); Radio.index = -1
        super.onDestroy()
    }

    // ---------------- comenzi din pagină (pe firul principal) ----------------

    private inline fun fromPage(block: () -> Unit) { quiet++; try { block() } finally { quiet-- }; refresh() }

    /** [{name, f, url, album}] – înlocuită doar dacă s-a schimbat (o pagină reîncărcată nu oprește sunetul) */
    fun setPlaylist(json: String) {
        if (json == playlistSig) return
        val arr = JSONArray(json)
        val items = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val md = MediaMetadata.Builder()
                .setTitle(o.optString("name"))
                .setArtist(o.optString("freq"))
                .setAlbumTitle(o.optString("album"))
                .setStation(o.optString("name"))
                .setIsPlayable(true)
            artwork?.let { md.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            val url = o.getString("url")
            MediaItem.Builder().setMediaId(i.toString()).setUri(Uri.parse(url)).setMediaMetadata(md.build())
                .apply {
                    if (url.startsWith("kiwi:")) setMimeType(androidx.media3.common.MimeTypes.AUDIO_WAV)
                    if (url.startsWith("uber:")) setMimeType(androidx.media3.common.MimeTypes.AUDIO_OGG)
                }
                .build()
        }
        val wasPlaying = player.playWhenReady
        val curUri = player.currentMediaItem?.localConfiguration?.uri
        // postul ascultat acum rămâne același dacă e și în lista nouă (ex. lista SW reîmprospătată)
        val same = curUri?.let { c -> items.indexOfFirst { it.localConfiguration?.uri?.let(::station) == station(c) } } ?: -1
        if (same >= 0 && playlistSig != null && player.mediaItemCount > 0) {
            fromPage {
                val cur = player.currentMediaItemIndex
                if (cur + 1 < player.mediaItemCount) player.removeMediaItems(cur + 1, player.mediaItemCount)
                if (cur > 0) player.removeMediaItems(0, cur)
                player.addMediaItems(0, items.subList(0, same))
                player.addMediaItems(items.subList(same + 1, items.size))
                Radio.index = same
            }
            playlistSig = json
            Radio.log("LISTĂ ${items.size} posturi (postul curent păstrat)")
            return
        }
        fromPage {
            val keep = Radio.index.takeIf { it in items.indices } ?: 0
            player.setMediaItems(items, keep, C.TIME_UNSET)
            if (wasPlaying && playlistSig != null) player.prepare()
        }
        playlistSig = json
        Radio.log("LISTĂ ${items.size} posturi")
    }

    /** pornește proaspăt postul i (live: niciodată din ce a rămas în buffer) */
    fun select(i: Int) = fromPage {
        if (i !in 0 until player.mediaItemCount) return@fromPage
        reconnector.reset()
        Radio.held = false
        // pe SDR conexiunea rămâne deschisă: doar acord nou (UberTuner / KiwiTuner), fără stop/reconectare
        if (!(isSdr(i) && i != player.currentMediaItemIndex)) player.stop()
        player.seekToDefaultPosition(i)
        Radio.index = i
        player.playWhenReady = true
        player.prepare()
        Radio.log("CONNECT ${player.currentMediaItem?.mediaMetadata?.title}")
    }

    // ---------------- SCAN (în serviciu: merge și cu ecranul blocat) ----------------
    private var dwell = 0L
    private val scanStep = object : Runnable {
        override fun run() {
            if (dwell <= 0 || !player.playWhenReady || player.mediaItemCount < 2) { dwell = 0; return }
            fromPage {
                reconnector.reset()
                player.seekToNextMediaItem(); player.prepare()
                Radio.index = player.currentMediaItemIndex
            }
            Radio.log("SCAN → ${player.currentMediaItem?.mediaMetadata?.title}")
            Radio.emit(org.json.JSONObject().put("type", "tune").put("index", player.currentMediaItemIndex))
            h.postDelayed(this, dwell)
        }
    }
    fun scan(on: Boolean, dwellMs: Long) {
        h.removeCallbacks(scanStep)
        dwell = if (on) dwellMs else 0
        if (on) h.postDelayed(scanStep, dwellMs)
    }
    private fun stopScan() { if (dwell > 0) { dwell = 0; h.removeCallbacks(scanStep); Radio.emit(org.json.JSONObject().put("type", "scan").put("on", false)) } }

    fun pause() = fromPage { player.playWhenReady = false; player.stop(); Radio.held = true }

    fun stopPlayback() = fromPage { player.playWhenReady = false; player.stop(); Radio.held = false }

    fun powerOff() = fromPage {
        player.playWhenReady = false; player.stop(); player.clearMediaItems()
        playlistSig = null; Radio.held = false; Radio.index = -1; Radio.url = null
    }

    // ---------------- volum + squelch ----------------
    // Pe SDR squelch-ul se face aici, după nivelul real al receptorului, ca să meargă și cu ecranul blocat
    // (pagina e atunci oprită). Pragul vine în unitățile S-metrului din pagină (0..1); -1 = deschis (MON).
    private var baseVol = 1f
    private var sql = -1.0
    private var openUntil = 0L
    private val gate = object : Runnable {
        override fun run() { applyGate(); h.postDelayed(this, 100) }
    }

    fun setLevels(v: Float, squelch: Double) { baseVol = v.coerceIn(0f, 1f); sql = squelch; applyGate() }

    private fun applyGate() {
        val uri = player.currentMediaItem?.localConfiguration?.uri
        // squelch doar pe canalele HF de aviație (USB); radiodifuziunea AM de pe SW nu are squelch, ca la radio
        val hf = uri?.scheme == "kiwi" && uri.getQueryParameter("m")?.lowercase().let { it == "usb" || it == "lsb" }
        var open = true
        if (hf && sql >= 0) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (ro.lrop.radio.kiwi.KiwiDecoder.meter(Radio.dbm) > sql * 0.9) openUntil = now + 400
            open = now < openUntil
        }
        val v = if (open) baseVol else 0f
        if (player.volume != v) player.volume = v
    }

    // ---------------- ce se întâmplă cu playerul ----------------

    private fun station(u: Uri) = u.toString().replace(Regex("&rx=[^&]*"), "")

    private fun isSdr(i: Int) = i in 0 until player.mediaItemCount &&
        player.getMediaItemAt(i).localConfiguration?.uri?.scheme.let { it == "kiwi" || it == "uber" }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (quiet > 0) return
            // pauză / play din notificare, Bluetooth, alt player, căști scoase
            Radio.held = !playWhenReady
            if (!playWhenReady) stopScan()
            Radio.log(if (playWhenReady) "PLAY (din afară)" else "PAUZĂ (din afară, motiv $reason)")
            Radio.emit(org.json.JSONObject().put("type", "held").put("on", !playWhenReady))
            if (!playWhenReady) h.post { if (!player.playWhenReady) player.stop() }   // live: nu ținem conexiunea deschisă
            else { reconnector.reset(); if (player.playbackState == Player.STATE_IDLE) player.prepare() }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            Radio.url = mediaItem?.localConfiguration?.uri?.toString()
            val i = player.currentMediaItemIndex
            if (i == Radio.index) return
            // fluxul s-a terminat și ExoPlayer a trecut singur pe următorul din listă: pe radio nu se întâmplă așa,
            // deci rămânem pe postul ales și îl reconectăm (pe SCAN trecerile vin din seek, nu de aici)
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && dwell == 0L && Radio.index in 0 until player.mediaItemCount) {
                val back = Radio.index
                Radio.log("FLUX TERMINAT → reconectez ${player.getMediaItemAt(back).mediaMetadata.title}")
                h.post { reconnector.reset(); player.seekToDefaultPosition(back); player.prepare() }
                return
            }
            Radio.index = i
            reconnector.reset()
            if (quiet > 0) return
            stopScan()                                   // ◀ ▶ din notificare oprește scanarea, ca pe radio
            Radio.log("CANAL ${mediaItem?.mediaMetadata?.title} (din notificare)")
            Radio.emit(org.json.JSONObject().put("type", "tune").put("index", i))
        }

        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    private fun refresh() {
        val s = when {
            player.mediaItemCount == 0 -> "OFF"
            !player.playWhenReady -> if (Radio.held) "PAUSED" else "OFF"
            reconnector.inError -> "NO LINK"
            player.playbackState == Player.STATE_READY && player.isPlaying -> "LIVE"
            player.playbackState == Player.STATE_READY -> "MUTED"          // apel în curs
            reconnector.wasLive -> "BUFFER"
            else -> "CONNECT"
        }
        if (s != Radio.state) Radio.log(s)
        Radio.update(s)
    }

    companion object {
        @Volatile var instance: RadioService? = null
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android) LROP-Radio"
    }
}
