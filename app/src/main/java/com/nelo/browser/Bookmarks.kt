package com.nelo.browser

import org.json.JSONArray
import org.json.JSONObject

data class Bookmark(val title: String, val url: String)

/** Marcaje salvate local, pe dispozitiv. */
object Bookmarks {
    fun all(p: Prefs): List<Bookmark> = try {
        val a = JSONArray(p.bookmarksJson)
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Bookmark(o.optString("t"), o.getString("u"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun save(p: Prefs, list: List<Bookmark>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
        p.bookmarksJson = a.toString()
    }

    fun has(p: Prefs, url: String): Boolean = all(p).any { it.url == url }

    fun add(p: Prefs, title: String, url: String) {
        if (!has(p, url)) save(p, all(p) + Bookmark(title.ifBlank { url }, url))
    }

    fun remove(p: Prefs, url: String) = save(p, all(p).filter { it.url != url })

    /** Importă dintr-un fișier HTML de marcaje (Chrome, Firefox, Edge). Returnează câte s-au adăugat. */
    fun importHtml(p: Prefs, html: String): Int {
        val re = Regex("<a\\s[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val cur = all(p).toMutableList()
        var added = 0
        for (m in re.findAll(html)) {
            val url = m.groupValues[1].trim().replace("&amp;", "&")
            if (!(url.startsWith("http://") || url.startsWith("https://"))) continue
            if (cur.any { it.url == url }) continue
            val title = m.groupValues[2].replace(Regex("<[^>]+>"), "").replace("&amp;", "&").trim()
            cur.add(Bookmark(title.ifBlank { url }, url))
            added++
        }
        if (added > 0) save(p, cur)
        return added
    }
}

/** Notițe rapide, pe site (după nume de domeniu). */
object Notes {
    private fun load(p: Prefs): JSONObject = try { JSONObject(p.notesJson) } catch (_: Exception) { JSONObject() }

    fun get(p: Prefs, key: String): String = load(p).optString(key)

    fun set(p: Prefs, key: String, text: String) {
        val o = load(p)
        if (text.isBlank()) o.remove(key) else o.put(key, text)
        p.notesJson = o.toString()
    }
}
