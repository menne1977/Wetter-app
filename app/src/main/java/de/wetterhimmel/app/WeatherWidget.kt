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
 * Startbildschirm-Widget in allen Größen von 1x1 bis 4x4 (Zellen Breite x Höhe).
 * Ort: der in der App gewählte Ort. Ist dort "Mein Standort" (GPS) gewählt,
 * nimmt das Widget bei jeder Aktualisierung den letzten bekannten Standort des Handys.
 * Antippen öffnet die App. Daten: Open-Meteo, Aktualisierung alle 30 Minuten.
 */
open class WeatherWidget : AppWidgetProvider() {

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

    /** Zellen aus dp, wie von Android vorgegeben: n Zellen = 70 * n - 30 dp. */
    private fun cells(dp: Int): Int = ((dp + 30) / 70).coerceIn(1, 8)

    private fun layoutFor(cols: Int, rows: Int): Int = when {
        cols >= 4 -> when {
            rows >= 3 -> R.layout.widget_full      // 4x3 ohne Tage, 4x4 mit Tagen
            rows == 2 -> R.layout.widget_hourly
            else -> R.layout.widget_strip
        }
        cols == 3 -> when {
            rows >= 3 -> R.layout.widget_col3
            rows == 2 -> R.layout.widget_square
            else -> R.layout.widget_wide
        }
        cols == 2 -> when {
            rows >= 3 -> R.layout.widget_col2
            rows == 2 -> R.layout.widget_square
            else -> R.layout.widget_wide
        }
        else -> if (rows >= 3) R.layout.widget_col1 else R.layout.widget_small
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
        val cols = cells(wDp)
        val rows = cells(hDp)
        val layout = layoutFor(cols, rows)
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

        val hasHourly = layout == R.layout.widget_hourly || layout == R.layout.widget_full ||
            layout == R.layout.widget_col3 || layout == R.layout.widget_strip
        val hasDays = (layout == R.layout.widget_full || layout == R.layout.widget_col3) && rows >= 4
        val hasList = layout == R.layout.widget_col1 || layout == R.layout.widget_col2
        // Bei 4x3 und 3x3 ist kein Platz für die Tage
        if (!hasDays && (layout == R.layout.widget_full || layout == R.layout.widget_col3)) {
            views.setViewVisibility(R.id.w_days_row, View.GONE)
        }

        if (json == null || c == null) {
            if (hasHourly) views.setViewVisibility(R.id.w_hourly_row, View.GONE)
            if (hasDays) views.setViewVisibility(R.id.w_days_row, View.GONE)
            if (hasList) views.setViewVisibility(R.id.w_vlist, View.GONE)
            return views
        }

        val hourly = json.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val rains = hourly.getJSONArray("precipitation_probability")
        val now = c.optString("time")
        var start = 0
        for (i in 0 until times.length()) if (times.getString(i) <= now) start = i

        if (layout != R.layout.widget_small && layout != R.layout.widget_wide && layout != R.layout.widget_hourly) {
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

        if (hasList) {
            if (!ws.showHourly() || times.length() == 0) {
                views.setViewVisibility(R.id.w_vlist, View.GONE)
            } else {
                views.setViewVisibility(R.id.w_vlist, View.VISIBLE)
                val maxRows = if (layout == R.layout.widget_col1) 5 else 6
                val shown = if (rows >= 4) maxRows else 3
                val vr = intArrayOf(R.id.w_vr1, R.id.w_vr2, R.id.w_vr3, R.id.w_vr4, R.id.w_vr5, R.id.w_vr6)
                val vt = intArrayOf(R.id.w_vt1, R.id.w_vt2, R.id.w_vt3, R.id.w_vt4, R.id.w_vt5, R.id.w_vt6)
                val vv = intArrayOf(R.id.w_vv1, R.id.w_vv2, R.id.w_vv3, R.id.w_vv4, R.id.w_vv5, R.id.w_vv6)
                val vp = intArrayOf(R.id.w_vp1, R.id.w_vp2, R.id.w_vp3, R.id.w_vp4, R.id.w_vp5, R.id.w_vp6)
                for (k in 0 until 6) {
                    if (k >= shown) { views.setViewVisibility(vr[k], View.GONE); continue }
                    val idx = (start + k + 1).coerceAtMost(times.length() - 1)
                    val hh = times.getString(idx).substring(11, 13)
                    views.setViewVisibility(vr[k], View.VISIBLE)
                    views.setTextViewText(vt[k], if (cols == 1) hh + "h" else hh + " Uhr")
                    views.setTextViewText(vv[k], Math.round(temps.optDouble(idx, 0.0)).toString() + "°")
                    views.setTextViewText(vp[k], if (ws.showRain()) rains.optInt(idx, 0).toString() + " %" else "")
                    views.setTextColor(vt[k], soft)
                    views.setTextColor(vv[k], ink)
                    views.setTextColor(vp[k], soft)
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
            val providers = listOf(
                WeatherWidget::class.java, Widget1x4::class.java, Widget2x4::class.java, Widget3x4::class.java,
                Widget4x4::class.java, Widget4x3::class.java, Widget4x2::class.java, Widget4x1::class.java
            )
            for (cls in providers) {
                val ids = mgr.getAppWidgetIds(ComponentName(context, cls))
                if (ids.isEmpty()) continue
                context.sendBroadcast(
                    Intent(context, cls)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                )
            }
        }
    }
}
