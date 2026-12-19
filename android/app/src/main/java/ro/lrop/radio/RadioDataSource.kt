package ro.lrop.radio

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource

/** Alege sursa după adresă: http(s) → stream obișnuit (LiveATC, Icecast); kiwi:// → receptor KiwiSDR (etapa 3). */
@UnstableApi
object RadioDataSource {
    class Factory(private val ctx: Context, private val http: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = http.createDataSource()
    }
}
