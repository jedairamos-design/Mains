package com.pixeltide

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.Surface
import android.view.View
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class AndroidTest {
    @Before fun reset() { Waiting.clear(); Waiting.markSeen(0) }

    private fun save(name: String, b: Bitmap) =
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun Scene.shot(name: String): Bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)); save(name, it) }
    private fun Scene.run(s: Float, gx: Float = 0f, gy: Float = 1f) = repeat((s * 60).toInt()) { advance(1 / 60f, gx, gy, 0f) }
    private fun colourful(b: Bitmap): Int { var n = 0; val h = FloatArray(3)
        for (x in 0 until b.width step 3) for (y in 0 until b.height step 3) { Color.colorToHSV(b.getPixel(x, y), h); if (h[1] > .4f && h[2] > .1f) n++ }; return n }

    @Test fun draws() {
        val s = Scene(); s.resize(1080, 2400); s.run(2f)
        assertEquals(0, colourful(s.shot("idle")))
        s.run(.35f, .6f, .8f); s.shot("tilt")
        s.run(4f); s.wake(); s.alert(0xFF25D366.toInt()); s.run(2.8f)
        assertTrue(colourful(s.shot("glow")) > 500)
        s.alert(null); s.run(3f); assertEquals(0, colourful(s.shot("after")))
    }

    @Test fun accelerometerMapsToScreen() {
        val t = Tilt(RuntimeEnvironment.getApplication()) { 0 }
        fun check(x: Float, y: Float, r: Int, gx: Float, gy: Float) { repeat(30) { t.feel(x, y, r) }; assertEquals(gx, t.gx, .01f); assertEquals(gy, t.gy, .01f) }
        check(0f, 9.81f, Surface.ROTATION_0, 0f, 1f)        // upright
        check(-9.81f, 0f, Surface.ROTATION_0, 1f, 0f)       // right edge down
        check(9.81f, 0f, Surface.ROTATION_90, 0f, 1f)       // landscape, screen turned to match
        check(-9.81f, 0f, Surface.ROTATION_270, 0f, 1f)
    }

    @Test fun waitingRules() {
        assertNull(Waiting.colour(1000))
        Waiting.post("a", 1, 500); Waiting.post("b", 2, 800)
        assertEquals(2, Waiting.colour(1000)); Waiting.remove("b"); assertEquals(1, Waiting.colour(1000))
        Waiting.post("late", 3, 1000 + Waiting.GRACE + 1); assertEquals(1, Waiting.colour(1000))  // waits for the next wake
        assertEquals(3, Waiting.colour(90_000)); Waiting.markSeen(90_000); assertNull(Waiting.colour(90_000))
        Waiting.post("a", 1, 95_000, quiet = true); assertNull(Waiting.colour(99_000))
        Waiting.post("a", 1, 96_000); assertEquals(1, Waiting.colour(99_000))
    }

    @Test fun appColours() {
        val c = AppColour(RuntimeEnvironment.getApplication().packageManager)
        assertEquals(0xFF25D366.toInt(), c.of("x", 0x25D366))
        assertEquals(Color.WHITE, c.of("missing.app", Color.BLACK))
        val icon = IntArray(1600) { if (it < 700) 0xFFE1306C.toInt() else Color.WHITE }
        assertEquals(0xFFE1306C.toInt(), AppColour.main(icon)); assertEquals(Color.WHITE, AppColour.main(IntArray(1600) { Color.BLACK }))
        assertEquals(0, Notification.COLOR_DEFAULT)
    }

    @Test fun settingsScreen() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val root = a.window.decorView
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        repeat(20) { root.draw(Canvas(b)); Thread.sleep(16) }
        save("settings", b); assertEquals(View.VISIBLE, root.visibility)
    }

    @Test fun engineStarts() {
        val e = Robolectric.buildService(TideWallpaper::class.java).create().get().onCreateEngine()
        assertNotNull(e)
    }
}
