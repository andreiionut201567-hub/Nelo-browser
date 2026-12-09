package com.nelo.browser

import android.net.Uri

/** Elimină parametrii de urmărire din adrese (utm_, fbclid, gclid ...). */
object TrackingCleaner {
    private val prefixes = listOf("utm_", "mc_")
    private val exact = setOf(
        "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "igshid", "yclid",
        "_hsenc", "_hsmi", "mkt_tok", "twclid", "ttclid", "srsltid"
    )

    private fun isTracking(name: String): Boolean {
        val k = name.lowercase()
        return k in exact || prefixes.any { k.startsWith(it) }
    }

    fun clean(url: String): String {
        return try {
            val u = Uri.parse(url)
            if (u.isOpaque) return url
            val names = u.queryParameterNames
            if (names.none { isTracking(it) }) return url
            val b = u.buildUpon().clearQuery()
            for (n in names) {
                if (isTracking(n)) continue
                for (v in u.getQueryParameters(n)) b.appendQueryParameter(n, v)
            }
            b.build().toString()
        } catch (e: Exception) {
            url
        }
    }
}
