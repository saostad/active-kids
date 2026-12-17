package com.activekids.game.motion

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.os.Handler
import android.os.HandlerThread
import android.os.Trace
import android.view.TextureView
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.util.concurrent.atomic.AtomicReference

/** One transparent layer per display, between camera and enrolled-player overlays. */
internal class JetstreamLayer(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private val app = context.applicationContext as ActiveKidsApp
    private var renderer: Renderer? = null
    private var frame: RallyFrame? = null
    var failed = false
        private set

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun present(snapshot: RallyFrame) {
        if (frame === snapshot) return
        frame = snapshot
        renderer?.submit(snapshot)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        failed = false
        renderer = Renderer(surface).also { worker -> frame?.let(worker::submit) }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        renderer?.close()
        renderer = null
        // The worker owns the texture until the last in-flight swap has completed.
        return false
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private inner class Renderer(private val surface: SurfaceTexture) {
        private val thread = HandlerThread("Jetstream").apply { start() }
        private val handler = Handler(thread.looper)
        private val pending = AtomicReference<RallyFrame>()
        private var display = EGL_NO_DISPLAY
        private var window = EGL_NO_SURFACE
        private var egl = EGL_NO_CONTEXT
        private var course: JetstreamCourse? = null

        init {
            handler.post { guarded { open() } }
        }

        private fun open() {
            display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            check(eglInitialize(display, null, 0, null, 0))
            val configs = arrayOfNulls<EGLConfig>(1)
            val attributes = intArrayOf(
                EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                EGL_DEPTH_SIZE, 16, EGL_NONE,
            )
            check(eglChooseConfig(display, attributes, 0, configs, 0, 1, IntArray(1), 0))
            val config = checkNotNull(configs[0])
            egl = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
            check(egl != EGL_NO_CONTEXT)
            window = eglCreateWindowSurface(display, config, surface, intArrayOf(EGL_NONE), 0)
            check(window != EGL_NO_SURFACE && eglMakeCurrent(display, window, window, egl))
            course = JetstreamCourse(app.assets)
        }

        private inline fun guarded(action: () -> Unit) {
            try {
                action()
            } catch (e: Exception) {
                course = null
                app.notices.error("jetstream-gl",
                    tr("3D flight failed. Reopen Jetstream Rally to retry.", "پرواز سه‌بعدی اجرا نشد. بازی را دوباره باز کنید."),
                    "jetstream", "render flight", e, mapOf("egl" to eglGetError()))
                app.notices.fallback("jetstream-2d",
                    tr("Jetstream Rally is using the 2D course.", "رالی جت در مسیر دوبعدی اجرا می‌شود."),
                    "jetstream", "draw 3D course", "renderer unavailable", "2D course")
                post { if (renderer === this) failed = true }
            }
        }

        // A slow display must never build up a queue of stale steering inputs.
        fun submit(snapshot: RallyFrame) {
            if (pending.getAndSet(snapshot) != null) return
            handler.post {
                val latest = pending.getAndSet(null) ?: return@post
                val scene = course ?: return@post
                guarded {
                    Trace.beginSection("Jetstream.render")
                    try {
                        scene.render(latest)
                        check(eglSwapBuffers(display, window))
                    } finally {
                        Trace.endSection()
                    }
                }
            }
        }

        fun close() {
            pending.set(null)
            handler.post {
                if (display != EGL_NO_DISPLAY) {
                    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                    if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
                    if (egl != EGL_NO_CONTEXT) eglDestroyContext(display, egl)
                    eglTerminate(display)
                    eglReleaseThread()
                }
                surface.release()
                thread.quitSafely()
            }
        }
    }
}
