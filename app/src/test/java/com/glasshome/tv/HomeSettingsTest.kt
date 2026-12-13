package com.glasshome.tv

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HomeSettingsTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    @Test
    fun aNewTvShowsA24HourClockDigitDatesAndTheWeekPanel() {
        val settings = HomeSettings(context)
        assertEquals("24", settings.clockFormat)
        assertEquals("dmy", settings.dateFormat)
        assertEquals("week", settings.weatherStyle)
        assertEquals("glass", settings.theme)
    }

    @Test
    fun legacyThemeCannotRestoreAnotherLauncher() {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        for (old in listOf("clock", "postcard", "type")) {
            prefs.edit().putString("theme", old).commit()
            val settings = HomeSettings(context)
            assertEquals("glass", settings.theme)
            settings.theme = old
            assertEquals("glass", settings.theme)
        }
    }

    @Test
    fun homeIsCaughtBeforeGoogleTvUnlessChanged() {
        val settings = HomeSettings(context)
        assertEquals("catch", settings.homeButton)
        settings.homeButton = "after"
        assertEquals("after", HomeSettings(context).homeButton)
        settings.homeButton = "nonsense"
        assertEquals("catch", HomeSettings(context).homeButton)
    }

    @Test
    fun aChoiceMadeOnTheWebsiteIsKept() {
        val settings = HomeSettings(context)
        settings.clockFormat = "12"
        settings.dateFormat = "words"
        settings.weatherStyle = "line"

        val again = HomeSettings(context)
        assertEquals("12", again.clockFormat)
        assertEquals("words", again.dateFormat)
        assertEquals("line", again.weatherStyle)
    }

    @Test
    fun borderlessDefaultsAndIndependentWidgetSettingsPersist() {
        val settings = HomeSettings(context)
        assertEquals("split", settings.glassLayout)
        assertEquals("bare", settings.glassStyle("weather"))
        assertEquals("center", settings.glassPlace("notes"))
        assertEquals("center", settings.glassPlace("fx"))
        settings.glassLayout = "right"
        settings.glassSize = 180
        settings.glassTone = "dark"
        settings.setGlassPlace("weather", "off")
        settings.setGlassStyle("notes", "glass")
        val restored = HomeSettings(context)
        assertEquals("right", restored.glassLayout)
        assertEquals(180, restored.glassSize)
        assertEquals("dark", restored.glassTone)
        assertEquals("off", restored.glassPlace("weather"))
        assertEquals("glass", restored.glassStyle("notes"))
        assertEquals("bare", restored.glassStyle("weather"))
        assertEquals("center", restored.glassPlace("fx"))
    }

    @Test
    fun constructorSettingsPersistIndependently() {
        val settings = HomeSettings(context)
        settings.glassLayout = "ambient"
        settings.clockPosition = "right"
        settings.setGlassPlace("weather", "left")
        settings.setGlassPlace("notes", "bottom")
        settings.setGlassPlace("fx", "right")
        settings.dockFormat = "square"
        settings.glassStrength = 35
        settings.bottomStrip = true
        val restored = HomeSettings(context)
        assertEquals("ambient", restored.glassLayout)
        assertEquals("right", restored.clockPosition)
        assertEquals("left", restored.glassPlace("weather"))
        assertEquals("bottom", restored.glassPlace("notes"))
        assertEquals("right", restored.glassPlace("fx"))
        assertEquals("square", restored.dockFormat)
        assertEquals(35, restored.glassStrength)
        assertEquals(true, restored.bottomStrip)
    }

    @Test
    fun depthAndWidgetOrderAreIndependentAndValidated() {
        val settings = HomeSettings(context)
        settings.glassDepth = false
        settings.glassOrder = "notes,fx,weather"
        settings.glassOrder = "notes,notes,weather"
        val restored = HomeSettings(context)
        assertEquals(false, restored.glassDepth)
        assertEquals("notes,fx,weather", restored.glassOrder)
    }

    @Test
    fun invalidGlassValuesCannotCorruptSavedSettings() {
        val settings = HomeSettings(context)
        settings.setGlassPlace("notes", "center")
        settings.setGlassPlace("notes", "invalid")
        settings.setGlassStyle("notes", "invalid")
        settings.glassLayout = "invalid"
        settings.glassSize = 9999
        assertEquals("center", settings.glassPlace("notes"))
        assertEquals("bare", settings.glassStyle("notes"))
        assertEquals("split", settings.glassLayout)
        assertEquals(280, settings.glassSize)
    }

    @Test
    fun unknownSavedValuesFallBackToTheDefaults() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("date_format", "nonsense")
            .putString("weather_style", "nonsense")
            .putString("theme", "nonsense")
            .commit()
        val settings = HomeSettings(context)
        assertEquals("dmy", settings.dateFormat)
        assertEquals("week", settings.weatherStyle)
        assertEquals("glass", settings.theme)
    }
}
