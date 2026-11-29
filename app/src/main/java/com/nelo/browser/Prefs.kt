package com.nelo.browser

import android.content.Context

/** Setări locale, stocate doar pe dispozitiv. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("nelo", Context.MODE_PRIVATE)

    var turbo: Boolean
        get() = sp.getBoolean("turbo", false)
        set(v) = sp.edit().putBoolean("turbo", v).apply()

    var shield: Boolean
        get() = sp.getBoolean("shield", true)
        set(v) = sp.edit().putBoolean("shield", v).apply()
}
