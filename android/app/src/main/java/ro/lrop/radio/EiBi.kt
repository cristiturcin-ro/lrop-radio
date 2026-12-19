package ro.lrop.radio

import android.content.Context
import okhttp3.Request
import org.json.JSONObject
import ro.lrop.radio.kiwi.KiwiDirectory
import java.io.File
import java.nio.charset.Charset

/**
 * Programul EiBi (eibispace.de): descărcat o dată pe săptămână, ținut în fișier.
 * Pagina îl citește cu LropNative.eibi(); dacă e gol, folosește copia pusă în APK la build (eibi.csv).
 */
object EiBi {
    private val CP1252: Charset = Charset.forName("windows-1252")
    private const val MAX_AGE = 7 * 24 * 3600_000L
    private fun file(ctx: Context) = File(ctx.filesDir, "eibi.csv")

    fun text(ctx: Context): String = runCatching { file(ctx).takeIf { it.exists() }?.readText(CP1252) }.getOrNull() ?: ""

    /** season = „b26” etc.; dacă lipsește, încearcă și celălalt sezon al anului */
    fun refresh(ctx: Context, season: String) {
        val f = file(ctx)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE && f.length() > 50_000) return
        Thread {
            val other = (if (season.startsWith("a")) "b" else "a") + season.drop(1)
            for (s in listOf(season, other)) {
                val url = "http://www.eibispace.de/dx/sked-$s.csv"
                val bytes = runCatching {
                    KiwiDirectory.http.newCall(Request.Builder().url(url).header("User-Agent", "LROP-Radio").build()).execute()
                        .use { if (it.isSuccessful) it.body?.bytes() else null }
                }.getOrNull() ?: continue
                if (bytes.size < 50_000 || String(bytes, 0, 200, CP1252).count { it == ';' } < 5) continue
                runCatching { f.writeBytes(bytes) }
                Radio.log("EiBi $s descărcat (${bytes.size / 1024} KB)")
                Radio.emit(JSONObject().put("type", "eibi"))
                return@Thread
            }
            Radio.log("EiBi: descărcarea n-a mers, rămâne programul vechi")
        }.start()
    }
}
