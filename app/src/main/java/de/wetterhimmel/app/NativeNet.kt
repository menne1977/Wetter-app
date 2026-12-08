package de.wetterhimmel.app

import android.Manifest
import android.app.Activity
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Brücke zwischen Webseite und Android:
 * - fetchAsync: lädt Daten von DWD und Umweltbundesamt (beide Server erlauben keinen Abruf direkt aus der Webseite)
 * - locate: Standort per GPS, mit Ortsname und Höhe
 * - saveLocation: merkt den gewählten Ort, damit das Widget denselben Ort zeigt
 */
class NativeNet(private val activity: Activity, private val web: WebView) {

    private val allowedPrefixes = listOf(
        "https://opendata.dwd.de/",
        "https://luftdaten.umweltbundesamt.de/",
        "https://www.umweltbundesamt.de/api/air_data/"
    )
    private var pendingLocate: String? = null

    @JavascriptInterface
    fun fetchAsync(url: String, callbackId: String) {
        Thread {
            val body = if (allowedPrefixes.any { url.startsWith(it) }) fetch(url) else ""
            deliver(callbackId, body)
        }.start()
    }

    @JavascriptInterface
    fun locate(callbackId: String) {
        activity.runOnUiThread {
            if (LocationHelper.hasPermission(activity)) {
                startLocate(callbackId)
            } else {
                pendingLocate = callbackId
                activity.requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    REQ_LOCATION
                )
            }
        }
    }

    @JavascriptInterface
    fun saveLocation(lat: Double, lon: Double, name: String, src: String) {
        SavedLocation.save(activity, SavedLocation.Loc(lat, lon, name, src == "GPS"))
        WeatherWidget.updateAll(activity)
    }

    /** Wird von MainActivity nach der Standort-Abfrage aufgerufen. */
    fun onPermissionResult(granted: Boolean) {
        val id = pendingLocate ?: return
        pendingLocate = null
        if (granted) startLocate(id) else deliver(id, "")
    }

    private fun startLocate(id: String) {
        LocationHelper.current(activity) { loc ->
            if (loc == null) {
                deliver(id, "")
            } else {
                Thread {
                    val name = LocationHelper.placeName(activity, loc.latitude, loc.longitude) ?: "Mein Standort"
                    val json = JSONObject()
                        .put("lat", loc.latitude)
                        .put("lon", loc.longitude)
                        .put("name", name)
                    if (loc.hasAltitude()) json.put("alt", loc.altitude)
                    deliver(id, json.toString())
                }.start()
            }
        }
    }

    private fun deliver(callbackId: String, body: String) {
        val js = "window.__nativeDone && window.__nativeDone(" +
            JSONObject.quote(callbackId) + "," + JSONObject.quote(body) + ")"
        web.post { web.evaluateJavascript(js, null) }
    }

    private fun fetch(url: String): String {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WetterHimmel/1.0")
            conn.setRequestProperty("Accept", "application/json")
            try {
                if (conn.responseCode != 200) ""
                else conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            ""
        }
    }

    companion object {
        const val REQ_LOCATION = 41
    }
}
