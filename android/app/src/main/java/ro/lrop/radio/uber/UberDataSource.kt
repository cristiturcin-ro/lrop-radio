package ro.lrop.radio.uber

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import ro.lrop.radio.Radio
import java.io.IOException
import java.io.InterruptedIOException

/** uber://sdr?f=5980&m=am&z=EU (z = zona, deci receptorul) → sunetul receptorului UberSDR, ca flux Ogg/Opus pentru ExoPlayer. */
@UnstableApi
class UberDataSource : BaseDataSource(/* isNetwork = */ true) {
    private var uri: Uri? = null
    private var session: UberSession? = null
    private var gen = 0
    private var ogg = OggOpus()
    private var cur = ByteArray(0)
    private var pos = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val f = dataSpec.uri.getQueryParameter("f")?.toDoubleOrNull() ?: throw IOException("fără frecvență")
        val (s, g) = quietly { UberTuner.acquire(f, dataSpec.uri.getQueryParameter("m")?.lowercase() ?: "am", dataSpec.uri.getQueryParameter("z") ?: UberDirectory.HOME) }
        session = s; gen = g
        ogg = OggOpus(); cur = ogg.header(s.channels); pos = 0
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (pos >= cur.size) {
            val s = session ?: return C.RESULT_END_OF_INPUT
            cur = ogg.packet(quietly { s.next(gen) } ?: return C.RESULT_END_OF_INPUT); pos = 0
        }
        val n = minOf(length, cur.size - pos)
        System.arraycopy(cur, pos, buffer, offset, n); pos += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        session?.let { session = null; UberTuner.release(it); transferEnded() }
        Radio.dbm = null; Radio.snr = null
        uri = null
    }

    /** ExoPlayer oprește încărcarea întrerupând firul */
    private inline fun <T> quietly(block: () -> T): T = try { block() } catch (e: InterruptedException) { throw InterruptedIOException() }
}
