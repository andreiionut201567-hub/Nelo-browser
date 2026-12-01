package com.nelo.browser

import android.net.Uri
import java.net.URLEncoder

enum class Engine(val key: String, val label: String, val url: String, val safe: String?) {
    GOOGLE("google", "Google", "https://www.google.com/search?q=", "&safe=active"),
    BING("bing", "Bing", "https://www.bing.com/search?q=", "&adlt=strict"),
    DDG("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=", "&kp=1"),
    YAHOO("yahoo", "Yahoo", "https://search.yahoo.com/search?p=", "&vm=r"),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=", null),
    ECOSIA("ecosia", "Ecosia", "https://www.ecosia.org/search?q=", null),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/do/search?q=", null);

    companion object {
        fun of(key: String): Engine = values().firstOrNull { it.key == key } ?: GOOGLE
    }
}

object Langs {
    /** Limbi pentru traducerea paginilor (cod, nume). */
    val list = listOf(
        "en" to "English", "ro" to "Română", "es" to "Español", "fr" to "Français",
        "de" to "Deutsch", "it" to "Italiano", "pt" to "Português", "ru" to "Русский",
        "uk" to "Українська", "pl" to "Polski", "hu" to "Magyar", "tr" to "Türkçe",
        "ar" to "العربية", "zh-CN" to "中文", "ja" to "日本語", "ko" to "한국어"
    )
}

object SearchUtil {
    private val domain = Regex("^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")
    private val ip = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?([/?#].*)?$")
    private val trackerPrefixes = listOf("utm_")
    private val trackerNames = setOf("fbclid", "gclid", "msclkid", "mc_cid", "mc_eid", "igshid", "yclid", "_hsenc", "_hsmi")

    fun looksLikeUrl(raw: String): Boolean {
        val s = raw.trim()
        val lower = s.lowercase()
        if (s.contains(' ')) return false
        return lower.startsWith("http://") || lower.startsWith("https://") ||
            domain.matches(s) || ip.matches(s) || lower.startsWith("localhost")
    }

    /** Transformă ce scrie utilizatorul într-un URL sau într-o căutare. */
    fun resolve(raw: String, engine: Engine, kid: Boolean): String {
        val s = raw.trim()
        val lower = s.lowercase()
        if (looksLikeUrl(s)) {
            if (lower.startsWith("http://") || lower.startsWith("https://")) return s
            if (domain.matches(s)) return "https://$s"
            return "http://$s"
        }
        val e = if (kid && engine.safe == null) Engine.GOOGLE else engine
        val safe = if (kid) (e.safe ?: "") else ""
        return e.url + URLEncoder.encode(s, "UTF-8") + safe
    }

    /** Scoate parametrii de urmărire (utm_, fbclid etc.) din adresă. */
    fun clean(url: String): String {
        return try {
            val u = Uri.parse(url)
            val names = u.queryParameterNames
            if (names.isEmpty()) return url
            fun isTracker(n: String): Boolean =
                trackerPrefixes.any { n.lowercase().startsWith(it) } || n.lowercase() in trackerNames
            if (names.none { isTracker(it) }) return url
            val b = u.buildUpon().clearQuery()
            for (n in names) {
                if (isTracker(n)) continue
                for (v in u.getQueryParameters(n)) b.appendQueryParameter(n, v)
            }
            b.build().toString()
        } catch (e: Exception) {
            url
        }
    }
}
