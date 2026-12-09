package com.nelo.browser

import org.json.JSONArray
import org.json.JSONObject

/** Export / import pentru setări, marcaje și notițe, într-un fișier JSON ales de utilizator. */
object Backup {
    private val SKIP = setOf("session", "onboarded")

    fun export(p: Prefs): String {
        val data = JSONObject()
        for ((k, v) in p.sp.all) {
            if (k in SKIP) continue
            when (v) {
                is Boolean -> data.put(k, v)
                is Int -> data.put(k, v)
                is Long -> data.put(k, v)
                is Float -> data.put(k, v.toDouble())
                is String -> data.put(k, v)
                is Set<*> -> data.put(k, JSONArray(v.map { it.toString() }))
            }
        }
        return JSONObject().put("app", "nelo").put("version", 1).put("data", data).toString(2)
    }

    fun import(p: Prefs, json: String): Boolean {
        try {
            val o = JSONObject(json)
            if (o.optString("app") != "nelo") return false
            val d = o.getJSONObject("data")
            val e = p.sp.edit()
            for (k in d.keys()) {
                if (k in SKIP) continue
                when (val v = d.get(k)) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Double -> e.putFloat(k, v.toFloat())
                    is String -> e.putString(k, v)
                    is JSONArray -> e.putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
                }
            }
            e.apply()
            return true
        } catch (_: Exception) {
            return false
        }
    }
}
