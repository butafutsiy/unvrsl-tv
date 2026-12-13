package com.glasshome.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class GlassCompositionTest {
    @Test fun presetsOnlyControlAutoPositions() {
        assertEquals("left", GlassComposition.place("split", "home"))
        assertEquals("right", GlassComposition.place("right", "home"))
        assertEquals("bottom", GlassComposition.place("center", "home"))
        assertEquals("off", GlassComposition.place("minimal", "home"))
        assertEquals("left", GlassComposition.place("oled", "left"))
        assertEquals("center", GlassComposition.place("ambient", "center"))
    }
    @Test fun ambientClockDefaultsRightAndManualWins() {
        assertEquals("right", GlassComposition.clock("ambient", "auto"))
        assertEquals("left", GlassComposition.clock("ambient", "left"))
        assertEquals("center", GlassComposition.clock("split", "auto"))
    }
}
