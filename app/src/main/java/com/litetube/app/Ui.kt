package com.litetube.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.core.text.HtmlCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

object Ui {

    fun styleSub(btn: MaterialButton, subscribed: Boolean) {
        btn.text = if (subscribed) "Dilanggan" else "Berlangganan"
        btn.backgroundTintList =
            ColorStateList.valueOf(if (subscribed) 0xFF272727.toInt() else 0xFFF1F1F1.toInt())
        btn.setTextColor(if (subscribed) 0xFFF1F1F1.toInt() else 0xFF0F0F0F.toInt())
    }

    private fun call(o: Any, name: String): String? = try {
        o.javaClass.getMethod(name).invoke(o) as? String
    } catch (e: Exception) {
        null
    }

    /** Deskripsi bisa HTML/teks biasa; kelasnya berubah antar versi extractor, jadi pakai refleksi. */
    fun descText(d: Any?): CharSequence {
        if (d == null) return ""
        val raw = call(d, "getContent") ?: call(d, "content") ?: ""
        return if (raw.contains("<br") || raw.contains("<a ") || raw.contains("</")) {
            HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT)
        } else raw
    }

    fun hideKeyboard(a: Activity) {
        val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow((a.currentFocus ?: View(a)).windowToken, 0)
    }
}

/** Panggil [cb] saat daftar hampir mentok di bawah (infinite scroll). */
fun RecyclerView.onNearEnd(threshold: Int = 4, cb: () -> Unit) {
    addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            if (dy <= 0) return
            val lm = layoutManager as? LinearLayoutManager ?: return
            val total = lm.itemCount
            if (total > 0 && lm.findLastVisibleItemPosition() >= total - threshold) cb()
        }
    })
}
