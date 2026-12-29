package com.activekids.game.motion

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin

internal enum class RallySector(val asset: String, private val en: String, private val fa: String) {
    MESA("mesa", "Sunset Mesa", "دره غروب"),
    FROST("frost", "Glacier Run", "گذرگاه یخ"),
    JUNGLE("jungle", "Jade River", "رود یشم"),
    SALVAGE("salvage", "Orbital Yard", "اوراق‌خانه مداری");

    val title get() = tr(en, fa)
}

/** A nearby jet in the observing pilot's chase camera. The HUD projects this same centre. */
internal data class FlightRival(
    val slot: Int, val color: Int, val x: Float, val y: Float, val z: Float, val size: Float, val bank: Float, val pitch: Float,
)

internal data class FlightProjectile(val kind: TrailThrow, val progress: Float, val incoming: Boolean, val aim: Float)

private val DEFAULT_JET_SCALE = AppSettings().jetSizePercent / 100f

// Match coursePoint in flight.glsl, including the derivative at the camera.
internal fun bend(at: Float) = 20f * sin(at / 97f) + 5.6f * sin(at / 46f)
internal fun flightHeading(at: Float) = 20f / 97 * cos(at / 97) + 5.6f / 46 * cos(at / 46)

/** The render thread consumes immutable snapshots. Only a simulation tick can change a frame. */
internal data class RallyFrame(
    val sector: RallySector, val time: Float, val distance: Float, val position: Float,
    val speed: Float, val bank: Float, val thrust: Float,
    val remaining: Float, val obstacle: Float, val radius: Float,
    val sincePass: Float, val passedObstacle: Float,
    val accentR: Float = 0.22f, val accentG: Float = 0.74f, val accentB: Float = 0.97f,
    val cameraPosition: Float = position,
    val lift: Float = 0f,
    val jetScale: Float = DEFAULT_JET_SCALE,
    val skimming: Boolean = false,
    val pitch: Float = 0f,
    val wake: FloatArray = floatArrayOf(),
    val trick: FlightTrick? = null,
    val rivals: List<FlightRival> = emptyList(),
    val shots: List<FlightProjectile> = emptyList(),
    val shakeX: Float = 0f, val shakeY: Float = 0f, val flash: Float = 0f,
) {
    val roll = flightRoll(cameraPosition)
    val jetX = 2.45f * cameraPosition
    val jetY = flightHeight(lift, time)
    val heading = flightHeading(distance)
}

/** Owns a private ES context's resources. Destroying the context releases the buffers and programs together. */
internal class JetstreamCourse(private val assets: AssetManager, private val noise: Int, private val drawCargo: (TrailThrow, Int) -> Unit) {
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
            listOf("sky", "noiseMap", "leafMap").forEachIndexed { i, name ->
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
        val camera = uniform("camera")
        val accent = uniform("accent")
        val craft = uniform("craft")
        val lift = uniform("lift")
        val scale = uniform("meshScale")
        val lens = uniform("lens")
        val pitch = uniform("pitch")
        val history = uniform("history[0]")

        fun use(frame: RallyFrame, aspect: Float) {
            glUseProgram(id)
            glUniform4f(flight, frame.distance, frame.time, frame.cameraPosition, frame.thrust)
            glUniform2f(lens, flightLens(frame.thrust), 1f - 2f * flightHorizon(aspect))
            glUniform1f(pitch, frame.pitch)
            glUniform4f(helm, frame.bank, frame.roll, frame.heading, frame.speed / 1000f)
            glUniform4f(viewCfg, aspect, frame.shakeX, frame.shakeY, frame.flash)
            glUniform1f(camera, frame.cameraPosition)
            glUniform1i(zone, frame.sector.ordinal)
        }
    }

    private val sky = Program("screen", "sky")
    private val terrain = Program("terrain", "terrain")
    private val gate = Program("gate", "gate")
    private val ship = Program("racer", "racer")
    private val cargo = Program("cargo", "racer")
    private val exhaust = Program("exhaust", "exhaust")
    private val trail = Program("wake", "wake")
    private val motes = Program("motes", "motes")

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
    private val canopy by lazy { Mesh("trees", sectioned = true) }
    private val foliage by lazy { Program("terrain", "foliage") }

    private fun texture(name: String): Int {
        val tex = IntArray(1)
        glGenTextures(1, tex, 0)
        glBindTexture(GL_TEXTURE_2D, tex[0])
        val bitmap = assets.open("jetstream/$name.webp").use { checkNotNull(BitmapFactory.decodeStream(it)) }
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        return tex[0]
    }

    private val leaves by lazy { texture("canopy") }
    private val panorama = texture("sky")

    private fun bind(unit: Int, texture: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture)
    }

    /** Prepare both halves before boarding, including the jungle's cutout-only program. */
    fun prepare(sector: RallySector) {
        terrainMeshes.getOrPut(sector) {
            if (sector == RallySector.JUNGLE) {
                foliage
                canopy
                leaves
            }
            Mesh(sector.asset, sectioned = true)
        }
    }

    /** One viewport in the same multisampled window as the runway. The jet owns the
     * near half of the depth range so a passing rock never hides the controls. */
    fun render(frame: RallyFrame, aspect: Float) {
        prepare(frame.sector)
        val mesh = terrainMeshes.getValue(frame.sector)
        bind(0, panorama)
        bind(1, noise)
        if (frame.sector == RallySector.JUNGLE) bind(2, leaves)
        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
        glDepthRangef(0f, .5f)
        ship.use(frame, aspect)
        glUniform4f(ship.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glUniform3f(ship.accent, frame.accentR, frame.accentG, frame.accentB)
        racer.draw()
        // Friends belong to the canyon depth range. Only our own jet stays visible through a crash.
        glDepthRangef(.5f, 1f)
        for (other in frame.rivals) {
            glUniform4f(ship.craft, other.x, other.y, other.z, other.size)
            glUniform1f(ship.pitch, other.pitch)
            glUniform4f(ship.helm, other.bank, frame.roll, frame.heading, frame.speed / 1000f)
            glUniform3f(ship.accent, ((other.color shr 16) and 255) / 255f, ((other.color shr 8) and 255) / 255f, (other.color and 255) / 255f)
            racer.draw()
        }
        if (frame.shots.isNotEmpty()) {
            glDepthRangef(0f, .5f)
            cargo.use(frame, aspect)
            for (shot in frame.shots) {
                val t = shot.progress
                val z = if (shot.incoming) 14f + 42f * (1f - t) else 13f + 80f * t
                val x = if (shot.incoming) 12f * shot.aim - 9.55f * frame.cameraPosition else frame.jetX * (1f - t)
                val y = if (!shot.incoming) frame.jetY else when (shot.kind) {
                    TrailThrow.BALL -> -4f
                    TrailThrow.ROCKET -> -2.7f
                    TrailThrow.BOMB -> -5.3f
                }
                glUniform4f(cargo.craft, x, y + 15f * t * (1f - t), z, if (shot.incoming) -1f else 1f)
                glUniform1f(cargo.lift, if (shot.kind == TrailThrow.ROCKET) 0f else t * 12f)
                drawCargo(shot.kind, cargo.scale)
            }
        }

        glDepthRangef(.5f, 1f)
        val section = (frame.distance / SECTION_LENGTH).toInt() - 1
        val first = (section - 1).mod(SECTIONS) + 1
        val start = (section - first) * SECTION_LENGTH
        val end = first + VISIBLE_SECTIONS

        terrain.use(frame, aspect)
        glUniform4f(terrain.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glUniform1f(terrain.offset, 0f)
        if (frame.sincePass < 18f) {
            glUniform4f(terrain.obstacle, -frame.sincePass, frame.passedObstacle, frame.radius, 1f)
            rock.draw()
        }
        glUniform4f(terrain.obstacle, frame.remaining, frame.obstacle, frame.radius, 1f)
        rock.draw()
        glUniform4f(terrain.obstacle, frame.remaining, frame.obstacle, frame.radius, 0f)
        glUniform1f(terrain.offset, start)
        mesh.drawRange(first, end)

        // Opaque surfaces first so the GPU can reject hidden pixels before shading.
        if (frame.sector == RallySector.JUNGLE) {
            foliage.use(frame, aspect)
            glUniform1f(foliage.offset, start)
            canopy.drawRange(first, end)
        }
        glBindVertexArray(0)
        sky.use(frame, aspect)
        glDrawArrays(GL_TRIANGLES, 0, 3)

        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        gate.use(frame, aspect)
        glUniform1f(gate.lift, frame.trick?.lift ?: 0f)
        glUniform4f(gate.obstacle, frame.remaining, frame.obstacle, frame.radius, GATE_SEGMENTS.toFloat())
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * (GATE_SEGMENTS + 1), if (frame.obstacle == 0f) 2 else 1)
        motes.use(frame, aspect)
        glUniform4f(motes.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, if (frame.skimming) 82 else 64)
        glDepthRangef(0f, 1f)
        glDisable(GL_DEPTH_TEST)
        glBlendFunc(GL_ONE, GL_ONE)
        if (frame.wake.size >= 8) {
            trail.use(frame, aspect)
            glUniform4f(trail.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
            glUniform3f(trail.accent, frame.accentR, frame.accentG, frame.accentB)
            glUniform4fv(trail.history, frame.wake.size / 4, frame.wake, 0)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, frame.wake.size / 2, 2)
        }
        exhaust.use(frame, aspect)
        glUniform3f(exhaust.accent, frame.accentR, frame.accentG, frame.accentB)
        glUniform4f(exhaust.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 3)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private companion object {
        const val GATE_SEGMENTS = 48
        // The mesh baker partitions each loop into 48 m sections. Include one behind
        // the camera, the 334 m projection depth and margins for overhanging geometry.
        private const val SECTIONS = 16
        private const val SECTION_LENGTH = 48f
        private const val VISIBLE_SECTIONS = 10
    }
}
