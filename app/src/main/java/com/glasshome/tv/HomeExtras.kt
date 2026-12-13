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

/** A single remote-friendly column. No live blur, bitmap copies or background polling while hidden. */
internal class HomeExtras(
    private val host: Activity,
    private val menu: Overlays,
    private val weather: Weather,
    private val redrawWeather: () -> Unit
) {
    private val prefs = host.getSharedPreferences("unvrsl_tv", 0)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Background.executor("unvrsl-rates")
    private val cities = Background.executor("unvrsl-cities")
    private var running = false
    private var loading = false
    private var searchId = 0
    private val column = LinearLayout(host)
    private val row = LinearLayout(host)
    private val vpn = chip("VPN") { menu.openUnvrslPage(Tools.VPN_TOGGLE) }
    private val controls = chip("Пульт") { menu.openUnvrslControls() }
    private val tv = chip("ТВ") { menu.openUnvrslPage(Tools.TV_SETTINGS) }
    private val notes = chip("") { editNote() }
    private val rates = chip("") { showRates() }
    private val refresh = Runnable { updateRates() }
    private val width = (host.resources.configuration.screenWidthDp * .26f).toInt().coerceIn(192, 254)
    private fun dp(n: Int) = (n * host.resources.displayMetrics.density + .5f).toInt()

    private fun chip(label: String, click: () -> Unit) = TextView(host).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(8),dp(7),dp(8),dp(7))
        isFocusable = true
        setBackgroundResource(R.drawable.glass_label)
        setOnClickListener { click() }
        setOnFocusChangeListener { v, focused ->
            setBackgroundResource(if (focused) R.drawable.home_selected else R.drawable.glass_label)
            setTextColor(if (focused) Color.BLACK else Color.WHITE)
            val scale = if (focused) 1.035f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
            host.findViewById<View>(R.id.dock_label)?.visibility = if (focused) View.INVISIBLE else View.VISIBLE
        }
    }

    fun attach() {
        val root = host.findViewById<FrameLayout>(R.id.root)
        column.orientation = LinearLayout.VERTICAL
        column.clipChildren = false
        row.clipChildren = false
        column.addView(row)
        for ((i, button) in listOf(vpn, controls, tv).withIndex()) {
            row.addView(button, LinearLayout.LayoutParams(0,dp(36),listOf(1.55f,1.15f,.8f)[i]).apply {
                if (i > 0) marginStart = dp(5)
            })
        }
        controls.contentDescription = "Центр управления"
        tv.contentDescription = "Настройки телевизора"
        vpn.setOnLongClickListener { menu.openUnvrslPage(Tools.VPN); true }
        for (card in listOf(notes, rates)) {
            card.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            card.setPadding(dp(14),dp(10),dp(14),dp(10))
            card.ellipsize = TextUtils.TruncateAt.END
            card.maxLines = if (card === notes) 3 else 4
            column.addView(card, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
        }
        notes.setOnLongClickListener { menu.openUnvrslPage(Tools.PHONE); true }
        rates.setOnLongClickListener { editPairs(); true }
        root.addView(column, root.indexOfChild(host.findViewById(R.id.overlay)),
            FrameLayout.LayoutParams(dp(width),-2,Gravity.TOP or Gravity.END).apply {
                topMargin = dp(28)
                marginEnd = dp(36)
            })
        setVpn(runCatching { VpnWatch.isOn(host) }.getOrNull())
    }

    fun block(value: Boolean) {
        column.descendantFocusability = if (value) LinearLayout.FOCUS_BLOCK_DESCENDANTS else LinearLayout.FOCUS_AFTER_DESCENDANTS
    }
    fun focus() = (if (vpn.visibility == View.VISIBLE) vpn else controls).requestFocus()
    fun atBottom() = (listOf(rates,notes).firstOrNull { it.visibility == View.VISIBLE } ?: row).hasFocus()
    fun setVpn(on: Boolean?) {
        vpn.text = when(on) { true -> "VPN ●"; false -> "VPN ○"; null -> "VPN ?" }
        vpn.contentDescription = when(on) { true -> "VPN включён"; false -> "VPN выключен"; null -> "VPN неизвестен" } +
            ". Удерживайте OK для настройки"
    }
    fun resume() {
        running = true
        vpn.visibility = if (prefs.getBoolean("vpnVisible",true)) View.VISIBLE else View.GONE
        host.findViewById<View>(R.id.glass_dock_frame).alpha = if (prefs.getBoolean("softDock",false)) .85f else 1f
        val note = noteText()
        notes.visibility = if (prefs.getBoolean("notesVisible",true)) View.VISIBLE else View.GONE
        notes.text = "ЗАМЕТКИ\n" + note.ifBlank { "+  Добавить заметку" }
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
        val key = if (prefs.contains("note0")) "note0" else "note"
        input("Заметка на главном экране",noteText(),if (key=="note") 2000 else 500,true) { value ->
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
        AlertDialog.Builder(host).setTitle("Курсы валют · Frankfurter")
            .setMessage(WidgetData.cached(prefs,"fx")).setPositiveButton("Готово",null)
            .setNeutralButton("Изменить пары") { _,_ -> editPairs() }.show()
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
        val summary = data.lines().take(3).joinToString("\n") { it.substringBefore("  ·  20") }
        val suffix = if (!fresh && data.isNotEmpty()) " · кэш" else ""
        rates.text = "КУРСЫ" + suffix + "\n" + summary.ifBlank { WidgetData.cached(prefs,"fx") }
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
