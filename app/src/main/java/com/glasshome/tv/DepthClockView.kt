package com.glasshome.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.widget.TextView

/** Clips only the clock glyphs; the original photo stays behind the whole UI. */
class DepthClockView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : TextView(context, attrs) {
    var scene: DepthScene? = null
        set(value) { field = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val depth = scene
        val root = rootView.findViewById<android.view.View>(R.id.root)
        if (depth == null || root == null || width == 0 || root.width == 0 || depth.framing.fitWhole) {
            super.onDraw(canvas)
            return
        }
        val matrix = depth.framing.cropMatrix(depth.width, depth.height, root.width, root.height)
        val points = FloatArray(depth.horizon.size * 2)
        for (i in depth.horizon.indices) {
            points[i * 2] = depth.width * i.toFloat() / (depth.horizon.size - 1)
            points[i * 2 + 1] = depth.height * depth.horizon[i]
        }
        matrix.mapPoints(points)
        val own = IntArray(2)
        val origin = IntArray(2)
        getLocationInWindow(own)
        root.getLocationInWindow(origin)
        val dx = (own[0] - origin[0]).toFloat()
        val dy = (own[1] - origin[1]).toFloat()
        val baselineY = baseline.toFloat()
        val glyphTop = baselineY + paint.ascent()
        val glyphBottom = baselineY
        val half = paint.measureText(text.toString()) / 2f
        val left = width / 2f - half
        val right = width / 2f + half
        val intersecting = depth.horizon.indices.filter { points[it * 2] - dx in left..right }
        if (intersecting.isEmpty()) { super.onDraw(canvas); return }
        val maxCover = intersecting.maxOf { ((glyphBottom - (points[it * 2 + 1] - dy)) / (glyphBottom - glyphTop).coerceAtLeast(1f)).coerceIn(0f,1f) }
        val meanCover = intersecting.map { ((glyphBottom - (points[it * 2 + 1] - dy)) / (glyphBottom - glyphTop).coerceAtLeast(1f)).coerceIn(0f,1f) }.average()
        // Never sacrifice clock legibility for an uncertain horizon.
        if (maxCover > .38f || meanCover > .23 || meanCover < .015) { super.onDraw(canvas); return }
        val path = Path()
        path.moveTo(-dx + points[0], -dy - root.height)
        for (i in depth.horizon.indices) path.lineTo(points[i * 2] - dx, points[i * 2 + 1] - dy)
        path.lineTo(points[points.size - 2] - dx, -dy - root.height)
        path.close()
        val saved = canvas.save()
        canvas.clipPath(path)
        super.onDraw(canvas)
        canvas.restoreToCount(saved)
    }
}
