package com.glasshome.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class UnvrslHomeTest {
    @Test fun samplesEachRegionBeforeUpload() {
        val image = Bitmap.createBitmap(48,20,Bitmap.Config.ARGB_8888)
        val colors = listOf(Color.RED,Color.GREEN,Color.BLUE)
        for(x in 0..47) for(y in 0..19) image.setPixel(x,y,colors[x/16])
        assertEquals(GlassColors(Color.RED,Color.GREEN,Color.BLUE),GlassColors.sample(image))
    }

    @Test fun shelfIsAboveDockAndRespectsPhoneNotesAndVisibility() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        a.setContentView(R.layout.home_glass)
        val prefs = a.getSharedPreferences("unvrsl_tv",0)
        prefs.edit().putBoolean("cleanHome",false).putString("note","Old").putString("note0","Phone")
            .putLong("fxTime",System.currentTimeMillis()).putString("fxData","USD/RUB  85.00").apply()
        val overlay = a.findViewById<FrameLayout>(R.id.overlay)
        val menu = Overlays(a,overlay,GlassHomeApp())
        val home = HomeExtras(a,menu,Weather(a)) {}
        try {
            home.attach()
            home.resume()
            val root = a.findViewById<FrameLayout>(R.id.root)
            val row = a.findViewById<LinearLayout>(R.id.home_shelf)
            fun exact(px:Int) = View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY)
            root.measure(exact(1920),exact(1080))
            root.layout(0,0,1920,1080)
            assertTrue(row.bottom <= a.findViewById<View>(R.id.glass_dock_frame).top)
            assertTrue(row.top > 540)
            assertTrue((row.getChildAt(2) as TextView).text.contains("Phone"))
            assertTrue((row.getChildAt(1) as TextView).text.contains("85.00"))
            prefs.edit().putBoolean("vpnVisible",false).putBoolean("notesVisible",false).apply()
            home.resume()
            assertEquals(View.GONE,row.getChildAt(2).visibility)
            assertEquals(View.GONE,row.getChildAt(3).visibility)
            prefs.edit().putBoolean("cleanHome",true).apply()
            row.clearFocus()
            home.resume()
            assertEquals(View.GONE,row.visibility)
            home.focus()
            assertEquals(View.VISIBLE,row.visibility)
        } finally { home.destroy() }
    }
}
