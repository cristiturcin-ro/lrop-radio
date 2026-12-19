package ro.lrop.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Pe ce rețea suntem: Wi-Fi / nelimitat (pornire rapidă, măsurători periodice) sau date mobile
 * (în mașină: mai mult sunet în rezervă, fără trafic în plus).
 */
object Net {
    private var cm: ConnectivityManager? = null
    /** în teste: forțează „date mobile” */
    @Volatile var forceMetered: Boolean? = null

    fun init(ctx: Context) { cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) }

    fun metered(): Boolean {
        forceMetered?.let { return it }
        val c = cm ?: return false
        val caps = runCatching { c.getNetworkCapabilities(c.activeNetwork) }.getOrNull() ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
