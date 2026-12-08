package de.wetterhimmel.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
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
 * Die Größe kommt von Android (Mindestbreite und -höhe in dp), die Farben und
 * Anzeigen kommen aus der Einstellungsseite (WidgetConfigActivity).
 * Daten: Open-Meteo, Gelsenkirchen. Aktualisierung alle 30 Minuten.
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
                val json: JSONObject? = try { fetchForecast() } catch (e: Exception) { null }
                ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, manager, id, json)) }
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun fetchForecast(): JSONObject {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=51.5177&longitude=7.0857" +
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

    /** Wählt das Layout nach Größe: Zellen = (dp + 30) / 70, wie bei Android vorgegeben. */
    private fun layoutFor(cols: Int, rows: Int): Int = when {
        cols >= 3 && rows >= 3 -> R.layout.widget_full
        cols >= 3 -> R.layout.widget_hourly
        cols == 2 && rows >= 2 -> R.layout.widget_square
        cols == 2 -> R.layout.widget_wide
        else -> R.layout.widget_small
    }

    private fun buildViews(context: Context, manager: AppWidgetManager, id: Int, json: JSONObject?): RemoteViews {
        val opts = manager.getAppWidgetOptions(id)
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        val layout = layoutFor((wDp + 30) / 70, (hDp + 30) / 70)
        val views = RemoteViews(context.packageName, layout)
        val ws = WidgetSettings(context, id)

        val ink = if (ws.isLightBg()) 0xFF0B3A4A.toInt() else 0xFFFFFFFF.toInt()
        val soft = if (ws.isLightBg()) 0xCC0B3A4A.toInt() else 0xD9FFFFFF.toInt()
        views.setInt(R.id.w_root, "setBackgroundColor", ws.bgColor())

        val intent = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.w_root, pi)

        val c = json?.optJSONObject("current")
        val code = c?.optInt("weather_code", -1) ?: -1
        val temp = c?.let { Math.round(it.getDouble("temperature_2m")).toString() + "°" } ?: "–"
        val text = if (json == null) "Keine Daten" else codeText(code)

        views.setImageViewResource(R.id.w_icon, iconFor(code))
        views.setTextViewText(R.id.w_temp, temp)
        views.setTextColor(R.id.w_temp, ink)
        views.setTextViewText(R.id.w_text, text)
        views.setTextColor(R.id.w_text, soft)
        views.setTextViewText(R.id.w_city, "Gelsenkirchen")
        views.setTextColor(R.id.w_city, soft)

        if (json != null && c != null) {
            val hourly = json.getJSONObject("hourly")
            val times = hourly.getJSONArray("time")
            val temps = hourly.getJSONArray("temperature_2m")
            val rains = hourly.getJSONArray("precipitation_probability")
            val now = c.optString("time")
            var start = 0
            for (i in 0 until times.length()) if (times.getString(i) <= now) start = i

            val rainNow = rains.optInt(start, 0)
            if (layout == R.layout.widget_square || layout == R.layout.widget_full) {
                views.setTextViewText(R.id.w_extra, if (ws.showRain()) "Regen $rainNow %" else "")
                views.setTextColor(R.id.w_extra, soft)
            }

            if (layout == R.layout.widget_hourly || layout == R.layout.widget_full) {
                if (!ws.showHourly()) {
                    views.setViewVisibility(R.id.w_hourly_row, View.GONE)
                } else {
                    val tIds = intArrayOf(R.id.w_ht1, R.id.w_ht2, R.id.w_ht3, R.id.w_ht4)
                    val vIds = intArrayOf(R.id.w_hv1, R.id.w_hv2, R.id.w_hv3, R.id.w_hv4)
                    val pIds = intArrayOf(R.id.w_hp1, R.id.w_hp2, R.id.w_hp3, R.id.w_hp4)
                    for (k in 0 until 4) {
                        val idx = (start + k + 1).coerceAtMost(times.length() - 1)
                        views.setTextViewText(tIds[k], times.getString(idx).substring(11, 13) + " h")
                        views.setTextViewText(vIds[k], Math.round(temps.getDouble(idx)).toString() + "°")
                        views.setTextViewText(pIds[k], rains.optInt(idx, 0).toString() + " %")
                        views.setTextColor(tIds[k], soft)
                        views.setTextColor(vIds[k], ink)
                        views.setTextColor(pIds[k], soft)
                    }
                }
            }

            if (layout == R.layout.widget_full) {
                if (!ws.showDays()) {
                    views.setViewVisibility(R.id.w_days_row, View.GONE)
                } else {
                    val daily = json.getJSONObject("daily")
                    val dates = daily.getJSONArray("time")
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
                            Math.round(maxs.getDouble(d)).toString() + "° / " + Math.round(mins.getDouble(d)).toString() + "°"
                        )
                        views.setTextColor(dIds[d], ink)
                    }
                }
            }
        }
        return views
    }
}
