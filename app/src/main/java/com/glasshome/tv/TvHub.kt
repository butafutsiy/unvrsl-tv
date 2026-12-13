package com.glasshome.tv

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.unvrsl.tv.UnvrslToolsActivity as Tools

/** The three remote surfaces share a focus treatment, geometry and wallpaper. */
internal class TvHub(private val a:Activity, private val app:GlassHomeApp, private val menu:Overlays) {
    private val pref=a.getSharedPreferences("unvrsl_tv",0)
    private val home get()=requireNotNull(menu.home)
    private val width get()=a.resources.configuration.screenWidthDp
    private val height get()=a.resources.configuration.screenHeightDp
    private fun dp(v:Int)=(v*a.resources.displayMetrics.density+.5f).toInt()
    private fun box(vertical:Boolean=true)=LinearLayout(a).apply {
        orientation=if(vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        clipChildren=false
        clipToPadding=false
    }
    private fun text(value:String,size:Int,bold:Boolean=false)=TextView(a).apply {
        text=value
        setTextSize(TypedValue.COMPLEX_UNIT_DIP,size.toFloat())
        typeface=Fonts.ui(a,bold)
        setTextColor(Color.WHITE)
        setSingleLine(true)
        ellipsize=TextUtils.TruncateAt.END
        includeFontPadding=false
    }
    private fun fill(color:Int,radius:Int=12,stroke:Int=0)=GradientDrawable().apply {
        setColor(color)
        cornerRadius=dp(radius).toFloat()
        if(stroke!=0) setStroke(dp(1),stroke)
    }

    private fun card(title:String,subtitle:String="",symbol:Int=0,tone:Int=Color.WHITE,
                     plain:Boolean=false, action:()->Unit):LinearLayout {
        val row=box(false)
        row.gravity=Gravity.CENTER_VERTICAL
        val only=title.isEmpty()
        if(only) row.gravity=Gravity.CENTER
        val pad=if(only) 0 else if(plain) dp(8) else dp(13)
        row.setPadding(pad,0,pad,0)
        val icon=ImageView(a)
        if(symbol!=0) {
            icon.setImageResource(symbol)
            val side=dp(if(only) 22 else if(plain) 21 else 19)
            if(plain) {
                icon.background=fill(0x33ffffff,6)
                icon.setPadding(dp(3),dp(3),dp(3),dp(3))
            }
            row.addView(icon,LinearLayout.LayoutParams(side,side).apply { if(!only) marginEnd=dp(10) })
        }
        val name=text(title,if(plain) 14 else 15,true)
        val detail=text(subtitle,12)
        if(!only) {
            val words=box()
            words.addView(name)
            if(subtitle.isNotEmpty()) words.addView(detail,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(3)})
            row.addView(words,LinearLayout.LayoutParams(0,-2,1f))
        }
        row.isFocusable=true
        row.contentDescription=if(subtitle.isBlank()) title else "$title. $subtitle"
        fun paint(focus:Boolean) {
            val ink=if(focus) 0xff1a2030.toInt() else Color.WHITE
            name.setTextColor(ink)
            detail.setTextColor(if(focus) 0xff505868.toInt() else 0xdfffffff.toInt())
            icon.setColorFilter(if(focus && tone==Color.WHITE) ink else tone)
            row.background=when {
                focus -> fill(0xfaffffff.toInt(),12)
                plain && !row.isSelected -> null
                plain -> fill(0x44ffffff)
                else -> fill(0x2dffffff,13,0x33ffffff)
            }
        }
        paint(false)
        row.setOnClickListener { action() }
        row.setOnFocusChangeListener { _,focused ->
            paint(focused)
            val s=if(focused && !plain) 1.016f else 1f
            row.animate().scaleX(s).scaleY(s).setDuration(105).start()
        }
        return row
    }
    private fun LinearLayout.line(view:View,h:Int=46,gap:Int=5) {
        addView(view,LinearLayout.LayoutParams(-1,dp(h)).apply { topMargin=dp(gap) })
    }
    private fun LinearLayout.cell(view:View) {
        addView(view,LinearLayout.LayoutParams(0,-1,1f).apply { if(childCount>0) marginStart=dp(7) })
    }
    private fun page(route:String) = menu.openUnvrslPage(route)
    private fun message(value:String) = Toast.makeText(a,value,Toast.LENGTH_SHORT).show()
    private fun system(action:String) {
        menu.close()
        if(runCatching { a.startActivity(Intent(action)) }.isFailure) page(Tools.TV_SETTINGS)
    }

    fun gear() {
        val pane=box()
        pane.background=home.pane(pane,20,145)
        pane.setPadding(dp(7),dp(7),dp(7),dp(7))
        pane.line(card("Настройки главного экрана","Язык, погода, сцены, приложения и профили",R.drawable.hub_switches) {
            settings()
        },56,0)
        pane.line(card("Настройки ТВ","Wi-Fi, изображение, звук и другие настройки ТВ",R.drawable.hub_gear) {
            page(Tools.TV_SETTINGS)
        },56,3)
        val anchor=a.currentFocus
        val pos=IntArray(2)
        anchor?.getLocationInWindow(pos)
        val w=dp(minOf(width-56,390))
        val x=(pos[0]+(anchor?.width?:0)/2-w/2).coerceIn(dp(24),maxOf(dp(24),dp(width)-w-dp(24)))
        val lp=FrameLayout.LayoutParams(w,-2,Gravity.BOTTOM or Gravity.START)
        lp.leftMargin=x
        lp.bottomMargin=dp(147)
        menu.presentHub(pane,lp,false)
    }

    private fun network():String {
        val cm=a.getSystemService(ConnectivityManager::class.java)
        val caps=cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Нет сети"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Подключено"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Сеть"
        }
    }

    fun controls() {
        val pane=box()
        pane.background=home.pane(pane,26,113)
        pane.setPadding(dp(13),dp(10),dp(13),dp(15))
        val tile=((minOf(height-36,632)-114)/7).coerceIn(39,72)
        pane.clipChildren=true
        val stack=box()
        val scroll=ScrollView(a)
        scroll.isVerticalScrollBarEnabled=false
        scroll.addView(stack)
        pane.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val pair=box(false)
        pair.cell(card("Wi-Fi",network(),R.drawable.hub_wifi,0xff55c2ff.toInt()){ page(Tools.WIFI) })
        pair.cell(card("Bluetooth","Настройки",R.drawable.hub_bt,0xff55c2ff.toInt()){ page(Tools.BLUETOOTH) })
        stack.line(pair,tile)
        val mem=ActivityManager.MemoryInfo()
        a.getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
        val used=100-mem.availMem*100/mem.totalMem.coerceAtLeast(1)
        stack.line(card("Память","$used% занято  ·  Управление приложениями",R.drawable.hub_chip) {
            system(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
        },tile)
        val on=runCatching { VpnWatch.isOn(a) }.getOrNull()
        val vpn=card("VPN",when(on){true->"Подключён";false->"Выключен";null->"Выбрать клиент"},R.drawable.hub_shield) { page(Tools.VPN_TOGGLE) }
        vpn.setOnLongClickListener { page(Tools.VPN);true }
        stack.line(vpn,tile)
        val audio=a.getSystemService(AudioManager::class.java)
        val volume=audio.getStreamVolume(AudioManager.STREAM_MUSIC)*100/audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        stack.line(card("Звук","Громкость $volume%  ·  Затемнение",R.drawable.hub_sound) { menu.openLevels() },tile)
        val left=app.sleepTimer.minutesLeft(System.currentTimeMillis())
        stack.line(card("Таймер сна",if(left>0) "Осталось $left мин" else "Выключен",R.drawable.hub_clock) { timer() },tile)
        stack.line(card("Спящий режим","Заставка",R.drawable.hub_sleep,0xffffd66b.toInt()) { system(Settings.ACTION_DREAM_SETTINGS) },tile)
        stack.line(card("Выключить экран","Блокировка телевизора",R.drawable.hub_power,0xffff795f.toInt()) {
            if(HomeOverrideService.sleepTv()) menu.close() else {
                message("Для блокировки включите службу UNVRSL TV")
                system(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }
        },tile)
        val bar=box(false)
        fun shortcut(icon:Int,label:String,action:()->Unit) {
            bar.cell(card("",symbol=icon,action=action).apply { contentDescription=label })
        }
        shortcut(R.drawable.hub_grid,"Все приложения",menu.onAppLibraryRequested)
        shortcut(R.drawable.hub_remote,"Пульт с телефона") { menu.openPhoneInfo() }
        shortcut(R.drawable.hub_gear,"Настройки") { settings() }
        shortcut(R.drawable.hub_search,"Поиск приложений") { search() }
        pane.line(bar,46,8)
        val lp=FrameLayout.LayoutParams(dp(minOf(365,width-48)),minOf(dp(632),dp(height-36)),Gravity.END or Gravity.CENTER_VERTICAL)
        lp.marginEnd=dp(20)
        menu.presentHub(pane,lp,true)
    }

    private fun timer() {
        val values=listOf(0,15,30,45,60,90,120)
        AlertDialog.Builder(a).setTitle("Таймер сна").setItems(values.map { if(it==0) "Выключить" else "$it мин" }.toTypedArray()) { _,i ->
            if(i!=0 && !LinkOpener.serviceOn(a)) {
                message("Для таймера включите службу UNVRSL TV")
                system(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            } else if(app.sleepTimer.set(values[i],System.currentTimeMillis())) {
                app.server.onSleepChanged?.invoke()
                controls()
            }
        }.show()
    }

    private fun search() {
        val field=EditText(a)
        field.setSingleLine(true)
        AlertDialog.Builder(a).setTitle("Поиск приложений").setView(field)
            .setPositiveButton("Найти") { _,_ ->
                val found=app.lastDock.orEmpty().filter { it.label.contains(field.text.toString().trim(),true) }
                if(found.isEmpty()) message("Приложения не найдены")
                else AlertDialog.Builder(a).setTitle("Приложения").setItems(found.map { it.label }.toTypedArray()) { _,index ->
                    menu.close()
                    if(!app.catalog.open(found[index])) message("Не удалось открыть приложение")
                }.show()
            }.setNegativeButton("Отмена",null).show()
        field.requestFocus()
    }

    private val sections=listOf(
        "Вид и сцены" to R.drawable.hub_land,
        "Погода и местоположение" to R.drawable.hub_cloud,
        "Приложения" to R.drawable.hub_grid,
        "Профиль" to R.drawable.hub_person,
        "Панель управления" to R.drawable.hub_switches,
        "Кнопки пульта" to R.drawable.hub_remote,
        "Виджеты и кнопки" to R.drawable.hub_bolt,
        "Язык" to R.drawable.hub_info,
        "Дополнительно" to R.drawable.hub_shield,
        "Обновления" to R.drawable.hub_clock,
        "О приложении" to R.drawable.hub_info,
        "Шрифты и часы" to R.drawable.hub_clock
    )

    internal fun fontGallery() {
        val content=box().apply { clipChildren=true }
        content.setPadding(dp(36),dp(22),dp(36),dp(20))
        content.line(text("Шрифт часов",23,true),36,0)
        val grid=box()
        val scroll=ScrollView(a).apply { isVerticalScrollBarEnabled=false;clipChildren=true }
        scroll.addView(grid)
        content.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val selected=app.settings.clockFont
        var target:View?=null
        Fonts.labels.entries.chunked(if(width>=840) 4 else 3).forEach { group ->
            val line=box(false)
            group.forEach { (id,label) ->
                val item=box()
                item.gravity=Gravity.CENTER
                val sample=text("10:08",if(width>=840) 47 else 36)
                sample.typeface=Fonts.clock(a,id)
                sample.letterSpacing=-.035f
                sample.gravity=Gravity.CENTER
                val title=text(if(id==selected) "✓  $label" else label,13,true)
                title.gravity=Gravity.CENTER
                item.addView(sample)
                item.addView(title)
                item.isFocusable=true
                item.contentDescription=label
                fun paint(focus:Boolean) {
                    val ink=if(focus) 0xff172236.toInt() else Color.WHITE
                    sample.setTextColor(ink)
                    title.setTextColor(ink)
                    item.background=fill(if(focus) Color.WHITE else 0x30ffffff,17,
                        if(id==selected) Color.WHITE else 0x42ffffff)
                }
                paint(false)
                item.setOnFocusChangeListener { _,f -> paint(f) }
                item.setOnClickListener {
                    app.settings.clockFont=id
                    a.findViewById<TextView>(R.id.time).typeface=Fonts.clock(a,id)
                    home.header()
                    menu.close()
                }
                if(id==selected) target=item
                line.cell(item)
            }
            grid.line(line,((height-144)/4).coerceIn(88,130),7)
        }
        content.line(text("OK  Применить       Назад  К настройкам",13),26,6)
        menu.presentHub(content,FrameLayout.LayoutParams(-1,-1),true) { settings(11) }
        target?.requestFocus()
    }

    fun settings(initial:Int=0) {
        val content=box(false)
        val px=dp(if(width>=850) 38 else 22)
        content.setPadding(px,dp(26),px,dp(20))
        val side=box()
        val right=box().apply { clipChildren=true }
        side.clipChildren=true
        content.addView(side,LinearLayout.LayoutParams(dp(minOf(303,width/3)),-1).apply {marginEnd=dp(27)})
        content.addView(right,LinearLayout.LayoutParams(0,-1,1f))
        val head=text("Настройки главного экрана",if(width<860) 16 else 20,true)
        side.line(head,32,0)
        val cats=box()
        val nav=ScrollView(a)
        nav.isVerticalScrollBarEnabled=false
        nav.addView(cats)
        side.addView(nav,LinearLayout.LayoutParams(-1,0,1f).apply {topMargin=dp(10)})
        val title=text("",21,true)
        right.line(title,32,0)
        val scroller=ScrollView(a).apply { clipChildren=true;clipToPadding=true }
        scroller.isVerticalScrollBarEnabled=false
        val rows=box()
        rows.setPadding(dp(6),0,dp(6),dp(10))
        scroller.addView(rows)
        right.addView(scroller,LinearLayout.LayoutParams(-1,0,1f).apply {topMargin=dp(6)})
        val hint=text("OK  Изменить      Назад  Вернуться",12)
        hint.gravity=Gravity.CENTER
        hint.background=fill(0x19000000,13,0x65ffffff)
        right.addView(hint,LinearLayout.LayoutParams(dp(239),dp(31)).apply { topMargin=dp(12) })
        var active=-1
        fun open(index:Int) {
            if(index==active) return
            active=index
            title.text=sections[index].first
            for(i in 0 until cats.childCount) {
                val v=cats.getChildAt(i)
                v.isSelected=i==index
                if(!v.isFocused) v.background=if(i==index) fill(0x48ffffff) else null
            }
            rows.removeAllViews()
            scroller.scrollTo(0,0)
            populate(index,rows)
            for(i in 0 until rows.childCount) rows.getChildAt(i).setOnKeyListener { _,key,event ->
                if(key!=KeyEvent.KEYCODE_DPAD_LEFT) false else {
                    if(event.action==KeyEvent.ACTION_DOWN) cats.getChildAt(active).requestFocus()
                    true
                }
            }
        }
        fun intoRows() {
            for(i in 0 until rows.childCount) if(rows.getChildAt(i).isFocusable) {
                rows.getChildAt(i).requestFocus()
                return
            }
        }
        sections.forEachIndexed { index, (label,icon) ->
            val item=card(label,symbol=icon,plain=true) { open(index);intoRows() }
            val paint=item.onFocusChangeListener
            item.setOnFocusChangeListener { v,focused ->
                if(focused) open(index)
                paint?.onFocusChange(v,focused)
            }
            item.setOnKeyListener { _,key,event ->
                if(key!=KeyEvent.KEYCODE_DPAD_RIGHT) false else {
                    if(event.action==KeyEvent.ACTION_DOWN) intoRows()
                    true
                }
            }
            cats.line(item,((height-106)/sections.size-3).coerceIn(29,40),3)
        }
        open(initial)
        menu.presentHub(content,FrameLayout.LayoutParams(-1,-1),true) {
            if(right.hasFocus()) cats.getChildAt(active).requestFocus() else menu.close()
        }
        cats.getChildAt(initial).requestFocus()
    }

    private fun populate(section:Int, rows:LinearLayout) {
        val settings=app.settings
        fun group(label:String) {
            rows.line(text(label.uppercase(),11,true).apply {alpha=.78f;gravity=Gravity.CENTER_VERTICAL},20,10)
        }
        fun entry(label:String,desc:String="",action:()->Unit) {
            rows.line(card(label,desc,action=action),if(desc.isEmpty()) 40 else 52,4)
        }
        fun option(label:String,values:List<String>,index:Int,apply:(Int)->Unit) {
            var current=index.coerceAtLeast(0)
            lateinit var button:LinearLayout
            fun caption() = "$label     ·     ${values[current]}"
            button=card(caption()) {
                current=(current+1)%values.size
                apply(current)
                ((button.getChildAt(0) as LinearLayout).getChildAt(0) as TextView).text=caption()
                button.contentDescription=caption()
            }
            rows.line(button,40,4)
        }
        fun toggle(label:String,key:String,initial:Boolean=true) {
            option(label,listOf("Выкл.","Вкл."),if(pref.getBoolean(key,initial)) 1 else 0) {
                pref.edit().putBoolean(key,it==1).apply()
                home.resume()
            }
        }
        fun scale(label:String,key:String,values:List<Int>,initial:Int=100) {
            option(label,values.map{"$it%"},values.indexOf(pref.getInt(key,initial))) {
                pref.edit().putInt(key,values[it]).apply()
                home.header()
                home.sizeDock()
            }
        }
        when(section) {
            0 -> {
                entry("Шрифты и часы","16 начертаний и 4 стиля интерфейса") { this@TvHub.settings(11) }
                group("Панель приложений")
                scale("Размер панели приложений","dockScale",listOf(80,90,100,110,115))
                group("Вид")
                entry("Стеклянные часы","Крупное время и сменяющиеся фотографии") {
                    pref.edit().putBoolean("showTime",true).putBoolean("crystalTime",true).apply()
                    app.wallpapers.mode=WallpaperStore.MODE_ALL
                    home.header()
                    menu.close()
                    menu.onWallpaperChanged()
                }
                entry("Одно фото","Выберите постоянный фон") { menu.openWallpaperPicker() }
                group("Сцены")
                app.wallpapers.all().take(3).forEachIndexed { i,scene ->
                    val name=when(scene.caption.substringBefore(',')) {
                        "Moraine Lake at sunrise" -> "Рассвет на озере Морейн"
                        "Spruce forest at Holma" -> "Еловый лес"
                        "The Twelve Apostles" -> "Скалы у океана"
                        "" -> if(scene.key.contains("unvrsl")) "Дюны" else "Сцена ${i+1}"
                        else -> scene.caption.substringBefore(',')
                    }
                    val tile=card(name) {
                        app.wallpapers.pinnedKey=scene.key
                        app.wallpapers.mode=WallpaperStore.MODE_PINNED
                        menu.close()
                        menu.onWallpaperChanged()
                    }
                    val picture=ImageView(a)
                    picture.scaleType=ImageView.ScaleType.CENTER_CROP
                    picture.background=fill(0x22ffffff,6)
                    picture.clipToOutline=true
                    tile.addView(picture,0,LinearLayout.LayoutParams(dp(49),dp(29)).apply {marginEnd=dp(12)})
                    rows.line(tile,44,4)
                    menu.sceneThumb(picture,scene)
                }
                entry("Все фотографии и альбомы") { menu.openWallpaperPicker() }
                val durations=listOf(15,30,45,60,120,300,600)
                option("Длительность сцены",durations.map { "$it с" },durations.indexOf(settings.photoIntervalSeconds)) {
                    settings.photoIntervalSeconds=durations[it]
                    menu.onWallpaperChanged()
                }
                entry("Темы и ночной режим") { menu.openLegacySection(0) }
            }
            11 -> {
                group("Оформление")
                entry("Шрифт часов",Fonts.labels[settings.clockFont].orEmpty()+"  ·  16 вариантов") { fontGallery() }
                val styles=listOf("regular","compact","strong","book")
                option("Интерфейс",listOf("Системный","Компактный","Контрастный","Книжный"),
                    styles.indexOf(pref.getString("uiStyle","regular") ?: "regular")) {
                    pref.edit().putString("uiStyle",styles[it]).apply()
                    home.resume()
                    rows.post { if(rows.isAttachedToWindow) this@TvHub.settings(11) }
                }
                toggle("Показывать часы","showTime")
                toggle("Стеклянный стиль","crystalTime")
                toggle("Жирный шрифт","clockBold",false)
                scale("Ширина цифр","clockWidth",listOf(76,88,100,110),88)
                scale("Размер часов","clockScale",listOf(70,85,100,115,125))
                toggle("Дата цифрами","numericDate",false)
                entry("Формат времени и даты") { menu.openLegacySection(1) }
            }
            1 -> {
                group("Местоположение")
                entry("Город",app.weather.place()?.name ?: "Выбрать город") { menu.close();home.chooseCity() }
                toggle("Погода на главном экране","homeClimate")
                entry("Прогноз и единицы измерения") { menu.openLegacySection(1) }
            }
            2 -> {
                entry("Все приложения","Удерживайте OK на значке для изменения порядка",menu.onAppLibraryRequested)
                entry("Порядок, скрытые приложения и значки") { menu.openLegacySection(2) }
                entry("Управление приложениями Android") { system(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS) }
            }
            3 -> {
                entry("Имя в приветствии",pref.getString("displayName","").orEmpty().ifBlank { "Добавить имя" }) { menu.close();home.editName() }
                toggle("Приветствие","greet")
                entry("Заметка на главном экране") { menu.close();home.editNote() }
            }
            4 -> {
                entry("Открыть панель управления","Кнопка «Меню» или долгое нажатие на шестерёнку") { controls() }
                entry("Подключения и телефон") { menu.openLegacySection(4) }
                entry("VPN и профиль подключения") { page(Tools.VPN) }
                entry("Громкость и затемнение") { menu.openLevels() }
            }
            5 -> {
                entry("Пульт на телефоне","Сканируйте QR-код в домашней сети") { menu.openPhoneInfo() }
                val colors=listOf("red","green","yellow","blue")
                listOf("Красная","Зелёная","Жёлтая","Синяя").forEachIndexed { i,name ->
                    val color=colors[i]
                    val key=settings.buttonTarget(color)
                    val names=HomeExtras.actions
                    val choices=listOf("Не назначена")+names.values
                    entry(name, names[key?.removePrefix("hub:") ?: ""] ?: if(key==null) choices.first() else "Приложение") {
                        AlertDialog.Builder(a).setTitle(name).setItems(choices.toTypedArray()) { _,idx ->
                            settings.setButtonTarget(color,if(idx==0) null else "hub:"+names.keys.elementAt(idx-1))
                            this@TvHub.settings(5)
                        }.show()
                    }
                }
                entry("Цветные кнопки","Удерживайте OK на приложении, чтобы назначить кнопку",menu.onAppLibraryRequested)
                entry("Кнопка настроек телевизора") { page(Tools.REMOTE) }

            }
            6 -> {
                toggle("Показывать только по ↑","cleanHome",false)
                toggle("Погода","homeClimate")
                entry("Изменить город") { menu.close();home.chooseCity() }
                entry("Редактировать заметку") { menu.close();home.editNote() }
                entry("Настроить VPN") { page(Tools.VPN) }
                HomeExtras.slots.entries.forEachIndexed { i,(key,fallback) ->
                    val names=HomeExtras.actions
                    option("Кнопка ${i+1}",names.values.toList(),names.keys.toList().indexOf(pref.getString(key,fallback) ?: fallback)) {
                        pref.edit().putString(key,names.keys.elementAt(it)).apply()
                        home.resume()
                    }
                }
                toggle("Больше прозрачности","softDock",false)
                toggle("Кнопка VPN","vpnVisible")
                toggle("Заметка","notesVisible")
                toggle("Курсы валют","fxVisible")
                entry("Валютные пары") { menu.close();home.editPairs() }
                entry("Виджеты и файлы") { menu.openLegacySection(5) }
            }
            7 -> entry("Язык интерфейса",I18n.nameOf(a,settings.language)) { menu.openSettings() }
            8 -> {
                entry("Резервная копия и диагностика") { menu.openLegacySection(6) }
                entry("Системные настройки ТВ") { page(Tools.TV_SETTINGS) }
                entry("Заставка") { system(Settings.ACTION_DREAM_SETTINGS) }
            }
            9 -> {
                entry("Проверить обновления") { app.updater.check();menu.close();message("Запрошена проверка обновлений") }
                entry("Параметры обновлений") { menu.openSettings() }
            }
            else -> {
                group("UNVRSL TV")
                entry("Версия "+a.packageManager.getPackageInfo(a.packageName,0).versionName,
                    android.os.Build.MODEL+"  ·  Android "+android.os.Build.VERSION.RELEASE) { page(Tools.DIAGNOSTICS) }
                entry("Настроить с телефона") { menu.openPhoneInfo() }
            }
        }
    }
}
