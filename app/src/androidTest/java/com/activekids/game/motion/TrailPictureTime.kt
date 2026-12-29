package com.activekids.game.motion

import android.app.Activity
import android.app.Instrumentation
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES30.*
import android.os.Bundle
import android.util.Log
import kotlin.random.Random

/**
 * Draws all ground levels and each flight sector of Trail Dash into memory on a real phone and reports how long a picture takes.
 * With -e views it draws the split screen of that many players.
 * It checks the shaders on the phone's own driver and works while the phone is locked.
 *
 * ./gradlew installRelease installReleaseAndroidTest -PmeasureBuild=true
 * adb shell am instrument -w -e views 4 com.activekids.test/com.activekids.game.motion.TrailPictureTime
 */
class TrailPictureTime : Instrumentation() {
    private var views = 1

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        views = arguments?.getString("views")?.toInt() ?: 1
        start()
    }

    override fun onStart() {
        val report = StringBuilder("\n")
        val code = try {
            measure(report)
            Activity.RESULT_OK
        } catch (e: Throwable) {
            Log.e("TrailPictureTime", "failed", e)
            report.append("FAILED: ").append(Log.getStackTraceString(e))
            Activity.RESULT_CANCELED
        }
        finish(code, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, report.toString()) })
    }

    private fun measure(report: StringBuilder) {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display, null, 0, null, 0)) { "eglInitialize ${eglGetError()}" }
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
            EGL_DEPTH_SIZE, 24, EGL_SAMPLE_BUFFERS, 1, EGL_SAMPLES, 4, EGL_NONE,
        )
        check(eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) { "no EGL config" }
        val context = eglCreateContext(display, found[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        val surface = eglCreatePbufferSurface(display, found[0], intArrayOf(EGL_WIDTH, WIDTH, EGL_HEIGHT, HEIGHT, EGL_NONE), 0)
        check(eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent ${eglGetError()}" }
        report.append(glGetString(GL_RENDERER)).append('\n')
        val places = TrailScreens.places(views)
        val renderer = TrailRenderer(targetContext.assets)

        val plan = TrailPlan(4, SPEED, 150f, 214f, 275f)
        val world = TrailWorld(TrailCourse(Random(4), plan), 4)
        val lights = TrailLook.Light.entries
        val pixel = java.nio.ByteBuffer.allocateDirect(4)
        val scenes = TrailZone.entries.flatMap { zone ->
            if (zone.flight) RallySector.entries.map { zone to it } else listOf(zone to null)
        }
        for ((zone, sector) in scenes) {
            val z = zone.ordinal
            val name = sector?.name ?: zone.name
            val times = FloatArray(PICTURES)
            var prepare = 0L
            if (sector != null) {
                for (i in 0 until PICTURES) {
                    val time = i * 16L
                    val before = System.nanoTime()
                    // Sweep a full loop, alternating boost and cruise. Offset the views so
                    // split-screen doesn't measure four identical texture/cache lookups.
                    val flight = RallyFrame(
                        sector = sector, time = time / 1000f, distance = i * 2.1f, position = 0.25f, speed = 870f,
                        bank = -0.2f, thrust = if (i % 120 < 40) 1f else 0f,
                        remaining = 200f - (i % 60) * 3f, obstacle = 0f, radius = 5f, sincePass = 30f, passedObstacle = 0f,
                    )
                    val picture = TrailPicture(places.mapIndexed { j, place ->
                        TrailPicture.Tile(null, place, flight.copy(distance = flight.distance + j * 47f))
                    })
                    val ready = System.nanoTime()
                    prepare += ready - before
                    renderer.render(picture, WIDTH, HEIGHT)
                    glReadPixels(WIDTH / 2, HEIGHT / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                    times[i] = (System.nanoTime() - ready) / 1e6f
                }
            } else {
                world.start(zone, lights[z % lights.size], z * 2_000f)
                for (i in 0 until PICTURES) {
                    val time = i * 16L
                    val distance = z * 2_000f + time * SPEED * 3f
                    val road = plan.at(distance)?.roads?.keys?.firstOrNull() ?: TrailRoad.MAIN
                    val runners = listOf(-2.3f, 2.3f).map { side ->
                        TrailWorld.RunnerView(
                            if (side < 0f) TrailCharacter.DASH else TrailCharacter.BLAZE, road, side, 0f, 0f, false, false, landing = false, boosting = true,
                            stride = time / 400f % 1f, bank = 0f, shield = 0xA855F7, blink = false, accent = 0x38BDF8, spin = 0f,
                        )
                    }
                    val before = System.nanoTime()
                    world.advance(16L, distance, zone, lights[z % lights.size], null, lights[z % lights.size], road, runners, boosting = true)
                    val items = (1..14).map { TrailWorld.Item(if (it % 3 == 0) "jump${zone.sceneryNumber}" else "ring", (it % 3 - 1) * 2.3f, 1f, distance + it * 9f, road = road) }
                    val frame = world.frame(distance, time, 0.5f, items, runners, TrailSparks(Random(1)), 0f to 0f, road)
                    val ready = System.nanoTime()
                    prepare += ready - before
                    renderer.render(TrailPicture(places.map { TrailPicture.Tile(frame, it) }), WIDTH, HEIGHT)
                    // Reading a pixel back waits until the picture is really finished.
                    glReadPixels(WIDTH / 2, HEIGHT / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                    times[i] = (System.nanoTime() - ready) / 1e6f
                }
            }
            val error = glGetError()
            check(error == GL_NO_ERROR) { "GL error $error in $name" }
            val sorted = times.drop(20).sorted()
            report.append(
                "%-18s first %.1f ms, median %.2f ms, p95 %.2f ms, over 60 Hz budget %d/%d, preparing %.2f ms\n".format(
                    name, times.first(), sorted[sorted.size / 2], sorted[sorted.size * 19 / 20],
                    sorted.count { it > 1000f / 60 }, sorted.size, prepare / 1e6 / PICTURES,
                ),
            )
        }
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        eglDestroySurface(display, surface)
        eglDestroyContext(display, context)
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val SPEED = 0.05f
        const val PICTURES = 400
    }
}
