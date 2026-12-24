package com.pixeltide

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlin.math.roundToInt

/** One colour per app: what it gives its notifications, or else the main colour of its icon. */
class AppColour(private val packages: PackageManager) {
    private val icons = HashMap<String, Int>()

    fun of(app: String, given: Int): Int {
        if (given != 0 && vivid(given)) return given or (0xFF shl 24)
        return icons.getOrPut(app) { fromIcon(app) }
    }

    private fun fromIcon(app: String): Int {
        val icon = try { packages.getApplicationIcon(app) } catch (_: PackageManager.NameNotFoundException) { return Color.WHITE }
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, SIDE, SIDE); icon.draw(Canvas(bitmap))
        val px = IntArray(SIDE * SIDE); bitmap.getPixels(px, 0, SIDE, 0, 0, SIDE, SIDE); bitmap.recycle()
        return main(px)
    }

    companion object {
        private const val SIDE = 40

        private fun vivid(c: Int): Boolean { val h = FloatArray(3); Color.colorToHSV(c, h); return h[1] > .25f && h[2] > .2f }

        /** The strongest hue, averaged. White for a black, white or grey icon. */
        fun main(px: IntArray): Int {
            val sum = Array(24) { FloatArray(4) }; val h = FloatArray(3)
            for (c in px) {
                if (Color.alpha(c) < 128 || !vivid(c)) continue
                Color.colorToHSV(c, h)
                val w = h[1] * h[2]; val bin = sum[(h[0] / 15f).toInt() % 24]
                bin[0] += w; bin[1] += Color.red(c) * w; bin[2] += Color.green(c) * w; bin[3] += Color.blue(c) * w
            }
            val best = sum.maxBy { it[0] }
            if (best[0] < px.size * .02f) return Color.WHITE
            return Color.rgb((best[1] / best[0]).roundToInt(), (best[2] / best[0]).roundToInt(), (best[3] / best[0]).roundToInt())
        }
    }
}
