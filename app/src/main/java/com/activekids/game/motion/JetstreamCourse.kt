package com.activekids.game.motion

import android.content.res.AssetManager
import android.opengl.GLES30.*
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.sin

/** The route profile is shared by all cameras, jets, gates and scenery.
 * A and B are the amplitude and wavelength of the two bends, C is the climb. */
internal enum class RallySector(
    val asset: String, private val en: String, private val fa: String,
    val a: Float, val wa: Float, val b: Float, val wb: Float, val c: Float, val wc: Float,
    val vegetation: String? = null,
) {
    MESA("mesa", "Sunset Mesa", "درهٔ غروب", 20f, 97f, 5.6f, 46f, 2.5f, 61f),
    FROST("frost", "Icebreaker Bay", "خلیج یخ‌شکن‌ها", 33f, 160f, 4f, 58f, .65f, 95f),
    JUNGLE("jungle", "Lost River", "رودخانهٔ گمشده", 14f, 66f, 3.5f, 38f, 1.2f, 76f, "riverbank"),
    SALVAGE("salvage", "Orbital Docks", "اسکلهٔ مداری", 24f, 174f, 5f, 84f, 10f, 102f),
    FARMS("farms", "Harvest Valley", "دشت گندم", 22f, 128f, 6f, 66f, 2.4f, 90f, "orchard"),
    REEF("reef", "Sunken Gardens", "باغ‌های زیر آب", 13f, 88f, 4f, 46f, 4.5f, 87f, "corals");

    val title get() = tr(en, fa)
    fun bend(at: Float) = a * sin(at / wa) + b * sin(at / wb)
    fun heading(at: Float) = a / wa * cos(at / wa) + b / wb * cos(at / wb)
    // High gates sit on crests. Keep the tangent flat under the pilot, so a
    // descent reveals the floor ahead without pitching or rolling the display.
    val grade get() = when (this) {
        MESA -> .19f
        FROST -> .24f
        SALVAGE -> .16f
        JUNGLE, FARMS -> .115f
        REEF -> .07f
    }

    fun rise(at: Float, ahead: Float, span: Float): Float {
        val wave = (sin((at + ahead) / wc) - sin(at / wc) - ahead / wc * cos(at / wc)) * c
        if (span <= 0f) return wave
        val period = span / kotlin.math.PI.toFloat()
        return wave + grade * (period * (cos((at + ahead) / period) - cos(at / period)) + ahead * sin(at / period))
    }
}

/** A nearby jet in the observing pilot's chase camera. The HUD projects this same centre. */
internal data class FlightRival(
    val slot: Int, val color: Int, val x: Float, val y: Float, val z: Float, val size: Float, val bank: Float, val pitch: Float,
    val blastPhase: Float = 1f,
)

/** A three-way choice before the gate. Draw and collect from the same swept position. */
internal class FlightBoxes(val ahead: Float) {
    companion object {
        fun lane(position: Float) = ((position + 1f) * TrailLane.classic.size / 2f).toInt().coerceIn(0, TrailLane.classic.lastIndex)
        // Cargo is drawn at 2.5 world units per model metre. Include actual wing reach.
        fun touches(index: Int, position: Float, lift: Float, size: Float) =
            abs(center(index) - position * 12f) <= 1.65f + 2.96f * size && abs(lift) <= 1.54f + .65f * size
        fun center(index: Int) = ((index + .5f) * 2f / TrailLane.classic.size - 1f) * 12f
    }
}

internal data class FlightProjectile(
    val kind: TrailThrow, val progress: Float, val incoming: Boolean, val aim: Float,
    val target: FlightRival? = null, val source: FlightRival? = null, val direct: Boolean = false,
) {
    class Position(val x: Float, val y: Float, val z: Float, val direction: Float)

    /** Release from under a banked wing, then close directly on the other
     * aircraft. Preserve the locked aim when the pilot moves out of the way. */
    fun position(frame: RallyFrame): Position {
        val bank = source?.bank ?: frame.bank
        val scale = source?.size ?: frame.jetScale
        val wing = if ((target?.x ?: frame.jetX) < (source?.x ?: frame.jetX)) -1f else 1f
        val x = (source?.x ?: frame.jetX) + (wing * 1.85f * cos(bank) + .42f * sin(bank)) * scale
        val y = (source?.y ?: frame.jetY) + (wing * 1.85f * sin(bank) - .42f * cos(bank)) * scale
        val z = source?.z ?: 13f
        val tx = target?.x ?: (12f * aim - 9.55f * frame.cameraPosition)
        val ty = target?.y ?: flightHeight(-frame.cameraLift, frame.time)
        val tz = target?.z ?: 13f
        // The rocket model points along -Z. The runway extends along +Z.
        return Position(x + (tx - x) * progress, y + (ty - y) * progress, z + (tz - z) * progress,
            if (tz >= z) -1f else 1f)
    }
}

private val DEFAULT_JET_SCALE = AppSettings().jetSizePercent / 100f

/** The render thread consumes immutable snapshots. Only a simulation tick can change a frame. */
internal data class RallyFrame(
    val sector: RallySector, val time: Float, val distance: Float, val position: Float,
    val speed: Float, val bank: Float, val thrust: Float,
    val remaining: Float, val obstacle: Float, val radius: Float,
    val sincePass: Float, val passedObstacle: Float,
    val accentR: Float = 0.22f, val accentG: Float = 0.74f, val accentB: Float = 0.97f,
    val gateNumber: Int = 1,
    val finishAhead: Float = Float.POSITIVE_INFINITY,
    val lastStraight: Boolean = false,
    val openRow: Boolean = false,
    val cameraPosition: Float = position,
    val lift: Float = 0f,
    val cameraLift: Float = 0f,
    val spinning: Boolean = false,
    val rings: FlightRings? = null,
    val pulse: Float = 0f,
    val span: Float = 0f,
    val jetScale: Float = DEFAULT_JET_SCALE,
    val projectileScale: Float = 1f,
    val skimming: Boolean = false,
    val pitch: Float = 0f,
    val wake: FloatArray = floatArrayOf(),
    val trick: FlightTrick? = null,
    val breach: Float = 0f,
    val bridge: FlightBridge? = null,
    val hit: FlightHit? = null,
    val impactAge: Float = 0f,
    val actions: FloatArray = TrailEffects.EMPTY,
    val rivals: List<FlightRival> = emptyList(),
    val shots: List<FlightProjectile> = emptyList(),
    val boxes: FlightBoxes? = null,
    val shakeX: Float = 0f, val shakeY: Float = 0f, val flash: Float = 0f,
) {
    val roll = flightRoll(cameraPosition)
    val jetX = 2.45f * cameraPosition
    val jetY = flightHeight(lift - cameraLift, time)
    val heading = sector.heading(distance)

    // Only mobile props enter from the side. The radar and the trail mark
    // where they will meet the jet. Settle before the hull's swept volume.
    val trafficX: Float = run {
        val index = (gateNumber - 1).mod(4)
        val moving = when (sector) {
            RallySector.FROST, RallySector.FARMS, RallySector.REEF -> index == 2 // icebreaker, combine or submarine
            RallySector.SALVAGE -> index == 0 || index == 2 // sentry or satellite
            else -> false
        }
        if (!moving || span <= 0f || bridge?.tripleEntry == true) obstacle else {
            val side = if (obstacle < 0f || obstacle == 0f && index == 2) -1f else 1f
            val start = side * (12f - radius)
            val t = TrailSection.smooth((remaining - 2f * radius - 3.85f) / (span * (1f - FlightRings.FIRST)))
            obstacle + (start - obstacle) * t
        }
    }
}

/** Owns a private ES context's resources. Destroying the context releases the buffers and programs together. */
internal class JetstreamCourse(
    private val assets: AssetManager, private val noise: Int, private val texture: (String) -> Int,
    private val drawCargo: (String, Int) -> Unit,
) {
    private fun source(name: String) = assets.open("jetstream/$name").bufferedReader().use { it.readText() }
    private val header = "#version 300 es\nprecision highp float;\n" + source("flight.glsl")

    private fun shader(type: Int, name: String): Int {
        val id = glCreateShader(type)
        val body = source(name)
        val grove = "#include \"grove.glsl\""
        glShaderSource(id, header + if (grove in body) body.replace(grove, source("grove.glsl")) else body)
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
            listOf("sky", "noiseMap", "leafMap", "surfaceMap", "reflectionMap", "plants").forEachIndexed { i, name ->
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
        val bend = uniform("pathBend")
        val rise = uniform("pathRise")
        val accent = uniform("accent")
        val pickupHeights = uniform("pickupHeights")
        val craft = uniform("craft")
        val lift = uniform("lift")
        val scale = uniform("meshScale")
        val lens = uniform("lens")
        val pitch = uniform("pitch")
        val barrier = uniform("barrier")
        val path = uniform("path")
        val deck = uniform("deck")
        val profile = uniform("profile[0]")
        val history = uniform("history[0]")

        fun use(frame: RallyFrame, aspect: Float) {
            glUseProgram(id)
            glUniform4f(flight, frame.distance, frame.time, frame.cameraPosition, frame.thrust)
            glUniform2f(lens, flightLens(frame.thrust), 1f - 2f * flightHorizon(aspect))
            glUniform1f(pitch, frame.pitch)
            glUniform4f(helm, frame.bank, frame.roll, frame.heading, frame.speed / 1000f)
            glUniform4f(viewCfg, aspect, frame.shakeX, frame.shakeY, frame.flash)
            glUniform1f(camera, frame.cameraPosition)
            glUniform1f(deck, (frame.bridge?.height ?: 0f) + frame.cameraLift)
            val s = frame.sector
            glUniform1i(zone, s.ordinal)
            glUniform4f(bend, s.a, s.wa, s.b, s.wb)
            glUniform4f(rise, s.c, s.wc, frame.span / kotlin.math.PI.toFloat(), s.grade)
        }
    }

    private val sky = Program("screen", "sky")
    private val terrain = Program("terrain", "terrain")
    private val hazard = Program("hazard", "hazard")
    private val gate = Program("gate", "gate")
    private val finish = Program("finish", "finish")
    private val bridge = Program("bridge", "bridge")
    private val debris = Program("debris", "debris")
    private val ship = Program("racer", "racer")
    private val contour = ship.uniform("contour")
    private val cargo = Program("cargo", "racer")
    private val exhaust = Program("exhaust", "exhaust")
    private val trail = Program("wake", "wake")
    private val motes = Program("motes", "motes")
    private val rings = Program("rings", "rings")
    private val rush = Program("rush", "rush")
    private val ramp = Program("ramp", "ramp")

    private inner class Mesh(name: String, racer: Boolean = false, sectioned: Boolean = false, hazards: Boolean = false) {
        private val starts = IntArray(if (hazards) HAZARDS + 2 + 1 else SECTIONS + VISIBLE_SECTIONS + 1)
        val count: Int
        val vao = IntArray(1)
        init {
            val bytes = assets.open("jetstream/$name.mesh").use { it.readBytes() }
            val stride = if (racer) 20 else if (hazards) 12 else 8
            val data = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            data.put(bytes).rewind()
            if (sectioned || hazards) {
                for (i in 1..starts.lastIndex) starts[i] = starts[i - 1] + data.int
            }
            check(data.hasRemaining() && data.remaining() % (3 * stride) == 0) { "Invalid $name mesh" }
            count = data.remaining() / stride
            if (sectioned || hazards) check(starts.last() == count)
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
                if (hazards) {
                    glEnableVertexAttribArray(2)
                    glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, stride, 8)
                }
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
    private val obstacles = HashMap<RallySector, Mesh>()
    private val racer = Mesh("interceptor", racer = true)
    private inner class PlantLayer(name: String) {
        val mesh = Mesh(name, sectioned = true)
        val atlas = texture(name)
    }
    private val vegetation = HashMap<RallySector, PlantLayer>()
    private val foliage by lazy { Program("terrain", "foliage") }
    private val river by lazy { River() }

    /** A small reflection buffer is reused between pilots. Each bank, tree and
     * waterfall is projected again using this tile's own camera and road bend. */
    private inner class River {
        val spray = Program("spray", "spray")
        private val mirror = Program("terrain", "reflection")
        private val framebuffer = IntArray(1)
        private val reflection = IntArray(1)
        private val depth = IntArray(1)

        init {
            glGenFramebuffers(1, framebuffer, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
            glGenTextures(1, reflection, 0)
            bind(4, reflection[0])
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, MIRROR_W, MIRROR_H, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, reflection[0], 0)
            glGenRenderbuffers(1, depth, 0)
            glBindRenderbuffer(GL_RENDERBUFFER, depth[0])
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, MIRROR_W, MIRROR_H)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0])
            val status = glCheckFramebufferStatus(GL_FRAMEBUFFER)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            check(status == GL_FRAMEBUFFER_COMPLETE) { "River reflection framebuffer status $status" }
            glUseProgram(mirror.id)
            glUniform1i(mirror.uniform("mirrorPass"), 1)
        }

        fun reflect(frame: RallyFrame, aspect: Float, start: Float, first: Int, mesh: Mesh) {
            glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
            glViewport(0, 0, MIRROR_W, MIRROR_H)
            glClearColor(0f, 0f, 0f, 0f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            mirror.use(frame, aspect)
            glUniform1f(mirror.offset, start)
            // Distant reflections disappear into the sky near the horizon.
            mesh.drawRange(first, first + MIRROR_SECTIONS)
            vegetation.getValue(frame.sector).mesh.drawRange(first, first + MIRROR_SECTIONS)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            bind(4, reflection[0])
        }
    }

    private val leaves by lazy { texture("canopy") }
    private val panorama = texture("sky")

    private val rock by lazy { texture("cliff_side") }
    private val moss by lazy { texture("mossy_rock") }
    private val ice by lazy { texture("snow_02") }
    private val alloy by lazy { texture("rusty_painted_metal") }
    private val surfaces = HashMap<RallySector, Int>()

    private fun bind(unit: Int, texture: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture)
    }

    /** Upload both halves and compile the vegetation programs before boarding. */
    fun prepare(sector: RallySector) {
        terrainMeshes.getOrPut(sector) {
            sector.vegetation?.let { name ->
                foliage
                vegetation[sector] = PlantLayer(name)
            }
            if (sector == RallySector.JUNGLE) {
                leaves
                river
            }
            surfaces[sector] = when (sector) {
                RallySector.MESA -> rock
                RallySector.JUNGLE, RallySector.FARMS, RallySector.REEF -> moss
                RallySector.FROST -> ice
                RallySector.SALVAGE -> alloy
            }
            obstacles[sector] = Mesh("${sector.asset}_hazards", hazards = true)
            Mesh(sector.asset, sectioned = true)
        }
    }

    /** One viewport in the same multisampled window as the runway. The jet owns the
     * near half of the depth range so a passing rock never hides the controls. */
    fun render(frame: RallyFrame, tileX: Int, tileY: Int, width: Int, height: Int) {
        val aspect = width.toFloat() / height
        prepare(frame.sector)
        val mesh = terrainMeshes.getValue(frame.sector)
        val section = (frame.distance / SECTION_LENGTH).toInt() - 1
        val first = (section - 1).mod(SECTIONS) + 1
        val start = (section - first) * SECTION_LENGTH
        val end = first + VISIBLE_SECTIONS
        bind(0, panorama)
        bind(1, noise)
        bind(3, surfaces.getValue(frame.sector))
        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
        val layer = vegetation[frame.sector]
        if (layer != null) {
            bind(2, if (frame.sector == RallySector.JUNGLE) leaves else layer.atlas)
            bind(5, layer.atlas)
        }
        if (frame.sector == RallySector.JUNGLE) {
            river.reflect(frame, aspect, start, first, mesh)
            glViewport(tileX, tileY, width, height)
        }
        glDepthRangef(0f, .5f)
        ship.use(frame, aspect)
        glUniform4f(ship.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glUniform3f(ship.accent, frame.accentR, frame.accentG, frame.accentB)
        racer.draw()
        glUniform1f(contour, .016f)
        racer.draw()
        glUniform1f(contour, -.008f)
        racer.draw()
        glUniform1f(contour, 0f)
        // Friends belong to the canyon depth range. Only our own jet stays visible through a crash.
        glDepthRangef(.5f, 1f)
        for (other in frame.rivals) {
            glUniform4f(ship.craft, other.x, other.y, other.z, other.size)
            glUniform1f(ship.pitch, other.pitch)
            glUniform4f(ship.helm, other.bank, frame.roll, frame.heading, frame.speed / 1000f)
            glUniform3f(ship.accent, ((other.color shr 16) and 255) / 255f, ((other.color shr 8) and 255) / 255f, (other.color and 255) / 255f)
            racer.draw()
        }
        val firing = frame.breach > 0f && frame.breach < 1f
        if (frame.shots.isNotEmpty() || firing || frame.boxes != null) {
            glDepthRangef(0f, .5f)
            cargo.use(frame, aspect)
            frame.boxes?.let { boxes ->
                val z = boxes.ahead
                val bend = frame.sector.bend(frame.distance + z) - frame.sector.bend(frame.distance) - frame.heading * z
                val y = -3.91f - frame.cameraLift + frame.sector.rise(frame.distance, z, frame.span)
                for (lane in TrailLane.classic) {
                    val phase = frame.time * 3f + lane.ordinal * .7f
                    val x = FlightBoxes.center(lane.ordinal) - frame.cameraPosition * 9.55f + bend
                    glUniform4f(cargo.craft, x, y + .27f * sin(phase), 13f + z, 1f)
                    glUniform1f(cargo.lift, .09f * sin(phase))
                    drawCargo("relay_${lane.ordinal}", cargo.scale)
                }
            }
            if (firing) {
                val t = frame.breach
                val ahead = frame.remaining * t
                val lane = frame.bridge?.takeIf { it.crossing }?.let { it.fork.x(checkNotNull(it.road), it.fork.span) } ?: 0f
                val x = frame.jetX + (lane - 12f * frame.cameraPosition) * t +
                    frame.sector.bend(frame.distance + ahead) - frame.sector.bend(frame.distance) - frame.heading * ahead
                val y = frame.jetY * (1f - t) - 3.91f * t + frame.sector.rise(frame.distance, ahead, frame.span)
                glUniform4f(cargo.craft, x, y, 13f + ahead, -frame.projectileScale)
                glUniform1f(cargo.lift, 0f)
                drawCargo(TrailThrow.ROCKET.mesh, cargo.scale)
            }
            for (shot in frame.shots) {
                val point = shot.position(frame)
                if (point.z <= 5f) continue
                if (shot.incoming || shot.source == null) glDepthRangef(0f, .5f) else glDepthRangef(.5f, 1f)
                // A shot approaching from behind crosses the camera first.
                // Keep its apparent size bounded until it reaches our wing.
                val scale = frame.projectileScale * (point.z / 13f).coerceAtMost(1f)
                glUniform4f(cargo.craft, point.x, point.y, point.z, point.direction * scale)
                glUniform1f(cargo.lift, if (shot.kind == TrailThrow.BALL) shot.progress * 12f else 0f)
                drawCargo(shot.kind.mesh, cargo.scale)
            }
        }

        glDepthRangef(.5f, 1f)
        val split = frame.bridge
        val crossing = split?.crossing == true
        if (split != null) {
            bridge.use(frame, aspect)
            glUniform4fv(bridge.profile, FlightFork.SEGMENTS + 1, split.fork.profile, 0)
            glUniform4f(bridge.path, split.at, FlightFork.HALF, if (split.fork.triple) 1f else 0f, split.fork.span)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * (FlightFork.SEGMENTS + 1), if (split.fork.triple) 9 else 6)
        }
        hazard.use(frame, aspect)
        if (frame.sincePass < 18f && (split == null || crossing && !split.fork.triple)) {
            drawObstacle(frame, frame.gateNumber - 1, -frame.sincePass, frame.passedObstacle)
        }
        if (split != null && crossing) {
            for (road in split.fork.section.roads.keys) {
                if (road == split.road && frame.trick == null) continue
                val at = split.fork.span
                drawBarrier(frame, split.fork.action(road), split.fork.x(road, at), split.fork.y(road, at), FlightFork.HALF)
            }
        } else if (!frame.lastStraight && !frame.openRow && split?.tripleEntry != true) {
            drawObstacle(frame, frame.gateNumber, frame.remaining, frame.trafficX)
            val low = if (frame.obstacle > 0f) -12f else frame.obstacle + frame.radius
            val high = if (frame.obstacle < 0f) 12f else frame.obstacle - frame.radius
            drawBarrier(frame, frame.trick, (low + high) / 2f, 0f, (high - low) / 2f)
        }
        if (frame.finishAhead <= frame.span * 2f) {
            finish.use(frame, aspect)
            glUniform1f(finish.offset, frame.finishAhead)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 4)
        }
        frame.rings?.let { layout ->
            rings.use(frame, aspect)
            glUniform4f(rings.path, layout.lane * 12f, frame.remaining - frame.span * (1f - FlightRings.FIRST),
                frame.span * FlightRings.STEP, layout.radius)
            glUniform3f(rings.pickupHeights, layout.height(0), layout.height(1), layout.height(2))
            glDrawArraysInstanced(GL_TRIANGLES, 0, 32 * 8 * 6, FlightRings.COUNT * if (layout.both) 2 else 1)
        }
        if (frame.trick == FlightTrick.CLIMB || frame.trick == FlightTrick.RELAY) {
            val fork = split?.takeIf { it.crossing }?.fork
            val road = split?.road ?: TrailRoad.MAIN
            val x = if (fork != null) fork.x(road, fork.span) else 0f
            val y = if (fork != null) fork.y(road, fork.span) else 0f
            ramp.use(frame, aspect)
            glUniform4f(ramp.path, x, y, frame.remaining, frame.span)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 66)
        }
        terrain.use(frame, aspect)
        glUniform4f(terrain.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        glUniform4f(terrain.obstacle, frame.remaining, frame.trafficX, frame.radius, 0f)
        glUniform1f(terrain.offset, start)
        mesh.drawRange(first, end)

        // Opaque surfaces first so the GPU can reject hidden pixels before shading.
        if (layer != null) {
            foliage.use(frame, aspect)
            glUniform1f(foliage.offset, start)
            layer.mesh.drawRange(first, end)
        }
        glBindVertexArray(0)
        sky.use(frame, aspect)
        glDrawArrays(GL_TRIANGLES, 0, 3)

        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        if (frame.sector == RallySector.JUNGLE) {
            river.spray.use(frame, aspect)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 72)
        }
        if (split != null && crossing) {
            for (road in split.fork.section.roads.keys) {
                val at = split.fork.span
                val trick = if (road == split.road) frame.trick ?: continue else split.fork.action(road)
                drawMarkings(frame, aspect, trick, split.fork.x(road, at), split.fork.y(road, at),
                    FlightFork.HALF, if (road == split.road) frame.breach else 0f)
            }
        } else if (frame.trick != null) {
            drawMarkings(frame, aspect, frame.trick, 0f, 0f, 0f, frame.breach)
        }
        frame.hit?.let { hit ->
            debris.use(frame, aspect)
            val tint = hit.material.tint
            glUniform3f(debris.accent, ((tint shr 16) and 255) / 255f, ((tint shr 8) and 255) / 255f, (tint and 255) / 255f)
            glUniform4f(debris.path, frame.jetX + hit.side, hit.height - 6.5f, frame.impactAge, hit.impulse)
            glDrawArraysInstanced(GL_TRIANGLES, 0, 3, 48)
        }
        motes.use(frame, aspect)
        glUniform4f(motes.craft, frame.jetX, frame.jetY, 13f, frame.jetScale)
        val spray = frame.lift + frame.cameraLift < 0f && (frame.sector == RallySector.FROST || frame.sector == RallySector.JUNGLE)
        glUniform4f(motes.path, if (frame.skimming) 1f else 0f, frame.lift + frame.cameraLift, 0f, 0f)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, if (spray) 122 else if (frame.skimming) 82 else 64)
        glDepthRangef(0f, 1f)
        glDisable(GL_DEPTH_TEST)
        glBlendFunc(GL_ONE, GL_ONE)
        if (frame.thrust > 0f || frame.pulse > 0f) {
            rush.use(frame, aspect)
            glUniform4f(rush.path, frame.pulse, if (frame.spinning) 1f else 0f, frame.jetX, frame.jetY)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 52)
        }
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

    private fun drawMarkings(frame: RallyFrame, aspect: Float, trick: FlightTrick, x: Float, y: Float, half: Float, breach: Float) {
        gate.use(frame, aspect)
        glUniform1f(gate.lift, trick.lift)
        glUniform4f(gate.path, x, y, half, 0f)
        glUniform4f(gate.obstacle, frame.remaining, frame.obstacle, frame.radius, 0f)
        val barrier = when (trick) {
            FlightTrick.RELAY -> 1f
            FlightTrick.BREAK -> 3f
            else -> 2f
        }
        glUniform2f(gate.barrier, barrier, breach)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawBarrier(frame: RallyFrame, trick: FlightTrick?, center: Float, elevation: Float, half: Float) {
        if (trick != FlightTrick.CLIMB && trick != FlightTrick.DIVE) return
        val index = if (trick == FlightTrick.CLIMB) HAZARDS else HAZARDS + 1
        glUniform4f(hazard.path, elevation, 1f, 0f, 0f)
        glUniform4f(hazard.obstacle, frame.remaining, center, half, 1f)
        obstacles.getValue(frame.sector).drawRange(index, index + 1)
    }

    private fun drawObstacle(frame: RallyFrame, number: Int, ahead: Float, side: Float) {
        val index = (number - 1).mod(HAZARDS)
        val hit = frame.hit?.takeIf { it.number == number && !it.barrier }
        val displacement = if (hit == null) 0f else frame.impactAge * 14f * hit.impulse / hit.material.mass
        glUniform4f(hazard.path, 0f, frame.radius / 5f, displacement, hit?.wing ?: 0f)
        val bank = if (ahead >= 0f) frame.obstacle else side
        glUniform4f(hazard.obstacle, ahead, side, frame.radius, if (bank < 0f) -1f else 1f)
        obstacles.getValue(frame.sector).drawRange(index, index + 1)
    }

    private companion object {
        const val HAZARDS = 4
        // The mesh baker partitions each loop into 48 m sections. Include one behind
        // the camera, the 334 m projection depth and margins for overhanging geometry.
        private const val SECTIONS = 16
        private const val SECTION_LENGTH = 48f
        private const val VISIBLE_SECTIONS = 10
        private const val MIRROR_SECTIONS = 4
        private const val MIRROR_W = 384
        private const val MIRROR_H = 216
    }
}
