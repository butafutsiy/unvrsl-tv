package com.glasshome.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.media.tv.TvInputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.FrameLayout
import android.view.Gravity
import com.unvrsl.tv.WidgetData
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import com.unvrsl.tv.UnvrslToolsActivity

/**
 * Single launcher screen. Presentation is controlled by composition preferences.
 * OK opens a tile, holding OK opens its menu.
 */
class MainActivity : Activity() {

    private lateinit var app: GlassHomeApp
    private lateinit var backdrop: Backdrop
    private lateinit var overlays: Overlays
    private lateinit var timeView: TextView
    private lateinit var dateView: TextView
    private lateinit var weatherView: TextView
    private lateinit var placeView: TextView
    private lateinit var dock: LinearLayout
    private lateinit var dockScroll: View
    private lateinit var tiles: DockTiles
    private val theme = "glass"
    private var language = "en"
    private var weatherWeek: View? = null
    private var dockLabel: TextView? = null
    private lateinit var nightShade: View
    private lateinit var unvrslShade: View
    private lateinit var musicTint: View
    private lateinit var nowPlayingView: View
    private lateinit var nowPlayingArt: ImageView
    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingArtist: TextView
    private lateinit var nowPlaying: NowPlaying
    private var tvInputManager: TvInputManager? = null

    private var items: List<DockItem> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private val weatherLoader = Background.executor("glasshome-weather")
    private val dockLoader = Background.executor("glasshome-dock")
    private var reportedFullyDrawn = false
    private val codeChanged: () -> Unit = { runOnUiThread { overlays.codeChanged() } }
    private var dockGeneration = 0

    /** What the weather views show now, so an unchanged forecast is not built again. */
    private data class ShownWeather(val now: WeatherNow, val style: String, val place: String, val language: String)
    private var shownWeather: ShownWeather? = null
    private val weatherTick = Runnable { refreshWeather() }
    private val fxLoader = Background.executor("unvrsl-home-fx")
    private var clockTone = 0f
    private var appliedDepth = false
    private var arrangingWidgets = false
    private lateinit var weatherGroup: LinearLayout
    private var widgetArrangement = ""
    private var clockGeometry = ""
    private var consumeControlUp = false
    private var consumeControlDown = false
    private var fxBusy = false
    private var fxAttempt = 0L
    private val localData by lazy { getSharedPreferences("unvrsl_tv", MODE_PRIVATE) }
    private val photosChanged = Runnable { backdrop.reload(showNow = false) }
    private var focusedKey: String? = null

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            renderClock()
        }
    }

    /** HDMI devices switching on and off update the power dot on their tile. */
    private val inputCallback = object : TvInputManager.TvInputCallback() {
        override fun onInputStateChanged(inputId: String, state: Int) {
            rebuildDock()
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            rebuildDock()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as GlassHomeApp
        language = I18n.language
        setContentView(R.layout.home_glass)
        val brand: TextView? = findViewById(R.id.brand)
        brand?.text = I18n.t("tv.brand")
        val typeHint: TextView? = findViewById(R.id.type_hint)
        typeHint?.text = I18n.t("tv.type_hint")

        timeView = findViewById(R.id.time)
        dateView = findViewById(R.id.date)
        weatherView = findViewById(R.id.weather)
        val info = findViewById<LinearLayout>(R.id.glass_info)
        val weatherCaption = findViewById<TextView>(R.id.glass_weather_caption)
        info.removeView(weatherView)
        info.removeView(weatherCaption)
        weatherGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(weatherView, LinearLayout.LayoutParams(-1, -2))
            addView(weatherCaption, LinearLayout.LayoutParams(-1, -2))
        }
        info.addView(weatherGroup, 0, LinearLayout.LayoutParams(-1, -2))
        placeView = findViewById(R.id.place)
        dock = findViewById(R.id.dock)
        dockScroll = findViewById(R.id.dock_scroll)
        nightShade = findViewById(R.id.night_shade)
        val layers = nightShade.parent as ViewGroup
        unvrslShade = View(this)
        layers.addView(unvrslShade, layers.indexOfChild(nightShade),
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        updateUnvrslDim()
        musicTint = findViewById(R.id.music_tint)
        nowPlayingView = findViewById(R.id.now_playing)
        nowPlayingArt = findViewById(R.id.now_playing_art)
        nowPlayingArt.clipToOutline = true
        nowPlayingTitle = findViewById(R.id.now_playing_title)
        nowPlayingArtist = findViewById(R.id.now_playing_artist)
        weatherWeek = findViewById(R.id.weather_week)
        findViewById<View>(R.id.vpn_badge).visibility = View.GONE
        dockLabel = findViewById(R.id.dock_label)
        tiles = DockTiles(this, theme) { item ->
            focusedKey = item.key
            dockLabel?.text = item.label
            dockLabel?.post { alignGlassLabel() }
        }
        nowPlaying = NowPlaying(this) { track -> runOnUiThread { showTrack(track) } }
        tvInputManager = getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager?

        val slideA = Slide(findViewById(R.id.slide_a), findViewById(R.id.blurred_a), findViewById(R.id.photo_a))
        val slideB = Slide(findViewById(R.id.slide_b), findViewById(R.id.blurred_b), findViewById(R.id.photo_b))
        Backdrop.prepareBlurredView(slideA.blurred)
        Backdrop.prepareBlurredView(slideB.blurred)
        backdrop = Backdrop(
            app.wallpapers,
            slideA,
            slideB,
            { app.settings.photoIntervalSeconds * 1000L },
            { app.settings.shufflePhotos },
            { app.settings.photoMotion && !(theme == "glass" && app.settings.glassDepth) },
        ) { wallpaper ->
            app.currentPhotoKey = wallpaper.key
            showCaption(wallpaper)
        }
        backdrop.onClockTone = { brightness ->
            clockTone = brightness
            applyClockTone()
        }
        if (theme == "glass") {
            appliedDepth = app.settings.glassDepth
            backdrop.depthEnabled = { app.settings.glassDepth && app.settings.glassLayout !in listOf("ambient", "oled") &&
                GlassComposition.clock(app.settings.glassLayout, app.settings.clockPosition) == "center" }
            backdrop.onDepth = { scene -> (timeView as? DepthClockView)?.scene = scene }
            backdrop.onGlassTexture = { sample, framing ->
                val frame = findViewById<View>(R.id.glass_dock_frame)
                frame.background = if (app.settings.glassLayout == "oled") getDrawable(R.drawable.glass_panel)
                    else AdaptiveDockGlass(frame, sample, framing)
                applyGlassStrength()
            }
            backdrop.onGlassTint = { tint ->
                val dockFrame = findViewById<View>(R.id.glass_dock_frame)
                fun channel(c: Int) = (c + 65) / 3
                val top = Color.argb(130, channel(Color.red(tint)), channel(Color.green(tint)), channel(Color.blue(tint)))
                val bottom = Color.argb(170, Color.red(tint) / 4, Color.green(tint) / 4, Color.blue(tint) / 4)
                dockFrame.background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
                    cornerRadius = dp(25).toFloat()
                    setStroke(dp(1).coerceAtLeast(1), 0x30FFFFFF)
                }
                applyGlassStrength()
            }
        }
        val ambient: ImageView? = findViewById(R.id.ambient)
        if (ambient != null) {
            Backdrop.prepareBlurredView(ambient)
            backdrop.ambient = ambient
        }
        applyFonts()
        refreshGlassWidgets()

        overlays = Overlays(this, findViewById(R.id.overlay), app)
        setupQuickStrip()
        overlays.onOpened = {
            dockLabel?.visibility = View.INVISIBLE
            dock.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            for (id in listOf(R.id.glass_info, R.id.glass_info_right, R.id.glass_info_bottom, R.id.glass_quick_strip))
                findViewById<LinearLayout>(id).descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        overlays.onClosed = {
            dockLabel?.visibility = View.VISIBLE
            dock.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            for (id in listOf(R.id.glass_info, R.id.glass_info_right, R.id.glass_info_bottom, R.id.glass_quick_strip))
                findViewById<LinearLayout>(id).descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            focusDock()
        }
        overlays.onWallpaperChanged = { backdrop.reload(showNow = true) }
        app.server.signInGuard.onCodeChanged = codeChanged
        overlays.onDockChanged = { rebuildDock() }
        overlays.onUnvrslDimChanged = { updateUnvrslDim() }
        overlays.onGlassSettingsChanged = ::applyGlassSettings
        overlays.onAppLibraryRequested = { overlays.openAppLibrary(items, ::open) }
        if (theme == "glass") {
            for ((id, key) in listOf(R.id.weather to "weather", R.id.glass_fx to "fx", R.id.glass_notes to "notes")) {
                findViewById<TextView>(id).apply {
                    isFocusable = true
                    isClickable = true
                    setOnClickListener { overlays.openWidget(key) }
                    setOnFocusChangeListener { view, hasFocus ->
                        if (hasFocus) view.setBackgroundResource(R.drawable.glass_panel)
                        else { view.tag = null; if (!arrangingWidgets) refreshGlassWidgets() }
                    }
                }
            }
        }
        app.server.onRemoteCommand = { command ->
            runOnUiThread {
                if (!isDestroyed && HomeScreenState.inFront && hasWindowFocus()) {
                    when (command) {
                        "control" -> overlays.openUnvrslControls()
                        "home" -> { overlays.close(); focusDock() }
                        else -> {
                            val code = when (command) {
                                "up" -> KeyEvent.KEYCODE_DPAD_UP
                                "down" -> KeyEvent.KEYCODE_DPAD_DOWN
                                "left" -> KeyEvent.KEYCODE_DPAD_LEFT
                                "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
                                "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
                                "back" -> KeyEvent.KEYCODE_BACK
                                else -> 0
                            }
                            if (code != 0) {
                                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                            }
                        }
                    }
                }
            }
        }

        // A batch of uploads arrives as many changes: refresh once, a moment after the last.
        app.server.onPhotosChanged = {
            runOnUiThread {
                handler.removeCallbacks(photosChanged)
                handler.postDelayed(photosChanged, PHOTOS_SETTLE_MS)
            }
        }
        app.server.onIconsChanged = {
            runOnUiThread { rebuildDock() }
        }
        app.server.onWeatherChanged = {
            runOnUiThread { refreshWeather() }
        }
        app.server.onPhotoModeChanged = {
            runOnUiThread { backdrop.reload(showNow = true) }
        }
        app.server.onSettingsChanged = {
            runOnUiThread { applyGlassSettings() }
        }

        val packageFilter = IntentFilter()
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED)
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED)
        packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED)
        packageFilter.addDataScheme("package")
        registerReceiver(packageReceiver, packageFilter)

        hideSystemBars()
    }

    private fun applyGlassSettings() {
        if (app.settings.theme != theme || I18n.language != language) {
            recreate()
            return
        }
        SystemClockFormat.sync(this, app.settings)
        applyFonts()
        applyGlassStrength()
        renderClock()
        rebuildDock()
        shownWeather = null
        refreshWeather()
        val depthChanged = theme == "glass" && appliedDepth != app.settings.glassDepth
        if (depthChanged) {
            appliedDepth = app.settings.glassDepth
            (timeView as? DepthClockView)?.scene = null
        }
        backdrop.reload(showNow = depthChanged || app.settings.glassDepth || app.settings.glassLayout == "oled")
    }

    override fun onStart() {
        super.onStart()
        val clockFilter = IntentFilter()
        clockFilter.addAction(Intent.ACTION_TIME_TICK)
        clockFilter.addAction(Intent.ACTION_TIME_CHANGED)
        clockFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED)
        registerReceiver(clockReceiver, clockFilter)
        renderClock()
        updateUnvrslDim()
        // The dock and the weather from last time are still on screen: check
        // them without holding up the first frame, and redraw only what changed.
        refreshDockQuietly()
        backdrop.start()
        refreshWeather(redrawUnchanged = false)
        nowPlaying.start()
        tvInputManager?.registerCallback(inputCallback, handler)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        HomeScreenState.inFront = true
        // The clock may have been changed in the TV's settings, or Glass Home allowed to set it.
        SystemClockFormat.sync(this, app.settings)
        updateUnvrslDim()
        renderClock()
        app.updater.onNews = { askAboutUpdate() }
        handler.postDelayed(updateQuestion, UPDATE_QUESTION_DELAY_MS)
        // For scripts/measure/home-key.sh: the first frame after Glass Home came in front.
        Choreographer.getInstance().postFrameCallback {
            Log.i(HomeOverrideService.TIMING_TAG, "home shown " + SystemClock.uptimeMillis())
        }
    }

    override fun onPause() {
        consumeControlDown = false
        consumeControlUp = false
        HomeScreenState.inFront = false
        app.updater.onNews = null
        handler.removeCallbacks(updateQuestion)
        super.onPause()
    }

    private val updateQuestion = Runnable { askAboutUpdate() }

    /**
     * A downloaded update: ask on the home screen (never while a menu is open),
     * or show Android's own question for an install already said yes to.
     */
    private fun askAboutUpdate() {
        if (isFinishing || overlays.isOpen) {
            return
        }
        if (app.updater.showWaitingConfirmation(this)) {
            return
        }
        val version = app.updater.versionToOffer(System.currentTimeMillis()) ?: return
        val updater = app.updater
        overlays.openUpdateOffer(
            version,
            onInstall = { updater.install(reopenHome = true) },
            onLater = { updater.later(System.currentTimeMillis()) },
            onSkip = { updater.skip() },
        )
    }

    /** Another app is in front: drop the photos so the launcher holds almost no memory. */
    override fun onStop() {
        unregisterReceiver(clockReceiver)
        handler.removeCallbacks(weatherTick)
        nowPlaying.stop()
        tvInputManager?.unregisterCallback(inputCallback)
        backdrop.stop()
        if (theme == "glass") findViewById<View>(R.id.glass_dock_frame).setBackgroundResource(R.drawable.glass_panel)
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        backdrop.shutdown()
        app.server.onPhotosChanged = null
        app.server.onIconsChanged = null
        app.server.onWeatherChanged = null
        app.server.onSettingsChanged = null
        app.server.onRemoteCommand = null
        // The sign-in guard lives as long as the app: don't let it keep this
        // screen. A newer home screen may already have set its own.
        if (app.server.signInGuard.onCodeChanged === codeChanged) {
            app.server.signInGuard.onCodeChanged = null
        }
        weatherLoader.shutdown()
        dockLoader.shutdown()
        fxLoader.shutdown()
        super.onDestroy()
    }

    /**
     * Themes use different layouts where the same id can be a different view
     * class (the dock scrolls sideways in most themes, up and down in Postcard).
     * Restoring the old layout's state into the new one crashes, and a home
     * screen has nothing worth restoring, so view state is not kept.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.remove("android:viewHierarchyState")
    }

    /** Home pressed while already home: close any overlay and go back to the first tile. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        overlays.close()
        focusedKey = null
        dockScroll.scrollTo(0, 0)
        focusDock()
    }

    /**
     * Back closes an overlay; on the home screen itself it does nothing.
     * The red, green, yellow and blue buttons open the tile assigned to them.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            UnvrslToolsActivity.handleTvSettingsKey(this, event.keyCode)
        ) return true
        if (theme == "glass" && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (consumeControlDown) {
                if (event.action == KeyEvent.ACTION_UP) consumeControlDown = false
                return true
            }
            if (!overlays.isOpen && currentFocus?.parent == dock && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                consumeControlDown = true
                if (app.settings.bottomStrip) findViewById<LinearLayout>(R.id.glass_quick_strip).getChildAt(0)?.requestFocus()
                else overlays.openUnvrslControls()
                return true
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (consumeControlUp) {
                if (event.action == KeyEvent.ACTION_UP) consumeControlUp = false
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && overlays.isControlTop(currentFocus)) {
                consumeControlUp = true
                overlays.close()
                return true
            }
        }
        val color = buttonColor(event.keyCode)
        if (color != null) {
            if (event.action == KeyEvent.ACTION_UP && !overlays.isOpen) {
                openButtonTarget(color)
            }
            return true
        }
        val isBack = event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE
        if (!isBack) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP && overlays.isOpen) {
            overlays.back()
        }
        return true
    }

    private fun buttonColor(keyCode: Int): String? {
        return when (keyCode) {
            KeyEvent.KEYCODE_PROG_RED -> "red"
            KeyEvent.KEYCODE_PROG_GREEN -> "green"
            KeyEvent.KEYCODE_PROG_YELLOW -> "yellow"
            KeyEvent.KEYCODE_PROG_BLUE -> "blue"
            else -> null
        }
    }

    private fun openButtonTarget(color: String) {
        val key = app.settings.buttonTarget(color)
        if (key == null) {
            val colorName = I18n.t("tv.color.$color")
            Toast.makeText(this, I18n.t("tv.button_empty", "color" to colorName), Toast.LENGTH_LONG).show()
            return
        }
        for (item in app.catalog.everyItem()) {
            if (item.key == key) {
                open(item)
                return
            }
        }
    }

    // ---------- theme and fonts ----------

    private fun applyFonts() {
        val font = app.settings.clockFont
        timeView.typeface = Fonts.clock(this, font)
        val height = resources.configuration.screenHeightDp
        val maxSize = (minOf(app.settings.glassSize, (height * .34f).toInt()) * Fonts.clockScale(font)).toInt().coerceAtLeast(32)
        timeView.setAutoSizeTextTypeUniformWithConfiguration(32, maxSize, 2, TypedValue.COMPLEX_UNIT_SP)
        timeView.layoutParams = (timeView.layoutParams as LinearLayout.LayoutParams).apply {
            this.height = dp((height * .39f).toInt().coerceAtLeast(90))
            weight = 0f
        }
        dateView.typeface = TypefaceForInterface()
        weatherView.typeface = TypefaceForInterface()
    }

    private fun TypefaceForInterface() = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)

    // ---------- clock and night mode ----------

    private fun renderClock() {
        val now = Calendar.getInstance()
        val use24Hours = when (app.settings.clockFormat) {
            "24" -> true
            "12" -> false
            else -> DateFormat.is24HourFormat(this)
        }
        val pattern = if (use24Hours) "HH:mm" else "h:mm"
        setTextIfChanged(timeView, DateFormat.format(pattern, now).toString())

        setTextIfChanged(dateView, formatDate(now, app.settings.dateFormat).toString())

        applyNightMode(app.settings.isNight(now))
        refreshGlassWidgets()
    }

    private fun applyClockTone() {
        if (theme != "glass") return
        val dark = when (app.settings.glassTone) {
            "white" -> false
            "dark" -> true
            else -> clockTone > 0.78f
        }
        val color = if (app.settings.glassLayout == "oled") 0xFFD0D0D0.toInt() else if (dark) 0xFF14212C.toInt() else Color.WHITE
        timeView.setTextColor(color)
        dateView.setTextColor(color)
        val shadow = if (dark) 0x20FFFFFF else 0x60000000
        timeView.setShadowLayer(dp(8).toFloat(), 0f, dp(1).toFloat(), shadow)
        dateView.setShadowLayer(dp(5).toFloat(), 0f, dp(1).toFloat(), shadow)
    }

    private fun refreshGlassWidgets() {
        if (theme != "glass") return
        val info = findViewById<LinearLayout>(R.id.glass_info)
        val composition = findViewById<LinearLayout>(R.id.glass_composition)
        val clock = findViewById<LinearLayout>(R.id.glass_clock)
        val note = findViewById<TextView>(R.id.glass_notes)
        val fx = findViewById<TextView>(R.id.glass_fx)
        val weatherCaption = findViewById<TextView>(R.id.glass_weather_caption)
        applyClockTone()
        val scene = currentScene()
        val layout = if (scene in listOf(1, 3, 4)) "minimal" else app.settings.glassLayout
        fun decorate(view: TextView, key: String) {
            val style = app.settings.glassStyle(key)
            if (view.hasFocus() || view.tag == style) return
            view.tag = style
            when (style) {
                "glass" -> view.setBackgroundResource(R.drawable.glass_panel)
                "solid" -> view.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xD91A232C.toInt()); cornerRadius = dp(18).toFloat()
                }
                else -> view.background = null
            }
            val padding = if (style == "bare") 0 else dp(10)
            view.setPadding(padding, padding, padding, padding)
        }
        decorate(weatherView, "weather")
        decorate(note, "notes")
        decorate(fx, "fx")
        fun position(key: String) = GlassComposition.place(layout, app.settings.glassPlace(key))
        fun home(key: String) = position(key) in listOf("left", "right", "bottom")
        val notes = if ((0..3).any { localData.contains("note$it") })
            (0..3).mapNotNull { localData.getString("note$it", "")?.trim()?.takeIf(String::isNotEmpty) }
        else listOfNotNull(localData.getString("note", "")?.trim()?.takeIf(String::isNotEmpty))
        setTextIfChanged(note, notes.joinToString("\n").take(360).ifBlank { "Добавить заметку" })
        note.visibility = if (home("notes") && notes.isNotEmpty()) View.VISIBLE else View.GONE
        val fxRaw = localData.getString("fxData", "").orEmpty()
        setTextIfChanged(fx, if (fxRaw.isBlank()) "Курсы валют · нет данных" else
            fxRaw.lineSequence().take(3).joinToString("\n") + if (localData.getString("fxError", "").orEmpty().isNotEmpty()) "\nКэш" else "")
        fx.visibility = if (home("fx")) View.VISIBLE else View.GONE
        val weatherShown = home("weather") && app.weather.enabled && app.weather.cached(true) != null
        weatherView.visibility = if (weatherShown) View.VISIBLE else View.GONE
        weatherCaption.visibility = weatherView.visibility
        if (weatherShown) {
            val reading = app.weather.cached(true)
            if (reading != null) setTextIfChanged(weatherCaption, app.weather.place()?.name?.substringBefore(",").orEmpty() + " · " + reading.description + if (!app.weather.isFresh()) " · " + DateFormat.format("dd.MM HH:mm", app.weather.cachedAt()) else "")
        }
        weatherWeek?.visibility = View.GONE
        weatherGroup.visibility = weatherView.visibility
        val right = findViewById<LinearLayout>(R.id.glass_info_right)
        val bottom = findViewById<LinearLayout>(R.id.glass_info_bottom)
        val groups = mapOf("weather" to weatherGroup, "fx" to fx, "notes" to note)
        val ordered = app.settings.glassOrder.split(",")
        val signature = ordered.joinToString("|") { "$it:${position(it)}" }
        if (signature != widgetArrangement) {
            widgetArrangement = signature
            val focus = currentFocus
            arrangingWidgets = true
            try {
                for (view in groups.values) (view.parent as? ViewGroup)?.removeView(view)
                for (key in ordered) {
                    val view = groups.getValue(key)
                    val target = when (position(key)) { "right" -> right; "bottom" -> bottom; else -> info }
                    val horizontal = target === bottom
                    val params = LinearLayout.LayoutParams(if (horizontal) 0 else -1, -2, if (horizontal) 1f else 0f)
                    if (horizontal) params.setMargins(dp(8), dp(3), dp(8), dp(3))
                    else params.setMargins(0, dp(7), 0, dp(7))
                    target.addView(view, params)
                }
            } finally { arrangingWidgets = false }
            if (::overlays.isInitialized && !overlays.isOpen && focus?.visibility == View.VISIBLE && focus.isFocusable) focus.requestFocus()
        }
        for (column in listOf(info, right, bottom)) {
            column.visibility = if ((0 until column.childCount).any { column.getChildAt(it).visibility == View.VISIBLE }) View.VISIBLE else View.GONE
        }
        val anchor = GlassComposition.clock(layout, app.settings.clockPosition)
        val ambient = layout == "ambient"
        val oled = layout == "oled"
        findViewById<View>(R.id.photos).visibility = if (oled) View.INVISIBLE else View.VISIBLE
        val geometry = "$layout|$anchor|${bottom.visibility}|${app.settings.glassSize}|${app.settings.clockFont}|${app.settings.bottomStrip}"
        if (geometry != clockGeometry) {
            clockGeometry = geometry
            val h = resources.configuration.screenHeightDp
            val maxSize = if (ambient) 48 else minOf(app.settings.glassSize, (h * if (bottom.visibility == View.VISIBLE) .25f else .34f).toInt())
            val fontSize = (maxSize * Fonts.clockScale(app.settings.clockFont)).toInt().coerceAtLeast(32)
            timeView.setAutoSizeTextTypeUniformWithConfiguration(24, fontSize, 2, TypedValue.COMPLEX_UNIT_SP)
            timeView.layoutParams = (timeView.layoutParams as LinearLayout.LayoutParams).apply { height = dp(if (ambient) 60 else (h * if (bottom.visibility == View.VISIBLE) .30f else .39f).toInt()); weight = 0f }
            val gravity = when (anchor) { "left" -> Gravity.START; "right" -> Gravity.END; else -> Gravity.CENTER_HORIZONTAL }
            timeView.gravity = gravity or Gravity.CENTER_VERTICAL
            dateView.gravity = gravity or Gravity.CENTER_VERTICAL
            clock.gravity = gravity or if (ambient) Gravity.TOP else Gravity.CENTER_VERTICAL
            clock.setPadding(dp(8), dp(if (ambient) 12 else 0), dp(8), 0)
            for ((id, base) in listOf(R.id.glass_canvas to 116, R.id.glass_dock_frame to 28, R.id.dock_label to 105)) {
                val view = findViewById<View>(id)
                val p = view.layoutParams as FrameLayout.LayoutParams
                p.bottomMargin = dp(base + if (app.settings.bottomStrip) 36 else 0)
                view.layoutParams = p
            }
            findViewById<View>(R.id.glass_quick_strip).visibility = if (app.settings.bottomStrip) View.VISIBLE else View.GONE
            findViewById<View>(R.id.glass_handle).visibility = if (app.settings.bottomStrip) View.GONE else View.VISIBLE
        }
        // Depth clipping assumes a centered glyph; keep manually aligned and OLED clocks legible.
        if (anchor != "center" || oled || ambient) (timeView as? DepthClockView)?.scene = null
        if (oled) {
            val minute = Calendar.getInstance().get(Calendar.MINUTE)
            clock.translationX = dp((minute % 5) - 2).toFloat()
            clock.translationY = dp(((minute / 5) % 5) - 2).toFloat()
        } else { clock.translationX = 0f; clock.translationY = 0f }
        val fxWanted = app.settings.glassPlace("fx") == "center" || home("fx")
        if (HomeScreenState.inFront && fxWanted && !fxBusy && !fxLoader.isShutdown &&
            System.currentTimeMillis() - localData.getLong("fxTime", 0) >= 6 * 60 * 60_000L &&
            (fxAttempt == 0L || SystemClock.elapsedRealtime() - fxAttempt >= 5 * 60_000L)) {
            fxAttempt = SystemClock.elapsedRealtime()
            fxBusy = true
            val pairs = WidgetData.pairs(localData)
            fxLoader.execute {
                val value = runCatching { WidgetData.fx(pairs) }.getOrNull()
                runOnUiThread {
                    fxBusy = false
                    if (!isDestroyed && pairs == WidgetData.pairs(localData)) {
                        val editor = localData.edit()
                        if (value == null) editor.putString("fxError", "Нет сети или данных")
                        else editor.putString("fxData", value).putLong("fxTime", System.currentTimeMillis()).remove("fxError")
                        editor.apply()
                        refreshGlassWidgets()
                    }
                }
            }
        }
    }

    private fun currentScene(): Int {
        val chosen = localData.getInt("scene", 0).coerceIn(0, 4)
        if (!localData.getBoolean("autoScenes", false)) return chosen
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            hour >= 22 || hour < 6 -> 3
            hour < 10 -> 2
            hour >= 19 -> 1
            hour >= 16 -> 4
            else -> chosen
        }
    }

    private fun formatDate(now: Calendar, format: String): String {
        return DateText.format(now, format)
    }

    /** Evenings: a warm veil over the photos and a dimmer clock. */
    private fun applyNightMode(isNight: Boolean) {
        val shadeAlpha = when (currentScene()) {
            1 -> .35f
            3 -> .50f
            else -> if (isNight) .10f else 0f
        }
        val textAlpha = 1f
        if (nightShade.alpha != shadeAlpha) {
            nightShade.animate().alpha(shadeAlpha).setDuration(2_000).start()
        }
        timeView.alpha = textAlpha
        dateView.alpha = textAlpha
        weatherView.alpha = textAlpha
        weatherWeek?.alpha = textAlpha
    }

    // ---------- now playing ----------

    private fun showTrack(track: Track?) {
        if (track == null) {
            nowPlayingView.visibility = View.GONE
            nowPlayingArt.setImageDrawable(null)
            musicTint.animate().alpha(0f).setDuration(1_200).start()
            return
        }
        nowPlayingTitle.text = track.title
        nowPlayingArtist.text = track.artist
        val art = track.art
        if (art != null) {
            nowPlayingArt.setImageBitmap(art)
            nowPlayingArt.visibility = View.VISIBLE
            musicTint.setBackgroundColor(averageColor(art))
            musicTint.animate().alpha(MUSIC_TINT_ALPHA).setDuration(1_200).start()
        } else {
            nowPlayingArt.visibility = View.GONE
            musicTint.animate().alpha(0f).setDuration(1_200).start()
        }
        nowPlayingView.visibility = View.VISIBLE
    }

    /** The album art's average colour, darkened so white text stays readable. */
    private fun averageColor(art: Bitmap): Int {
        val onePixel = Bitmap.createScaledBitmap(art, 1, 1, true)
        val color = onePixel.getPixel(0, 0)
        if (onePixel !== art) {
            onePixel.recycle()
        }
        val red = (color shr 16 and 0xFF) / 2
        val green = (color shr 8 and 0xFF) / 2
        val blue = (color and 0xFF) / 2
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    // ---------- weather ----------

    /**
     * Shows the cached weather at once, then fetches fresh weather in the
     * background; repeats every 30 minutes. With [redrawUnchanged] false,
     * weather already on screen is left alone.
     */
    private fun refreshWeather(redrawUnchanged: Boolean = true) {
        // A change from the phone can arrive just after this screen was closed.
        if (isDestroyed) {
            return
        }
        if (redrawUnchanged) {
            shownWeather = null
        }
        handler.removeCallbacks(weatherTick)
        val weather = app.weather
        if (!weather.enabled || weather.place() == null || (theme == "glass" && app.settings.glassPlace("weather") == "off")) {
            shownWeather = null
            weatherView.visibility = View.GONE
            weatherWeek?.visibility = View.GONE
            refreshGlassWidgets()
            showCaptionWithCredit()
            return
        }
        val cached = weather.cached(theme == "glass")
        if (cached != null) {
            showWeather(cached)
        }
        // Back on the home screen (redrawUnchanged false) with a recent reading:
        // no network, the regular tick fetches the next one.
        if (!redrawUnchanged && cached != null && weather.isFresh()) {
            val wait = Weather.nextFetchIn(weather.cachedAt(), System.currentTimeMillis(), WEATHER_EVERY_MS)
            handler.postDelayed(weatherTick, wait)
            return
        }
        weatherLoader.execute {
            val fresh = weather.fetch()
            runOnUiThread {
                if (!isDestroyed && fresh != null && weather.enabled) {
                    showWeather(fresh)
                }
            }
        }
        handler.postDelayed(weatherTick, WEATHER_EVERY_MS)
    }

    /**
     * Weather styles: next to the date as text ("line"), icon and temperature
     * ("compact") or temperature only ("minimal"); large in the top right corner
     * ("corner"), with three days ahead ("forecast"). Themes without room in the
     * corner (Glass, Postcard) show the corner styles as "line".
     */
    private fun showWeather(now: WeatherNow) {
        val place = app.weather.place() ?: return
        val shown = ShownWeather(now, app.settings.weatherStyle, place.name, I18n.language)
        if (shown == shownWeather) {
            return
        }
        shownWeather = shown
        // "Porto, Portugal" -> "Porto"
        val city = place.name.substringBefore(",")
        val spoken = I18n.t("weather.line", "temperature" to now.temperature, "description" to now.description, "city" to city) +
            " " + I18n.t("weather.spoken_credit")
        val iconResource = WeatherIcons.forCode(now.code, now.isDay)

        weatherView.text = "${now.temperature}°"
        setLeadingIcon(weatherView, if (app.settings.weatherStyle == "minimal") null else iconResource)
        weatherView.contentDescription = spoken
        findViewById<TextView>(R.id.glass_weather_caption).text = "$city · ${now.description}"
        refreshGlassWidgets()
        showCaptionWithCredit()
    }

    /** An icon before the text, as tall as the text and in its colour. */
    private fun setLeadingIcon(view: TextView, resource: Int?) {
        if (resource == null) {
            view.setCompoundDrawablesRelative(null, null, null, null)
            return
        }
        val icon = getDrawable(resource)?.mutate() ?: return
        val size = (view.textSize * 1.05f).toInt()
        icon.setBounds(0, 0, size, size)
        icon.setTint(view.currentTextColor)
        view.setCompoundDrawablesRelative(icon, null, null, null)
        view.compoundDrawablePadding = dp(6)
    }

    private var caption = ""

    private fun showCaption(wallpaper: Wallpaper) {
        // "The Twelve Apostles, Great Ocean Road, Victoria" -> two lines.
        caption = wallpaper.caption.replaceFirst(", ", ",\n")
        showCaptionWithCredit()
    }

    /** The photo's place, plus the Open-Meteo credit (CC BY 4.0) while weather shows. */
    private fun showCaptionWithCredit() {
        // The week panel credits Open-Meteo itself.
        val weatherShown = weatherView.visibility == View.VISIBLE
        if (!weatherShown) {
            placeView.text = caption
            return
        }
        if (caption.isEmpty()) {
            placeView.text = I18n.t("weather.credit")
        } else {
            placeView.text = caption + "\n" + I18n.t("weather.credit")
        }
    }

    // ---------- dock ----------

    private fun rebuildDock() {
        dockGeneration += 1
        showDock(app.catalog.dockItems())
    }

    /**
     * Reads the dock in the background and rebuilds the tiles only when an
     * app or an HDMI device came, went, was renamed or switched on or off.
     * Changes made through Glass Home itself rebuild straight away instead.
     */
    private fun refreshDockQuietly() {
        if (dock.childCount == 0) {
            // A new screen (the TV may close the home screen in the background):
            // show the dock from last time at once, then check it like below.
            // The very first start has no dock yet: the clock, the date and the
            // photo come first and the tiles a moment later, rather than the
            // whole screen waiting for every app's name and icon.
            val last = app.lastDock
            if (last != null) {
                showDock(last)
            }
        }
        dockGeneration += 1
        val generation = dockGeneration
        dockLoader.execute {
            val fresh = app.catalog.dockItems()
            runOnUiThread {
                if (generation == dockGeneration && !isDestroyed && !DockItems.sameTiles(fresh, items)) {
                    showDock(fresh)
                }
                if (!reportedFullyDrawn && !isDestroyed) {
                    // "Fully drawn" in the log: the start until the tiles are there too.
                    reportedFullyDrawn = true
                    reportFullyDrawn()
                }
            }
        }
    }

    private fun showDock(fresh: List<DockItem>) {
        items = fresh
        app.lastDock = fresh
        dock.removeAllViews()
        val wordFont = Fonts.clock(this, app.settings.clockFont)
        tiles.wide = app.settings.dockFormat == "wide"
        val tileWidth = if (tiles.wide) DockTiles.GLASS_TILE_WIDTH else 56
        val dockSlots = ((resources.configuration.screenWidthDp - 136) / (tileWidth + 10)).coerceIn(2, 9)
        val dockItems = items.filter { it.key != AppCatalog.SETTINGS_KEY }.take(dockSlots - 1)
        for (item in dockItems) {
            val tile = tiles.make(item, wordFont)
            tile.setOnClickListener { open(item) }
            tile.setOnLongClickListener {
                overlays.openTileMenu(item, items.indexOf(item), items.size)
                true
            }
            dock.addView(tile)
        }
        val grid = getDrawable(R.drawable.apps_grid)
        val all = DockItem("unvrsl:all-apps", "Все приложения", null, null, grid, grid)
        val library = tiles.make(all, wordFont)
        library.setOnClickListener { overlays.openAppLibrary(items, ::open) }
        dock.addView(library)
        focusDock()
    }

    private fun focusDock() {
        if (overlays.isOpen || dock.childCount == 0) {
            return
        }
        var target: View = dock.getChildAt(0)
        for (index in 0 until dock.childCount) {
            val child = dock.getChildAt(index)
            if (child.tag == focusedKey) {
                target = child
            }
        }
        target.requestFocus()
    }

    private fun applyGlassStrength() {
        findViewById<View>(R.id.glass_dock_frame).background?.alpha = (app.settings.glassStrength * 255 / 100)
    }

    private fun setupQuickStrip() {
        val strip = findViewById<LinearLayout>(R.id.glass_quick_strip)
        for ((label, glyph, action) in listOf(
            Triple("VPN", R.drawable.cc_vpn, { overlays.openQuickPage(UnvrslToolsActivity.VPN_TOGGLE) }),
            Triple("Wi-Fi", R.drawable.cc_wifi, { overlays.openQuickPage(UnvrslToolsActivity.WIFI) }),
            Triple("ТВ", R.drawable.cc_settings, { overlays.openQuickPage(UnvrslToolsActivity.TV_SETTINGS) }),
            Triple("Управление", R.drawable.cc_scenes, { overlays.openUnvrslControls() }),
            Triple("Оболочка", R.drawable.cc_settings, { overlays.openUnvrslTools() })
        )) {
            val button = TextView(this).apply {
                text = label; setTextColor(Color.WHITE); textSize = 14f
                gravity = Gravity.CENTER; isFocusable = true; isClickable = true
                setBackgroundResource(R.drawable.control_tile)
                val icon = this@MainActivity.getDrawable(glyph)?.mutate()
                icon?.setBounds(0, 0, dp(17), dp(17))
                setCompoundDrawablesRelative(icon, null, null, null); compoundDrawablePadding = dp(6)
                setPadding(dp(10), 0, dp(10), 0)
                setOnClickListener { action() }
            }
            strip.addView(button, LinearLayout.LayoutParams(-2, dp(34)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
    }

    private fun updateUnvrslDim() {
        val settings = getSharedPreferences("unvrsl_tv", MODE_PRIVATE)
        unvrslShade.setBackgroundColor(Color.argb(settings.getInt("dim", 0).coerceIn(0, 204), 0, 0, 0))
    }

    private fun alignGlassLabel() {
        if (theme != "glass") return
        val label = dockLabel ?: return
        val tile = dock.findViewWithTag<View>(focusedKey) ?: return
        val rail = findViewById<View>(R.id.glass_dock_frame)
        val root = findViewById<View>(R.id.root)
        val rootLocation = IntArray(2)
        val tileLocation = IntArray(2)
        root.getLocationInWindow(rootLocation)
        tile.getLocationInWindow(tileLocation)
        val centered = tileLocation[0] - rootLocation[0] + (tile.width - label.width) / 2f
        val right = maxOf(rail.left, rail.right - label.width)
        label.translationX = centered.coerceIn(rail.left.toFloat(), right.toFloat()) - label.left
    }

    private fun open(item: DockItem) {
        if (item.key == AppCatalog.SETTINGS_KEY) {
            overlays.openUnvrslTools()
            return
        }
        val opened = app.catalog.open(item)
        if (!opened) {
            Toast.makeText(this, I18n.t("tv.could_not_open", "app" to item.label), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- helpers ----------

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        val flags = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        // Setting the same flags again still lays the whole screen out again.
        if (window.decorView.systemUiVisibility != flags) {
            window.decorView.systemUiVisibility = flags
        }
    }

    /** A new text, even an equal one, makes a large serif TextView measure itself again. */
    private fun setTextIfChanged(view: TextView, text: String) {
        if (view.text.toString() != text) {
            view.text = text
        }
    }

    companion object {
        /** The update question waits for the home screen to settle after it comes in front. */
        private const val UPDATE_QUESTION_DELAY_MS = 1500L

        /** The layout of each theme in HomeSettings.THEMES. */
        val THEME_LAYOUTS = mapOf("glass" to R.layout.home_glass)

        private const val WEATHER_EVERY_MS = 30 * 60_000L
        private const val PHOTOS_SETTLE_MS = 3_000L
        private const val MUSIC_TINT_ALPHA = 0.45f

    }
}
