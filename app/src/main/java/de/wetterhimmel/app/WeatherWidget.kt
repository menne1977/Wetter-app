package de.wetterhimmel.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Startbildschirm-Widget: zeigt die aktuelle Temperatur für Gelsenkirchen.
 * Daten kommen von Open-Meteo. Android aktualisiert alle 30 Minuten (siehe widget_info.xml).
 */
class WeatherWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        Thread {
            try {
                val (temp, text) = fetchNow()
                appWidgetIds.forEach { manager.updateAppWidget(it, buildViews(context, temp, text)) }
            } catch (e: Exception) {
                appWidgetIds.forEach { manager.updateAppWidget(it, buildViews(context, "–", "Keine Daten")) }
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun fetchNow(): Pair<String, String> {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
            "?latitude=51.5177&longitude=7.0857&current=temperature_2m,weather_code&timezone=auto"
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val current = JSONObject(body).getJSONObject("current")
            val temp = Math.round(current.getDouble("temperature_2m")).toString() + "°"
            val text = codeText(current.getInt("weather_code"))
            return Pair(temp, text)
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

    private fun buildViews(context: Context, temp: String, text: String): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_weather)
        views.setTextViewText(R.id.w_temp, temp)
        views.setTextViewText(R.id.w_text, text)
        val intent = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.w_root, pi)
        return views
    }
}
