package de.wetterhimmel.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Startbildschirm-Widget in mehreren Größen (1x1, 2x1, 2x2, 4x2, 4x4).
 * Ort: der in der App gewählte Ort. Ist dort "Mein Standort" (GPS) gewählt,
 * nimmt das Widget bei jeder Aktualisierung den letzten bekannten Standort des Handys.
 * Antippen öffnet die App. Daten: Open-Meteo, Aktualisierung alle 30 Minuten.
 */
class WeatherWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        refresh(context, manager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        refresh(context, manager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val editor = context.getSharedPreferences(WidgetSettings.PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { id ->
            editor.remove("bg_$id").remove("hourly_$id").remove("days_$id").remove("rain_$id")
        }
        editor.apply()
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Thread {
            try {
                val loc = resolveLocation(context)
                val json: JSONObject? = if (loc == null) null else try { fetchForecast(loc) } catch (e: Exception) { null }
                ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, manager, id, loc, json)) }
            } catch (e: Exception) {
                // Nie abstürzen: lieber leeres Widget, das beim Antippen die App öffnet
                ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, manager, id, null, null)) }
            } finally {
                pending.finish()
            }
        }.start()
    }

    /** Gespeicherter Ort aus der App; bei GPS-Modus oder ohne gespeicherten Ort der aktuelle Handy-Standort. */
    private fun resolveLocation(context: Context): SavedLocation.Loc? {
        val saved = SavedLocation.load(context)
        if (saved != null && !saved.gps) return saved

        val last = LocationHelper.lastKnown(context) ?: return saved
        val dist = FloatArray(1)
        if (saved != null) Location.distanceBetween(saved.lat, saved.lon, last.latitude, last.longitude, dist)
        val name = if (saved != null && dist[0] < 2000f) saved.name
                   else LocationHelper.placeName(context, last.latitude, last.longitude) ?: "Mein Standort"
        val fresh = SavedLocation.Loc(last.latitude, last.longitude, name, true)
        SavedLocation.save(context, fresh)
        return fresh
    }

    private fun fetchForecast(loc: SavedLocation.Loc): JSONObject {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=${loc.lat}&longitude=${loc.lon}" +
            "&current=temperature_2m,weather_code" +
            "&hourly=temperature_2m,weather_code,precipitation_probability" +
            "&daily=temperature_2m_max,temperature_2m_min,weather_code" +
            "&timezone=auto&forecast_days=3"
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun codeText(code: Int): String = when (code) {
        0 -> "Klar"
        1, 2, 3 -> "Bewölkt"
        45, 48 -> "Nebel"
        in 51..67, in 80..82 -> "Regen"
        in 71..77, 85, 86 -> "Schnee"
        in 95..99 -> "Gewitter"
        else -> "Wetter"
    }

    private fun iconFor(code: Int): Int = when (code) {
        0, 1 -> R.drawable.ic_wx_sun
        -1, 2, 3, 45, 48 -> R.drawable.ic_wx_cloud
        in 71..77, 85, 86 -> R.drawable.ic_wx_snow
        else -> R.drawable.ic_wx_rain
    }

    /** Layout nach Größe in dp (Breite und Höhe im Hochformat). */
    private fun layoutFor(wDp: Int, hDp: Int): Int = when {
        wDp >= 250 && hDp >= 280 -> R.layout.widget_full
        wDp >= 250 -> R.layout.widget_hourly
        wDp >= 110 && hDp >= 130 -> R.layout.widget_square
        wDp >= 110 -> R.layout.widget_wide
        else -> R.layout.widget_small
    }

    private fun buildViews(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        loc: SavedLocation.Loc?,
        json: JSONObject?
    ): RemoteViews {
        val opts = manager.getAppWidgetOptions(id)
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110)
        val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
        val layout = layoutFor(wDp, hDp)
        val views = RemoteViews(context.packageName, layout)
        val ws = WidgetSettings(context, id)

        val ink = if (ws.isLightBg()) 0xFF0B3A4A.toInt() else 0xFFFFFFFF.toInt()
        val soft = if (ws.isLightBg()) 0xCC0B3A4A.toInt() else 0xD9FFFFFF.toInt()
        views.setInt(R.id.w_root, "setBackgroundColor", ws.bgColor())

        // Antippen öffnet die App (ganze Fläche, Symbol und Temperatur)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.w_root, pi)
        views.setOnClickPendingIntent(R.id.w_icon, pi)
        views.setOnClickPendingIntent(R.id.w_temp, pi)

        val c = json?.optJSONObject("current")
        val code = c?.optInt("weather_code", -1) ?: -1
        val temp = c?.let { Math.round(it.optDouble("temperature_2m", 0.0)).toString() + "°" } ?: "–"
        val text = when {
            loc == null -> "Ort fehlt – tippen"
            json == null -> "Keine Daten"
            else -> codeText(code)
        }

        views.setImageViewResource(R.id.w_icon, iconFor(code))
        views.setTextViewText(R.id.w_temp, temp)
        views.setTextColor(R.id.w_temp, ink)
        views.setTextViewText(R.id.w_text, text)
        views.setTextColor(R.id.w_text, soft)
        views.setTextViewText(R.id.w_city, loc?.name ?: "")
        views.setTextColor(R.id.w_city, soft)
        views.setTextViewText(R.id.w_extra, "")

        val hasHourly = layout == R.layout.widget_hourly || layout == R.layout.widget_full
        val hasDays = layout == R.layout.widget_full

        if (json == null || c == null) {
            if (hasHourly) views.setViewVisibility(R.id.w_hourly_row, View.GONE)
            if (hasDays) views.setViewVisibility(R.id.w_days_row, View.GONE)
            return views
        }

        val hourly = json.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val rains = hourly.getJSONArray("precipitation_probability")
        val now = c.optString("time")
        var start = 0
        for (i in 0 until times.length()) if (times.getString(i) <= now) start = i

        if (layout == R.layout.widget_square || layout == R.layout.widget_full) {
            views.setTextViewText(R.id.w_extra, if (ws.showRain()) "Regen ${rains.optInt(start, 0)} %" else "")
            views.setTextColor(R.id.w_extra, soft)
        }

        if (hasHourly) {
            if (!ws.showHourly() || times.length() == 0) {
                views.setViewVisibility(R.id.w_hourly_row, View.GONE)
            } else {
                views.setViewVisibility(R.id.w_hourly_row, View.VISIBLE)
                val tIds = intArrayOf(R.id.w_ht1, R.id.w_ht2, R.id.w_ht3, R.id.w_ht4)
                val vIds = intArrayOf(R.id.w_hv1, R.id.w_hv2, R.id.w_hv3, R.id.w_hv4)
                val pIds = intArrayOf(R.id.w_hp1, R.id.w_hp2, R.id.w_hp3, R.id.w_hp4)
                for (k in 0 until 4) {
                    val idx = (start + k + 1).coerceAtMost(times.length() - 1)
                    views.setTextViewText(tIds[k], times.getString(idx).substring(11, 13) + " Uhr")
                    views.setTextViewText(vIds[k], Math.round(temps.optDouble(idx, 0.0)).toString() + "°")
                    views.setTextViewText(pIds[k], if (ws.showRain()) rains.optInt(idx, 0).toString() + " %" else "")
                    views.setTextColor(tIds[k], soft)
                    views.setTextColor(vIds[k], ink)
                    views.setTextColor(pIds[k], soft)
                }
            }
        }

        if (hasDays) {
            val daily = json.getJSONObject("daily")
            val dates = daily.getJSONArray("time")
            if (!ws.showDays() || dates.length() < 3) {
                views.setViewVisibility(R.id.w_days_row, View.GONE)
            } else {
                views.setViewVisibility(R.id.w_days_row, View.VISIBLE)
                val maxs = daily.getJSONArray("temperature_2m_max")
                val mins = daily.getJSONArray("temperature_2m_min")
                val nIds = intArrayOf(R.id.w_dn1, R.id.w_dn2, R.id.w_dn3)
                val dIds = intArrayOf(R.id.w_dv1, R.id.w_dv2, R.id.w_dv3)
                for (d in 0 until 3) {
                    val name = if (d == 0) "Heute" else
                        LocalDate.parse(dates.getString(d)).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN)
                    views.setTextViewText(nIds[d], name)
                    views.setTextColor(nIds[d], soft)
                    views.setTextViewText(
                        dIds[d],
                        Math.round(maxs.optDouble(d, 0.0)).toString() + "° / " +
                            Math.round(mins.optDouble(d, 0.0)).toString() + "°"
                    )
                    views.setTextColor(dIds[d], ink)
                }
            }
        }
        return views
    }

    companion object {
        /** Alle Widgets neu laden, z. B. wenn in der App ein anderer Ort gewählt wurde. */
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, WeatherWidget::class.java))
            if (ids.isEmpty()) return
            context.sendBroadcast(
                Intent(context, WeatherWidget::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            )
        }
    }
}
