package de.wetterhimmel.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/** Einstellungsseite beim Hinzufügen oder Bearbeiten eines Widgets. */
class WidgetConfigActivity : Activity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val ws = WidgetSettings(this, widgetId)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "Widget einrichten"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "Hintergrund"
            textSize = 16f
            setPadding(0, pad, 0, 0)
        })

        val group = RadioGroup(this)
        WidgetSettings.BG_NAMES.forEachIndexed { i, name ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                text = name
                isChecked = (i == ws.bgIndex())
            })
        }
        root.addView(group)

        val hourly = CheckBox(this).apply {
            text = "Stundenvorschau zeigen (Größen ab 4x2)"
            isChecked = ws.showHourly()
        }
        val days = CheckBox(this).apply {
            text = "3-Tage-Vorschau zeigen (4x4)"
            isChecked = ws.showDays()
        }
        val rain = CheckBox(this).apply {
            text = "Regenwahrscheinlichkeit zeigen"
            isChecked = ws.showRain()
        }
        root.addView(hourly)
        root.addView(days)
        root.addView(rain)

        val bgLoc = Button(this).apply {
            text = "Standort im Hintergrund erlauben"
            setOnClickListener { askBackgroundLocation() }
        }
        root.addView(TextView(this).apply {
            text = "Damit das Widget dir folgt, auch wenn die App zu ist, muss der Standort immer erlaubt sein."
            textSize = 13f
            setPadding(0, pad, 0, 0)
        })
        root.addView(bgLoc)

        val save = Button(this).apply {
            text = "Speichern"
            setOnClickListener { saveAndFinish(group, hourly, days, rain) }
        }
        root.addView(save, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    /** Android 11 und neuer: nur über die App-Einstellungen möglich. Android 10: direkte Abfrage. */
    private fun askBackgroundLocation() {
        if (!LocationHelper.hasPermission(this)) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION), 7)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.widget.Toast.makeText(this, "Standort auf „Immer zulassen“ stellen", android.widget.Toast.LENGTH_LONG).show()
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:$packageName")))
        } else {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION), 8)
        }
    }

    private fun saveAndFinish(group: RadioGroup, hourly: CheckBox, days: CheckBox, rain: CheckBox) {
        val bg = group.checkedRadioButtonId - 1000
        getSharedPreferences(WidgetSettings.PREFS, MODE_PRIVATE).edit()
            .putInt("bg_$widgetId", if (bg in WidgetSettings.BG_NAMES.indices) bg else 0)
            .putBoolean("hourly_$widgetId", hourly.isChecked)
            .putBoolean("days_$widgetId", days.isChecked)
            .putBoolean("rain_$widgetId", rain.isChecked)
            .apply()

        // Widget sofort mit den neuen Einstellungen neu zeichnen
        WeatherWidget.updateAll(this)

        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}
