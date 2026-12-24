package com.pixeltide

import android.content.Context
import android.content.SharedPreferences

/** Where the liquid sits: its centre as a share of the screen, its width as a share of the short side. */
data class Place(val x: Float = .5f, val y: Float = .57f, val size: Float = .724f) {
    fun save(context: Context) = prefs(context).edit().putFloat("x", x).putFloat("y", y).putFloat("size", size).apply()

    companion object {
        const val SMALLEST = .4f
        const val LARGEST = 1f
        fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("place", Context.MODE_PRIVATE)
        fun load(context: Context): Place {
            val p = prefs(context); val d = Place()
            return Place(p.getFloat("x", d.x), p.getFloat("y", d.y), p.getFloat("size", d.size))
        }
    }
}
