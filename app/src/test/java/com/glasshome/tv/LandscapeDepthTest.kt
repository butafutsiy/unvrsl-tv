package com.glasshome.tv

import org.junit.Assert.*
import org.junit.Test

class LandscapeDepthTest {
    @Test fun flatImageDoesNotInventForeground() {
        assertNull(LandscapeDepth.detect(IntArray(96 * 54) { 0xff7799bb.toInt() }, 96, 54))
    }

    @Test fun contrastHorizonIsFound() {
        val pixels = IntArray(96 * 54) { i ->
            val y = i / 96
            val x = i % 96
            if (y < 25 + x / 16) 0xffaaccff.toInt() else 0xff223344.toInt()
        }
        val edge = LandscapeDepth.detect(pixels, 96, 54)!!
        assertEquals(96, edge.size)
        assertTrue(edge.first() in 0.40f..0.52f)
        assertTrue(edge.last() > edge.first())
    }
}
