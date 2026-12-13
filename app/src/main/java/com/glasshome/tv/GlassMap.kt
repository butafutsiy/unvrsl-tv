package com.glasshome.tv

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View

/** Small filtered wallpaper in screen coordinates. No screen captures or full-size blur passes. */
internal class GlassMap(val pixels: Bitmap) {
    companion object {
        fun create(photo: Bitmap, framing: PhotoFraming): GlassMap? {
            if (photo.isRecycled || photo.config == Bitmap.Config.HARDWARE) return null
            val reduced = Bitmap.createBitmap(256,144,Bitmap.Config.ARGB_8888)
            val brush = Paint(Paint.FILTER_BITMAP_FLAG)
            val canvas = Canvas(reduced)
            canvas.drawBitmap(photo,framing.cropMatrix(photo,256,144),brush)
            if (framing.fitWhole) {
                val fit = Matrix()
                fit.setRectToRect(RectF(0f,0f,photo.width.toFloat(),photo.height.toFloat()),
                    RectF(0f,0f,256f,144f),Matrix.ScaleToFit.CENTER)
                canvas.drawBitmap(photo,fit,brush)
            }
            val small = Bitmap.createScaledBitmap(reduced,64,36,true)
            val result = Bitmap.createScaledBitmap(small,32,18,true)
            small.recycle()
            reduced.recycle()
            return GlassMap(result)
        }
    }

    fun brightTop(): Boolean {
        var sum = 0.0
        for (x in 11..20) for (y in 1..6) sum += Color.luminance(pixels.getPixel(x,y))
        return sum / 60 > 0.5
    }
}

/** Sample the region behind this view. The shape and rim are cached between draws. */
internal class FrostPane(private val view:View, private val source:()->GlassMap?,
                        radius:Int, private val shade:Int, private val rim:Boolean = true): Drawable() {
    private val d = view.resources.displayMetrics.density
    private val r = radius*d
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeWidth=d }
    private val matrix = Matrix()
    private val pos = IntArray(2)
    private var last:Bitmap? = null
    private var texture:BitmapShader? = null
    private var sheen:LinearGradient? = null
    private var opacity = 255
    override fun onBoundsChange(bounds:Rect) {
        rect.set(bounds)
        if (rim) rect.inset(d/2,d/2)
        if (bounds.height() < 1) return
        sheen = LinearGradient(0f,0f,0f,bounds.height().toFloat(),0x38ffffff,0x0affffff,Shader.TileMode.CLAMP)
        edge.shader = LinearGradient(0f,0f,0f,bounds.height().toFloat(),0xaaffffff.toInt(),0x47ffffff,Shader.TileMode.CLAMP)
    }
    override fun draw(canvas:Canvas) {
        val bitmap = source()?.pixels
        if (bitmap != last) {
            texture = bitmap?.let { BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }
            last = bitmap
        }
        if (bitmap != null) {
            view.getLocationInWindow(pos)
            val root = view.rootView
            matrix.setScale(root.width.coerceAtLeast(1).toFloat()/bitmap.width,
                root.height.coerceAtLeast(1).toFloat()/bitmap.height)
            matrix.postTranslate(-pos[0].toFloat(),-pos[1].toFloat())
            texture?.setLocalMatrix(matrix)
        }
        paint.shader=texture
        paint.color=0xff40516a.toInt()
        paint.alpha=opacity
        canvas.drawRoundRect(rect,r,r,paint)
        paint.shader=null
        paint.color=Color.argb(shade*opacity/255,6,12,24)
        canvas.drawRoundRect(rect,r,r,paint)
        if (rim) {
            paint.shader=sheen
            paint.alpha=opacity
            canvas.drawRoundRect(rect,r,r,paint)
            edge.alpha=opacity
            canvas.drawRoundRect(rect,r,r,edge)
        }
    }
    override fun setAlpha(alpha:Int) { opacity=alpha; invalidateSelf() }
    override fun setColorFilter(filter:ColorFilter?) { paint.colorFilter=filter; invalidateSelf() }
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
