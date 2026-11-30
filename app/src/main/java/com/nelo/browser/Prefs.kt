package com.nelo.browser

import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Toate setările sunt stocate local, doar pe dispozitiv. */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("nelo", Context.MODE_PRIVATE)

    // Aspect
    var barBottom by bool("barBottom", false)
    var uiFont by str("uiFont", "")
    var webFont by str("webFont", "")
    var textZoom by int("textZoom", 100)
    var idleSec by int("idleSec", 25)
    var turbo by bool("turbo", false)

    // Căutare / traducere
    var engine by str("engine", "google")
    var translateLang by str("translateLang", "")

    // Securitate (nivelul 0 = personalizat)
    var level by int("level", 2)
    var httpsFirst by bool("httpsFirst", true)
    var httpsOnly by bool("httpsOnly", false)
    var blockTpCookies by bool("blockTpCookies", true)
    var dnt by bool("dnt", true)
    var js by bool("js", true)
    var clearOnExit by bool("clearOnExit", false)

    // Protecție
    var riskWarn by bool("riskWarn", true)
    var dlHttpsOnly by bool("dlHttpsOnly", true)

    // Ad blocker
    var adblock by bool("adblock", true)

    // Mod copil / conținut
    var kid by bool("kid", false)
    var adultWarn by bool("adultWarn", true)

    // Blocare cu amprentă / parola dispozitivului
    var appLock by bool("appLock", false)
    var lockDelay by int("lockDelay", 30)

    // Descărcări
    var dlWifiOnly by bool("dlWifiOnly", false)
    var dlAsk by bool("dlAsk", false)

    // File
    var restoreTabs by bool("restoreTabs", false)
    var session by str("session", "")

    var allowHosts: Set<String>
        get() = sp.getStringSet("allowHosts", emptySet()) ?: emptySet()
        set(v) { sp.edit().putStringSet("allowHosts", HashSet(v)).apply() }

    /** Aplică un nivel de securitate predefinit (1 Standard … 4 Maxim). */
    fun applyLevel(l: Int) {
        level = l
        httpsFirst = l >= 2
        httpsOnly = l >= 3
        blockTpCookies = l >= 2
        dnt = l >= 2
        clearOnExit = l >= 3
        js = l < 4
        if (l >= 3) adblock = true
    }

    fun resetAll() { sp.edit().clear().apply() }

    private fun bool(k: String, d: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { sp.edit().putBoolean(k, value).apply() }
    }

    private fun int(k: String, d: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { sp.edit().putInt(k, value).apply() }
    }

    private fun str(k: String, d: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString(k, d) ?: d
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { sp.edit().putString(k, value).apply() }
    }
}
