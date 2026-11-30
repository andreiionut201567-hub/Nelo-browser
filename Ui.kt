package com.nelo.browser

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Mici ajutoare pentru ecranele construite din cod (Setări, Descărcări). */
object Ui {
    private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun section(c: Context, title: CharSequence): TextView = TextView(c).apply {
        text = title
        setTextColor(c.getColor(R.color.blue))
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(c, 8), dp(c, 20), 0, dp(c, 8))
    }

    fun note(c: Context, text: CharSequence): TextView = TextView(c).apply {
        this.text = text
        setTextColor(c.getColor(R.color.muted))
        textSize = 13f
        setLineSpacing(0f, 1.15f)
        setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 8))
    }

    fun label(c: Context, text: CharSequence, color: Int): TextView = TextView(c).apply {
        this.text = text
        setTextColor(color)
        textSize = 14f
    }

    fun icon(c: Context, res: Int): ImageView = ImageView(c).apply {
        setImageResource(res)
        layoutParams = LinearLayout.LayoutParams(dp(c, 24), dp(c, 24))
    }

    fun row(c: Context, title: CharSequence, sub: CharSequence?, trailing: View?, onClick: (() -> Unit)?): LinearLayout {
        val r = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_ripple)
            minimumHeight = dp(c, 64)
            setPadding(dp(c, 18), dp(c, 10), dp(c, 14), dp(c, 10))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(c, 8) }
        }
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        col.addView(TextView(c).apply {
            text = title
            setTextColor(c.getColor(R.color.ink))
            textSize = 16f
        })
        if (sub != null) col.addView(TextView(c).apply {
            text = sub
            setTextColor(c.getColor(R.color.muted))
            textSize = 13f
        })
        r.addView(col)
        if (trailing != null) {
            (trailing.layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(c, 10)
            r.addView(trailing)
        }
        if (onClick != null) {
            r.isClickable = true
            r.isFocusable = true
            r.setOnClickListener { onClick() }
        }
        return r
    }
}
