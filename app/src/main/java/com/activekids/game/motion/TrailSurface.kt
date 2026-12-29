package com.activekids.game.motion

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PerformanceHintManager
import android.os.Process
import android.os.Trace
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.activekids.ActiveKidsApp
import com.activekids.display.PictureLine
import com.activekids.i18n.tr
import java.util.concurrent.atomic.AtomicReference

/**
 * The Trail Dash world, on a surface of its own behind the game's window.
 *
 * A surface goes straight to the display. Drawn into the window instead, every picture would wait in the
 * window's queue, which added three to four frames between a step and the runner's answer.
 */
@SuppressLint("ViewConstructor")
internal class TrailSurface(context: Context, private val lines: Int, private val flight: TrailStage?) : SurfaceView(context), SurfaceHolder.Callback {
    private val app = context.applicationContext as ActiveKidsApp
    private var renderer: Renderer? = null
    private var picture: TrailPicture? = null
    @Volatile private var askedRate = 0f
    /** Keep pictures from waiting in line for the display. */
    @Volatile var quick = true
    var failed = false
        private set
    /** Nothing has been drawn yet while the world loads. */
    var ready = false
        private set

    init {
        holder.addCallback(this)
    }

    /** Tells the display how many pictures a second are coming. */
    fun askFor(rate: Float) {
        if (rate == askedRate || !holder.surface.isValid) return
        askedRate = rate
        holder.surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
    }

    fun present(next: TrailPicture) {
        if (picture === next) return
        picture = next
        renderer?.submit(next)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The display scales the picture up for free, so a small preview costs little.
        if (w > 0 && h > lines) holder.setFixedSize((w.toLong() * lines / h).toInt() and 1.inv(), lines) else holder.setSizeFromLayout()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        failed = false
        ready = false
        askedRate = 0f
        renderer = Renderer(holder.surface).also { worker -> picture?.let(worker::submit) }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // The surface is only valid until this returns.
        renderer?.close()
        renderer = null
    }

    private inner class Renderer(private val surface: Surface) {
        private val thread = HandlerThread("TrailWorld", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val handler = Handler(thread.looper)
        private val pending = AtomicReference<TrailPicture>()
        private var display = EGL_NO_DISPLAY
        private var window = EGL_NO_SURFACE
        private var egl = EGL_NO_CONTEXT
        private var world: TrailRenderer? = null
        private var shown = false

        init {
            handler.post { guarded { open() } }
        }

        private fun config(samples: Int): EGLConfig? {
            val found = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val wanted = intArrayOf(
                EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 24,
                EGL_SAMPLE_BUFFERS, if (samples > 1) 1 else 0, EGL_SAMPLES, if (samples > 1) samples else 0, EGL_NONE,
            )
            check(eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)) { "eglChooseConfig ${eglGetError()}" }
            return found[0].takeIf { count[0] > 0 }
        }

        private fun open() {
            display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            check(eglInitialize(display, null, 0, null, 0)) { "eglInitialize ${eglGetError()}" }
            val config = config(SAMPLES) ?: checkNotNull(config(0)) { "no EGL config" }.also {
                app.notices.fallback("trail-gl-edges",
                    tr("Trail Dash edges look rougher on this device.", "لبه‌ها در «مسیر دویدن» روی این دستگاه کمی زبرتر دیده می‌شوند."),
                    "trail-dash", "smooth edges", "no EGL config with $SAMPLES samples", "no edge smoothing")
            }
            egl = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
            check(egl != EGL_NO_CONTEXT) { "eglCreateContext ${eglGetError()}" }
            window = eglCreateWindowSurface(display, config, surface, intArrayOf(EGL_NONE), 0)
            check(window != EGL_NO_SURFACE && eglMakeCurrent(display, window, window, egl)) { "EGL surface ${eglGetError()}" }
            // One picture per signal. Letting new ones replace waiting ones (0) sounds quicker, but the display then
            // took only every second picture: 30 a second instead of 60.
            eglSwapInterval(display, 1)
            world = TrailRenderer(app.assets).also { renderer -> flight?.let(renderer::prepareFlight) }
            pace = app.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(Process.myTid()), WORK_NS)
        }

        private inline fun guarded(action: () -> Unit) {
            try {
                action()
            } catch (e: Exception) {
                world = null
                app.notices.error("trail-gl",
                    tr("The 3D track failed. Reopen Trail Dash to retry.", "مسیر سه‌بعدی اجرا نشد. «مسیر دویدن» را دوباره باز کنید."),
                    "trail-dash", "render world", e, mapOf("egl" to eglGetError()))
                app.notices.fallback("trail-2d",
                    tr("Trail Dash is using a simple track.", "«مسیر دویدن» با مسیر ساده اجرا می‌شود."),
                    "trail-dash", "draw 3D world", "renderer unavailable", "2D track")
                post { if (renderer === this) failed = true }
            }
        }

        /** When the waiting picture was asked for. */
        @Volatile private var askedAtNs = 0L
        private var checkedAtNs = 0L
        private val line = PictureLine()
        /** Tells Android how long a picture takes and should take, so it picks a processor speed that makes it. */
        private var pace: PerformanceHintManager.Session? = null

        fun submit(next: TrailPicture) {
            if (pending.getAndSet(next) != null) return
            askedAtNs = System.nanoTime()
            handler.post {
                val latest = pending.getAndSet(null) ?: return@post
                val renderer = world ?: return@post
                if (line.takeLeaveOut()) return@post
                guarded {
                    val started = System.nanoTime()
                    Trace.beginSection("TrailWorld.render")
                    try {
                        val size = IntArray(2)
                        eglQuerySurface(display, window, EGL_WIDTH, size, 0)
                        eglQuerySurface(display, window, EGL_HEIGHT, size, 1)
                        renderer.render(latest, size[0], size[1])
                        checkLine()
                        check(eglSwapBuffers(display, window)) { "eglSwapBuffers ${eglGetError()}" }
                        pace?.reportActualWorkDuration(System.nanoTime() - started)
                        if (!shown) {
                            shown = true
                            post { if (this@TrailSurface.renderer === this) ready = true }
                        }
                    } finally {
                        Trace.endSection()
                    }
                }
            }
        }

        /**
         * Asks Android now and then when a picture was taken by the display. After one slow picture every later one
         * waits a whole signal longer, although nothing looks wrong from here.
         */
        private fun checkLine() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !quick) return
            val sent = askedAtNs
            if (sent - checkedAtNs < CHECK_NS) return
            checkedAtNs = sent
            val periodMs = 1_000f / if (askedRate > 0f) askedRate else DEFAULT_HZ
            val taken = SurfaceControl.Transaction().addTransactionCommittedListener({ it.run() }) {
                val waitMs = (System.nanoTime() - sent) / 1e6f
                handler.post { line.taken(waitMs, periodMs) }
            }
            applyTransactionToFrame(taken)
        }

        fun close() {
            pending.set(null)
            handler.post {
                world = null
                pace?.close()
                pace = null
                if (display != EGL_NO_DISPLAY) {
                    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                    if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
                    if (egl != EGL_NO_CONTEXT) eglDestroyContext(display, egl)
                    eglReleaseThread()
                }
                thread.quitSafely()
            }
            thread.join(CLOSE_WAIT_MS)
        }
    }

    private companion object {
        const val SAMPLES = 4
        /** The graphics chip needs the rest of the time between two pictures. */
        const val WORK_NS = 3_000_000L
        const val CHECK_NS = 400_000_000L
        const val DEFAULT_HZ = 60f
        /** Freeing the GPU takes a few milliseconds; loading the world, the longest single job, well under a second. */
        const val CLOSE_WAIT_MS = 1_500L
    }
}
