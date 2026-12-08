package de.wetterhimmel.app

import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Lädt Daten im Hintergrund über Android statt über die Webseite.
 * Grund: Der DWD-Server schickt keine CORS-Freigabe, deshalb blockiert die WebView
 * den direkten Abruf aus dem JavaScript. Hier sind nur bekannte Adressen erlaubt.
 */
class NativeNet(private val web: WebView) {

    private val allowedPrefixes = listOf(
        "https://opendata.dwd.de/"
    )

    @JavascriptInterface
    fun fetchAsync(url: String, callbackId: String) {
        Thread {
            val body = if (allowedPrefixes.any { url.startsWith(it) }) fetch(url) else ""
            val js = "window.__nativeDone && window.__nativeDone(" +
                JSONObject.quote(callbackId) + "," + JSONObject.quote(body) + ")"
            web.post { web.evaluateJavascript(js, null) }
        }.start()
    }

    private fun fetch(url: String): String {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WetterHimmel/1.0")
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != 200) {
                conn.disconnect()
                ""
            } else {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } catch (e: Exception) {
            ""
        }
    }
}
