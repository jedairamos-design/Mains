package com.pixeltide

import android.content.Context
import android.content.SharedPreferences

/** What the person can set. dots: visible dots across the short side. level: percent full. */
data class Look(val dots: Int = 80, val level: Int = 40) {
    fun save(context: Context) = prefs(context).edit().putInt("dots", dots).putInt("level", level).apply()

    companion object {
        val DOTS = 50..120
        val LEVEL = 15..70
        fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("look", Context.MODE_PRIVATE)
        fun load(context: Context): Look {
            val p = prefs(context); val d = Look()
            return Look(p.getInt("dots", d.dots).coerceIn(DOTS), p.getInt("level", d.level).coerceIn(LEVEL))
        }
    }
}
