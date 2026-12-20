package ro.lrop.radio.kiwi

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import ro.lrop.radio.Radio
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * kiwi://sdr?f=5505&m=usb → sunetul unui receptor KiwiSDR, ca flux WAV pentru ExoPlayer
 * (așa notificarea, focusul audio și Bluetooth-ul merg la fel ca pentru LiveATC).
 * Conexiunea o ține KiwiTuner: între posturi rămâne deschisă și primește doar acordul nou.
 */
@UnstableApi
class KiwiDataSource : BaseDataSource(/* isNetwork = */ true) {
    private var uri: Uri? = null
    private var session: KiwiSession? = null
    private var header: ByteArray = ByteArray(0)
    private var hPos = 0
    private var gen = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val f = dataSpec.uri.getQueryParameter("f")?.toDoubleOrNull() ?: throw IOException("kiwi: fără frecvență")
        val mode = (dataSpec.uri.getQueryParameter("m") ?: "am").lowercase()
        // &at=lat,lon: postul se ascultă lângă locul lui (receptor din țara postului); &z=EU: receptorul fixat al Europei
        val zone = dataSpec.uri.getQueryParameter("at")?.let { "@$it" } ?: dataSpec.uri.getQueryParameter("z") ?: "EU"
        val (s, g) = KiwiTuner.acquire(f, mode, zone)   // același receptor: doar acord nou, fără reconectare
        session = s; gen = g
        header = wav(Math.round(s.sampleRate).toInt())
        hPos = 0
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (hPos < header.size) {
            val n = minOf(length, header.size - hPos)
            System.arraycopy(header, hPos, buffer, offset, n); hPos += n
            bytesTransferred(n); return n
        }
        val s = session ?: return C.RESULT_END_OF_INPUT
        val n = s.read(buffer, offset, length, gen)
        if (n < 0) {
            if (s.gen != gen) return C.RESULT_END_OF_INPUT       // alt post a preluat conexiunea: sursa asta s-a terminat
            // receptorul a căzut: eroare, nu „sfârșit” – altfel ExoPlayer trece singur pe postul următor din listă;
            // la eroare, Reconnector reia același post (KiwiTuner alege din nou receptorul)
            throw IOException("kiwi ${s.rx.name}: ${s.why}")
        }
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        session?.let { session = null; KiwiTuner.release(it); transferEnded() }
        Radio.dbm = null
        uri = null
    }

    companion object {
        /** antet WAV mono 16 bit cu lungime „foarte mare” (fluxul nu se termină) */
        fun wav(rate: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            val data = 0x7FFF0000
            put("RIFF".toByteArray()); putInt(data + 36); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data)
        }.array()
    }
}
