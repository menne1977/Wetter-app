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

/** Einstellungsseite beim Hinzufügen oder Bearbeiten eines Uhr-Widgets. */
class ClockConfigActivity : Activity() {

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

        val clockPrefs = getSharedPreferences(ClockSettings.PREFS, MODE_PRIVATE)
        val ws = WidgetSettings(this, widgetId)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "Uhr einrichten"
            textSize = 20f
        })

        root.addView(TextView(this).apply {
            text = "Anzeige"
            textSize = 16f
            setPadding(0, pad, 0, 0)
        })
        val style = RadioGroup(this)
        listOf("Digital", "Analog", "Digital und analog").forEachIndexed { i, name ->
            style.addView(RadioButton(this).apply {
                id = 2000 + i
                text = name
                isChecked = (i == clockPrefs.getInt("style_$widgetId", ClockSettings.BOTH))
            })
        }
        root.addView(style)

        val sec = CheckBox(this).apply {
            text = "Sekunden zeigen (digital)"
            isChecked = clockPrefs.getBoolean("sec_$widgetId", false)
        }
        val date = CheckBox(this).apply {
            text = "Datum zeigen"
            isChecked = clockPrefs.getBoolean("date_$widgetId", true)
        }
        root.addView(sec)
        root.addView(date)

        root.addView(TextView(this).apply {
            text = "Hintergrund"
            textSize = 16f
            setPadding(0, pad, 0, 0)
        })
        val bg = RadioGroup(this)
        WidgetSettings.BG_NAMES.forEachIndexed { i, name ->
            bg.addView(RadioButton(this).apply {
                id = 1000 + i
                text = name
                isChecked = (i == ws.bgIndex())
            })
        }
        root.addView(bg)

        val save = Button(this).apply {
            text = "Speichern"
            setOnClickListener { saveAndFinish(style, sec, date, bg) }
        }
        root.addView(save, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun saveAndFinish(style: RadioGroup, sec: CheckBox, date: CheckBox, bg: RadioGroup) {
        val st = style.checkedRadioButtonId - 2000
        val b = bg.checkedRadioButtonId - 1000
        getSharedPreferences(ClockSettings.PREFS, MODE_PRIVATE).edit()
            .putInt("style_$widgetId", if (st in 0..2) st else ClockSettings.BOTH)
            .putBoolean("sec_$widgetId", sec.isChecked)
            .putBoolean("date_$widgetId", date.isChecked)
            .apply()
        getSharedPreferences(WidgetSettings.PREFS, MODE_PRIVATE).edit()
            .putInt("bg_$widgetId", if (b in WidgetSettings.BG_NAMES.indices) b else 0)
            .apply()

        ClockWidget.updateAll(this)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}
