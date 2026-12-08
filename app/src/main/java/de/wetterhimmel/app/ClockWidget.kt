package de.wetterhimmel.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import kotlin.math.min

/**
 * Uhr-Widget: digital (mit oder ohne Sekunden), analog oder beides, Datum zuschaltbar.
 * Die digitale Uhr und das Datum laufen selbst weiter (TextClock). Die analoge Uhr
 * aktualisiert sich über Android selbst. Die Schrift wird an die Fläche angepasst.
 * Die Größen stehen in ClockSizes.kt.
 */
open class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> manager.updateAppWidget(id, buildViews(context, manager, id)) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        manager.updateAppWidget(appWidgetId, buildViews(context, manager, appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val editor = context.getSharedPreferences(ClockSettings.PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { id -> editor.remove("style_$id").remove("sec_$id").remove("date_$id") }
        editor.apply()
    }

    private fun buildViews(context: Context, manager: AppWidgetManager, id: Int): RemoteViews {
        val opts = manager.getAppWidgetOptions(id)
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110).toFloat()
        val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110).toFloat()

        val ws = WidgetSettings(context, id)
        val layout = if (ws.isLightBg()) R.layout.widget_clock_dark else R.layout.widget_clock
        val views = RemoteViews(context.packageName, layout)
        val cs = ClockSettings(context, id)
        val ink = if (ws.isLightBg()) 0xFF0B3A4A.toInt() else 0xFFFFFFFF.toInt()

        views.setInt(R.id.c_root, "setBackgroundColor", ws.bgColor())
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.c_root, open)

        // Schrift passend zur Fläche: Breite für "23:59:59", Höhe begrenzt
        val timeSp = min(wDp / 5.4f, hDp * 0.30f).coerceIn(12f, 80f)
        views.setTextViewTextSize(R.id.c_hm, TypedValue.COMPLEX_UNIT_SP, timeSp)
        views.setTextViewTextSize(R.id.c_hms, TypedValue.COMPLEX_UNIT_SP, timeSp)
        views.setTextViewTextSize(R.id.c_date, TypedValue.COMPLEX_UNIT_SP, (timeSp * 0.36f).coerceIn(9f, 22f))
        views.setTextColor(R.id.c_hm, ink)
        views.setTextColor(R.id.c_hms, ink)
        views.setTextColor(R.id.c_date, ink)

        views.setViewVisibility(R.id.c_hms, if (cs.seconds) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.c_hm, if (cs.seconds) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.c_date, if (cs.date) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.c_digital, if (cs.style != ClockSettings.ANALOG) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.c_analog, if (cs.style != ClockSettings.DIGITAL) View.VISIBLE else View.GONE)
        return views
    }

    companion object {
        /** Alle Größen der Uhr. Jede Klasse steht für eine Größe im Widget-Auswahlmenü. */
        val ALL: List<Class<out ClockWidget>> = listOf(
            Clock1x1::class.java, Clock1x2::class.java, Clock1x3::class.java, Clock1x4::class.java,
            Clock2x2::class.java, Clock2x3::class.java, Clock2x4::class.java,
            Clock3x3::class.java, Clock3x4::class.java, Clock4x4::class.java
        )

        /** Alle Uhr-Widgets neu zeichnen, z. B. nach dem Speichern der Einstellungen. */
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            for (cls in ALL) {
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

/** Einstellungen eines Uhr-Widgets, gespeichert pro Widget-Id. Hintergrund liegt bei WidgetSettings. */
class ClockSettings(context: Context, id: Int) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val style: Int = prefs.getInt("style_$id", BOTH)
    val seconds: Boolean = prefs.getBoolean("sec_$id", false)
    val date: Boolean = prefs.getBoolean("date_$id", true)

    companion object {
        const val PREFS = "clock"
        const val DIGITAL = 0
        const val ANALOG = 1
        const val BOTH = 2
    }
}
