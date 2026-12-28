package com.pixeltide

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20.*
import android.os.Build
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Puts a [Scene] on a surface with OpenGL ES 2. Every call must come from the same thread. */
class Screen {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var target: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null
    private var surface: Surface? = null
    private var program = 0
    private val textures = IntArray(2)
    private var dots = buffer(0); private var haze = buffer(0)
    private val corners = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)); position(0) }

    fun attach(to: Surface) {
        if (surface === to && target != EGL14.EGL_NO_SURFACE) return
        detach(); surface = to
        if (context == EGL14.EGL_NO_CONTEXT) open()
        target = EGL14.eglCreateWindowSurface(display, config, to, intArrayOf(EGL14.EGL_NONE), 0)
        if (target == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, target, target, context)) { detach(); return }
        if (program == 0) prepare()
        // Lets a 120 or 144 Hz screen drop to 60 while only the wallpaper moves.
        if (Build.VERSION.SDK_INT >= 30 && to.isValid) to.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
    }

    fun detach() {
        if (target != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, target)
        }
        target = EGL14.EGL_NO_SURFACE; surface = null
    }

    fun close() {
        detach()
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // The display is shared with the rest of the process, so it is released, not torn down.
        EGL14.eglReleaseThread()
        context = EGL14.EGL_NO_CONTEXT; program = 0
    }

    private fun open() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "No EGL" }
        val found = arrayOfNulls<EGLConfig>(1); val count = IntArray(1)
        val wanted = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE)
        check(EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) { "No EGL config" }
        config = found[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "No EGL context" }
        program = 0
    }

    private fun prepare() {
        program = glCreateProgram()
        for ((type, source) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = glCreateShader(type); glShaderSource(s, source); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { glGetShaderInfoLog(s) }
            glAttachShader(program, s)
        }
        glBindAttribLocation(program, 0, "p"); glLinkProgram(program); glUseProgram(program)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, corners)
        glGenTextures(2, textures, 0)
        for ((i, filter) in intArrayOf(GL_NEAREST, GL_LINEAR).withIndex()) {
            glActiveTexture(GL_TEXTURE0 + i); glBindTexture(GL_TEXTURE_2D, textures[i])
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        }
        glUniform1i(at("dots"), 0); glUniform1i(at("haze"), 1)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glDisable(GL_DITHER)
    }

    private fun at(name: String) = glGetUniformLocation(program, name)

    fun draw(s: Scene) {
        if (target == EGL14.EGL_NO_SURFACE || s.cols == 0) return
        glViewport(0, 0, s.width, s.height)
        if (dots.capacity() != s.dots.size) dots = buffer(s.dots.size)
        if (haze.capacity() != s.haze.size) haze = buffer(s.haze.size)
        dots.clear(); dots.put(s.dots).position(0); haze.clear(); haze.put(s.haze).position(0)
        glActiveTexture(GL_TEXTURE0); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, s.cols, s.rows, 0, GL_RGBA, GL_UNSIGNED_BYTE, dots)
        glActiveTexture(GL_TEXTURE1); glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, s.liquid.w, s.liquid.h, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, haze)
        glUniform1f(at("high"), s.height.toFloat()); glUniform2f(at("count"), s.cols.toFloat(), s.rows.toFloat()); glUniform1f(at("cell"), s.cell.toFloat())
        glUniform3f(at("tint"), s.tint[0] / 255, s.tint[1] / 255, s.tint[2] / 255); glUniform1f(at("glow"), s.glow * .42f * s.fade)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        if (!EGL14.eglSwapBuffers(display, target) && EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) {
            val again = surface
            close(); if (again != null && again.isValid) attach(again)
        }
    }

    private companion object {
        fun buffer(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        const val VERTEX = "attribute vec2 p; void main() { gl_Position = vec4(p, 0.0, 1.0); }"
        /** Cuts each dot's square to whole pixels; the glow fills the gaps between them. */
        const val FRAGMENT = """
            precision highp float;
            uniform sampler2D dots, haze;
            uniform vec2 count; uniform float high, cell, glow; uniform vec3 tint;
            void main() {
                vec2 q = vec2(gl_FragCoord.x, high - gl_FragCoord.y);
                vec2 c = floor(q / cell);
                vec2 f = floor(q - c * cell);
                vec4 d = texture2D(dots, (c + 0.5) / count);
                float size = floor(d.a * 255.0 + 0.5);
                float edge = floor((cell - size) * 0.5);
                bool hit = f.x >= edge && f.y >= edge && f.x < edge + size && f.y < edge + size;
                vec3 light = tint * texture2D(haze, q / (count * cell)).r * glow;
                gl_FragColor = vec4(hit ? d.rgb : light, 1.0);
            }"""
    }
}
