package de.wetterhimmel.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.view.Surface
import kotlin.math.abs
import kotlin.math.atan2
import android.net.Uri
import android.os.Build
import android.util.Base64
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
        "https://www.umweltbundesamt.de/api/air_data/",
        "https://api.brightsky.dev/"
    )
    // Kartenkacheln für das Regenradar (OpenStreetMap verlangt eine eigene Kennung der App)
    private val imagePrefixes = listOf("https://tile.openstreetmap.org/")
    private var pendingLocate: String? = null

    @JavascriptInterface
    fun fetchAsync(url: String, callbackId: String) {
        Thread {
            val body = if (allowedPrefixes.any { url.startsWith(it) }) fetch(url) else ""
            deliver(callbackId, body)
        }.start()
    }

    /** Lädt ein Bild und gibt es als data:-Adresse zurück (leer bei Fehler). */
    @JavascriptInterface
    fun fetchImageAsync(url: String, callbackId: String) {
        Thread {
            var out = ""
            if (imagePrefixes.any { url.startsWith(it) }) {
                try {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.setRequestProperty("User-Agent", "WetterHimmel/1.0 (Android; github.com/menne1977/Wetter-app)")
                    try {
                        if (conn.responseCode == 200) {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            val type = conn.contentType ?: "image/png"
                            out = "data:" + type.substringBefore(';') + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: Exception) {
                    out = ""
                }
            }
            deliver(callbackId, out)
        }.start()
    }

    /** Öffnet geo:- oder https-Adressen in einer anderen App (Karten, Browser). */
    // ---- Kompass: Drehvektor-Sensor, Ausgabe in Grad zu geografisch Nord ----
    private var compassWanted = false
    private var compassRunning = false
    private var declination = 0f
    private var lastSent = -1000f
    private val rot = FloatArray(9)

    private val compassListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(rot, e.values)
            // Richtung als (Ost, Nord): liegt das Handy flach, zeigt die Oberkante des Bildschirms,
            // steht es aufrecht, zeigt die Rückseite (Kamerarichtung).
            val east: Float
            val north: Float
            if (abs(rot[8]) > 0.75f) {
                when (activity.windowManager.defaultDisplay.rotation) {
                    Surface.ROTATION_90 -> { east = -rot[0]; north = -rot[3] }
                    Surface.ROTATION_180 -> { east = -rot[1]; north = -rot[4] }
                    Surface.ROTATION_270 -> { east = rot[0]; north = rot[3] }
                    else -> { east = rot[1]; north = rot[4] }
                }
            } else {
                east = -rot[2]; north = -rot[5]
            }
            var deg = Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat() + declination
            deg = (deg % 360f + 360f) % 360f
            val diff = abs(((deg - lastSent + 540f) % 360f) - 180f)
            if (diff < 0.3f) return
            lastSent = deg
            val js = "window.__heading && window.__heading(" + deg + "," + e.accuracy + ")"
            web.post { web.evaluateJavascript(js, null) }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    @JavascriptInterface
    fun startCompass(): Boolean {
        compassWanted = true
        return registerCompass()
    }

    @JavascriptInterface
    fun stopCompass() {
        compassWanted = false
        unregisterCompass()
    }

    /** Aus MainActivity: Sensor beim Verlassen der App aus, beim Zurückkehren wieder an. */
    fun pauseCompass() = unregisterCompass()
    fun resumeCompass() { if (compassWanted) registerCompass() }

    private fun registerCompass(): Boolean {
        if (compassRunning) return true
        val sm = activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return false
        SavedLocation.load(activity)?.let {
            declination = GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination
        }
        lastSent = -1000f
        compassRunning = sm.registerListener(compassListener, sensor, SensorManager.SENSOR_DELAY_UI)
        return compassRunning
    }

    private fun unregisterCompass() {
        if (!compassRunning) return
        (activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(compassListener)
        compassRunning = false
    }

    @JavascriptInterface
    fun openExternal(url: String) {
        if (!(url.startsWith("geo:") || url.startsWith("https://"))) return
        activity.runOnUiThread {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { }
        }
    }

    @JavascriptInterface
    fun share(text: String) {
        activity.runOnUiThread {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            try { activity.startActivity(Intent.createChooser(send, "Standort teilen")) } catch (e: Exception) { }
        }
    }

    @JavascriptInterface
    fun copy(text: String) {
        activity.runOnUiThread {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Koordinaten", text))
        }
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
                    if (loc.hasAccuracy()) json.put("acc", loc.accuracy.toDouble())
                    if (loc.hasSpeed()) json.put("speed", loc.speed.toDouble())
                    if (loc.hasBearing()) json.put("bearing", loc.bearing.toDouble())
                    json.put("time", loc.time)
                    json.put("provider", loc.provider ?: "")
                    if (loc.hasAltitude()) {
                        json.put("alt", loc.altitude)   // GPS-Höhe über dem WGS84-Ellipsoid
                        if (loc.hasVerticalAccuracy()) json.put("vacc", loc.verticalAccuracyMeters.toDouble())
                        mslAltitude(loc)?.let { json.put("msl", it) }
                    }
                    deliver(id, json.toString())
                }.start()
            }
        }
    }

    /** Höhe über dem Meeresspiegel (Geoid) aus der GPS-Höhe, ab Android 14 mit dem Geoid-Modell des Systems. */
    private fun mslAltitude(loc: Location): Double? {
        if (Build.VERSION.SDK_INT < 34) return null
        return try {
            if (!loc.hasMslAltitude()) {
                android.location.altitude.AltitudeConverter().addMslAltitudeToLocation(activity, loc)
            }
            if (loc.hasMslAltitude()) loc.mslAltitudeMeters else null
        } catch (e: Exception) {
            null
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
