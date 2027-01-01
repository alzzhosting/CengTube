package com.litetube.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Penyimpanan lokal (tanpa akun): langganan + riwayat tontonan. */
object Store {

    data class Sub(val name: String, val url: String, val avatar: String?)

    private lateinit var sp: SharedPreferences
    private val idRx = Regex("UC[\\w-]{22}")

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("litetube", Context.MODE_PRIVATE)
    }

    /** Samakan berbagai bentuk URL channel (/channel/ID, /@handle) ke satu kunci. */
    private fun key(url: String): String = idRx.find(url)?.value ?: url

    // ---------- langganan ----------
    fun subs(): List<Sub> {
        val a = JSONArray(sp.getString("subs", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Sub(o.getString("n"), o.getString("u"), o.optString("a").ifEmpty { null })
        }
    }

    fun isSub(url: String): Boolean = subs().any { key(it.url) == key(url) }

    /** @return true jika SEKARANG berlangganan. */
    fun toggleSub(s: Sub): Boolean {
        val cur = subs().toMutableList()
        val i = cur.indexOfFirst { key(it.url) == key(s.url) }
        val now = if (i >= 0) {
            cur.removeAt(i)
            false
        } else {
            cur.add(0, s)
            true
        }
        val a = JSONArray()
        cur.forEach { a.put(JSONObject().put("n", it.name).put("u", it.url).put("a", it.avatar ?: "")) }
        sp.edit().putString("subs", a.toString()).apply()
        return now
    }

    // ---------- riwayat ----------
    fun history(): List<Row.Video> {
        val a = JSONArray(sp.getString("hist", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Row.Video(
                title = o.getString("t"),
                url = o.getString("u"),
                uploader = o.optString("up"),
                uploaderUrl = o.optString("uu"),
                thumb = o.optString("th").ifEmpty { null },
                duration = o.optLong("d"),
                views = o.optLong("v", -1),
                date = ""
            )
        }
    }

    fun addHistory(v: Row.Video) {
        val cur = history().filter { it.url != v.url }.toMutableList()
        cur.add(0, v)
        val a = JSONArray()
        cur.take(200).forEach {
            a.put(
                JSONObject().put("t", it.title).put("u", it.url).put("up", it.uploader)
                    .put("uu", it.uploaderUrl).put("th", it.thumb ?: "").put("d", it.duration)
                    .put("v", it.views)
            )
        }
        sp.edit().putString("hist", a.toString()).apply()
    }

    fun clearHistory() {
        sp.edit().remove("hist").apply()
    }
}
