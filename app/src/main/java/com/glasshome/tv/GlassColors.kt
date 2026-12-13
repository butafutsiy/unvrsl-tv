package com.glasshome.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Regional averages from the lower wallpaper before hardware upload. */
internal data class GlassColors(val left:Int, val center:Int, val right:Int) {
    companion object {
        val neutral = GlassColors(0xff788599.toInt(),0xff8595ae.toInt(),0xff677890.toInt())

        fun sample(image: Bitmap): GlassColors {
            if (image.isRecycled || image.config == Bitmap.Config.HARDWARE) return neutral
            fun band(start: Int): Int {
                var r = 0
                var g = 0
                var b = 0
                for (i in start until start+8) for (j in 12..17) {
                    val pixel = image.getPixel((image.width-1)*(2*i+1)/48,(image.height-1)*j/19)
                    r += Color.red(pixel)
                    g += Color.green(pixel)
                    b += Color.blue(pixel)
                }
                return Color.rgb(r/48,g/48,b/48)
            }
            return GlassColors(band(0),band(8),band(16))
        }
    }

    fun surface(density:Float, radius:Int, soft:Boolean=false, panel:Boolean=false, band:Int=1):GradientDrawable {
        val color = when (band) { 0 -> left; 2 -> right; else -> center }
        fun tint(base:Int, weight:Int, alpha:Int):Int {
            fun channel(v:Int) = base + v*weight/100
            return Color.argb(alpha,channel(Color.red(color)),channel(Color.green(color))+3,channel(Color.blue(color))+8)
        }
        val opacity = if (panel) 242 else if (soft) 161 else 197
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
            tint(if(panel) 23 else 46, if(panel) 24 else 32,opacity),
            tint(17,if(panel) 18 else 27,opacity),
            tint(9,if(panel) 11 else 19,opacity+10)
        )).apply {
            cornerRadius = radius*density
            setStroke(density.toInt().coerceAtLeast(1),Color.argb(if(panel) 98 else 148,255,255,255))
        }
    }
}
