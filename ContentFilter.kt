package com.nelo.browser

import android.net.Uri

/** Filtru simplu de conținut (nu este perfect: ajută, nu garantează). */
object ContentFilter {
    const val NONE = 0
    const val ADULT = 1
    const val GAMBLING = 2
    const val VIOLENCE = 3

    private val exact = setOf("sex", "xxx", "cam4", "tits", "boobs", "nude", "nudes", "naked", "milf", "porn")
    private val adultPrefix = listOf(
        "porn", "xvideos", "xnxx", "xhamster", "redtube", "youporn", "hentai", "nsfw", "camgirl",
        "onlyfans", "erotic", "livejasmin", "chaturbate", "stripchat", "brazzers", "rule34",
        "spankbang", "thumbzilla", "fansly", "bongacams", "sexcam", "sexchat", "adultfriend",
        "escort", "fetish", "bdsm"
    )
    private val gamblingPrefix = listOf("casino", "gambling", "pokerstars", "bet365", "1xbet", "betway", "888casino")
    private val violencePrefix = listOf("bestgore", "liveleak", "kaotic", "theync")

    private fun labels(host: String) = host.lowercase().split('.', '-').filter { it.isNotEmpty() }

    private fun categoryOfLabels(ls: List<String>): Int {
        for (l in ls) {
            if (l in exact) return ADULT
            if (adultPrefix.any { l.startsWith(it) }) return ADULT
            if (gamblingPrefix.any { l.startsWith(it) }) return GAMBLING
            if (violencePrefix.any { l.startsWith(it) }) return VIOLENCE
        }
        return NONE
    }

    /** Categoria unui URL, după numele de domeniu. */
    fun category(url: String): Int {
        val host = Uri.parse(url).host ?: return NONE
        return categoryOfLabels(labels(host))
    }

    /** Categoria unui text căutat (cuvinte separate). */
    fun textCategory(text: String): Int =
        categoryOfLabels(text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() })
}
