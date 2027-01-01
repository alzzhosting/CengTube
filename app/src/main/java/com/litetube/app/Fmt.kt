package com.litetube.app

import java.util.Locale

object Fmt {
    private val loc = Locale("in", "ID")

    fun dur(s: Long): String {
        if (s <= 0) return ""
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }

    fun compact(n: Long): String {
        val s = when {
            n >= 1_000_000_000L -> String.format(loc, "%.1f M", n / 1e9)
            n >= 1_000_000L -> String.format(loc, "%.1f jt", n / 1e6)
            n >= 1_000L -> String.format(loc, "%.1f rb", n / 1e3)
            else -> n.toString()
        }
        return s.replace(",0 ", " ").replace(".0 ", " ")
    }

    fun views(n: Long): String = if (n < 0) "" else "${compact(n)} x ditonton"

    fun subs(n: Long): String = if (n < 0) "" else "${compact(n)} subscriber"

    fun meta(v: Row.Video): String =
        listOf(v.uploader, views(v.views), v.date)
            .filter { it.isNotBlank() }
            .joinToString(" \u2022 ")
}
