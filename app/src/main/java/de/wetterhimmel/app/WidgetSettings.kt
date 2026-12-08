package de.wetterhimmel.app

import android.content.Context

/** Einstellungen eines einzelnen Widgets, gespeichert pro Widget-Id. */
class WidgetSettings(context: Context, private val id: Int) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun bgIndex(): Int = prefs.getInt("bg_$id", 0).coerceIn(0, BG_COLORS.size - 1)
    fun bgColor(): Int = BG_COLORS[bgIndex()]
    /** Gelb braucht dunkle Schrift, die anderen Farben helle. */
    fun isLightBg(): Boolean = bgIndex() == 2
    fun showHourly(): Boolean = prefs.getBoolean("hourly_$id", true)
    fun showDays(): Boolean = prefs.getBoolean("days_$id", true)
    fun showRain(): Boolean = prefs.getBoolean("rain_$id", true)

    companion object {
        const val PREFS = "widget"
        val BG_COLORS = intArrayOf(
            0xFF0B6A88.toInt(), // Aqua
            0xFF3B4552.toInt(), // Grau
            0xFFFFD23F.toInt(), // Gelb
            0xFF1E4A7A.toInt()  // Nachtblau
        )
        val BG_NAMES = arrayOf("Aqua", "Grau", "Gelb", "Nachtblau")
    }
}
