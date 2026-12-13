package com.glasshome.tv

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.view.*
import android.widget.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application=GlassHomeApp::class,sdk=[34],qualifiers="w960dp-h540dp-mdpi")
class TvHubTest {
    @Test fun followsWallpaperAcrossTheScreen() {
        val bitmap=Bitmap.createBitmap(256,144,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        c.drawColor(Color.BLUE)
        c.drawRect(0f,0f,256f,72f,Paint().apply { color=Color.WHITE })
        val map=requireNotNull(GlassMap.create(bitmap,PhotoFraming(false,.5f)))
        assertTrue(map.brightTop())
        assertEquals(Color.BLUE,map.pixels.getPixel(27,16))
        assertEquals(Color.WHITE,map.pixels.getPixel(27,1))
    }

    @Test fun remoteRoutesAndBounds() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        val a=controller.get()
        val app=a.application as GlassHomeApp
        a.setContentView(R.layout.home_glass)
        val root=a.findViewById<FrameLayout>(R.id.root)
        val overlay=a.findViewById<FrameLayout>(R.id.overlay)
        val menu=Overlays(a,overlay,app)
        a.getSharedPreferences("unvrsl_tv",0).edit().putBoolean("fxVisible",true).putLong("fxTime",System.currentTimeMillis()).putString("fxData","USD  80,20\nEUR  93,65").putString("note0","Кино в 20:00").apply()
        val home=HomeExtras(a,menu,app.weather) {}
        menu.home=home
        home.attach()
        home.resume()
        val photo=a.assets.open("wallpapers/nature-01.jpg").use { BitmapFactory.decodeStream(it)!! }
        root.background=BitmapDrawable(a.resources,photo)
        home.tint(GlassColors.sample(photo),GlassMap.create(photo,PhotoFraming(false,.5f)))
        a.findViewById<TextView>(R.id.brand).text="UNVRSL TV"
        a.findViewById<TextView>(R.id.time).text="13:21"
        a.findViewById<TextView>(R.id.date).text="четверг, 5 ноября"
        a.findViewById<TextView>(R.id.weather).apply { text="1°  Мокрый снег";visibility=View.VISIBLE }
        a.findViewById<TextView>(R.id.salutation).text="Добрый день"
        val dock=a.findViewById<LinearLayout>(R.id.dock)
        val tiles=DockTiles(a,"glass") { a.findViewById<TextView>(R.id.dock_label).text=it.label }
        for(name in listOf("hdmi","apple-tv","nintendo-switch","playstation","stick","xbox","gear","more")) {
            val art=when(name) {
                "gear" -> a.getDrawable(R.drawable.unvrsl_settings)
                "more" -> a.getDrawable(R.drawable.apps_grid)
                else -> a.assets.open("icons/toy-$name.png").use { BitmapDrawable(a.resources,it) }
            }
            dock.addView(tiles.make(DockItem(name,if(name=="gear") "Настройки" else name,null,null,art,art),Typeface.DEFAULT))
        }
        fun draw(name:String) {
            fun spec(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
            root.measure(spec(960),spec(540))
            root.layout(0,0,960,540)
            val image=Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            if(name=="fonts") {
                val grid=((overlay.getChildAt(0) as LinearLayout).getChildAt(1) as ScrollView).getChildAt(0) as LinearLayout
                val tile=(grid.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout
                val sample=tile.getChildAt(0)
                val pos=IntArray(2)
                sample.getLocationInWindow(pos)
                var ink=0
                for(y in pos[1] until pos[1]+sample.height) for(x in pos[0] until pos[0]+sample.width) {
                    val pixel=image.getPixel(x,y)
                    if(if(tile.isFocused) Color.red(pixel)<80 else Color.red(pixel)>235) ink++
                }
                assertTrue("Clock digits should render inside the selected card",ink>70)
            }
            val folder=java.io.File("build/reports/tv")
            folder.mkdirs()
            java.io.File(folder,"$name.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG,89,it) }
        }
        try {
            dock.getChildAt(6).requestFocus()
            a.findViewById<TextView>(R.id.dock_label).visibility=View.INVISIBLE
            home.settle()
            draw("home")
            val shelf=a.findViewById<LinearLayout>(R.id.home_shelf)
            assertEquals(View.VISIBLE,shelf.visibility)
            assertEquals("Телефон",(shelf.getChildAt(4) as TextView).text.toString())
            assertTrue(shelf.bottom<=a.findViewById<View>(R.id.glass_dock_frame).top)
            assertEquals(16,Fonts.labels.size)
            a.getSharedPreferences("unvrsl_tv",0).edit().putBoolean("cleanHome",true).putString("slot1","sound").apply()
            home.resume()
            assertEquals(View.GONE,shelf.visibility)
            assertEquals("Звук",(shelf.getChildAt(4) as TextView).text.toString())
            TvHub(a,app,menu).fontGallery()
            draw("fonts")
            menu.close()
            menu.openGear()
            draw("gear")
            val popup=overlay.getChildAt(0) as LinearLayout
            assertEquals(2,popup.childCount)
            assertTrue(popup.bottom<=a.findViewById<View>(R.id.glass_dock_frame).top)
            popup.getChildAt(0).performClick()
            org.robolectric.Shadows.shadowOf(a.mainLooper).idle()
            draw("settings")
            val split=overlay.getChildAt(0) as LinearLayout
            assertEquals(2,split.childCount)
            assertTrue(split.getChildAt(0).width<split.getChildAt(1).width)
            val left=split.getChildAt(0) as LinearLayout
            val categories=(left.getChildAt(1) as ScrollView).getChildAt(0) as LinearLayout
            categories.getChildAt(0).performClick()
            assertTrue(split.getChildAt(1).hasFocus())
            menu.back()
            assertTrue(left.hasFocus())
            menu.back()
            assertFalse(menu.isOpen)
            menu.openUnvrslControls()
            draw("controls")
            val drawer=overlay.getChildAt(0)
            assertTrue(drawer.left>480)
            assertTrue(drawer.bottom<=540 && drawer.right<=960)
            menu.back()
            assertFalse(menu.isOpen)
        } finally {
            home.destroy()
            controller.pause().stop().destroy()
        }
    }
}
