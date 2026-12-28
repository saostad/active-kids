package com.activekids.game.motion

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.activekids.i18n.tr
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos

internal enum class RallySector(val asset: String, private val en: String, private val fa: String) {
    MESA("mesa", "Sunset Mesa", "دره غروب"),
    FROST("frost", "Glacier Run", "گذرگاه یخ"),
    JUNGLE("jungle", "Jade River", "رود یشم"),
    SALVAGE("salvage", "Orbital Yard", "اوراق‌خانه مداری");

    val title get() = tr(en, fa)
}

/** The render thread consumes immutable snapshots. Only a simulation tick can change a frame. */
internal data class RallyFrame(
    val sector: RallySector, val time: Float, val distance: Float, val position: Float,
    val speed: Float, val bank: Float, val thrust: Float, val opacity: Float,
    val remaining: Float, val obstacle: Float, val radius: Float,
    val sincePass: Float, val passedObstacle: Float,
    val accentR: Float = 0.22f, val accentG: Float = 0.74f, val accentB: Float = 0.97f,
    val shakeX: Float = 0f, val shakeY: Float = 0f, val flash: Float = 0f,
) {
    val heading = 20f / 97 * cos(distance / 97) + 5.6f / 46 * cos(distance / 46)
}

/** Owns a private ES context's resources. Destroying the context releases the buffers and programs together. */
internal class JetstreamCourse(private val assets: AssetManager) {
    private fun source(name: String) = assets.open("jetstream/$name").bufferedReader().use { it.readText() }
    private val header = "#version 300 es\nprecision highp float;\n" + source("flight.glsl")

    private fun shader(type: Int, name: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, header + source(name))
        glCompileShader(id)
        val status = IntArray(1)
        glGetShaderiv(id, GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "$name: ${glGetShaderInfoLog(id)}" }
        return id
    }

    private inner class Program(vertex: String, fragment: String) {
        val id = glCreateProgram()
        init {
            glAttachShader(id, shader(GL_VERTEX_SHADER, "$vertex.vert"))
            glAttachShader(id, shader(GL_FRAGMENT_SHADER, "$fragment.frag"))
            glLinkProgram(id)
            val status = IntArray(1)
            glGetProgramiv(id, GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "$fragment: ${glGetProgramInfoLog(id)}" }
            glUseProgram(id)
            listOf("sky", "groundMap", "cliffMap", "metalMap", "leafMap", "scene").forEachIndexed { i, name ->
                glUniform1i(uniform(name), i)
            }
        }
        fun uniform(name: String) = glGetUniformLocation(id, name)
        val flight = uniform("flight")
        val helm = uniform("helm")
        val viewCfg = uniform("viewCfg")
        val zone = uniform("zone")
        val obstacle = uniform("obstacle")
        val offset = uniform("offsetZ")
        val opacity = uniform("opacity")
        val uvRect = uniform("uvRect")
        val accent = uniform("accent")

        fun use(frame: RallyFrame, aspect: Float) {
            glUseProgram(id)
            glUniform4f(flight, frame.distance, frame.time, frame.position, frame.thrust)
            glUniform4f(helm, frame.bank, -.106f * frame.position, frame.heading, frame.speed / 1000f)
            glUniform4f(viewCfg, aspect, frame.shakeX, frame.shakeY, frame.flash)
            glUniform1i(zone, frame.sector.ordinal)
        }
    }

    private val sky = Program("screen", "sky")
    private val terrain = Program("terrain", "terrain")
    private val blur = Program("screen", "rush")
    private val ship = Program("racer", "racer")
    private val exhaust = Program("exhaust", "exhaust")

    private inner class Mesh(name: String, racer: Boolean = false, sectioned: Boolean = false) {
        private val starts = IntArray(SECTIONS + VISIBLE_SECTIONS + 1)
        val count: Int
        val vao = IntArray(1)
        init {
            val bytes = assets.open("jetstream/$name.mesh").use { it.readBytes() }
            val stride = if (racer) 20 else 8
            val data = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            data.put(bytes).rewind()
            if (sectioned) {
                for (i in 1..starts.lastIndex) starts[i] = starts[i - 1] + data.int
            }
            check(data.hasRemaining() && data.remaining() % (3 * stride) == 0) { "Invalid $name mesh" }
            count = data.remaining() / stride
            if (sectioned) check(starts.last() == count)
            glGenVertexArrays(1, vao, 0)
            glBindVertexArray(vao[0])
            val vbo = IntArray(1)
            glGenBuffers(1, vbo, 0)
            glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
            glBufferData(GL_ARRAY_BUFFER, data.remaining(), data.slice(), GL_STATIC_DRAW)
            glEnableVertexAttribArray(0)
            glEnableVertexAttribArray(1)
            if (racer) {
                glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0)
                glVertexAttribPointer(1, 3, GL_BYTE, true, stride, 12)
                glEnableVertexAttribArray(2)
                glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, stride, 16)
            } else {
                glVertexAttribPointer(0, 3, GL_SHORT, false, stride, 0)
                glVertexAttribPointer(1, 2, GL_UNSIGNED_BYTE, false, stride, 6)
            }
        }

        fun drawRange(first: Int, end: Int) {
            glBindVertexArray(vao[0])
            glDrawArrays(GL_TRIANGLES, starts[first], starts[end] - starts[first])
        }

        fun draw() {
            glBindVertexArray(vao[0])
            glDrawArrays(GL_TRIANGLES, 0, count)
        }
    }

    private val terrainMeshes = HashMap<RallySector, Mesh>()
    private val rock = Mesh("pinnacle")
    private val racer = Mesh("interceptor", racer = true)
    private val framebuffer = IntArray(1)

    private fun texture(name: String? = null): Int {
        val tex = IntArray(1)
        glGenTextures(1, tex, 0)
        glBindTexture(GL_TEXTURE_2D, tex[0])
        if (name != null) {
            val bitmap = assets.open("jetstream/$name.webp").use { checkNotNull(BitmapFactory.decodeStream(it)) }
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
            bitmap.recycle()
            glGenerateMipmap(GL_TEXTURE_2D)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        } else {
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, WIDTH, HEIGHT)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        }
        return tex[0]
    }

    private val sand = texture("sandstone_cracks")
    private val cliff = texture("cliff_side")
    private val gravel = texture("aerial_ground_rock")
    private val moss = texture("mossy_rock")
    private val snow = texture("snow_02")
    private val metal = texture("rusty_painted_metal")
    private val leaves = texture("canopy")
    private val panorama = texture("sky")
    private val scene = texture()

    private fun bind(unit: Int, texture: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture)
    }

    init {
        val depth = IntArray(1)
        glGenRenderbuffers(1, depth, 0)
        glBindRenderbuffer(GL_RENDERBUFFER, depth[0])
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, WIDTH, HEIGHT)
        glGenFramebuffers(1, framebuffer, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, scene, 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0])
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        checkGl()
    }

    private fun checkGl() {
        val error = glGetError()
        check(error == GL_NO_ERROR) { "Jetstream GL error $error" }
    }

    private val depthDiscard = intArrayOf(GL_DEPTH_ATTACHMENT)

    internal class FlightView(val frame: RallyFrame, val x: Int, val y: Int, val w: Int, val h: Int, val place: FloatArray)

    /**
     * Renders all flight tiles in two batched passes (1 FBO pass + 1 screen pass) so mobile tile-based
     * GPUs never ping-pong MSAA resolves or stall between split-screen players.
     */
    fun renderBatch(views: List<FlightView>) {
        if (views.isEmpty()) return
        bind(0, panorama)
        bind(3, metal)
        bind(4, leaves)
        bind(5, scene)

        // Pass 1: draw every tile's sky, canyon terrain & rock into its own sub-rect of the shared FBO.
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
        glDisable(GL_BLEND)
        glDepthMask(true)
        glDisable(GL_SCISSOR_TEST)
        glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_SCISSOR_TEST)

        val rects = Array(views.size) { FloatArray(4) }
        for ((i, v) in views.withIndex()) {
            if (v.w < 2 || v.h < 2) continue
            val (left, top, wide, high) = v.place
            val fx = (left * WIDTH).toInt().coerceIn(0, WIDTH - 2)
            val fy = (HEIGHT - ((top + high) * HEIGHT).toInt()).coerceIn(0, HEIGHT - 2)
            val fw = (((left + wide) * WIDTH).toInt() - fx).coerceIn(2, WIDTH - fx)
            val fh = (HEIGHT - (top * HEIGHT).toInt() - fy).coerceIn(2, HEIGHT - fy)
            rects[i][0] = fx.toFloat() / WIDTH
            rects[i][1] = fy.toFloat() / HEIGHT
            rects[i][2] = fw.toFloat() / WIDTH
            rects[i][3] = fh.toFloat() / HEIGHT

            val frame = v.frame
            val aspect = v.w.toFloat() / v.h.toFloat()
            val sector = frame.sector
            bind(1, when (sector) {
                RallySector.MESA -> sand
                RallySector.FROST -> snow
                else -> gravel
            })
            bind(2, if (sector == RallySector.JUNGLE) moss else cliff)
            glViewport(fx, fy, fw, fh)
            glScissor(fx, fy, fw, fh)
            glBindVertexArray(0)
            glDisable(GL_DEPTH_TEST)
            sky.use(frame, aspect)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            glEnable(GL_DEPTH_TEST)
            terrain.use(frame, aspect)
            val section = (frame.distance / SECTION_LENGTH).toInt() - 1
            val first = (section - 1).mod(SECTIONS) + 1
            val start = (section - first) * SECTION_LENGTH
            val end = first + VISIBLE_SECTIONS
            val mesh = terrainMeshes.getOrPut(sector) { Mesh(sector.asset, sectioned = true) }
            glUniform4f(terrain.obstacle, frame.remaining, frame.obstacle, frame.radius, 0f)
            glUniform1f(terrain.offset, start)
            mesh.drawRange(first, end)
            glUniform1f(terrain.offset, 0f)
            glUniform4f(terrain.obstacle, frame.remaining, frame.obstacle, frame.radius, 1f)
            rock.draw()
            if (frame.sincePass < 18f) {
                glUniform4f(terrain.obstacle, -frame.sincePass, frame.passedObstacle, frame.radius, 1f)
                rock.draw()
            }
        }
        // Discard temporary depth in tile SRAM so Mali doesn't write it out to DRAM.
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, depthDiscard, 0)

        // Pass 2: composite radial-blurred canyon + full-strength fighter jet + additive exhaust straight to screen.
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        for ((i, v) in views.withIndex()) {
            if (v.w < 2 || v.h < 2) continue
            val frame = v.frame
            val aspect = v.w.toFloat() / v.h.toFloat()
            val r = rects[i]
            glViewport(v.x, v.y, v.w, v.h)
            glScissor(v.x, v.y, v.w, v.h)
            glClear(GL_DEPTH_BUFFER_BIT)
            glBindVertexArray(0)
            glDisable(GL_DEPTH_TEST)
            glDisable(GL_BLEND)
            blur.use(frame, aspect)
            glUniform1f(blur.opacity, frame.opacity)
            glUniform4f(blur.uvRect, r[0], r[1], r[2], r[3])
            glDrawArrays(GL_TRIANGLES, 0, 3)
            glEnable(GL_DEPTH_TEST)
            ship.use(frame, aspect)
            glUniform3f(ship.accent, frame.accentR, frame.accentG, frame.accentB)
            racer.draw()
            glBindVertexArray(0)
            glDisable(GL_DEPTH_TEST)
            glEnable(GL_BLEND)
            glBlendFunc(GL_ONE, GL_ONE)
            exhaust.use(frame, aspect)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 3)
            glDisable(GL_BLEND)
        }
        glDisable(GL_SCISSOR_TEST)
        checkGl()
    }

    companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        // The mesh baker partitions each loop into 48 m sections. Include one behind
        // the camera, the 334 m projection depth and margins for overhanging geometry.
        private const val SECTIONS = 16
        private const val SECTION_LENGTH = 48f
        private const val VISIBLE_SECTIONS = 10
    }
}
