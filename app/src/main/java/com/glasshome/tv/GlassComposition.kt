package com.glasshome.tv

/** Presets resolve only automatic widget positions; explicit positions win. */
object GlassComposition {
    fun place(preset: String, chosen: String): String = when {
        chosen != "home" -> chosen
        preset == "split" -> "left"
        preset == "right" -> "right"
        preset == "center" -> "bottom"
        else -> "off"
    }

    fun clock(preset: String, chosen: String): String = when {
        chosen != "auto" -> chosen
        preset == "ambient" -> "right"
        else -> "center"
    }
}
