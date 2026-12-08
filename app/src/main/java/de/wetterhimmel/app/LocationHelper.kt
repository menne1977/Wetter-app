package de.wetterhimmel.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.Locale

/** Standort über Android (GPS oder Netz), ohne Google-Dienste. */
object LocationHelper {

    fun hasPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Letzter bekannter Standort aller aktiven Quellen, der neueste gewinnt. Darf im Hintergrund laufen. */
    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Location? {
        if (!hasPermission(ctx)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return lm.getProviders(true)
            .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: Exception) { null } }
            .maxByOrNull { it.time }
    }

    /** Aktueller Standort. Muss auf dem Hauptthread aufgerufen werden; Antwort spätestens nach 20 Sekunden. */
    @SuppressLint("MissingPermission")
    fun current(ctx: Context, cb: (Location?) -> Unit) {
        if (!hasPermission(ctx)) { cb(null); return }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val last = lastKnown(ctx)
        if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000L) { cb(last); return }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { p -> try { lm.isProviderEnabled(p) } catch (e: Exception) { false } }
        if (providers.isEmpty()) { cb(last); return }

        val shot = OneShot(lm, cb)
        providers.forEach { p ->
            try { lm.requestLocationUpdates(p, 0L, 0f, shot, Looper.getMainLooper()) } catch (e: Exception) { }
        }
        Handler(Looper.getMainLooper()).postDelayed({ shot.finish(lastKnown(ctx) ?: last) }, 20_000L)
    }

    /** Ortsname auf Deutsch, z. B. "Bochum". Netzwerkzugriff: nicht auf dem Hauptthread aufrufen. */
    @Suppress("DEPRECATION")
    fun placeName(ctx: Context, lat: Double, lon: Double): String? = try {
        if (!Geocoder.isPresent()) null
        else Geocoder(ctx, Locale.GERMAN).getFromLocation(lat, lon, 1)
            ?.firstOrNull()
            ?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    } catch (e: Exception) {
        null
    }

    /** Liefert genau einen Standort und meldet sich danach ab. Alle Methoden überschrieben,
     *  damit ältere Android-Versionen (vor 11) nicht abstürzen. */
    private class OneShot(
        private val lm: LocationManager,
        private val cb: (Location?) -> Unit
    ) : LocationListener {
        private var done = false

        fun finish(loc: Location?) {
            if (done) return
            done = true
            try { lm.removeUpdates(this) } catch (e: Exception) { }
            cb(loc)
        }

        override fun onLocationChanged(location: Location) = finish(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Nur für alte Android-Versionen nötig")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }
}

/** Gemeinsamer Ort für App und Widget. */
object SavedLocation {
    private const val PREFS = "location"

    data class Loc(val lat: Double, val lon: Double, val name: String, val gps: Boolean)

    fun save(ctx: Context, loc: Loc) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("lat", loc.lat.toString())
            .putString("lon", loc.lon.toString())
            .putString("name", loc.name)
            .putBoolean("gps", loc.gps)
            .apply()
    }

    fun load(ctx: Context): Loc? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lat = p.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = p.getString("lon", null)?.toDoubleOrNull() ?: return null
        return Loc(lat, lon, p.getString("name", null) ?: "Mein Standort", p.getBoolean("gps", false))
    }
}
