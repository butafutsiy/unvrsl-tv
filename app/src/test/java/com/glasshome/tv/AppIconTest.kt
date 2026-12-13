package com.glasshome.tv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Check the UNVRSL mark on both Android launch surfaces. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class AppIconTest {

    private fun render(resource: Int, width: Int, height: Int): Bitmap {
        val drawable = RuntimeEnvironment.getApplication().getDrawable(resource)!!
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    private fun checkMark(image: Bitmap, x: Int, y: Int, scale: Int) {
        fun pixel(u:Int,v:Int) = image.getPixel((u+x)*scale,(v+y)*scale)
        val white = 0xfff5faff.toInt()
        assertEquals(white,pixel(28,38))
        assertEquals(white,pixel(78,38))
        assertEquals(white,pixel(54,80))
        assertEquals(0xff90dfff.toInt(),pixel(54,41))
        assertNotEquals(white,pixel(54,60))
        assertNotEquals(white,pixel(7,38))
    }

    @Test fun appIcon() = checkMark(render(R.drawable.icon,432,432),0,0,4)
    @Test fun tvBanner() = checkMark(render(R.drawable.banner,640,360),106,36,2)
}
