package com.glasshome.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.unvrsl.tv.UnvrslToolsActivity

/**
 * Panels over the home screen: the tile menu (hold OK), the wallpaper picker
 * and the "photos from your phone" instructions. Only one is open at a time.
 */
class Overlays(
    private val activity: Activity,
    private val container: FrameLayout,
    private val app: GlassHomeApp,
) {
    var onOpened: () -> Unit = {}
    var onClosed: () -> Unit = {}
    var onWallpaperChanged: () -> Unit = {}
    var onDockChanged: () -> Unit = {}
    var onUnvrslDimChanged: () -> Unit = {}
    var onGlassSettingsChanged: () -> Unit = {}
    var onAppLibraryRequested: () -> Unit = {}

    private val handler = Handler(Looper.getMainLooper())
    private val thumbLoader = Background.executor("glasshome-thumbs")
    private val thumbs = ArrayList<Bitmap>()
    private var generation = 0
    private var showingPhoneInfo = false
    private var onBack: (() -> Unit)? = null
    private val controlTop = mutableListOf<View>()
    private val homePage: View get() = activity.findViewById(R.id.glass_home_page)
    private var controlPage: View? = null
    private var returningHome = false

    /** Both full-screen pages move by the same distance, like a vertical page scroll. */
    fun returnFromControlPage() {
        val page = controlPage ?: run { close(); return }
        if (returningHome) return
        returningHome = true
        val ticket = generation
        val distance = container.height.coerceAtLeast(1).toFloat()
        homePage.animate().cancel()
        page.animate().cancel()
        homePage.animate().translationY(0f).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        page.animate().translationY(distance).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction { if (generation == ticket && controlPage === page) close() }.start()
    }
    fun isControlTop(view: View?) = view != null && isOpen && view in controlTop
    fun openQuickPage(page: String) = openUnvrslPage(page)

    /** While the update question is open and nothing was picked: closing it counts as "Later". */
    private var updateLater: (() -> Unit)? = null

    val isOpen: Boolean
        get() = container.visibility == View.VISIBLE

    fun openUnvrslTools() {
        settingsPage("Настройки UNVRSL TV", null,
            "Центр управления" to ::openUnvrslControls,
            "Главный экран" to ::openCompositionSettings,
            "Экран и обои" to ::openDisplaySettings,
            "Часы и погода" to ::openClockSettings,
            "Приложения и пульт" to ::openDockSettings,
            "Подключения и телефон" to ::openConnectionSettings,
            "Виджеты, заметки и файлы" to ::openDataSettings,
            "Обслуживание" to ::openMaintenanceSettings)
    }

    fun back() {
        if (controlPage != null) {
            returnFromControlPage()
            return
        }
        val goBack = onBack
        if (goBack == null) close() else goBack()
    }

    private fun settingsPage(title: String, back: (() -> Unit)?, vararg actions: Pair<String, () -> Unit>) {
        val panel = newPanel(title)
        val isRoot = back == null
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (isRoot) {
            val descriptions = listOf("Виджеты и быстрые действия", "Композиция, Dock и виджеты",
                "Фотографии и оформление", "Шрифт, время и прогноз", "Плитки и кнопки пульта",
                "Сеть, VPN и мобильный доступ", "Данные и локальные файлы", "Обновления и диагностика")
            val icons = listOf(R.drawable.cc_scenes, R.drawable.apps_grid, R.drawable.cc_scenes,
                R.drawable.cc_scenes, R.drawable.apps_grid, R.drawable.cc_wifi, R.drawable.cc_phone, R.drawable.cc_settings)
            val columns = if (activity.resources.configuration.screenWidthDp >= 700) 2 else 1
            for ((rowIndex, entries) in actions.toList().chunked(columns).withIndex()) {
                val row = LinearLayout(activity)
                for ((column, entry) in entries.withIndex()) {
                    val index = rowIndex * columns + column
                    val tile = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(20), dp(12), dp(18), dp(12))
                        setBackgroundResource(R.drawable.control_tile)
                        isFocusable = true; isClickable = true
                        contentDescription = entry.first
                        setOnClickListener { entry.second() }
                    }
                    val label = newText(entry.first, 19f, 0xFFFFFFFF.toInt())
                    label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    val icon = activity.getDrawable(icons[index])?.mutate()
                    icon?.setBounds(0, 0, dp(22), dp(22))
                    label.setCompoundDrawablesRelative(icon, null, null, null)
                    label.compoundDrawablePadding = dp(12)
                    tile.addView(label)
                    val sub = newText(descriptions[index], 14f, 0xBFFFFFFF.toInt())
                    sub.setPadding(dp(34), dp(4), 0, 0)
                    tile.addView(sub)
                    row.addView(tile, LinearLayout.LayoutParams(0, dp(76), 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
                repeat(columns - entries.size) { row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f)) }
                body.addView(row)
            }
        } else {
            for ((label, action) in actions) {
                val item = addAction(body, label, action)
                item.minHeight = dp(50)
                item.gravity = Gravity.CENTER_VERTICAL
                item.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
            }
        }
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        show(panel, Gravity.CENTER, true)
        panel.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER).apply {
            setMargins(dp(32), dp(24), dp(32), dp(24))
        }
        onBack = back
    }

    private fun openCompositionSettings() {
        val settings = app.settings
        val destinations = listOf("home" to "Автоматически по композиции", "left" to "Слева", "right" to "Справа", "bottom" to "Под часами", "center" to "Скрытая нижняя панель", "off" to "Скрыть везде")
        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "Композиция" to {
                glassChoices("Композиция", ::openCompositionSettings, settings.glassLayout,
                    listOf("split" to "Studio Left", "right" to "Studio Right", "center" to "Compact", "minimal" to "Cinema", "ambient" to "Ambient", "oled" to "OLED")) { settings.glassLayout = it }
            },
            "Положение часов" to {
                glassChoices("Положение часов", ::openCompositionSettings, settings.clockPosition,
                    listOf("auto" to "Авто", "left" to "Слева", "center" to "Центр", "right" to "Справа")) { settings.clockPosition = it }
            },
            "Формат Dock" to {
                glassChoices("Формат Dock", ::openCompositionSettings, settings.dockFormat,
                    listOf("wide" to "Широкие", "square" to "Квадратные")) { settings.dockFormat = it }
            },
            "Интенсивность стекла" to {
                glassChoices("Интенсивность стекла", ::openCompositionSettings, settings.glassStrength.toString(),
                    listOf(0, 25, 50, 65, 80, 100).map { it.toString() to "$it%" }) { settings.glassStrength = it.toInt() }
            },
            "Нижняя панель · ${if (settings.bottomStrip) "показана" else "скрыта"}" to {
                settings.bottomStrip = !settings.bottomStrip
                onGlassSettingsChanged()
                openCompositionSettings()
            },
            "Глубина обоев · ${onOff(settings.glassDepth)}" to {
                settings.glassDepth = !settings.glassDepth
                onGlassSettingsChanged()
                openCompositionSettings()
            },
            "Порядок виджетов" to {
                val names = mapOf("weather" to "Погода", "fx" to "Валюты", "notes" to "Заметки")
                glassChoices("Порядок виджетов", ::openCompositionSettings, settings.glassOrder,
                    HomeSettings.GLASS_ORDERS.map { order -> order to order.split(",").joinToString(" · ") { names[it].orEmpty() } }) { settings.glassOrder = it }
            },
            "Цвет часов" to {
                glassChoices("Цвет часов", ::openCompositionSettings, settings.glassTone,
                    listOf("auto" to "Автоматически", "white" to "Белый", "dark" to "Чёрный")) { settings.glassTone = it }
            },
            "Размер часов" to {
                glassChoices("Размер часов", ::openCompositionSettings, settings.glassSize.toString(),
                    listOf(100, 120, 140, 160, 180, 200, 240, 280).map { it.toString() to "$it sp" }) { settings.glassSize = it.toInt() }
            })
        for ((key, name) in listOf("weather" to "Погода", "fx" to "Валюты", "notes" to "Заметки")) {
            actions.add(name to {
                glassChoices(name, ::openCompositionSettings, settings.glassPlace(key), destinations) { settings.setGlassPlace(key, it) }
            })
            actions.add("Фон · $name" to {
                glassChoices("Фон · $name", ::openCompositionSettings, settings.glassStyle(key),
                    listOf("bare" to "Без фона", "glass" to "Стекло", "solid" to "Матовый")) { settings.setGlassStyle(key, it) }
            })
        }
        settingsPage("Главный экран · Glass", ::openUnvrslTools, *actions.toTypedArray())
    }

    private fun openDisplaySettings() {
        val settings = app.settings
        settingsPage("Экран и обои", ::openUnvrslTools,
            "Выбрать обои" to {
                openWallpaperPicker()
                onBack = ::openDisplaySettings
            },
            "Плавное движение фото · ${onOff(settings.photoMotion)}" to {
                settings.photoMotion = !settings.photoMotion
                onGlassSettingsChanged()
                openDisplaySettings()
            },
            "Интервал смены фото · ${settings.photoIntervalSeconds} с" to {
                glassChoices("Интервал смены фото", ::openDisplaySettings,
                    settings.photoIntervalSeconds.toString(),
                    listOf(15, 30, 45, 60, 120, 300, 600).map { it.toString() to "$it с" }) {
                    settings.photoIntervalSeconds = it.toInt()
                }
            },
            "Автоматический ночной режим · ${onOff(settings.nightEnabled)}" to {
                settings.nightEnabled = !settings.nightEnabled
                onGlassSettingsChanged()
                openDisplaySettings()
            },
            "Сценарии UNVRSL" to { openUnvrslPage(UnvrslToolsActivity.SCENES) },
            "Добавить свои обои с телефона" to ::openPhoneInfo,
            "Заставка телевизора" to { openSystem(android.provider.Settings.ACTION_DREAM_SETTINGS) })
    }

    private fun openClockSettings() {
        val settings = app.settings
        settingsPage("Часы и погода", ::openUnvrslTools,
            "Шрифт часов" to {
                glassChoices("Шрифт часов", ::openClockSettings, settings.clockFont, listOf(
                    "modern" to "Современный", "instrument" to "Instrument Serif", "dmserif" to "DM Serif",
                    "bebas" to "Bebas Neue", "spacemono" to "Space Mono",
                    "light" to "Light", "bold" to "Bold", "condensed" to "Condensed"
                )) { settings.clockFont = it }
            },
            "Формат времени" to {
                glassChoices("Формат времени", ::openClockSettings, settings.clockFormat,
                    listOf("24" to "24 часа", "12" to "12 часов", "auto" to "Как в системе")) {
                    settings.clockFormat = it
                }
            },
            "Формат даты" to {
                glassChoices("Формат даты", ::openClockSettings, settings.dateFormat, listOf(
                    "dmy" to "13.12.2026", "mdy" to "12/13/2026", "iso" to "2026-12-13",
                    "long" to "Воскресенье, 13 декабря", "short" to "Вс 13 дек.", "words" to "Дата словами"
                )) { settings.dateFormat = it }
            },
            "Вид прогноза" to {
                glassChoices("Вид прогноза", ::openClockSettings, settings.weatherStyle, listOf(
                    "week" to "Неделя", "forecast" to "Три дня", "corner" to "В углу",
                    "line" to "Строка", "compact" to "Значок и температура", "minimal" to "Только температура"
                )) { settings.weatherStyle = it }
            },
            "Город · ${app.weather.place()?.name ?: "не выбран"}" to ::openWeatherCity,
            "Погода · ${onOff(app.weather.enabled)}" to {
                app.weather.enabled = !app.weather.enabled
                onGlassSettingsChanged()
                openClockSettings()
            })
    }

    private fun openDockSettings(): Unit = settingsPage("Приложения и пульт", ::openUnvrslTools,
        "Все приложения и меню плиток" to { onAppLibraryRequested() },
        "Показать скрытые приложения" to {
            app.catalog.showAll()
            onDockChanged()
            openDockSettings()
        },
        "Настройка плиток и цветных кнопок" to { onAppLibraryRequested() },
        "Назначение кнопки Домой" to {
            glassChoices("Кнопка Домой", ::openDockSettings, app.settings.homeButton,
                listOf("catch" to "Открывать UNVRSL TV", "after" to "После системной оболочки")) {
                app.settings.homeButton = it
            }
        },
        "Выбрать домашнее приложение Android" to { openSystem(android.provider.Settings.ACTION_HOME_SETTINGS) },
        "Кнопка настроек телевизора" to { openUnvrslPage(UnvrslToolsActivity.REMOTE) })

    private fun openConnectionSettings(): Unit = settingsPage("Подключения и телефон", ::openUnvrslTools,
        "VPN и Smart VPN" to { openUnvrslPage(UnvrslToolsActivity.VPN) },
        "Wi-Fi" to { openUnvrslPage(UnvrslToolsActivity.WIFI) },
        "Bluetooth" to { openUnvrslPage(UnvrslToolsActivity.BLUETOOTH) },
        "Настроить оформление с телефона" to ::openPhoneInfo,
        "Расширенная сессия · файлы и ввод текста" to { openUnvrslPage(UnvrslToolsActivity.PHONE) })

    private fun openDataSettings(): Unit = settingsPage("Виджеты, заметки и файлы", ::openUnvrslTools,
        "Расположение виджетов" to ::openCompositionSettings,
        "Погода" to { openWidget("weather") },
        "Валюты" to { openWidget("fx") },
        "Заметки" to { openWidget("notes") },
        "Настроить данные и заметки" to ::openPhoneInfo,
        "Файлы и APK" to { openUnvrslPage(UnvrslToolsActivity.FILES) })

    private fun openMaintenanceSettings(): Unit = settingsPage("Обслуживание", ::openUnvrslTools,
        "Резервная копия UNVRSL" to { openUnvrslPage(UnvrslToolsActivity.BACKUP) },
        "Диагностика" to { openUnvrslPage(UnvrslToolsActivity.DIAGNOSTICS) },
        "Язык интерфейса" to {
            glassChoices("Язык", ::openMaintenanceSettings, app.settings.language,
                listOf("ru" to "Русский", "en" to "English", "by" to "Беларуская", "ua" to "Українська")) {
                app.settings.language = it
                I18n.load(activity, it)
            }
        },
        "Обновления и безопасный режим" to { openUnvrslPage(UnvrslToolsActivity.SETTINGS) })

    private fun glassChoices(
        title: String, back: () -> Unit, current: String, choices: List<Pair<String, String>>,
        apply: (String) -> Unit,
    ) {
        val actions = choices.map { (key, label) ->
            checked(label, key == current) to {
                apply(key)
                onGlassSettingsChanged()
                back()
            }
        }
        settingsPage(title, back, *actions.toTypedArray())
    }

    private fun onOff(value: Boolean) = if (value) "вкл." else "выкл."

    fun openAppLibrary(items: List<DockItem>, onLaunch: (DockItem) -> Unit) {
        val panel = newPanel("Все приложения")
        val width = (activity.resources.configuration.screenWidthDp - 112).coerceAtLeast(260)
        val columns = (width / 125).coerceIn(3, 7)
        val grid = LinearLayout(activity)
        grid.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(activity)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(grid)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        for ((rowIndex, entries) in items.chunked(columns).withIndex()) {
            val row = LinearLayout(activity)
            for ((column, item) in entries.withIndex()) {
                val tile = appLibraryTile(item)
                tile.setOnClickListener {
                    close()
                    onLaunch(item)
                }
                tile.setOnLongClickListener {
                    openTileMenu(item, rowIndex * columns + column, items.size)
                    true
                }
                val params = LinearLayout.LayoutParams(0, dp(106), 1f)
                params.setMargins(dp(4), dp(4), dp(4), dp(5))
                row.addView(tile, params)
            }
            repeat(columns - entries.size) {
                row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                })
            }
            grid.addView(row)
        }
        show(panel, Gravity.CENTER, true)
        panel.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER).apply { setMargins(dp(28), dp(24), dp(28), dp(24)) }
    }

    private fun appLibraryTile(item: DockItem): LinearLayout {
        val tile = LinearLayout(activity)
        tile.orientation = LinearLayout.VERTICAL
        tile.gravity = Gravity.CENTER
        tile.isFocusable = true
        tile.isClickable = true
        tile.contentDescription = item.label
        tile.setBackgroundResource(R.drawable.control_tile)
        val icon = ImageView(activity)
        icon.setImageDrawable(item.banner ?: item.icon)
        icon.setBackgroundResource(R.drawable.tile_clip)
        icon.clipToOutline = true
        icon.scaleType = if (item.banner != null) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        tile.addView(icon, LinearLayout.LayoutParams(-1, dp(67)).apply { setMargins(dp(8), dp(6), dp(8), 0) })
        val label = newText(item.label, 15f, 0xffe6edf2.toInt())
        label.gravity = Gravity.CENTER
        label.setSingleLine(true)
        label.ellipsize = android.text.TextUtils.TruncateAt.END
        label.setPadding(dp(6), dp(6), dp(6), 0)
        tile.addView(label, LinearLayout.LayoutParams(-1, -2))
        return tile
    }

    fun openUnvrslControls() {
        val panel = newPanel("Нижняя панель")
        panel.background = null
        panel.setPadding(dp(48), dp(28), dp(48), dp(24))
        val settings = activity.getSharedPreferences("unvrsl_tv", Activity.MODE_PRIVATE)
        val widgetSettings = app.settings
        val widgetKeys = widgetSettings.glassOrder.split(",").filter { widgetSettings.glassPlace(it) == "center" }
        if (widgetKeys.isNotEmpty()) {
            val widgetRow = LinearLayout(activity)
            widgetRow.orientation = LinearLayout.HORIZONTAL
            for (key in widgetKeys) {
                val cached = if (key == "weather" && app.weather.enabled) app.weather.cached(true) else null
                val name = when (key) { "weather" -> "Погода"; "fx" -> "Курсы валют"; else -> "Заметки" }
                val value = when (key) {
                    "weather" -> cached?.let { "${it.temperature}° · ${it.description}\n" + app.weather.place()?.name.orEmpty().substringBefore(",") +
                        if (!app.weather.isFresh()) " · кэш" else "" } ?: "Нет данных · настроить"
                    "fx" -> settings.getString("fxData", "").orEmpty().lineSequence().take(3).joinToString("\n").ifBlank { "Нет данных" } +
                        if (settings.getString("fxError", "").orEmpty().isNotBlank()) "\nКэш" else ""
                    else -> (0..3).mapNotNull { settings.getString("note$it", "")?.takeIf(String::isNotBlank) }
                        .ifEmpty { listOfNotNull(settings.getString("note", "")?.takeIf(String::isNotBlank)) }
                        .joinToString("\n").ifBlank { "Добавить заметку" }
                }
                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    isFocusable = true
                    isClickable = true
                    setBackgroundResource(R.drawable.control_tile)
                    setPadding(dp(13), dp(10), dp(13), dp(10))
                    contentDescription = "$name. $value"
                    setOnClickListener { openWidget(key, true) }
                }
                val label = newText(name, 13f, 0xBFFFFFFF.toInt())
                val body = newText(value, if (key == "weather") 21f else 17f, 0xFFFFFFFF.toInt())
                body.maxLines = 3
                body.ellipsize = android.text.TextUtils.TruncateAt.END
                body.setPadding(0, dp(5), 0, 0)
                card.addView(label, LinearLayout.LayoutParams(-1, -2))
                card.addView(body, LinearLayout.LayoutParams(-1, -2))
                widgetRow.addView(card, LinearLayout.LayoutParams(0, dp(106), 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
                controlTop.add(card)
            }
            panel.addView(widgetRow)
        }
        val vpnOn = VpnWatch.isOn(activity)
        val shortcuts = listOf(
            Triple("VPN", if (vpnOn) "Подключён" else "Выключен", UnvrslToolsActivity.VPN_TOGGLE),
            Triple("Wi-Fi", "Сеть", UnvrslToolsActivity.WIFI),
            Triple("Bluetooth", "Устройства", UnvrslToolsActivity.BLUETOOTH),
            Triple("Сценарии", "Режим экрана", UnvrslToolsActivity.SCENES),
            Triple("Пульт", "Телефон", UnvrslToolsActivity.PHONE),
            Triple("Настройки ТВ", "Система", UnvrslToolsActivity.TV_SETTINGS),
        )
        val glyphs = mapOf(
            UnvrslToolsActivity.VPN_TOGGLE to R.drawable.cc_vpn,
            UnvrslToolsActivity.WIFI to R.drawable.cc_wifi,
            UnvrslToolsActivity.BLUETOOTH to R.drawable.cc_bluetooth,
            UnvrslToolsActivity.SCENES to R.drawable.cc_scenes,
            UnvrslToolsActivity.PHONE to R.drawable.cc_phone,
            UnvrslToolsActivity.TV_SETTINGS to R.drawable.cc_settings
        )
        for ((index, group) in shortcuts.chunked(3).withIndex()) {
            val row = LinearLayout(activity)
            for ((label, subtitle, page) in group) {
                val action = addAction(row, "$label\n$subtitle") {
                    if (page == UnvrslToolsActivity.PHONE) openPhoneInfo() else openUnvrslPage(page)
                }
                if (index == 0 && widgetKeys.isEmpty()) controlTop.add(action)
                action.gravity = Gravity.CENTER_VERTICAL
                action.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
                action.setBackgroundResource(R.drawable.control_tile)
                val glyph = glyphs[page]?.let { activity.getDrawable(it)?.mutate() }
                glyph?.setBounds(0, 0, dp(24), dp(24))
                action.setCompoundDrawablesRelative(glyph, null, null, null)
                action.compoundDrawablePadding = dp(12)
                action.setPadding(dp(16), dp(8), dp(12), dp(8))
                action.layoutParams = LinearLayout.LayoutParams(0, dp(66), 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            }
            panel.addView(row)
        }
        val sliderRow = LinearLayout(activity)
        val volumePanel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val dimPanel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        sliderRow.addView(volumePanel, LinearLayout.LayoutParams(0, -2, 1f))
        sliderRow.addView(dimPanel, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(sliderRow)
        val audio = activity.getSystemService(AudioManager::class.java)
        addSlider(volumePanel, "Громкость", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { value ->
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
        }
        addSlider(dimPanel, "Затемнение фона", 204, settings.getInt("dim", 0)) { value ->
            settings.edit().putInt("dim", value).apply()
            onUnvrslDimChanged()
        }
        addAction(panel, "Настройки UNVRSL TV") { openUnvrslTools() }
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(panel, FrameLayout.LayoutParams(-1, -2))
        }
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x55202830, 0xA019222B.toInt()))
            addView(scroll, LinearLayout.LayoutParams(-1, -1))
        }
        showControlPage(page)
        onBack = null
    }

    private fun showControlPage(page: LinearLayout) {
        container.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        container.addView(page, FrameLayout.LayoutParams(-1, -1))
        controlPage = page
        returningHome = false
        container.visibility = View.VISIBLE
        onOpened()
        val distance = homePage.height.coerceAtLeast(1).toFloat()
        homePage.animate().cancel()
        homePage.translationY = 0f
        page.translationY = distance
        val easing = android.view.animation.DecelerateInterpolator()
        homePage.animate().translationY(-distance).setDuration(240).setInterpolator(easing).start()
        page.animate().translationY(0f).setDuration(240).setInterpolator(easing).start()
        focusFirstAction(page)
    }

    fun openWidget(key: String, fromCenter: Boolean = false) {
        val prefs = activity.getSharedPreferences("unvrsl_tv", Activity.MODE_PRIVATE)
        val title = when (key) { "weather" -> "Погода"; "fx" -> "Курсы валют"; else -> "Заметки" }
        val panel = newPanel(title)
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val content = when (key) {
            "weather" -> {
                val now = app.weather.cached(true)
                if (now == null) "Нет доступных данных" else buildString {
                    append(app.weather.place()?.name.orEmpty()).append("\n")
                    append(now.temperature).append("° · ").append(now.description).append("\n")
                    append("Сегодня: ").append(now.todayLow).append("° / ").append(now.todayHigh).append("°\n")
                    if (!app.weather.isFresh()) append("Кэш: ").append(android.text.format.DateFormat.format("dd.MM HH:mm", app.weather.cachedAt())).append("\n")
                    for (day in now.days) append(Weather.describe(day.code)).append("   ").append(day.low).append("° / ").append(day.high).append("°\n")
                    append("Источник: Open-Meteo")
                }
            }
            "fx" -> prefs.getString("fxData", "").orEmpty().ifBlank { "Нет доступных данных" } +
                if (prefs.getString("fxError", "").orEmpty().isNotBlank()) "\nКэш · нет сети или данных" else ""
            else -> (0..3).mapNotNull { prefs.getString("note$it", "")?.takeIf(String::isNotBlank) }
                .ifEmpty { listOfNotNull(prefs.getString("note", "")?.takeIf(String::isNotBlank)) }.joinToString("\n\n").ifBlank { "Нет заметок" }
        }
        val text = newText(content, 25f, 0xFFFFFFFF.toInt())
        text.setPadding(dp(16), dp(12), dp(16), dp(12))
        body.addView(text)
        val scroll = ScrollView(activity)
        scroll.addView(body)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        addAction(panel, if (key == "weather") "Выбрать город" else if (key == "fx") "Настроить валюты" else "Редактировать заметку") {
            when (key) { "weather" -> openWeatherCity(); "fx" -> editCurrencies(fromCenter); else -> editNotes(fromCenter) }
        }
        addAction(panel, "Назад") { if (fromCenter) openUnvrslControls() else close() }
        show(panel, Gravity.CENTER, true)
        panel.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER).apply { setMargins(dp(24), dp(24), dp(24), dp(24)) }
        onBack = if (fromCenter) ::openUnvrslControls else null
    }

    private fun addSlider(panel: LinearLayout, title: String, limit: Int, value: Int, update: (Int) -> Unit) {
        val label = newText(title, 14f, 0xffe6edf2.toInt())
        label.setPadding(dp(12), dp(12), dp(12), 0)
        panel.addView(label)
        val slider = SeekBar(activity)
        slider.max = limit
        slider.progress = value
        slider.contentDescription = title
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) update(progress)
            }
            override fun onStartTrackingTouch(view: SeekBar) = Unit
            override fun onStopTrackingTouch(view: SeekBar) = Unit
        })
        panel.addView(slider, LinearLayout.LayoutParams(-1, dp(38)))
    }

    private fun openUnvrslPage(page: String?) {
        close()
        val intent = Intent(activity, UnvrslToolsActivity::class.java)
        if (page != null) intent.putExtra(UnvrslToolsActivity.PAGE, page)
        activity.startActivity(intent)
    }

    fun close() {
        if (!isOpen) {
            return
        }
        generation += 1
        controlPage?.animate()?.cancel()
        controlPage = null
        returningHome = false
        homePage.animate().cancel()
        homePage.translationY = 0f
        controlTop.clear()
        onBack = null
        showingPhoneInfo = false
        val later = updateLater
        updateLater = null
        later?.invoke()
        container.removeAllViews()
        container.visibility = View.GONE
        for (thumb in thumbs) {
            thumb.recycle()
        }
        thumbs.clear()
        onClosed()
    }

    // ---------- tile menu ----------

    fun openTileMenu(item: DockItem, index: Int, count: Int) {
        val panel = newPanel(item.label)
        if (index > 0) {
            addAction(panel, I18n.t("menu.move_left")) {
                app.catalog.move(item.key, -1)
                close()
                onDockChanged()
            }
        }
        if (index < count - 1) {
            addAction(panel, I18n.t("menu.move_right")) {
                app.catalog.move(item.key, 1)
                close()
                onDockChanged()
            }
        }
        addAction(panel, I18n.t("menu.change_icon")) { openIconPicker(item) }
        addAction(panel, I18n.t("menu.color_button")) { openButtonPicker(item) }
        addAction(panel, I18n.t("menu.hide")) {
            app.catalog.hide(item.key)
            close()
            onDockChanged()
        }
        if (app.catalog.canUninstall(item)) {
            addAction(panel, I18n.t("menu.uninstall")) {
                close()
                app.catalog.uninstall(item)
            }
        }
        if (app.catalog.hasAppInfo(item)) {
            addAction(panel, I18n.t("menu.app_info")) {
                close()
                app.catalog.openAppInfo(item)
            }
        }
        val packageName = item.packageName
        if (packageName != null && app.catalog.hasAppInfo(item)) {
            val enabled = UnvrslToolsActivity.protectedComponent(activity, packageName) != null
            addAction(panel, if (enabled) "Убрать правило Smart VPN" else "Требовать VPN перед запуском") {
                if (UnvrslToolsActivity.changeSmartVpnRule(activity, packageName)) {
                    openTileMenu(item, index, count)
                }
            }
        }
        addAction(panel, I18n.t("menu.wallpaper")) { openWallpaperPicker() }
        addAction(panel, I18n.t("menu.tv_settings")) { openUnvrslTools() }
        addAction(panel, I18n.t("menu.phone")) { openPhoneInfo() }
        val hiddenCount = app.catalog.hiddenCount()
        if (hiddenCount > 0) {
            addAction(panel, I18n.t("menu.show_hidden", "count" to hiddenCount)) {
                app.catalog.showAll()
                close()
                onDockChanged()
            }
        }
        // Context menus can exceed the safe TV height; preserve every action.
        val scroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(panel, FrameLayout.LayoutParams(-1, -2))
        val wrapper = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, -1))
        }
        show(wrapper, Gravity.CENTER)
        wrapper.layoutParams = FrameLayout.LayoutParams(
            dp((activity.resources.configuration.screenWidthDp - 80).coerceIn(220, 520)),
            dp((activity.resources.configuration.screenHeightDp - 56).coerceAtLeast(160)), Gravity.CENTER)
    }

    // ---------- update question ----------

    /**
     * Asks before installing an update: nothing is installed without "Install".
     * Back, or anything else that closes the panel, is "Later".
     */
    fun openUpdateOffer(version: String, onInstall: () -> Unit, onLater: () -> Unit, onSkip: () -> Unit) {
        val panel = newPanel(I18n.t("update.title", "version" to version))
        val lead = newText(I18n.t("update.lead"), 15f, 0xCCFFFFFF.toInt())
        lead.setPadding(dp(8), 0, dp(8), dp(10))
        lead.maxWidth = dp(420)
        panel.addView(lead)
        addAction(panel, I18n.t("update.install")) {
            updateLater = null
            close()
            onInstall()
        }
        val laterButton = addAction(panel, I18n.t("update.later")) {
            close()
        }
        addAction(panel, I18n.t("update.skip")) {
            updateLater = null
            close()
            onSkip()
        }
        show(panel, Gravity.START or Gravity.BOTTOM)
        // The question comes up by itself, maybe while someone is pressing OK on
        // the dock: the focus starts on Later, so a stray OK installs nothing.
        laterButton.requestFocus()
        // Set after newPanel(), which closes whatever was open before.
        updateLater = onLater
    }

    // ---------- wallpaper picker ----------

    fun openWallpaperPicker() {
        val store = app.wallpapers
        val ownCount = store.own().size
        val panel = newPanel(I18n.t("wallpaper.title"))

        val modes = LinearLayout(activity)
        modes.orientation = LinearLayout.HORIZONTAL
        addAction(modes, checked(I18n.t("wallpaper.all"), store.mode == WallpaperStore.MODE_ALL)) {
            store.mode = WallpaperStore.MODE_ALL
            close()
            onWallpaperChanged()
        }
        if (ownCount > 0) {
            addAction(modes, checked(I18n.t("wallpaper.mine", "count" to ownCount), store.mode == WallpaperStore.MODE_OWN)) {
                store.mode = WallpaperStore.MODE_OWN
                close()
                onWallpaperChanged()
            }
        }
        addAction(modes, I18n.t("menu.phone")) { openPhoneInfo() }
        panel.addView(modes)

        val hint = newText(I18n.t("wallpaper.pick_one"), 13f, 0xB3FFFFFF.toInt())
        hint.setPadding(dp(8), dp(14), 0, dp(8))
        panel.addView(hint)

        val scroll = HorizontalScrollView(activity)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.clipToPadding = false
        val row = LinearLayout(activity)
        row.orientation = LinearLayout.HORIZONTAL
        scroll.addView(row)
        panel.addView(scroll)

        val pinnedKey = if (store.mode == WallpaperStore.MODE_PINNED) store.pinnedKey else null
        var firstThumb: View? = null
        var pinnedThumb: View? = null
        val requestGeneration = generation
        for (wallpaper in store.all()) {
            val frame = FrameLayout(activity)
            frame.setPadding(dp(3), dp(3), dp(3), dp(3))
            frame.foreground = activity.getDrawable(R.drawable.thumb_frame)
            frame.isFocusable = true
            frame.isClickable = true
            val image = ImageView(activity)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setBackgroundColor(0x33FFFFFF)
            frame.addView(image, FrameLayout.LayoutParams(dp(160), dp(90)))
            if (wallpaper.key == pinnedKey) {
                val mark = newText(I18n.t("wallpaper.kept"), 11f, 0xFFFFFFFF.toInt())
                mark.setBackgroundColor(0x99000000.toInt())
                mark.setPadding(dp(6), dp(2), dp(6), dp(2))
                frame.addView(mark, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
                pinnedThumb = frame
            }
            frame.setOnClickListener {
                store.pinnedKey = wallpaper.key
                store.mode = WallpaperStore.MODE_PINNED
                close()
                onWallpaperChanged()
            }
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.marginEnd = dp(10)
            row.addView(frame, params)
            if (firstThumb == null) {
                firstThumb = frame
            }

            thumbLoader.execute {
                val bitmap = store.loadThumb(wallpaper)
                handler.post {
                    if (bitmap == null) {
                        return@post
                    }
                    if (requestGeneration != generation) {
                        bitmap.recycle()
                        return@post
                    }
                    thumbs.add(bitmap)
                    image.setImageBitmap(bitmap)
                }
            }
        }

        show(panel, Gravity.CENTER, matchWidth = true)
        val focusTarget = pinnedThumb ?: firstThumb
        focusTarget?.requestFocus()
    }

    // ---------- colour buttons ----------

    /** Assigns the tile to the red, green, yellow or blue remote button. */
    fun openButtonPicker(item: DockItem) {
        val settings = app.settings
        val panel = newPanel(I18n.t("buttons.title", "app" to item.label))
        for (color in HomeSettings.BUTTON_COLORS) {
            val current = settings.buttonTarget(color)
            val colorName = I18n.t("tv.color.$color")
            val label = I18n.t("tv.color_button", "color" to colorName.replaceFirstChar { letter -> letter.uppercase() })
            addAction(panel, checked(label, current == item.key)) {
                settings.setButtonTarget(color, item.key)
                close()
            }
        }
        for (color in HomeSettings.BUTTON_COLORS) {
            if (settings.buttonTarget(color) == item.key) {
                addAction(panel, I18n.t("buttons.remove", "color" to I18n.t("tv.color.$color"))) {
                    settings.setButtonTarget(color, null)
                    close()
                }
            }
        }
        show(panel, Gravity.START or Gravity.BOTTOM)
    }

    // ---------- icon picker ----------

    fun openIconPicker(item: DockItem) {
        val icons = app.icons
        val chosenId = icons.chosenId(item.key)
        val panel = newPanel(I18n.t("icons.title", "app" to item.label))
        var currentTile: View? = null

        val automaticLabel = if (item.packageName != null) I18n.t("icons.original") else I18n.t("icons.automatic")
        val automaticIcon = item.originalIcon ?: icons.resolve("", null, IconStore.deviceType(item.label))
        val automaticRow = newIconRow(panel, automaticLabel)
        val automaticTile = addIconTile(automaticRow, automaticIcon, chosenId == null) {
            icons.reset(item.key)
            close()
            onDockChanged()
        }
        if (chosenId == null) {
            currentTile = automaticTile
        }

        var currentGroup = ""
        var row: LinearLayout? = null
        for (choice in icons.choices()) {
            if (choice.group != currentGroup) {
                currentGroup = choice.group
                row = newIconRow(panel, I18n.t("icons.group." + choice.group))
            }
            val targetRow = row ?: continue
            val isCurrent = choice.id == chosenId
            val tile = addIconTile(targetRow, icons.load(choice.id), isCurrent) {
                icons.choose(item.key, choice.id)
                close()
                onDockChanged()
            }
            if (isCurrent) {
                currentTile = tile
            }
        }

        val hint = newText(I18n.t("icons.hint"), 12f, 0x99FFFFFF.toInt())
        hint.setPadding(dp(8), dp(10), 0, 0)
        panel.addView(hint)

        show(panel, Gravity.CENTER, matchWidth = true)
        currentTile?.requestFocus()
    }

    /** One group: its name on the left, its icons in a row to the right. */
    private fun newIconRow(panel: LinearLayout, title: String): LinearLayout {
        val line = LinearLayout(activity)
        line.orientation = LinearLayout.HORIZONTAL
        line.gravity = Gravity.CENTER_VERTICAL
        line.setPadding(0, dp(2), 0, dp(2))

        val label = newText(title, 13f, 0xB3FFFFFF.toInt())
        label.setPadding(dp(8), 0, 0, 0)
        line.addView(label, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = HorizontalScrollView(activity)
        scroll.isHorizontalScrollBarEnabled = false
        val row = LinearLayout(activity)
        row.orientation = LinearLayout.HORIZONTAL
        scroll.addView(row)
        line.addView(scroll)
        panel.addView(line)
        return row
    }

    private fun addIconTile(row: LinearLayout, icon: Drawable?, isCurrent: Boolean, action: () -> Unit): View {
        val frame = FrameLayout(activity)
        frame.setPadding(dp(3), dp(3), dp(3), dp(3))
        frame.foreground = activity.getDrawable(R.drawable.thumb_frame)
        frame.isFocusable = true
        frame.isClickable = true
        val image = ImageView(activity)
        image.setImageDrawable(icon)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setBackgroundResource(R.drawable.tile_clip)
        image.clipToOutline = true
        frame.addView(image, FrameLayout.LayoutParams(dp(44), dp(44)))
        if (isCurrent) {
            val mark = newText("✓", 13f, 0xFFFFFFFF.toInt())
            mark.setBackgroundColor(0xB3000000.toInt())
            mark.setPadding(dp(5), 0, dp(5), 0)
            frame.addView(mark, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        }
        frame.setOnClickListener { action() }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.marginEnd = dp(8)
        row.addView(frame, params)
        return frame
    }

    // ---------- photos from the phone ----------

    /** What the "set up from your phone" panel shows. */
    class PhoneInfo(
        val signInLink: String?,
        val friendlyAddress: String,
        val ipAddress: String?,
        val code: String,
        val onNewCode: () -> Unit,
    )

    fun openPhoneInfo() {
        val server = app.server
        showPhoneInfo(PhoneInfo(
            signInLink = server.signInLink(),
            friendlyAddress = server.friendlyAddress(),
            ipAddress = server.address(),
            code = server.code,
            onNewCode = { server.newCode() },
        ))
    }

    fun showPhoneInfo(info: PhoneInfo) {
        val panel = newPanel(I18n.t("phone.title"))

        val row = LinearLayout(activity)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        val link = info.signInLink
        if (link != null) {
            val qr = ImageView(activity)
            qr.setImageBitmap(qrBitmap(link))
            qr.contentDescription = I18n.t("phone.qr_description")
            val qrParams = LinearLayout.LayoutParams(dp(150), dp(150))
            qrParams.marginEnd = dp(24)
            row.addView(qr, qrParams)
        }

        val steps = LinearLayout(activity)
        steps.orientation = LinearLayout.VERTICAL
        if (link != null) {
            steps.addView(newText(I18n.t("phone.scan"), 15f, 0xFFFFFFFF.toInt()))
            steps.addView(newText(I18n.t("phone.scan_detail"), 13f, 0xB3FFFFFF.toInt()))
            val orType = newText(I18n.t("phone.or_open"), 13f, 0xB3FFFFFF.toInt())
            orType.setPadding(0, dp(16), 0, 0)
            steps.addView(orType)
        } else {
            steps.addView(newText(I18n.t("phone.no_wifi"), 15f, 0xFFFFFFFF.toInt()))
        }

        val address = newText(info.friendlyAddress.removePrefix("http://"), 24f, 0xFFFFFFFF.toInt())
        address.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        steps.addView(address)
        val ip = info.ipAddress
        if (ip != null) {
            steps.addView(newText(I18n.t("phone.or_ip", "address" to ip.removePrefix("http://")), 12f, 0x99FFFFFF.toInt()))
        }

        val codeLabel = newText(I18n.t("phone.code"), 13f, 0xB3FFFFFF.toInt())
        codeLabel.setPadding(0, dp(12), 0, 0)
        steps.addView(codeLabel)
        val code = newText(info.code, 24f, 0xFFFFFFFF.toInt())
        code.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        code.letterSpacing = 0.12f
        steps.addView(code)
        row.addView(steps)

        // Space before the buttons as padding, not a spacer view: a narrow spacer
        // is the only child of the panel without MATCH_PARENT, so the panel would
        // take its 1px width and squeeze the QR code into a line.
        row.setPadding(0, 0, 0, dp(14))
        panel.addView(row)
        // Done first: it has the focus, so a stray OK never signs phones out.
        addAction(panel, I18n.t("menu.done")) { close() }
        addAction(panel, "Настройки UNVRSL TV") { openUnvrslTools() }
        addAction(panel, I18n.t("phone.new_code")) { info.onNewCode() }
        show(panel, Gravity.CENTER)
        showingPhoneInfo = true
    }

    /** All TV navigation uses native UNVRSL screens. The web editor is phone-only. */
    fun openSettings() = openUnvrslTools()

    private fun openSystem(action: String) {
        close()
        runCatching { activity.startActivity(Intent(action)) }
            .onFailure { android.widget.Toast.makeText(activity, "Недоступно на этом ТВ", android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun editValue(title: String, current: String, multiline: Boolean = false, apply: (String) -> Unit) {
        val input = android.widget.EditText(activity).apply {
            setText(current)
            setSingleLine(!multiline)
            if (multiline) minLines = 3
            filters = arrayOf(android.text.InputFilter.LengthFilter(if (multiline) 500 else 160))
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        android.app.AlertDialog.Builder(activity).setTitle(title).setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ -> apply(input.text.toString().trim()) }.show()
    }

    private fun openWeatherCity() {
        editValue("Город для погоды", app.weather.place()?.name.orEmpty().substringBefore(",")) { query ->
            if (query.isBlank()) return@editValue
            val panel = newPanel("Поиск города")
            panel.addView(newText("Поиск: $query", 18f, 0xFFFFFFFF.toInt()))
            addAction(panel, "Отмена") { openClockSettings() }
            show(panel, Gravity.CENTER)
            val ticket = generation
            thumbLoader.execute {
                val results = runCatching { app.weather.search(query) }.getOrDefault(emptyList())
                handler.post {
                    if (ticket != generation || activity.isFinishing || activity.isDestroyed) return@post
                    val choices = results.take(10).map { place ->
                        place.name to {
                            app.weather.setPlace(place)
                            app.weather.enabled = true
                            onGlassSettingsChanged()
                            openClockSettings()
                        }
                    }
                    settingsPage(if (choices.isEmpty()) "Город не найден" else "Выбрать город", ::openClockSettings,
                        *(choices + ("Повторить поиск" to ::openWeatherCity)).toTypedArray())
                }
            }
        }
    }

    private fun editCurrencies(fromCenter: Boolean) {
        val prefs = activity.getSharedPreferences("unvrsl_tv", Activity.MODE_PRIVATE)
        editValue("Валютные пары, через запятую", prefs.getString("fxPairs", "USD/RUB, EUR/RUB, CNY/RUB").orEmpty()) { raw ->
            val pairs = raw.uppercase(java.util.Locale.ROOT).split(",").map { it.trim() }
            if (pairs.isNotEmpty() && pairs.size <= 6 && pairs.all { it.matches(Regex("[A-Z]{3}/[A-Z]{3}")) }) {
                prefs.edit().putString("fxPairs", pairs.joinToString(", ")).remove("fxData").remove("fxTime").remove("fxError").apply()
                onGlassSettingsChanged()
                openWidget("fx", fromCenter)
            } else android.widget.Toast.makeText(activity, "Формат: USD/RUB, EUR/RUB", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun editNotes(fromCenter: Boolean) {
        val prefs = activity.getSharedPreferences("unvrsl_tv", Activity.MODE_PRIVATE)
        editValue("Заметка", prefs.getString("note0", prefs.getString("note", "")).orEmpty(), true) { note ->
            prefs.edit().putString("note0", note).putString("note", note).apply()
            onGlassSettingsChanged()
            openWidget("notes", fromCenter)
        }
    }

    /** The code changed (a reset, or too many wrong guesses): show the new one. */
    fun codeChanged() {
        if (showingPhoneInfo) {
            openPhoneInfo()
        }
    }

    /** Black modules on white with the quiet zone QR readers need. */
    private fun qrBitmap(text: String): Bitmap {
        val modules = QrModules.of(text, border = 2)
        val side = modules.size
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val color = if (modules[y][x]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                bitmap.setPixel(x, y, color)
            }
        }
        // Scaled up without smoothing, so the modules stay sharp.
        val scaled = Bitmap.createScaledBitmap(bitmap, side * 8, side * 8, false)
        bitmap.recycle()
        return scaled
    }

    // ---------- building blocks ----------

    private fun newPanel(title: String): LinearLayout {
        close()
        val panel = LinearLayout(activity)
        panel.orientation = LinearLayout.VERTICAL
        panel.setBackgroundResource(R.drawable.panel)
        panel.setPadding(dp(26), dp(20), dp(26), dp(20))
        val eyebrow = newText("UNVRSL TV", 12f, 0x99FFFFFF.toInt())
        eyebrow.letterSpacing = .13f
        eyebrow.setPadding(dp(8), 0, 0, dp(5))
        panel.addView(eyebrow)
        val heading = newText(title, 28f, 0xFFFFFFFF.toInt())
        heading.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        heading.setPadding(dp(8), 0, 0, dp(14))
        panel.addView(heading)
        return panel
    }

    private fun addAction(parent: LinearLayout, label: String, action: () -> Unit): TextView {
        val button = newText(label, 17f, 0)
        button.setTextColor(activity.resources.getColorStateList(R.color.menu_text, activity.theme))
        button.setBackgroundResource(R.drawable.menu_item)
        button.setPadding(dp(16), dp(10), dp(16), dp(10))
        button.gravity = Gravity.CENTER_VERTICAL
        button.minHeight = dp(42)
        button.isFocusable = true
        button.isClickable = true
        button.setOnClickListener { action() }
        parent.addView(button)
        return button
    }

    private fun checked(label: String, isChecked: Boolean): String {
        return if (isChecked) "✓ $label" else label
    }

    private fun newText(text: String, sizeDp: Float, color: Int): TextView {
        val view = TextView(activity)
        view.text = text
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp)
        view.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        view.includeFontPadding = false
        view.setTextColor(color)
        return view
    }

    private fun show(panel: LinearLayout, gravity: Int, matchWidth: Boolean = false) {
        container.setBackgroundColor(0x55000000)
        val width = if (matchWidth) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        val params = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)
        params.setMargins(dp(44), dp(32), dp(44), dp(32))
        container.addView(panel, params)
        container.visibility = View.VISIBLE
        onOpened()
        focusFirstAction(panel)
    }

    private fun focusFirstAction(view: View): Boolean {
        if (view.isFocusable && (view !is ViewGroup || view.isClickable)) {
            return view.requestFocus()
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (focusFirstAction(view.getChildAt(index))) {
                    return true
                }
            }
        }
        return false
    }

    private fun dp(value: Int): Int {
        return (value * activity.resources.displayMetrics.density).toInt()
    }
}
