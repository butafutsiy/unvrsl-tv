package com.glasshome.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View

/** Small wallpaper texture, sampled off the UI thread; no per-frame screenshot or GPU readback. */
class AdaptiveDockGlass(
    private val owner: View,
    private val sample: Bitmap,
    private val framing: PhotoFraming
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shader = BitmapShader(sample, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val rect = RectF()
    private val own = IntArray(2)
    private val origin = IntArray(2)
    private var opacity = 255
    private var filter: ColorFilter? = null

    override fun draw(canvas: Canvas) {
        val root = owner.rootView.findViewById<View>(R.id.root) ?: return
        if (root.width <= 0 || root.height <= 0) return
        root.getLocationInWindow(origin)
        owner.getLocationInWindow(own)
        val matrix = framing.cropMatrix(sample.width, sample.height, root.width, root.height)
        matrix.postTranslate((origin[0] - own[0]).toFloat(), (origin[1] - own[1]).toFloat())
        shader.setLocalMatrix(matrix)
        rect.set(bounds)
        val radius = 25 * owner.resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.shader = shader
        paint.alpha = opacity
        paint.colorFilter = filter
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(0x18ffffff, 0x550d1118, 0x9910151a.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = owner.resources.displayMetrics.density
        paint.color = 0x30ffffff
        paint.alpha = 0x30 * opacity / 255
        rect.inset(paint.strokeWidth / 2f, paint.strokeWidth / 2f)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }
    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
