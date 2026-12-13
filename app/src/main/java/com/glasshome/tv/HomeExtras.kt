package com.glasshome.tv

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import com.unvrsl.tv.UnvrslToolsActivity as Tools
import com.unvrsl.tv.WidgetData

/** Bottom shelf for the remote. No live blur, bitmap copies or background polling while hidden. */
internal class HomeExtras(
    private val host: Activity,
    private val menu: Overlays,
    private val weather: Weather,
    private val redrawWeather: () -> Unit
) {
    companion object {
        val actions = linkedMapOf("phone" to "Телефон","settings" to "Настройки","controls" to "Управление",
            "apps" to "Приложения","weather" to "Погода","rates" to "Курсы","note" to "Заметка",
            "vpn" to "VPN","sound" to "Звук","tv" to "Настройки ТВ")
        val slots = linkedMapOf("slot1" to "phone","slot2" to "settings")
    }
    fun perform(id:String) {
        when(id) {
            "phone" -> menu.openPhoneInfo()
            "settings" -> menu.openUnvrslTools()
            "controls" -> menu.openUnvrslControls()
            "apps" -> menu.onAppLibraryRequested()
            "weather" -> forecast()
            "rates" -> showRates()
            "note" -> editNote()
            "vpn" -> menu.openUnvrslPage(Tools.VPN_TOGGLE)
            "sound" -> menu.openLevels()
            "tv" -> menu.openUnvrslPage(Tools.TV_SETTINGS)
        }
    }
    private fun slot(key:String) = prefs.getString(key,null)?.takeIf { it in actions } ?: slots.getValue(key)
    fun shortcut(key:String) = perform(slot(key))
    private fun configure(key:String) {
        val ids=actions.keys.toList()
        AlertDialog.Builder(host).setTitle("Действие кнопки")
            .setSingleChoiceItems(actions.values.toTypedArray(),ids.indexOf(slot(key))) { d,i ->
                prefs.edit().putString(key,ids[i]).apply()
                d.dismiss()
                updateButtons()
            }.show()
    }
    private fun updateButtons() {
        for ((key,button) in listOf("slot1" to controls,"slot2" to tv)) {
            val id=slot(key)
            button.text=actions[id]
            val icon=when(id) {
                "phone" -> R.drawable.hub_remote
                "settings","tv" -> R.drawable.hub_gear
                "controls" -> R.drawable.hub_switches
                "apps" -> R.drawable.hub_grid
                "weather" -> R.drawable.hub_cloud
                "vpn" -> R.drawable.hub_shield
                "sound" -> R.drawable.hub_sound
                else -> R.drawable.hub_bolt
            }
            if(host.resources.configuration.screenWidthDp>=800) {
                val glyph=host.getDrawable(icon)?.mutate()
                glyph?.setBounds(0,0,dp(18),dp(18))
                button.setCompoundDrawables(null,glyph,null,null)
                button.compoundDrawablePadding=dp(3)
                button.setTextSize(TypedValue.COMPLEX_UNIT_DIP,12f)
            }
            button.contentDescription=button.text.toString()+". Удерживайте OK, чтобы изменить"
        }
    }
    private val prefs = host.getSharedPreferences("unvrsl_tv", 0)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Background.executor("unvrsl-rates")
    private val cities = Background.executor("unvrsl-cities")
    private var running = false
    private var loading = false
    private var searchId = 0
    private var map: GlassMap? = null
    private var colors = GlassColors.neutral
    private val climate: TextView = chip("Погода\nВыбрать город") { forecast() }
    private val row = LinearLayout(host)
    private val quick = LinearLayout(host)
    private val vpn: TextView = chip("VPN") { menu.openUnvrslPage(Tools.VPN_TOGGLE) }
    private val controls: TextView = chip("Телефон") { perform(slot("slot1")) }
    private val tv: TextView = chip("Настройки") { perform(slot("slot2")) }
    private val notes: TextView = chip("") { editNote() }
    private val rates: TextView = chip("") { showRates() }
    private val refresh = Runnable { updateRates() }
    private val width = (host.resources.configuration.screenWidthDp - 80).coerceIn(300,798)
    private val density = host.resources.displayMetrics.density
    private fun dp(n: Int) = (n * host.resources.displayMetrics.density + .5f).toInt()

    private fun chip(label: String, view: TextView = TextView(host), click: () -> Unit): TextView = view.apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (host.resources.configuration.screenWidthDp < 665) 11f else 13f)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(8),dp(7),dp(8),dp(7))
        isFocusable = true
        setBackgroundResource(R.drawable.glass_label)
        setOnClickListener { click() }
        setOnFocusChangeListener { v, focused ->
            if (focused) setBackgroundResource(R.drawable.home_selected) else background = cardSurface(this)
            setTextColor(if (focused) Color.BLACK else Color.WHITE)
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(currentTextColor)
            val scale = if (focused) 1.035f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
            host.findViewById<View>(R.id.dock_label)?.visibility = if (focused) View.INVISIBLE else View.VISIBLE
        }
    }

    fun attach() {
        val root = host.findViewById<FrameLayout>(R.id.root)
        row.id = R.id.home_shelf
        row.clipChildren = false
        row.gravity = Gravity.CENTER
        val cards = listOf(climate,rates,notes,vpn,controls,tv)
        val weights = listOf(1.65f,1.65f,1.85f,1.05f,1.35f,1.35f)
        for ((i,card) in cards.withIndex()) {
            card.ellipsize = TextUtils.TruncateAt.END
            card.maxLines = 2
            card.includeFontPadding = false
            row.addView(card, LinearLayout.LayoutParams(0,dp(54),weights[i]).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
        climate.setOnLongClickListener { chooseCity(); true }
        controls.setOnLongClickListener { configure("slot1"); true }
        tv.setOnLongClickListener { configure("slot2"); true }
        updateButtons()
        vpn.setOnLongClickListener { menu.openUnvrslPage(Tools.VPN); true }
        notes.setOnLongClickListener { menu.openPhoneInfo(); true }
        rates.setOnLongClickListener { editPairs(); true }
        root.addView(row, root.indexOfChild(host.findViewById(R.id.overlay)),
            FrameLayout.LayoutParams(dp(width),-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(141)
            })
        quick.clipChildren=false
        fun tool(icon:Int, label:String, click:()->Unit) {
            val button=ImageView(host)
            button.setImageResource(icon)
            button.contentDescription=label
            button.isFocusable=true
            button.setPadding(dp(9),dp(9),dp(9),dp(9))
            button.background=pane(button,17,93)
            button.setOnClickListener { click() }
            button.setOnFocusChangeListener { _,focused ->
                button.background=if(focused) host.getDrawable(R.drawable.home_selected) else pane(button,17,93)
                button.setColorFilter(if(focused) Color.BLACK else Color.WHITE)
            }
            quick.addView(button,LinearLayout.LayoutParams(dp(34),dp(34)).apply {marginStart=dp(6)})
        }
        tool(R.drawable.hub_cloud,"Погода") { forecast() }
        tool(R.drawable.hub_switches,"Панель управления") { menu.openUnvrslControls() }
        root.addView(quick,root.indexOfChild(host.findViewById(R.id.overlay)),
            FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.END).apply {
                topMargin=dp(21)
                marginEnd=dp(28)
            })
        setVpn(null)
        worker.execute {
            val initial = runCatching { VpnWatch.isOn(host) }.getOrNull()
            main.post { if (!host.isDestroyed && vpn.text == "VPN") setVpn(initial) }
        }
    }

    fun block(value: Boolean) {
        row.animate().cancel()
        row.alpha=if(value) 0f else 1f
        quick.descendantFocusability = if(value) LinearLayout.FOCUS_BLOCK_DESCENDANTS else LinearLayout.FOCUS_AFTER_DESCENDANTS
        row.descendantFocusability = if (value) LinearLayout.FOCUS_BLOCK_DESCENDANTS else LinearLayout.FOCUS_AFTER_DESCENDANTS
    }
    fun hasFocus() = row.hasFocus() || quick.hasFocus()
    fun topFocused() = quick.hasFocus()
    fun focusTop() = quick.getChildAt(1).requestFocus()
    fun settle() {
        if (row.hasFocus()) return
        row.visibility = if (prefs.getBoolean("cleanHome",false)) View.GONE else View.VISIBLE
    }

    fun focus(): Boolean {
        if (row.visibility != View.VISIBLE) {
            row.visibility = View.VISIBLE
            row.translationY = dp(8).toFloat()
            row.alpha = 0f
            row.animate().alpha(1f).translationY(0f).setDuration(125).start()
            return controls.requestFocus()
        }
        val tile = host.currentFocus ?: return controls.requestFocus()
        val point = IntArray(2)
        tile.getLocationInWindow(point)
        val x = point[0] + tile.width/2
        return (0 until row.childCount).map { row.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE }.minByOrNull {
                it.getLocationInWindow(point)
                kotlin.math.abs(x - point[0] - it.width/2)
            }?.requestFocus() == true
    }
    fun atBottom() = row.hasFocus()
    private fun cardSurface(v:View) = pane(v,17,if(prefs.getBoolean("softDock",false)) 75 else 119)

    fun pane(view:View,radius:Int,shade:Int,rim:Boolean=true) = FrostPane(view,{map},radius,shade,rim)

    fun tint(next:GlassColors, image:GlassMap? = map) {
        map=image
        for (i in 0 until quick.childCount) quick.getChildAt(i).background?.invalidateSelf()
        val overlay=host.findViewById<FrameLayout>(R.id.overlay)
        overlay.background?.invalidateSelf()
        for (i in 0 until overlay.childCount) overlay.getChildAt(i).background?.invalidateSelf()
        header()
        colors = next
        val soft = prefs.getBoolean("softDock",false)
        sizeDock()
        host.findViewById<View>(R.id.glass_dock_frame).apply { background = pane(this,27,if (soft) 42 else 80) }
        host.findViewById<View>(R.id.dock_label).background = colors.surface(density,14,soft)
        for (i in 0 until row.childCount) {
            val card = row.getChildAt(i)
            if (!card.isFocused) card.background = cardSurface(card)
        }
    }
    fun header(now: WeatherNow? = weather.cached()) {
        val clock = host.findViewById<TextView>(R.id.time)
        val top = host.findViewById<TextView>(R.id.salutation)
        val date = host.findViewById<TextView>(R.id.date)
        top.typeface=Fonts.ui(host,true)
        date.typeface=Fonts.ui(host)
        host.findViewById<TextView>(R.id.weather).typeface=Fonts.ui(host)
        host.findViewById<TextView>(R.id.dock_label).typeface=Fonts.ui(host,true)
        val cal = java.util.Calendar.getInstance()
        val greeting = when(cal.get(java.util.Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Доброе утро"
            in 12..17 -> "Добрый день"
            in 18..22 -> "Добрый вечер"
            else -> "Доброй ночи"
        }
        val name = prefs.getString("displayName","").orEmpty()
        top.text = if (name.isBlank()) greeting else "$greeting, $name"
        top.visibility = if (prefs.getBoolean("greet",true)) View.VISIBLE else View.GONE
        val settings = (host.application as? GlassHomeApp)?.settings
        val dateText = if (settings == null || settings.dateFormat == "dmy" && !prefs.getBoolean("numericDate",false))
            java.text.SimpleDateFormat("EEEE, d MMMM",java.util.Locale("ru","RU")).format(cal.time)
            else DateText.format(cal,settings.dateFormat)
        val temp = if (now!=null && weather.enabled && weather.place()!=null && prefs.getBoolean("homeClimate",true))
            "     ${now.temperature}°  ${now.description}" else ""
        date.text = dateText
        val summary=host.findViewById<TextView>(R.id.weather)
        summary.text=temp.trim()
        summary.visibility=if(temp.isBlank()) View.GONE else View.VISIBLE
        val light = map?.brightTop() == true
        val ink = if (light) 0xff1a283c.toInt() else android.graphics.Color.WHITE
        summary.setTextColor(ink)
        date.setTextColor(ink)
        top.setTextColor(ink)
        val scale = prefs.getInt("clockScale",100).coerceIn(65,125)
        val height = host.resources.configuration.screenHeightDp
        val maxSize = if (prefs.getBoolean("cleanHome",false)) height*.34f else (height-240).coerceAtLeast(92)*.55f
        val size = minOf(124f*scale/100 * Fonts.clockScale(settings?.clockFont ?: "modern"),maxSize)*density
        if (clock.textSize != size) clock.setTextSize(TypedValue.COMPLEX_UNIT_PX,size)
        clock.textScaleX = prefs.getInt("clockWidth",88)/100f
        clock.paint.isFakeBoldText = prefs.getBoolean("clockBold",false)
        clock.visibility = if (prefs.getBoolean("showTime",true)) View.VISIBLE else View.GONE
        val base = ink and 0xffffff
        val glass = prefs.getBoolean("crystalTime",true)
        clock.paint.shader = if (!glass) null else android.graphics.LinearGradient(0f,0f,0f,size,
            intArrayOf(base or 0xe0000000.toInt(),base or 0xb0000000.toInt(),base or 0x75000000),
            floatArrayOf(0f,.52f,1f),android.graphics.Shader.TileMode.CLAMP)
        clock.setTextColor(ink)
        clock.invalidate()
    }

    fun editName() {
        input("Имя в приветствии",prefs.getString("displayName","").orEmpty(),28,false) {
            prefs.edit().putString("displayName",it).putBoolean("greet",true).apply()
            header()
        }
    }

    fun sizeDock() {
        val factor = prefs.getInt("dockScale",100).coerceIn(75,115)/100f
        val dock = host.findViewById<View>(R.id.glass_dock_frame)
        dock.scaleX=factor
        dock.scaleY=factor
    }

    fun sheet() = colors.surface(density,26,panel=true)
    fun setVpn(on: Boolean?) {
        vpn.text = when(on) { true -> "VPN\nВкл."; false -> "VPN\nВыкл."; null -> "VPN" }
        vpn.contentDescription = when(on) { true -> "VPN включён"; false -> "VPN выключен"; null -> "VPN неизвестен" } +
            ". Удерживайте OK для настройки"
    }
    fun resume() {
        running = true
        updateButtons()
        for(i in 0 until row.childCount) (row.getChildAt(i) as TextView).typeface=Fonts.ui(host,true)
        vpn.visibility = if (prefs.getBoolean("vpnVisible",true)) View.VISIBLE else View.GONE
        tint(colors)
        settle()
        showWeather(weather.cached())
        val note = noteText()
        notes.contentDescription="Заметка. $note"
        notes.visibility = if (prefs.getBoolean("notesVisible",true)) View.VISIBLE else View.GONE
        notes.text = "Заметка\n" + note.replace('\n',' ').ifBlank { "+ Добавить" }
        updateRates()
    }
    fun pause() {
        running = false
        searchId++
        main.removeCallbacks(refresh)
    }
    fun destroy() {
        pause()
        worker.shutdownNow()
        cities.shutdownNow()
    }

    private fun noteText() = prefs.getString("note0",null) ?: prefs.getString("note","").orEmpty()
    fun editNote() {
        val key = "note0"
        input("Заметка на главном экране",noteText(),2000,true) { value ->
            prefs.edit().putString(key,value).putBoolean("notesVisible",true).apply()
            resume()
        }
    }

    private fun input(title: String, value: String, limit: Int, multiline: Boolean, save: (String) -> Unit) {
        val field = EditText(host)
        field.setSingleLine(!multiline)
        field.maxLines = if (multiline) 6 else 1
        field.filters = arrayOf(InputFilter.LengthFilter(limit))
        field.setText(value)
        field.setSelection(field.length())
        AlertDialog.Builder(host).setTitle(title).setView(field)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("ОК") { _,_ -> save(field.text.toString().trim()) }.show()
        field.requestFocus()
    }

    fun showWeather(now:WeatherNow?) {
        val city = weather.place()?.name?.substringBefore(',')
        quick.getChildAt(0).visibility = if (prefs.getBoolean("homeClimate",true)) View.VISIBLE else View.GONE
        climate.visibility = if (prefs.getBoolean("homeClimate",true)) View.VISIBLE else View.GONE
        header(now)
        climate.text = when {
            city == null -> "Погода\nВыбрать город"
            !weather.enabled -> "Погода\nВключить"
            now == null -> "$city\nНет данных"
            (host.application as? GlassHomeApp)?.settings?.weatherStyle == "minimal" -> "$city\n${now.temperature}°"
            else -> "$city\n${now.temperature}°  ${now.description}"
        }
    }

    private fun forecast() {
        val place = weather.place()
        if (place == null) { chooseCity(); return }
        if (!weather.enabled) { weather.enabled=true; redrawWeather(); return }
        val now = weather.cached()
        val style = (host.application as? GlassHomeApp)?.settings?.weatherStyle
        if (style == "week" && now != null && now.days.isNotEmpty()) {
            menu.week(place.name.substringBefore(','),::chooseCity)
            return
        }
        val count = if (style == "forecast") 3 else 7
        val days = I18n.list("date.weekdays_short")
        val facts = now?.days?.take(count)?.map { "${days.getOrNull(it.weekday).orEmpty()}   ${it.low}°  /  ${it.high}°   ·   ${it.rainChance}%" }.orEmpty()
        menu.info(place.name.substringBefore(','), facts.ifEmpty { listOf("Нет свежих данных") }.joinToString("\n") + "\nOpen-Meteo",
            "Изменить город",::chooseCity)
    }

    fun chooseCity() {
        input("Город для погоды",weather.place()?.name?.substringBefore(',') ?: "Иркутск",90,false) { query ->
            if (query.isBlank()) return@input
            val id = ++searchId
            val wait = AlertDialog.Builder(host).setMessage("Поиск города…")
                .setNegativeButton("Отмена") { _,_ -> searchId++ }.setOnCancelListener { searchId++ }.show()
            cities.execute {
                val matches = runCatching { weather.search(query) }.getOrDefault(emptyList())
                main.post {
                    if (host.isDestroyed || host.isFinishing) return@post
                    wait.dismiss()
                    if (id != searchId || !running) return@post
                    if (matches.isEmpty()) {
                        Toast.makeText(host,"Проверьте название города и подключение",Toast.LENGTH_LONG).show()
                    } else AlertDialog.Builder(host).setTitle("Город")
                        .setItems(matches.map { it.name }.toTypedArray()) { _,i ->
                            val place = matches[i]
                            weather.setPlace(place)
                            weather.enabled = true
                            prefs.edit().putString("weatherCity",place.name).putString("lat",place.latitude.toString())
                                .putString("lon",place.longitude.toString()).remove("weatherData").remove("weatherTime").apply()
                            redrawWeather()
                        }.show()
                }
            }
        }
    }

    fun editPairs() {
        input("До 6 пар через запятую",WidgetData.pairs(prefs),100,false) { value ->
            val pairs = runCatching { WidgetData.normalizePairs(value) }.getOrNull()
            if (pairs == null) Toast.makeText(host,"Пример: USD/RUB, EUR/RUB",Toast.LENGTH_LONG).show()
            else {
                prefs.edit().putString("fxPairs",pairs).putBoolean("fxVisible",true)
                    .remove("fxData").remove("fxTime").remove("fxError").remove("fxAttempt").apply()
                updateRates()
            }
        }
    }
    private fun showRates() {
        menu.info("Курсы валют",WidgetData.cached(prefs,"fx") + "\nFrankfurter", "Изменить пары",::editPairs)
    }

    private fun updateRates() {
        main.removeCallbacks(refresh)
        if (!running) return
        val enabled = prefs.getBoolean("fxVisible",true) && !prefs.getBoolean("safeMode",false)
        rates.visibility = if (enabled) View.VISIBLE else View.GONE
        if (!enabled) return
        val data = prefs.getString("fxData","").orEmpty()
        val now = System.currentTimeMillis()
        val age = now - prefs.getLong("fxTime",0)
        val fresh = age in 0L until WidgetData.FX_TTL && data.isNotBlank()
        val summary = data.lines().take(2).joinToString("\n") {
            it.substringBefore("  ·  20").replace("/RUB  ","  ₽ ")
        }
        val suffix = if (!fresh && data.isNotEmpty()) " · кэш" else ""
        rates.text = if (data.isBlank()) "Курсы валют\n" + WidgetData.cached(prefs,"fx") else if (fresh) summary else "Курсы$suffix\n" + summary.substringBefore("\n")
        val elapsed = now - prefs.getLong("fxAttempt",0)
        if (fresh || elapsed in 0L until 300000L || loading) {
            main.postDelayed(refresh, if (fresh) WidgetData.FX_TTL - age else 60000L)
            return
        }
        loading = true
        val pairs = WidgetData.pairs(prefs)
        prefs.edit().putLong("fxAttempt",now).apply()
        worker.execute {
            val result = runCatching { WidgetData.fx(pairs) }.getOrNull()
            main.post {
                loading = false
                if (host.isDestroyed) return@post
                if (pairs == WidgetData.pairs(prefs)) {
                    val edit = prefs.edit()
                    if (result != null) edit.putString("fxData",result).putLong("fxTime",System.currentTimeMillis()).remove("fxError")
                    else edit.putString("fxError","Нет сети или данных")
                    edit.apply()
                }
                updateRates()
            }
        }
    }
}
