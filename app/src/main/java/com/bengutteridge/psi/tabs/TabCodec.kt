package com.bengutteridge.psi.tabs

import org.json.JSONArray
import org.json.JSONObject

/** The tab list on disk: ids, addresses, titles and order. Session states live in separate files. */
object TabCodec {
    data class Index(val tabs: List<Tab>, val currentId: String?)

    fun encode(tabs: List<Tab>, currentId: String?): String {
        val arr = JSONArray()
        for (t in tabs) {
            arr.put(JSONObject().apply {
                put("id", t.id)
                t.url?.let { put("url", it) }
                t.title?.let { put("title", it) }
                put("last", t.lastActive)
                if (t.desktop) put("desktop", true)
            })
        }
        return JSONObject().put("v", 1).put("tabs", arr).apply { currentId?.let { put("current", it) } }.toString()
    }

    fun decode(json: String, private: Boolean): Index {
        val o = JSONObject(json)
        val arr = o.optJSONArray("tabs") ?: JSONArray()
        val tabs = ArrayList<Tab>(arr.length())
        for (i in 0 until arr.length()) {
            val t = arr.getJSONObject(i)
            val id = t.optString("id").ifEmpty { continue }
            tabs += Tab(
                id = id, private = private,
                url = if (t.has("url")) t.getString("url") else null,
                title = if (t.has("title")) t.getString("title") else null,
                lastActive = t.optLong("last", 0L),
                desktop = t.optBoolean("desktop", false),
            )
        }
        return Index(tabs, if (o.has("current")) o.getString("current") else null)
    }
}
