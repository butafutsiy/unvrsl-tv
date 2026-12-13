package com.glasshome.tv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Render the actual launcher resources, not just the unused logo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class AppIconTest {
    private fun render(resource: Int, w: Int, h: Int): Bitmap {
        val drawable = RuntimeEnvironment.getApplication().getDrawable(resource)!!
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, w, h)
            drawable.draw(Canvas(it))
        }
    }

    private fun assertMonochrome(bitmap: Bitmap) {
        var ink = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            assertEquals(255, android.graphics.Color.alpha(p))
            assertEquals(android.graphics.Color.red(p), android.graphics.Color.green(p))
            assertEquals(android.graphics.Color.green(p), android.graphics.Color.blue(p))
            if (android.graphics.Color.red(p) > 240) ink++
        }
        assertTrue("Readable wordmark", ink > bitmap.width * bitmap.height / 40)
        assertTrue("Black negative space", ink < bitmap.width * bitmap.height / 2)
        assertEquals(0xFF0A0A0A.toInt(), bitmap.getPixel(0, 0))
    }

    @Test fun launcherIconUsesApprovedMonogram() {
        val icon = render(R.drawable.icon, 432, 432)
        val logo = render(R.drawable.logo, 432, 432)
        assertMonochrome(icon)
        assertTrue(icon.sameAs(logo))
        // White vertical stroke of U, gap between U and T, and bar of T.
        assertEquals(-1, icon.getPixel(73, 185))
        assertEquals(0xFF0A0A0A.toInt(), icon.getPixel(159, 185))
        assertEquals(-1, icon.getPixel(206, 166))
    }

    @Test fun bannerUsesMonochromeWordmark() {
        val banner = render(R.drawable.banner, 640, 360)
        assertMonochrome(banner)
        assertEquals(-1, banner.getPixel(40, 154))
        assertEquals(-1, banner.getPixel(490, 150))
    }
}
