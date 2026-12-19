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
 * Încearcă pe rând receptoarele din KiwiDirectory până răspunde unul.
 */
@UnstableApi
class KiwiDataSource : BaseDataSource(/* isNetwork = */ true) {
    private var uri: Uri? = null
    private var session: KiwiSession? = null
    private var header: ByteArray = ByteArray(0)
    private var hPos = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val f = dataSpec.uri.getQueryParameter("f")?.toDoubleOrNull() ?: throw IOException("kiwi: fără frecvență")
        val mode = (dataSpec.uri.getQueryParameter("m") ?: "am").lowercase()
        val cands = KiwiDirectory.candidates(f)
        if (cands.isEmpty()) throw IOException("NO RX")
        var last: IOException? = null
        for (rx in cands) {
            val s = KiwiSession(rx, f, mode, KiwiDirectory.http)
            try {
                Radio.log("KIWI → ${rx.name} (${rx.users}/${rx.max}, ${rx.distKm.toInt()} km)")
                val rate = s.open()
                session = s
                KiwiDirectory.markGood(rx)
                Radio.rx = rx.name
                header = wav(rate)
                hPos = 0
                transferStarted(dataSpec)
                return C.LENGTH_UNSET.toLong()
            } catch (e: KiwiSession.Busy) {
                KiwiDirectory.markBusy(rx); last = e
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("NO RX")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (hPos < header.size) {
            val n = minOf(length, header.size - hPos)
            System.arraycopy(header, hPos, buffer, offset, n); hPos += n
            bytesTransferred(n); return n
        }
        val n = session?.read(buffer, offset, length) ?: -1
        if (n < 0) return C.RESULT_END_OF_INPUT
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        session?.let { it.close(); session = null; transferEnded() }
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
