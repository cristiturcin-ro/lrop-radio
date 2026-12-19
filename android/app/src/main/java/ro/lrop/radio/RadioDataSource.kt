package ro.lrop.radio

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import ro.lrop.radio.kiwi.KiwiDataSource

/** Alege sursa după adresă: http(s) → stream obișnuit (LiveATC, Icecast); kiwi:// → receptor KiwiSDR. */
@UnstableApi
class RadioDataSource(private val http: DataSource) : DataSource {
    private var cur: DataSource? = null
    private val listeners = ArrayList<TransferListener>()

    override fun addTransferListener(l: TransferListener) { listeners += l; http.addTransferListener(l) }

    override fun open(dataSpec: DataSpec): Long {
        val s = if (dataSpec.uri.scheme == "kiwi") KiwiDataSource().also { k -> listeners.forEach(k::addTransferListener) } else http
        cur = s
        return s.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = cur!!.read(buffer, offset, length)
    override fun getUri(): Uri? = cur?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = cur?.responseHeaders ?: emptyMap()
    override fun close() { cur?.close(); cur = null }

    class Factory(private val ctx: Context, private val http: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = RadioDataSource(http.createDataSource())
    }
}
