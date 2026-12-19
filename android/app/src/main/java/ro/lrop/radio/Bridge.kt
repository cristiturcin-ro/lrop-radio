package ro.lrop.radio

import android.webkit.JavascriptInterface

/** window.LropNative în pagină. Existența lui spune paginii că rulează în aplicație. */
class Bridge(private val act: MainActivity) {
    @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME
    @JavascriptInterface fun keepScreenOn(on: Boolean) = act.keepScreenOn(on)
    @JavascriptInterface fun openExternal(url: String) = act.openExternal(url)
}
