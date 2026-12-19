package ro.lrop.radio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fâșâitul radioului (ca initNoise din mobile.html): zgomot alb printr-un filtru trece-bandă de 1600 Hz.
 * Cântă doar cât timp aplicația e pe ecran și volumul cerut de pagină e > 0. Nu cere focus audio.
 */
class NoisePlayer {
    @Volatile private var gain = 0f
    @Volatile private var visible = true
    private var thread: Thread? = null

    fun setGain(g: Float) { gain = g.coerceIn(0f, 1f); sync() }
    fun setVisible(v: Boolean) { visible = v; sync() }

    @Synchronized private fun sync() {
        val want = visible && gain > 0.0005f
        if (want && thread == null) thread = Thread(::loop, "noise").also { it.start() }
    }

    private fun loop() {
        val rate = 22050
        val n = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(n)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        // biquad trece-bandă (RBJ), f0 = 1600 Hz, Q = 0.6
        val w = 2 * PI * 1600 / rate; val alpha = sin(w) / (2 * 0.6)
        val a0 = 1 + alpha
        val b0 = (alpha / a0).toFloat(); val b2 = (-alpha / a0).toFloat()
        val a1 = (-2 * cos(w) / a0).toFloat(); val a2 = ((1 - alpha) / a0).toFloat()
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
        var g = 0f
        val buf = FloatArray(1024)
        val rnd = java.util.Random()
        track.play()
        try {
            while (true) {
                val target = if (visible) gain else 0f
                if (target <= 0.0005f && g <= 0.0005f) break
                for (i in buf.indices) {
                    g += (target - g) * 0.002f                     // fără pocnituri la schimbarea volumului
                    val x = rnd.nextFloat() * 2 - 1
                    val y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2
                    x2 = x1; x1 = x; y2 = y1; y1 = y
                    buf[i] = y * g
                }
                track.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            runCatching { track.stop() }; track.release()
            synchronized(this) { thread = null }
            sync()          // s-a cerut din nou între timp
        }
    }
}
