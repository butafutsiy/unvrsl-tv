package com.glasshome.tv

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

/**
 * Home screen settings changed from the phone website: photo interval, clock
 * format, night mode, colour buttons and the shared album link.
 */
class HomeSettings(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var photoIntervalSeconds: Int
        get() = prefs.getInt("photo_interval", 45)
        set(value) = prefs.edit().putInt("photo_interval", value).apply()

    /** "auto" (the TV's setting), "12" or "24"; 24 hours unless changed. */
    var clockFormat: String
        get() = prefs.getString("clock_format", DEFAULT_CLOCK_FORMAT) ?: DEFAULT_CLOCK_FORMAT
        set(value) = prefs.edit().putString("clock_format", value).apply()

    /** The clock Glass Home last put on the TV (SystemClockFormat), or null. */
    var clockOnTv: String?
        get() = prefs.getString("clock_on_tv", null)
        set(value) = prefs.edit().putString("clock_on_tv", value).apply()

    var nightEnabled: Boolean
        get() = prefs.getBoolean("night_enabled", true)
        set(value) = prefs.edit().putBoolean("night_enabled", value).apply()

    /** Hour the night mode starts, 0-23. */
    var nightFrom: Int
        get() = prefs.getInt("night_from", 22)
        set(value) = prefs.edit().putInt("night_from", value).apply()

    /** Hour the night mode ends, 0-23. */
    var nightTo: Int
        get() = prefs.getInt("night_to", 7)
        set(value) = prefs.edit().putInt("night_to", value).apply()

    /** false: photos follow the order set on the phone website. */
    var shufflePhotos: Boolean
        get() = prefs.getBoolean("shuffle_photos", true)
        set(value) = prefs.edit().putBoolean("shuffle_photos", value).apply()

    /** false: photos stay still (no slow zoom), which keeps the TV idler. */
    var photoMotion: Boolean
        get() = prefs.getBoolean("photo_motion", true)
        set(value) = prefs.edit().putBoolean("photo_motion", value).apply()

    /** Home screen layout: one of [THEMES]. */
    var theme: String
        get() = "glass"
        set(value) { prefs.edit().putString("theme", "glass").apply() }

    // Independent presentation settings; existing themes and user data remain intact.
    var glassLayout: String
        get() = valid(prefs.getString("glass_layout", "split"), GLASS_LAYOUTS, "split")
        set(value) = prefs.edit().putString("glass_layout", value).apply()

    fun glassPlace(widget: String): String {
        val fallback = if (widget == "fx") "center" else "home"
        return valid(prefs.getString("glass_place_$widget", fallback), GLASS_PLACES, fallback)
    }

    fun setGlassPlace(widget: String, value: String) {
        if (widget in listOf("weather", "fx", "notes") && value in GLASS_PLACES)
            prefs.edit().putString("glass_place_$widget", value).apply()
    }

    fun glassStyle(widget: String): String =
        valid(prefs.getString("glass_style_$widget", "bare"), listOf("bare", "glass", "solid"), "bare")

    fun setGlassStyle(widget: String, value: String) {
        if (widget in listOf("weather", "fx", "notes") && value in listOf("bare", "glass", "solid"))
            prefs.edit().putString("glass_style_$widget", value).apply()
    }

    var clockPosition: String
        get() = valid(prefs.getString("glass_clock_position", "auto"), listOf("auto", "left", "center", "right"), "auto")
        set(value) { if (value in listOf("auto", "left", "center", "right")) prefs.edit().putString("glass_clock_position", value).apply() }

    var glassStrength: Int
        get() = prefs.getInt("glass_strength", 65).coerceIn(0, 100)
        set(value) = prefs.edit().putInt("glass_strength", value.coerceIn(0, 100)).apply()

    var dockFormat: String
        get() = valid(prefs.getString("glass_dock_format", "wide"), listOf("wide", "square"), "wide")
        set(value) { if (value in listOf("wide", "square")) prefs.edit().putString("glass_dock_format", value).apply() }

    var bottomStrip: Boolean
        get() = prefs.getBoolean("glass_bottom_strip", false)
        set(value) = prefs.edit().putBoolean("glass_bottom_strip", value).apply()

    var glassDepth: Boolean
        get() = prefs.getBoolean("glass_depth", true)
        set(value) = prefs.edit().putBoolean("glass_depth", value).apply()

    var glassOrder: String
        get() = valid(prefs.getString("glass_order", "weather,fx,notes"), GLASS_ORDERS, "weather,fx,notes")
        set(value) { if (value in GLASS_ORDERS) prefs.edit().putString("glass_order", value).apply() }

    var glassTone: String
        get() = valid(prefs.getString("glass_tone", "auto"), listOf("auto", "white", "dark"), "auto")
        set(value) = prefs.edit().putString("glass_tone", value).apply()

    var glassSize: Int
        get() = prefs.getInt("glass_size", 180).coerceIn(100, 280)
        set(value) = prefs.edit().putInt("glass_size", value.coerceIn(100, 280)).apply()

    /** Typeface for the clock and date: one of [FONTS]. */
    var clockFont: String
        get() = valid(prefs.getString("clock_font", "modern"), FONTS, "modern")
        set(value) = prefs.edit().putString("clock_font", value).apply()

    /**
     * How the weather is shown, one of [WEATHER_STYLES]: next to the date as
     * text ("line"), icon and temperature ("compact") or temperature only
     * ("minimal"); or large top right ("corner"), with three days ahead
     * ("forecast"), or a frosted panel with the next seven days ("week").
     */
    var weatherStyle: String
        get() {
            val saved = prefs.getString("weather_style", null)
            if (saved != null) {
                return valid(saved, WEATHER_STYLES, DEFAULT_WEATHER_STYLE)
            }
            // Settings from before weather styles: "corner" or "date".
            if (prefs.getString("weather_position", null) == "corner") {
                return "corner"
            }
            return DEFAULT_WEATHER_STYLE
        }
        set(value) = prefs.edit().putString("weather_style", value).apply()

    /** How the date is written: one of [DATE_FORMATS]; digits (31.10.2026) unless changed. */
    var dateFormat: String
        get() = valid(prefs.getString("date_format", DEFAULT_DATE_FORMAT), DATE_FORMATS, DEFAULT_DATE_FORMAT)
        set(value) = prefs.edit().putString("date_format", value).apply()

    /** Interface language: a file in assets/i18n. */
    var language: String
        get() = prefs.getString("language", "ru") ?: "ru"
        set(value) = prefs.edit().putString("language", value).apply()

    /** What the Home button does on Google TV: one of [HomeButton.MODES]. */
    var homeButton: String
        get() = valid(prefs.getString("home_button", HomeButton.CATCH), HomeButton.MODES, HomeButton.CATCH)
        set(value) = prefs.edit().putString("home_button", value).apply()

    var albumLink: String
        get() = prefs.getString("album_link", "") ?: ""
        set(value) = prefs.edit().putString("album_link", value).apply()

    fun isNight(now: Calendar): Boolean {
        if (!nightEnabled) {
            return false
        }
        val hour = now.get(Calendar.HOUR_OF_DAY)
        if (nightFrom == nightTo) {
            return false
        }
        if (nightFrom < nightTo) {
            return hour >= nightFrom && hour < nightTo
        }
        // Wraps past midnight, e.g. 22:00 to 07:00.
        return hour >= nightFrom || hour < nightTo
    }

    /** The dock tile a colour button opens: "red", "green", "yellow" or "blue". */
    fun buttonTarget(color: String): String? {
        return prefs.getString("button_$color", null)
    }

    fun setButtonTarget(color: String, key: String?) {
        val editor = prefs.edit()
        if (key == null) {
            editor.remove("button_$color")
        } else {
            editor.putString("button_$color", key)
        }
        editor.apply()
    }

    private fun valid(value: String?, allowed: List<String>, fallback: String): String {
        if (value != null && allowed.contains(value)) {
            return value
        }
        return fallback
    }

    companion object {
        val GLASS_LAYOUTS = listOf("split", "right", "center", "minimal", "ambient", "oled")
        val GLASS_PLACES = listOf("home", "left", "right", "bottom", "center", "off")
        val GLASS_ORDERS = listOf("weather,fx,notes", "weather,notes,fx", "fx,weather,notes", "fx,notes,weather", "notes,weather,fx", "notes,fx,weather")
        val BUTTON_COLORS = listOf("red", "green", "yellow", "blue")
        val THEMES = listOf("glass")
        val FONTS = listOf("instrument", "dmserif", "bebas", "spacemono", "modern", "light", "bold", "condensed")
        val WEATHER_STYLES = listOf("week", "line", "compact", "minimal", "corner", "forecast")
        val DATE_FORMATS = listOf("words", "long", "short", "dmy", "mdy", "iso")
        const val DEFAULT_CLOCK_FORMAT = "24"
        const val DEFAULT_DATE_FORMAT = "dmy"
        const val DEFAULT_WEATHER_STYLE = "week"
    }
}
