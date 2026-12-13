package com.glasshome.tv

import android.content.Context
import android.graphics.Typeface

/** The clock typefaces offered on the phone website. */
object Fonts {
    val labels = linkedMapOf(
        "modern" to "Современный",
        "thin" to "Тонкий",
        "light" to "Лёгкий",
        "normal" to "Классика",
        "heavy" to "Плотный",
        "narrow" to "Узкий",
        "compact" to "Узкий жирный",
        "slant" to "Динамика",
        "book" to "Книжный",
        "boldbook" to "Акцент",
        "italicbook" to "Курсив",
        "terminal" to "Терминал",
        "instrument" to "Instrument Serif",
        "dmserif" to "DM Serif",
        "bebas" to "Bebas Neue",
        "spacemono" to "Space Mono"
    )
    fun ui(context: Context, medium: Boolean = false): Typeface {
        val style=context.getSharedPreferences("unvrsl_tv",0).getString("uiStyle","regular")
        val name=when(style) {
            "compact" -> "sans-serif-condensed"
            "strong" -> if(medium) "sans-serif-black" else "sans-serif-medium"
            "book" -> "serif"
            else -> if(medium) "sans-serif-medium" else "sans-serif"
        }
        return Typeface.create(name,if(medium && style in listOf("compact","book")) Typeface.BOLD else Typeface.NORMAL)
    }

    fun clock(context: Context, font: String): Typeface {
        return when (font) {
            "dmserif" -> context.resources.getFont(R.font.dm_serif_display_regular)
            "bebas" -> context.resources.getFont(R.font.bebas_neue_regular)
            "spacemono" -> context.resources.getFont(R.font.space_mono_regular)
            "modern" -> Typeface.create("sans-serif-medium", 0)
            "thin" -> Typeface.create("sans-serif-thin", 0)
            "light" -> Typeface.create("sans-serif-light", 0)
            "normal" -> Typeface.create("sans-serif", 0)
            "heavy" -> Typeface.create("sans-serif-black", 0)
            "narrow" -> Typeface.create("sans-serif-condensed", 0)
            "compact" -> Typeface.create("sans-serif-condensed", 1)
            "slant" -> Typeface.create("sans-serif", 2)
            "book" -> Typeface.create("serif", 0)
            "boldbook" -> Typeface.create("serif", 1)
            "italicbook" -> Typeface.create("serif", 2)
            "terminal" -> Typeface.create("monospace", 0)
            else -> context.resources.getFont(R.font.instrument_serif_regular)
        }
    }

    /** For the date and weather: the italic cut when the family has one. */
    fun caption(context: Context, font: String): Typeface {
        return when (font) {
            "dmserif" -> context.resources.getFont(R.font.dm_serif_display_italic)
            "bebas" -> context.resources.getFont(R.font.bebas_neue_regular)
            "spacemono" -> context.resources.getFont(R.font.space_mono_italic)
            "modern" -> Typeface.create("sans-serif", Typeface.NORMAL)
            "instrument" -> context.resources.getFont(R.font.instrument_serif_italic)
            else -> ui(context)
        }
    }

    /** Bebas and Space Mono are wide or tall; they read best a little smaller. */
    fun clockScale(font: String): Float {
        return when (font) {
            "bebas" -> 1.05f
            "spacemono" -> 0.72f
            else -> 1f
        }
    }
}
