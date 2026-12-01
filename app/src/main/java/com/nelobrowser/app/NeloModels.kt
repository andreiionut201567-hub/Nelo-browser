package com.nelobrowser.app

import android.net.Uri
import java.util.UUID

enum class SearchEngine(val title: String, val searchUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BRAVE("Brave", "https://search.brave.com/search?q="),
    BING("Bing", "https://www.bing.com/search?q=")
}

enum class SecurityLevel(val label: String) {
    STANDARD("Standard"),
    ENHANCED("Enhanced"),
    STRICT("Strict")
}

enum class AppLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    ROMANIAN("ro", "Română"),
    FRENCH("fr", "Français"),
    SPANISH("es", "Español")
}

enum class NeloFont(val label: String) {
    ROUNDED("Nelo Rounded"),
    SANS("Clean Sans"),
    MONO("Tech Mono"),
    SERIF("Reader Serif")
}

data class NeloTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "",
    val space: String = "Personal",
    val isIncognito: Boolean = false,
    val isLocked: Boolean = false,
    val isSleeping: Boolean = false,
    val lastActive: Long = System.currentTimeMillis()
)

data class NeloBookmark(val title: String, val url: String, val space: String = "Personal")
data class NeloDownload(val fileName: String, val url: String)

data class BrowserSettings(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val securityLevel: SecurityLevel = SecurityLevel.ENHANCED,
    val adBlocker: Boolean = true,
    val malwareShield: Boolean = true,
    val childMode: Boolean = false,
    val darkMode: Boolean = false,
    val dynamicAccent: Boolean = true,
    val accentHex: Long = 0xFF0066FF,
    val bottomBar: Boolean = false,
    val font: NeloFont = NeloFont.ROUNDED,
    val cleanLinks: Boolean = true,
    val sleepMinutes: Int = 5,
    val showSpacesWidget: Boolean = true,
    val showPrivacyWidget: Boolean = true,
    val showBookmarksWidget: Boolean = true,
    val showDownloadsWidget: Boolean = true,
    val pin: String = "1234",
    val onboardingDone: Boolean = false
)

object NeloShield {
    private val trackers = setOf(
        "doubleclick.net", "googlesyndication.com", "google-analytics.com",
        "facebook.net", "adnxs.com", "taboola.com", "outbrain.com", "criteo.com"
    )
    private val badUrls = listOf("phishing-test", "malware-download", "free-robux-hack", "trojan")
    private val adultWords = listOf("porn", "xxx", "nsfw", "18plus", "hentai", "xvideos", "pornhub", "onlyfans", "gore")
    private val trackingParams = setOf("utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "fbclid", "gclid", "igshid")

    fun isBlockedHost(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase() ?: return false
        return trackers.any { host == it || host.endsWith(".$it") }
    }

    fun isRisky(url: String): Boolean {
        val l = url.lowercase()
        return badUrls.any { l.contains(it) } || (l.startsWith("http://") && !l.contains("localhost"))
    }

    fun isAdult(url: String): Boolean {
        val l = url.lowercase()
        return adultWords.any { l.contains(it) }
    }

    fun cleanUrl(raw: String): String = try {
        val uri = Uri.parse(raw)
        if (uri.queryParameterNames.isEmpty()) raw
        else {
            val b = uri.buildUpon().clearQuery()
            uri.queryParameterNames.forEach { p ->
                if (p.lowercase() !in trackingParams) {
                    uri.getQueryParameters(p).forEach { v -> b.appendQueryParameter(p, v) }
                }
            }
            b.build().toString()
        }
    } catch (_: Exception) { raw }
}
