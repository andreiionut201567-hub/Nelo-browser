package com.nelo.browser

import java.net.URLEncoder

object SearchUtil {
    private val domain = Regex("^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")
    private val ip = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?([/?#].*)?$")

    /** Transformă ce scrie utilizatorul într-un URL sau într-o căutare Google. */
    fun resolve(raw: String): String {
        val s = raw.trim()
        val lower = s.lowercase()
        if (!s.contains(' ')) {
            if (lower.startsWith("http://") || lower.startsWith("https://")) return s
            if (domain.matches(s)) return "https://$s"
            if (ip.matches(s) || lower.startsWith("localhost")) return "http://$s"
        }
        return "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8")
    }
}
