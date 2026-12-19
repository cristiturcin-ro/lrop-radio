package ro.lrop.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Non-stop (portat din keepalive.js): repornește stream-ul dacă
 *  - dă eroare sau serverul închide conexiunea (ENDED),
 *  - stă în buffer > 12 s după ce a mers (sau nu pornește deloc în 30 s),
 *  - sunetul nu mai avansează 20 s,
 *  - revine rețeaua după o cădere.
 * Reîncercările se fac la 3, 6, 12… până la 30 s; după 30 s de mers stabil revin la 3 s.
 */
class Reconnector(ctx: Context, private val p: ExoPlayer) : Player.Listener {
    private val h = Handler(Looper.getMainLooper())
    private var backoff = 3000L
    private var pending: Runnable? = null
    private var bufferingSince = 0L
    private var liveSince = 0L           // 0 = postul curent n-a mers încă
    private var lastPos = -1L
    private var sameFor = 0L
    var inError = false
        private set
    val wasLive get() = liveSince != 0L

    private val now get() = SystemClock.elapsedRealtime()
    private val active get() = p.playWhenReady && p.mediaItemCount > 0

    private val watchdog = object : Runnable {
        override fun run() {
            h.postDelayed(this, 2000)
            if (!active) { bufferingSince = now; lastPos = -1; sameFor = 0; return }
            if (liveSince != 0L && now - liveSince > 30000) backoff = 3000
            when (p.playbackState) {
                Player.STATE_BUFFERING ->
                    if (now - bufferingSince > (if (liveSince != 0L) 12000 else 30000)) { bufferingSince = now; restart("stuck", 0) }
                Player.STATE_READY -> if (p.isPlaying) {
                    val pos = p.currentPosition
                    if (pos == lastPos) { sameFor += 2000; if (sameFor >= 20000) { sameFor = 0; restart("frozen", 0) } } else sameFor = 0
                    lastPos = pos
                }
            }
        }
    }

    init {
        h.postDelayed(watchdog, 2000)
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    h.post {
                        Radio.log("REȚEA DISPONIBILĂ")
                        if (active && (inError || p.playbackState != Player.STATE_READY)) { backoff = 3000; restart("online", 500) }
                    }
                }
                override fun onLost(network: Network) { Radio.log("REȚEA PIERDUTĂ") }
            })
        }
    }

    /** post nou ales: de la capăt, cu reîncercări rapide */
    fun reset() {
        cancel(); backoff = 3000; liveSince = 0; bufferingSince = now; lastPos = -1; sameFor = 0; inError = false
    }

    private fun cancel() { pending?.let(h::removeCallbacks); pending = null }

    private fun restart(why: String, delay: Long) {
        if (pending != null) return
        val r = Runnable {
            pending = null
            if (!active) return@Runnable
            Radio.log("RECONNECT $why")
            bufferingSince = now; lastPos = -1; sameFor = 0
            p.stop(); p.prepare()
        }
        pending = r
        h.postDelayed(r, delay)
    }

    private fun schedule(why: String) { restart(why, backoff); backoff = (backoff * 2).coerceAtMost(30000) }

    override fun onPlayerError(error: PlaybackException) {
        inError = true
        Radio.log("ERROR ${error.errorCodeName}")
        schedule("error")
    }

    override fun onPlaybackStateChanged(state: Int) {
        when (state) {
            Player.STATE_BUFFERING -> bufferingSince = now
            Player.STATE_READY -> { inError = false; if (liveSince == 0L) liveSince = now }
            Player.STATE_ENDED -> { Radio.log("ENDED"); schedule("ended") }
        }
    }

    fun release() { cancel(); h.removeCallbacks(watchdog) }
}
