package com.nelo.browser

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.widget.TextView

object Fonts {
    /** Fonturi pentru interfața aplicației. */
    val uiKeys = listOf("", "serif", "mono", "casual", "condensed")

    private fun family(key: String): String = when (key) {
        "serif" -> "serif"
        "mono" -> "monospace"
        "casual" -> "casual"
        "condensed" -> "sans-serif-condensed"
        else -> "sans-serif"
    }

    fun apply(root: View, key: String) {
        val fam = family(key)
        walk(root) { tv ->
            val style = tv.typeface?.style ?: Typeface.NORMAL
            tv.typeface = if (key.isEmpty()) Typeface.create(Typeface.DEFAULT, style) else Typeface.create(fam, style)
        }
    }

    private fun walk(v: View, f: (TextView) -> Unit) {
        if (v is TextView) f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f)
    }

    /** Font pentru paginile web care nu își impun propriul font. */
    fun web(s: WebSettings, key: String) {
        when (key) {
            "serif" -> { s.standardFontFamily = "serif"; s.sansSerifFontFamily = "serif" }
            "mono" -> { s.standardFontFamily = "monospace"; s.sansSerifFontFamily = "monospace"; s.serifFontFamily = "monospace" }
            else -> { s.standardFontFamily = "sans-serif"; s.sansSerifFontFamily = "sans-serif"; s.serifFontFamily = "serif" }
        }
    }
}
