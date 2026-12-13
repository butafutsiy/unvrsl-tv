package com.glasshome.tv

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Conservative local horizon detection for landscape wallpapers. Not a general
 * subject-segmentation model: ambiguous or low-contrast pictures return null.
 */
object LandscapeDepth {
    fun detect(bitmap: Bitmap): FloatArray? {
        val w = 96
        val h = 54
        val sample = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        try { sample.getPixels(pixels, 0, w, 0, 0, w, h) }
        finally { if (sample !== bitmap) sample.recycle() }
        return detect(pixels, w, h)
    }

    private fun distance(a: Int, b: Int): Int =
        (abs((a ushr 16 and 255) - (b ushr 16 and 255)) + abs((a ushr 8 and 255) - (b ushr 8 and 255)) +
            abs((a and 255) - (b and 255))) / 3

    fun detect(pixels: IntArray, w: Int, h: Int): FloatArray? {
        if (w < 16 || h < 20 || pixels.size != w * h) return null
        val edges = IntArray(w) { -1 }
        for (x in 0 until w) {
            val sky = pixels[(h / 10) * w + x]
            for (y in h / 5 until h * 4 / 5 - 2) {
                val above = pixels[(y - 2) * w + x]
                val below = pixels[(y + 2) * w + x]
                if (distance(above, sky) <= 34 && distance(below, sky) >= 38 &&
                    distance(above, below) >= 32 && distance(pixels[(y + 1) * w + x], sky) >= 30) {
                    edges[x] = y
                    break
                }
            }
        }
        if (edges.count { it >= 0 } < w * .85) return null
        val known = edges.indices.filter { edges[it] >= 0 }
        if (known.zipWithNext().count { (a,b) -> abs(edges[a] - edges[b]) > h / 8 } > w / 12) return null
        for (x in edges.indices) {
            if (edges[x] >= 0) continue
            val l = known.lastOrNull { it < x }
            val r = known.firstOrNull { it > x }
            edges[x] = when {
                l == null -> edges[r!!]
                r == null -> edges[l]
                else -> edges[l] + (edges[r] - edges[l]) * (x - l) / (r - l)
            }
        }
        val smooth = FloatArray(w) { x ->
            val start = (x - 1).coerceAtLeast(0)
            val end = (x + 1).coerceAtMost(w - 1)
            (start..end).map { edges[it] }.sorted()[(end - start + 1) / 2].toFloat() / h
        }
        return smooth
    }
}

data class DepthScene(val width: Int, val height: Int, val framing: PhotoFraming, val horizon: FloatArray)
