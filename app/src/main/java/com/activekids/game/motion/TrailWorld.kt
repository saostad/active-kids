package com.activekids.game.motion

import com.activekids.game.GameSpace
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

/** What the display shows: one tile for each player (ground [frame] or [flight] canyon), each on its own part of the screen. */
internal class TrailPicture(val tiles: List<Tile>) {
    /** [place] is left, top, width and height as shares of the screen. */
    class Tile(val frame: TrailFrame?, val place: FloatArray, val flight: RallyFrame? = null)
}

/** One finished view of the Trail Dash world, for any display to draw at its own pace. */
internal class TrailFrame(
    /** eye + time, right + tan, up + tan, ahead + next level's distance, runner: five vec4. */
    val view: FloatArray,
    val sky: FloatArray,
    val lands: FloatArray,
    val path: FloatArray,
    val roadStart: Float,
    /** Meshes to draw and, for each, how many of the [things] belong to it. */
    val meshes: List<String>,
    val counts: IntArray,
    /** Twelve floats each: side, height, distance, size, yaw, kind of ground, glow, forward spin, wings, stride, sway, stretch. */
    val things: FloatArray,
    val runners: List<Body>,
    /** Eight floats each: side, height, distance, size, colour, strength. Shadows come first. */
    val glows: FloatArray,
    val shadows: Int,
    /** Twelve floats each: two ends with half widths, colour and strength. */
    val streaks: FloatArray,
    /** The road the runners are on and the place on it that lights up ahead of them. */
    val road: TrailRoad,
    val lane: Float,
    /** Size of the canvas that [project] speaks of. */
    private val wide: Float = GameSpace.WIDTH,
    private val high: Float = GameSpace.HEIGHT,
    val actions: FloatArray = TrailEffects.EMPTY,
    val hasGlass: Boolean = false,
    val storm: BridgeStorm? = null,
    val extraWidth: Float = 0f,
    val bridgeLines: Int = Int.MAX_VALUE,
) {
    class Body(val mesh: String, val character: Int, val place: FloatArray, val pose: Float, val tint: FloatArray, val highlighted: Boolean = false,
        val stridePose: Float = pose, val strideWeight: Float = 0f)

    /** Where a spot on a road is on the canvas of this view, with pixels per metre in z. Null behind the camera. */
    fun project(onSide: Float, onHeight: Float, ahead: Float, road: TrailRoad = this.road): FloatArray? {
        val n = (ahead / TrailCourse.STEP).coerceIn(0f, TrailCourse.NODES - 1.001f)
        val a = n.toInt() * TrailCourse.NODE_FLOATS
        val b = a + TrailCourse.NODE_FLOATS
        val t = n - n.toInt()
        val ribbon = TrailCourse.RIBBONS + road.ordinal * 4
        val side = onSide + path[a + ribbon] * (1 - t) + path[b + ribbon] * t
        val height = onHeight + path[a + ribbon + 1] * (1 - t) + path[b + ribbon + 1] * t
        val p = FloatArray(3) { k ->
            fun at(part: Int) = path[a + part + k] * (1 - t) + path[b + part + k] * t
            at(0) + at(4) * side + at(8) * height - view[k]
        }
        fun dot(o: Int) = p[0] * view[o] + p[1] * view[o + 1] + p[2] * view[o + 2]
        val z = dot(12)
        if (z < 0.3f) return null
        return floatArrayOf(
            wide / 2f * (1f + dot(4) / (view[7] * z)),
            high / 2f * (1f - dot(8) / (view[11] * z)),
            high / 2f / (view[11] * z),
        )
    }
}

/** Colours of a level. Light is stored linear; the shaders turn it into screen colours at the very end. */
internal class TrailLook(
    skyHigh: Long, skyLow: Long, sun: Long, ambient: Long, ridge: Long,
    private val sunAngle: Float, private val sunHeight: Float, private val sunSize: Float,
    private val stars: Float, private val clouds: Float, private val aurora: Float,
    private val ridgeHeight: Float, private val ridgeJag: Float, private val sunPower: Float,
    val land: FloatArray,
) {
    private val high = linear(skyHigh)
    private val low = linear(skyLow)
    private val light = linear(sun)
    private val shade = linear(ambient)
    private val far = linear(ridge)

    /** The sky at each [Light]. */
    private val skies = Light.entries.map(::paint)

    fun sky(at: Light): FloatArray = skies[at.ordinal]

    private fun paint(at: Light): FloatArray {
        // Levels that are dark by day keep their light and only change their mood.
        val dark = (low[0] + low[1] + low[2]) / 3f < DARK
        val dim = if (dark) 0.45f + 0.55f * at.power else at.power
        // An orange evening turns a night sky brown, so there the evening is violet.
        val tint = linear(if (dark && at == Light.DUSK) 0x9A4FD0 else at.tint)
        fun tinted(c: FloatArray, share: Float, power: Float) = FloatArray(3) { (c[it] * (1f - share) + tint[it] * share) * power }
        val h = tinted(high, at.share * 0.5f, dim)
        val l = tinted(low, at.share, dim)
        val s = tinted(light, at.share * 0.7f, sunPower * (0.35f + 0.65f * dim))
        val a = tinted(shade, at.share * 0.5f, 0.45f + 0.55f * dim)
        val f = tinted(far, at.share * 0.6f, dim)
        val up = (sunHeight * at.sunHeight).coerceAtLeast(0.10f)
        val flat = cos(up)
        return floatArrayOf(
            h[0], h[1], h[2], max(stars, at.stars), l[0], l[1], l[2], clouds,
            s[0], s[1], s[2], max(sunSize, at.sunSize).takeIf { sunSize > 0f } ?: 0f,
            sin(sunAngle) * flat, sin(up), cos(sunAngle) * flat, ridgeHeight,
            a[0], a[1], a[2], max(aurora, at.aurora), f[0], f[1], f[2], ridgeJag,
        )
    }

    /** Time passes within a level: every half of an act has a light of its own. */
    enum class Light(
        val power: Float, val tint: Long, val share: Float, val sunHeight: Float, val stars: Float, val aurora: Float, val sunSize: Float,
    ) {
        DAY(1f, 0xFFFFFF, 0f, 1f, 0f, 0f, 0f),
        DUSK(0.85f, 0xFF9A5C, 0.45f, 0.34f, 0.1f, 0f, 0.0050f),
        NIGHT(0.30f, 0x3C5FC8, 0.35f, 0.8f, 0.95f, 0.25f, 0.0030f),
        /** The boss is near. */
        STORM(0.42f, 0xB03A5A, 0.40f, 0.45f, 0.3f, 0.55f, 0.0040f),
    }

    companion object {
        const val LAND_FLOATS = 32
        private const val DARK = 0.15f

        fun channels(rgb: Long) = FloatArray(3) { (rgb shr (16 - it * 8) and 0xFF) / 255f }
        fun linear(rgb: Long) = channels(rgb).also { c -> for (i in c.indices) c[i] *= c[i] }

        private fun land(
            roadA: Long, roadB: Long, pattern: Float, roadGlow: Float, kerbA: Long, kerbB: Long, kerbGlow: Float,
            top: Long, side: Long, low: Long, accent: Long, hills: Float, bank: Float, sea: Float, surface: Float,
        ): FloatArray {
            fun part(rgb: Long, w: Float) = channels(rgb) + w
            return part(roadA, roadGlow) + part(roadB, pattern) + part(kerbA, 0.6f) + part(kerbB, kerbGlow) +
                part(top, hills) + part(side, bank) + part(low, sea) + part(accent, surface)
        }

        private const val CHECKS = 0f
        private const val SLABS = 1f
        private const val PANELS = 2f
        // The renderer uses these two surface ids to choose the extruded rail profile.
        const val SNOW_TRACK = 3f
        const val MINE_TRACK = 4f
        const val HEADLAND = 5f
        const val PIER = 6f
        const val BREAKWATER = 7f
        private const val WATER = 0f
        private const val CLOUDS = 1f
        private const val SOLID = 2f
        private const val GRID = 3f

        private val looks: Map<TrailZone, TrailLook> = mapOf(
            TrailZone.EMERALD_COAST to TrailLook(
                0x1668E0, 0xA6E4FF, 0xFFF3D0, 0x7FB4F0, 0x3E8E8A, 0.75f, 0.85f, 0.0016f, 0f, 0.50f, 0f, 0.13f, 0.5f, 1.05f,
                land(0xF2A74B, 0xB9622B, CHECKS, 0f, 0xFFFFFF, 0xE8322E, 0f, 0x5FD045, 0xC47A3A, 0x0E8FC4, 0xFFE27A, 30f, 26f, 0f, WATER),
            ),
            TrailZone.SKY_SANCTUARY to TrailLook(
                0x2F63D8, 0xFFD9E8, 0xFFF0D8, 0xA6BCF4, 0xB9A7E8, -0.7f, 0.62f, 0.0014f, 0f, 0.58f, 0f, 0.05f, 0.2f, 1.0f,
                land(0xD2D6E6, 0x8397C4, SLABS, 0f, 0xFFD25A, 0xFDFDFF, 0f, 0x86D977, 0xD9CFBF, 0xC4D8F8, 0x8FE3FF, 9f, 16f, 2.4f, CLOUDS),
            ),
            TrailZone.NEON_SPEEDWAY to TrailLook(
                0x07122E, 0x1D5A62, 0x9FD4FF, 0x38709A, 0x0E3A3E, 0.5f, 0.7f, 0.0022f, 0.9f, 0.26f, 0f, 0.17f, 0.9f, 0.62f,
                land(0x6C7F88, 0x2F4650, SLABS, 0f, 0x3E5A5C, 0x39F0B0, 0.7f, 0x1E8060, 0x3B4A55, 0x0B4A5C, 0x4BFFC4, 34f, 24f, 0f, WATER),
            ),
            TrailZone.GLACIER_PASS to TrailLook(
                0x0E2F78, 0x9AD4F2, 0xFFE9DC, 0x8CB8F2, 0xDDF2FF, -0.5f, 0.42f, 0.0016f, 0.35f, 0.30f, 0.55f, 0.24f, 1f, 0.95f,
                land(0xBADDF2, 0x5C9CD6, PANELS, 0.35f, 0xFFFFFF, 0x3D7DE0, 0f, 0xF4FAFF, 0x86B4DC, 0x4FA6DC, 0xA8F2FF, 44f, 24f, 0f, SOLID),
            ),
            TrailZone.SNOW_METRO to TrailLook(
                0x1166EF, 0x88DEFF, 0xFFF1D4, 0x9AC4F1, 0x488CCC, -.65f, .64f, .0013f, 0f, .28f, .05f, .24f, .9f, 1.05f,
                land(0xD8F6FF, 0x6BA4CF, SNOW_TRACK, 0f, 0xC2EBFF, 0x3E87BF, 0f, 0xD5F3FF, 0x75C5E9, 0x3B8AD3, 0xFFD38E, 12f, 12f, -1f, SOLID),
            ),
            TrailZone.LANTERN_HARBOR to TrailLook(
                0x0A1440, 0x7A4A78, 0xFFC9A0, 0x5A6AA8, 0x241F4C, -0.4f, 0.36f, 0.0050f, 0.9f, 0.34f, 0f, 0.12f, 0.6f, 0.62f,
                land(0xA8693F, 0x5F3626, PANELS, 0.0f, 0xC93A2C, 0xFFC75A, 0.6f, 0x33725C, 0x54506C, 0x123A66, 0xFFB55A, 16f, 17f, 0f, WATER),
            ),
            TrailZone.COPPER_MINE to TrailLook(
                0x23112A, 0x843829, 0xFFBB67, 0xA8767B, 0x481C25, .52f, .7f, .007f, .10f, 0f, 0f, .17f, .7f, .92f,
                land(0x925539, 0x432539, MINE_TRACK, 0f, 0x99603E, 0x312534, .08f, 0xB95D37, 0x672938, 0x361D23, 0xFF8F26, 36f, 22f, -4f, SOLID),
            ),
            TrailZone.STARLIGHT_CIRCUIT to TrailLook(
                0x05061C, 0x3A1C66, 0xFFB0E8, 0x5A5AC0, 0x1C1450, 0.3f, 0.34f, 0.0085f, 1f, 0f, 0.45f, 0.10f, 0.2f, 0.7f,
                land(0x2C3478, 0x141A44, PANELS, 0.9f, 0xFF5FC0, 0x59E6FF, 0.9f, 0x20265C, 0x161A44, 0x080A22, 0xFF6AD0, 7f, 9f, 1.5f, GRID),
            ),
            TrailZone.JETSTREAM to TrailLook(
                0x133878, 0xFFA45C, 0xFFD490, 0x7EB4E8, 0x8A3B48, 0.32f, 0.22f, 0.0055f, 0.1f, 0.45f, 0f, 0.18f, 0.4f, 1.15f,
                land(0xE8A05E, 0xA04A34, SLABS, 0f, 0xFFE0A0, 0x35E6FF, 0.4f, 0xE0925A, 0xB4482E, 0xD98A56, 0x35E6FF, 30f, 26f, -1f, SOLID),
            ),
        )

        private val islands = listOf(
            TrailLook(
                0x0867DF, 0xADE9FC, 0xFFF3CF, 0x9DC9EB, 0x437A98, -.51f, .84f, .0017f, 0f, .68f, 0f, .16f, 1f, 1.11f,
                land(0x77AF3A, 0x39783F, HEADLAND, 0f, 0xD2AA63, 0x638E42, 0f, 0x79BD49, 0x91644B, 0x089BAF, 0xFFDC6A, 0f, 12f, 0f, WATER),
            ),
            TrailLook(
                0x285598, 0xFFC580, 0xFFF8CC, 0xBCA8C9, 0x6E6399, .18f, .41f, .005f, 0f, .44f, 0f, .07f, .6f, 1.35f,
                land(0xDE9961, 0xAD5B38, PIER, 0f, 0xFDDFAC, 0x147477, 0f, 0xCC925A, 0x653B4B, 0x128EAA, 0xFFD648, 0f, 0f, 0f, WATER),
            ),
            TrailLook(
                0x07143E, 0x26527E, 0xAAF1FF, 0x769AC9, 0x152452, .71f, .48f, .0017f, 1f, .76f, .12f, .25f, 1f, 1.16f,
                land(0x52627B, 0x21314F, BREAKWATER, .2f, 0xFFBD4B, 0x176879, .58f, 0x173958, 0x384662, 0x034C78, 0x65EDFF, 0f, 0f, 0f, WATER),
            ),
        )

        private val openSky = TrailLook(
            0x075EDE, 0xACEEFF, 0xFFF9CE, 0xBBE6FF, 0x81C4EC, -.75f, .57f, .0022f, 0f, .28f, 0f, .06f, .38f, 1.05f,
            land(0x50B8F9, 0x4E71E0, PANELS, .35f, 0xFFFFFF, 0x42F3FF, .5f, 0xC6EFFF, 0x62ACED, 0x65BDFF, 0xFFFFFF, 0f, 0f, -4f, CLOUDS),
        )

        fun of(zone: TrailZone, act: Int = 1, tour: Boolean = false) = when (zone) {
            TrailZone.TIDAL_ISLES -> islands[act - 1]
            TrailZone.WORLD_TOUR -> looks.getValue(TrailZone.EMERALD_COAST)
            TrailZone.JETSTREAM -> if (tour) openSky else looks.getValue(zone)
            else -> looks.getValue(zone)
        }
    }
}

/** Sparks, dust and flung coins that live on the road. */
internal class TrailSparks(private val random: Random) {
    private class Spark(
        var x: Float, var y: Float, var s: Float, val vx: Float, var vy: Float, val vs: Float,
        val size: Float, val color: FloatArray, val lifeMs: Float, val gravity: Float, val road: TrailRoad,
    ) {
        var ageMs = 0f
    }

    private val sparks = ArrayDeque<Spark>()

    /** The road new sparks fly over. */
    var road = TrailRoad.MAIN

    fun burst(count: Int, x: Float, y: Float, s: Float, color: Long, speed: Float, size: Float, lifeMs: Float, along: Float = 0f, gravity: Float = 9f) {
        val rgb = TrailLook.linear(color)
        repeat(count) {
            val a = random.nextFloat() * 2f * PI.toFloat()
            val v = speed * (0.35f + 0.65f * random.nextFloat())
            sparks.addLast(Spark(x, y, s, cos(a) * v, abs(sin(a)) * v * 1.1f, along + (random.nextFloat() - 0.5f) * v, size * (0.6f + 0.7f * random.nextFloat()), rgb, lifeMs * (0.6f + 0.4f * random.nextFloat()), gravity, road))
        }
        while (sparks.size > MAX) sparks.removeFirst()
    }

    fun update(dtMs: Long) {
        val sec = dtMs / 1000f
        val each = sparks.iterator()
        while (each.hasNext()) {
            val p = each.next()
            p.ageMs += dtMs
            if (p.ageMs >= p.lifeMs) {
                each.remove()
                continue
            }
            p.x += p.vx * sec
            p.y += (p.vy - .5f * p.gravity * sec) * sec
            p.vy -= p.gravity * sec
            p.s += p.vs * sec
            if (p.y < 0.05f) {
                p.y = 0.05f
                p.vy = abs(p.vy) * 0.45f
            }
        }
    }

    fun draw(plan: TrailPlan, base: Float, out: Floats) = sparks.forEach {
        val left = 1f - it.ageMs / it.lifeMs
        out.add(it.x + plan.offset(it.road, it.s), it.y + plan.height(it.road, it.s), it.s - base, it.size * (0.4f + 0.6f * left), it.color[0], it.color[1], it.color[2], left * 1.4f)
    }

    private companion object {
        const val MAX = 160
    }
}

/** A growing float buffer. */
internal class Floats(capacity: Int) {
    private var values = FloatArray(capacity)
    var size = 0
        private set

    fun add(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float) {
        if (size + 8 > values.size) values = values.copyOf(values.size * 2)
        var i = size
        values[i++] = a
        values[i++] = b
        values[i++] = c
        values[i++] = d
        values[i++] = e
        values[i++] = f
        values[i++] = g
        values[i++] = h
        size = i
    }

    fun add(a: Float, b: Float, c: Float, d: Float) {
        if (size + 4 > values.size) values = values.copyOf(values.size * 2)
        values[size++] = a
        values[size++] = b
        values[size++] = c
        values[size++] = d
    }

    fun append(v: FloatArray) {
        if (size + v.size > values.size) values = values.copyOf(max(values.size * 2, size + v.size))
        v.copyInto(values, size)
        size += v.size
    }

    fun toArray() = values.copyOf(size)
}

/** Collects what one picture is made of. */
internal class Scene {
    val byMesh = LinkedHashMap<String, Floats>()
    val glows = Floats(1024)

    fun put(
        mesh: String, side: Float, height: Float, s: Float, size: Float = 1f, yaw: Float = 0f, ground: Float = ROAD, glow: Float = 0f, spin: Float = 0f,
        wing: Float = 0f, stride: Float = 0f, sway: Float = 0f, stretch: Float = 0f,
    ) {
        val to = byMesh.getOrPut(mesh) { Floats(144) }
        to.add(side, height, s, size, yaw, ground, glow, spin)
        to.add(wing, stride, sway, stretch)
    }

    fun halo(side: Float, height: Float, s: Float, size: Float, color: Long, strength: Float) {
        val c = TrailLook.linear(color)
        glows.add(side, height, s, size, c[0], c[1], c[2], strength)
    }

    companion object {
        /** What a thing stands on, see thing.vert: the main road, the land beside it, or the land measured from the sea. */
        const val ROAD = 0f
        const val LAND = 1f
        const val SEA = 2f
        fun on(road: TrailRoad) = 3f + road.ordinal
    }
}

/** Turns the state of a run into [TrailFrame]s: the camera, the scenery of each level and everything on the road. */
internal class TrailWorld(private val course: TrailCourse, private val seed: Int, private val runway: Boolean = false) {
    private val plan get() = course.plan
    private val sights = TrailSights(plan, seed)

    class RunnerView(
        val character: TrailCharacter, val road: TrailRoad, val side: Float, val behind: Float, val hop: Float, val airborne: Boolean, val ducking: Boolean, val landing: Boolean,
        val boosting: Boolean, val stride: Float, val bank: Float, val shield: Long?, val blink: Boolean, val accent: Long, val spin: Float,
        val slot: Int = 0,
        /** 0..1 on the way through a tumble after a friend's hit. */
        val tumble: Float? = null,
        val kicking: Boolean = false,
        val scale: Float = 1f,
        val flip: Float? = null,
        val recoil: Float = 0f,
        val highlighted: Boolean = false,
        val steeringBank: Float = bank,
        val jetScale: Float = 0f,
        val jetBlend: Float = 1f,
        val blasted: Boolean = false,
        val spring: Boolean = false,
        val leap: TrailLeap = TrailLeap.FORWARD,
        val jumpPhase: Float = 0f,
        val landingPhase: Float = 0f,
    )

    /** Tail of a moving projectile, relative to its current road position. */
    class Skid(val side: Float, val along: Float, val strength: Float)

    /** A thing with a place on a road, [at] metres from the start of the course. */
    class Item(
        val mesh: String, val side: Float, val height: Float, val at: Float, val size: Float = 1f, val yaw: Float = 0f, val spin: Float = 0f, val glow: Float = 0f,
        val halo: Long? = null, val haloSize: Float = 0f, val road: TrailRoad = TrailRoad.MAIN, val shadow: Float = 1.15f, val bubble: Boolean = false,
        val wing: Float = 0f, val stride: Float = 0f, val sway: Float = 0f, val stretch: Float = 0f,
        /** The middle of its bubble above [height]. */
        val middle: Float = 0.62f,
        val skid: Skid? = null,
    ) {
        val railVehicle get() = mesh == "block5" || mesh == "block7"

        fun moved(
            side: Float = this.side, height: Float = this.height, at: Float = this.at, size: Float = this.size, spin: Float = this.spin,
            wing: Float = this.wing, stretch: Float = this.stretch, glow: Float = this.glow,
        ) = Item(mesh, side, height, at, size, yaw, spin, glow, halo, haloSize, road, shadow, bubble, wing, stride, sway, stretch, middle, skid)
    }

    /** A level at one time of day. */
    private data class Place(val zone: TrailZone, val light: TrailLook.Light)

    private var cameraSide = 0f
    private var cameraRoll = 0f
    private var cameraLift = 0f
    /** Where the camera is beside and above the main road. */
    private var cameraX = 0f
    private var cameraY = 0f
    /** How much the camera follows each road. */
    private val follows = floatArrayOf(0f, 1f, 0f)
    private var boost = 0f
    private val wake = Array(TrailCharacter.entries.size) { ArrayDeque<FloatArray>() }

    /** What the scenery shows up to [borderAt] metres, and what follows. */
    private var here = Place(TrailZone.EMERALD_COAST, TrailLook.Light.DAY)
    private var next: Place? = null
    private var borderAt = Float.MAX_VALUE

    fun start(zone: TrailZone, light: TrailLook.Light, distance: Float) {
        course.restart(distance)
        here = Place(zone, light)
        next = null
        borderAt = Float.MAX_VALUE
        wake.forEach { it.clear() }
    }

    /** Follows the first of the [runners]; the others are only seen from here. An arch stands at [checkpointAt], and behind it [after] is the light. */
    fun advance(
        dtMs: Long, distance: Float, zone: TrailZone, light: TrailLook.Light, checkpointAt: Float?, after: TrailLook.Light,
        road: TrailRoad, runners: List<RunnerView>, boosting: Boolean,
    ) {
        val tour = plan.tour
        val border = next
        if (tour != null) {
            // Keep the previous land long enough for its rear edge to leave the camera.
            val index = tour.indexAt(distance - VIEW_BEHIND - 3f)
            here = Place(tour.route[index], TrailLook.Light.DAY)
            next = tour.route.getOrNull(index + 1)?.let { Place(it, TrailLook.Light.DAY) }
            borderAt = tour.boundaryAfter(index)
        } else if (border != null && distance > borderAt + 30f) {
            here = border
            next = null
            borderAt = Float.MAX_VALUE
        }
        if (tour == null && next == null) {
            if (zone != here.zone) {
                next = Place(zone, light)
                borderAt = distance + VIEW_AHEAD
            } else if (checkpointAt != null && checkpointAt > distance) {
                next = Place(zone, after)
                borderAt = checkpointAt
            }
        }
        val follow = dtMs / (dtMs + 90f)
        val own = runners.firstOrNull()
        cameraSide += ((own?.side ?: 0f) * CAMERA_FOLLOW - cameraSide) * follow
        cameraRoll += ((own?.steeringBank ?: 0f) * 0.035f - cameraRoll) * follow
        // An ordinary jump leaves the camera alone; a spring takes it along.
        val lift = ((own?.hop ?: 0f) - 2.2f).coerceAtLeast(0f) * 0.75f
        if (own?.spring == true) {
            // Follow the known coin arc directly. Ease out of the road at takeoff and
            // into it on landing without lag behind the runner when the pace changes.
            val t = (own.hop / TrailDashLogic.SPRING_METRES).coerceIn(0f, 1f)
            cameraLift = (TrailDashLogic.SPRING_METRES - TrailSection.LANE_LINE) * t * t * (2f - t)
        } else cameraLift += (lift - cameraLift) * follow
        for (i in follows.indices) follows[i] += ((if (i == road.ordinal) 1f else 0f) - follows[i]) * (dtMs / (dtMs + 160f))
        boost += ((if (boosting) 1f else 0f) - boost) * (dtMs / (dtMs + 220f))
        for (r in runners) {
            val trail = wake[r.slot]
            val s = distance - r.behind
            trail.addLast(floatArrayOf(r.side + plan.offset(r.road, s), r.hop + plan.height(r.road, s) + if (r.ducking) 0.35f else 0.62f, s))
            while (trail.size > WAKE_POINTS) trail.removeFirst()
        }
        for (i in wake.indices) if (runners.none { it.slot == i }) wake[i].clear()
    }

    fun frame(
        distance: Float, timeMs: Long, speed: Float, items: List<Item>, runners: List<RunnerView>, sparks: TrailSparks, shake: Pair<Float, Float>,
        road: TrailRoad = TrailRoad.MAIN, lane: Float = 0f, aim: Pair<TrailSection, TrailRoad>? = null, finishAt: Float? = null,
        wide: Float = GameSpace.WIDTH, high: Float = GameSpace.HEIGHT, effects: TrailEffects? = null,
    ): TrailFrame {
        val firstNode = floor((distance - VIEW_BEHIND) / TrailCourse.STEP).toInt()
        val base = firstNode * TrailCourse.STEP
        val path = FloatArray(TrailCourse.NODES * TrailCourse.NODE_FLOATS)
        val hasGlass = course.copyNodes(firstNode, path)
        val at = distance - base
        val view = camera(path, at, speed, shake, wide / high, runners.firstOrNull())
        view[3] = timeMs / 1000f
        view[15] = if (next == null) 1e6f else borderAt - base
        view[16] = at
        view[17] = (runners.firstOrNull()?.side ?: 0f) + plan.offset(road, distance)
        view[18] = speed
        view[19] = boost
        cameraX = follow { plan.offset(it, distance) }
        cameraY = follow { plan.height(it, distance) } + cameraLift

        val scene = Scene()
        val byMesh = scene.byMesh
        val glows = scene.glows
        val shadows = Floats(256)
        val streaks = Floats(1024)
        fun shadow(on: TrailRoad, side: Float, s: Float, size: Float, strength: Float) {
            val there = plan.at(base + s)
            if (there?.paved(on, base + s) == false || plan.tour?.inAir(base + s) == true) return
            shadows.add(side + (there?.offset(on, base + s) ?: 0f), 0.04f + (there?.height(on, base + s) ?: 0f), s, size, 0f, 0f, 0f, strength)
        }
        val storm = if (plan.bridgeDetail > 0) plan.tour?.let {
            BridgeStorm.build(plan, it, base, distance, timeMs, path, scene)
        } else null
        scenery(base, distance, timeMs, scene)
        sights.draw(scene, base, distance, timeMs, ::zoneAt, aim)
        if (finishAt != null && finishAt - base in 1f..LAST) {
            scene.put("goal", 0f, 0f, finishAt - base, grown(finishAt - base), ground = Scene.on(TrailRoad.MAIN))
        }
        for (item in items) {
            val s = item.at - base
            if (s < 1f || s > LAST) continue
            // The chase camera trails the runner. A passed vehicle can span the
            // whole distance between them, especially just after changing lanes.
            if (item.railVehicle && s < at && item.road == road) {
                val runnerSide = runners.firstOrNull()?.side ?: 0f
                if (item.side in minOf(cameraSide, runnerSide) - LANE / 2f..maxOf(cameraSide, runnerSide) + LANE / 2f) continue
            }
            // Things rise out of the distance instead of popping up.
            // A missed mine can still hit the next racer. Fade it only in
            // the view that has passed it, before it fills the chase camera.
            val passed = s < at && (item.mesh == "ring" || item.mesh == TrailThrow.BOMB.mesh)
            val remaining = if (passed) smooth(1f - (at - s) / LANE) else 1f
            if (remaining == 0f) continue
            val size = item.size * grown(s) * remaining
            scene.put(item.mesh, item.side, item.height, s, size, item.yaw, Scene.on(item.road), item.glow, item.spin, item.wing, item.stride, item.sway, item.stretch)
            if (s < 90f && item.shadow > 0f) shadow(item.road, item.side, s, size * item.shadow, -0.45f / (1f + item.height.coerceAtLeast(0f)))
            item.halo?.let {
                val x = item.side + plan.offset(item.road, item.at)
                val y = item.height + plan.height(item.road, item.at)
                val skid = item.skid
                if (skid != null && skid.along != 0f) {
                    val end = (s + skid.along).coerceIn(1f, LAST)
                    val tx = skid.side + plan.offset(item.road, base + end)
                    val ty = plan.height(item.road, base + end)
                    val rgb = TrailLook.linear(it)
                    // A short ground reflection and a white-hot core run from
                    // the release point. Neither extends through the victim.
                    streaks.add(x, y + .09f, s, .29f * size, tx, ty + .06f, end, .07f)
                    streaks.add(rgb[0], rgb[1], rgb[2], skid.strength * remaining)
                    streaks.add(x, y + .13f, s, .085f * size, tx, ty + .1f, end, .02f)
                    streaks.add(1f, .96f, .78f, skid.strength * remaining)
                }
                if (item.bubble) scene.halo(x, y + item.middle * size, s, item.haloSize * grown(s), it, SHIELD + 0.75f)
                else scene.halo(x, y + item.haloSize * 0.6f, s, item.haloSize * grown(s) * remaining, it, 0.30f)
            }
        }

        var actions = TrailEffects.EMPTY
        val bodies = ArrayList<TrailFrame.Body>(runners.size)
        for (r in runners) {
            val s = at - r.behind
            if (s < 1f || s > LAST) continue
            val c = TrailLook.linear(r.accent)
            val x = r.side + plan.offset(r.road, base + s)
            val y = r.hop + plan.height(r.road, base + s)
            if (r.highlighted && effects != null) actions = effects.ground(plan, base, x, y, s, r, runners)
            if (r.jetScale == 0f) shadow(r.road, r.side, s, 0.85f * r.scale * (1f - 0.12f * r.hop.coerceAtMost(5f)), -0.62f * (1f - 0.22f * r.hop).coerceAtLeast(0.2f))
            val inCart = zoneAt(base + s) == TrailZone.COPPER_MINE
            if (inCart) scene.put("z7d", r.side, r.hop, s, ground = Scene.on(r.road), yaw = r.bank * .12f)
            // Blinking after a hit shows that the runner is protected.
            if (r.jetScale > 0f && !r.blink) {
                // The very same colour-matched interceptor used on the boarding runway.
                val blend = r.jetBlend
                val size = r.jetScale * (.28f + .72f * blend)
                val bank = -.54f * r.steeringBank + (r.tumble ?: 0f) * 2f * PI.toFloat()
                val altitude = (if (r.ducking) -.22f else .56f) - (1f - blend) * .65f
                val name = r.character.name.lowercase()
                val glow = if (r.boosting) .35f else .08f
                val tilt = if (r.ducking) .17f else -.05f
                // Keep the pilot outlined against white cloud and nearby opponents.
                val jet = floatArrayOf(r.side, r.hop + altitude, s, size, r.steeringBank * .12f,
                    Scene.on(r.road), glow, tilt, bank, -2f, 0f, 0f)
                bodies += TrailFrame.Body("jet_$name", r.character.ordinal, jet, -1f, c + 0f, r.highlighted)
                if (blend < 1f) {
                    val rise = 4f * blend * (1f - blend)
                    val leap = floatArrayOf(r.side, r.hop + rise + blend * .95f, s, BODY * r.scale * (1f - blend * blend),
                        r.bank * .4f, Scene.on(r.road), 0f, -.23f * rise, 0f, 0f, 0f, 0f)
                    bodies += TrailFrame.Body(name, r.character.ordinal, leap, LAND + rise, c + 0f, r.highlighted)
                }
                for (d in listOf(-1f, 1f)) {
                    val tail = x + d * .54f * size
                    val h = y + altitude + (.68f + d * .54f * sin(bank)) * size
                    val end = s - 1.84f * size
                    val flame = if (r.boosting) 0xFFB627L else 0x48EAFFL
                    scene.halo(tail, h, end, size * .7f, flame, 1.4f)
                    val rgb = TrailLook.linear(flame)
                    streaks.add(tail, h, end, .19f * size, tail, h, end - (if (r.boosting) 2.5f else 1.2f) * size,
                        .01f)
                    streaks.add(rgb[0], rgb[1], rgb[2], .9f)
                }
            } else if (!r.blink) {
                val name = r.character.name.lowercase()
                val glow = if (r.boosting) .09f else 0f
                fun place(height: Float, yaw: Float, spin: Float) =
                    floatArrayOf(r.side, r.hop + height * r.scale + (if (inCart) .34f else 0f), s, BODY * r.scale, yaw, Scene.on(r.road), 0f, spin, 0f, 0f, 0f, 0f)
                val stride = if (r.boosting) RUN_POSES + r.stride * BOOST_POSES else r.stride * RUN_POSES
                bodies += if (r.blasted && r.tumble != null) {
                    // Keep the racer's silhouette during a backward somersault. A tucked
                    // runner should still be identifiable above the blast.
                    val turn = place(.12f, r.bank * .35f, -TrailMotion.flip(r.tumble))
                    turn[8] = .84f
                    TrailFrame.Body(name, r.character.ordinal, turn, LAND + TrailMotion.arc(r.tumble),
                        c + (.58f * (1f - r.tumble)), true)
                } else if (runway && r.airborne) {
                    // The separate boarding sequence still rolls into the cockpit.
                    TrailFrame.Body("${name}_ball", r.character.ordinal, place(.66f, r.bank * .4f, r.spin), -1f, c + glow, r.highlighted)
                } else if (r.airborne && !inCart && r.tumble == null) {
                    val phase = r.flip ?: r.jumpPhase
                    val clip = if (r.flip != null) TrailLeap.FLIP else r.leap
                    val trick = place(0f, r.bank * .4f, r.flip?.let(TrailMotion::flip) ?: 0f)
                    if (r.flip != null) trick[8] = .94f - .17f * TrailMotion.arc(phase)
                    // Blend out of the actual stride without delaying vertical motion.
                    TrailFrame.Body(name, r.character.ordinal, trick, clip.pose(phase), c + glow, r.highlighted,
                        stride, 1f - TrailSection.smooth(phase * 6f))
                } else {
                    val pose = when {
                        r.tumble != null || r.ducking -> SLIDE
                        r.kicking -> KICK
                        inCart -> LAND
                        r.landing -> TrailLeap.landing(r.landingPhase)
                        else -> stride
                    }
                    val yaw = r.bank * .55f + (r.tumble?.let { TUMBLE_TURNS * it * (2f - it) } ?: 0f)
                    val body = place(0f, yaw, -r.recoil * .76f)
                    body[11] = -.28f * abs(r.recoil)
                    val recover = r.landing && !inCart && !r.ducking && r.tumble == null && !r.kicking
                    TrailFrame.Body(name, r.character.ordinal, body, pose, c + glow, r.highlighted,
                        stride, if (recover) TrailSection.smooth(r.landingPhase) else 0f)
                }
            }
            // Stars go round the head of somebody who was hit.
            if (r.blasted) {
                val strength = 1f - checkNotNull(r.tumble)
                scene.halo(x, y + .8f, s, 1.65f, 0xFF761C, .68f * strength)
                wakeOf(r.slot, base, at, .63f * strength, TrailLook.linear(0xFF970B), streaks)
            }
            if (!r.blasted && r.tumble != null) for (i in 0 until 4) {
                val a = timeMs / 110f + i * PI.toFloat() / 2f
                scene.halo(x + 0.75f * cos(a), y + 1.55f + 0.12f * sin(a * 2f), s + 0.75f * sin(a), 0.34f, 0xFFE45A, 1.3f)
            }
            r.shield?.let { scene.halo(x, 0.95f + y, s, 1.45f + 0.05f * sin(timeMs / 90f), it, SHIELD + 0.9f) }
            if (r.boosting && !r.highlighted) {
                scene.halo(x, y + .25f, s, .7f, 0xFFAC38, .65f)
            }
            if (!r.blasted && (!r.highlighted || runway)) wakeOf(r.slot, base, at, if (r.boosting) .38f else .08f, c, streaks)
        }
        sparks.draw(plan, base, glows)
        wind(at, timeMs, streaks)

        val meshes = byMesh.keys.toList()
        val things = Floats(byMesh.values.sumOf { it.size })
        val counts = IntArray(meshes.size) { i -> byMesh.getValue(meshes[i]).also { things.append(it.toArray()) }.size / THING_FLOATS }
        val shadowCount = shadows.size / 8
        val after = next ?: here
        val currentLook = TrailLook.of(here.zone, plan.act, plan.tour != null)
        val nextLook = TrailLook.of(after.zone, plan.act, plan.tour != null)
        val sky = currentLook.sky(here.light)
        val nextSky = nextLook.sky(after.light)
        val mix = if (next == null) 0f else smooth((distance - borderAt + 75f) / 90f)
        val light = FloatArray(sky.size) { sky[it] * (1f - mix) + nextSky[it] * mix }
        storm?.light(light)
        return TrailFrame(
            view, light, currentLook.land + nextLook.land,
            path, base.mod(96f), meshes, counts, things.toArray(), bodies, shadows.toArray() + glows.toArray(), shadowCount, streaks.toArray(), road, lane, wide, high, actions, hasGlass, storm, plan.extraWidth, plan.bridgeLines,
        )
    }

    private inline fun follow(value: (TrailRoad) -> Float): Float {
        var sum = 0f
        for (road in TrailRoad.entries) if (follows[road.ordinal] > 0.001f) sum += follows[road.ordinal] * value(road)
        return sum
    }

    private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** Behind and above the runner, following the road through bends and loops. */
    private fun camera(path: FloatArray, at: Float, speed: Float, shake: Pair<Float, Float>, aspect: Float, player: RunnerView?): FloatArray {
        fun spot(s: Float, side: Float, height: Float, part: Int = -1, onRoad: TrailRoad? = null): FloatArray {
            val n = (s / TrailCourse.STEP).coerceIn(0f, TrailCourse.NODES - 1.001f)
            val a = n.toInt() * TrailCourse.NODE_FLOATS
            val b = a + TrailCourse.NODE_FLOATS
            val t = n - n.toInt()
            return FloatArray(3) { k ->
                fun v(o: Int) = path[a + o + k] * (1f - t) + path[b + o + k] * t
                fun beside(road: TrailRoad, what: Int) = v(TrailCourse.RIBBONS + road.ordinal * 4 + what - k)
                fun offset(part: Int) = if (onRoad != null) beside(onRoad, part) else follow { beside(it, part) }
                if (part >= 0) v(part) else v(0) + v(4) * (side + offset(0)) + v(8) * (height + offset(1))
            }
        }
        // Speed pulls the camera back and opens the lens.
        val eye = spot(at - 5.4f - boost * 0.9f, cameraSide + shake.first * 0.004f, 3.15f - boost * 0.3f + cameraLift + shake.second * 0.004f)
        val lean = spot(at - 1f, 0f, 0f, 8)
        // The road climbs over the runner in a loop. Looking closer keeps the runner in the picture.
        val curl = listOf(at - 7f, at + 7f).maxOf { s ->
            val other = spot(s, 0f, 0f, 8)
            ((1f - lean[0] * other[0] - lean[1] * other[1] - lean[2] * other[2]) * 9f).coerceIn(0f, 1f)
        }
        val target = spot(at + 9f - 7f * curl, cameraSide * 0.75f, 0.95f + cameraLift * 0.8f)
        val ahead = unit(FloatArray(3) { target[it] - eye[it] })
        var right = unit(cross(lean, ahead))
        var up = cross(ahead, right)
        val c = cos(cameraRoll)
        val s = sin(cameraRoll)
        val rolled = FloatArray(3) { right[it] * c + up[it] * s }
        up = FloatArray(3) { up[it] * c - right[it] * s }
        right = rolled
        // A narrow view opens the lens, or the outer lanes would be missing.
        // Preserve the vertical scale in a solo view. Split views need a little
        // more room for the outside shoulder while the camera follows a step.
        val lens = if (plan.extraWidth == 0f) 1f else maxOf(1f, WIDE_ENOUGH / aspect).coerceAtMost(1.25f)
        val tall = lens * tan((56f + 5f * speed + 12f * boost) * PI.toFloat() / 360f) * sqrt((WIDE_ENOUGH / aspect).coerceIn(1f, 1.6f))
        if (plan.extraWidth > 0f && player != null) {
            // Let the chase camera ease through a switch, but never lag so far
            // behind that the outside runner or its shoulders leave the screen.
            // Fit both endpoints of the standing and jumping silhouette. The
            // limits are road-relative, so the camera doesn't bob with each hop.
            // During a spring, fitting the road itself would pin the camera below the flip.
            val base = if (player.spring) cameraLift else 0f
            val floor = spot(at, player.side, base, onRoad = player.road)
            val top = spot(at, player.side, base + TrailSection.RAMP_HEIGHT, onRoad = player.road)
            fun along(p: FloatArray, axis: FloatArray): Float = (p[0]-eye[0])*axis[0] +
                (p[1]-eye[1])*axis[1] + (p[2]-eye[2])*axis[2]
            val depth = along(floor, ahead)
            val limit = maxOf(0f, minOf(depth, along(top, ahead)) * tall * aspect - TrailSection.LANE_LINE)
            val left = along(floor, right)
            val rightEdge = along(top, right)
            val lateral = if (abs(left) > abs(rightEdge)) left else rightEdge
            val shift = lateral - lateral.coerceIn(-limit, limit)
            val drop = minOf(0f, along(floor, up) + depth * tall - TrailSection.LANE_LINE / 2f)
            for (i in 0..2) eye[i] += right[i] * shift + up[i] * drop
        }
        return floatArrayOf(
            eye[0], eye[1], eye[2], 0f, right[0], right[1], right[2], tall * aspect,
            up[0], up[1], up[2], tall, ahead[0], ahead[1], ahead[2], 0f, 0f, 0f, 0f, 0f,
        )
    }

    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun unit(a: FloatArray): FloatArray {
        val n = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-6f)
        return FloatArray(3) { a[it] / n }
    }

    /** The same place always gets the same number, so scenery stays put while the road scrolls. */
    private fun chance(slot: Int, salt: Int): Float {
        var h = slot * 374_761_393 + salt * 668_265_263 + seed
        h = (h xor (h ushr 13)) * 1_274_126_177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65_536f
    }

    fun zoneAt(s: Float) = plan.tour?.zoneAt(s) ?: (if (s < borderAt) here else next ?: here).zone

    private fun scenery(base: Float, distance: Float, timeMs: Long, scene: Scene) = with(scene) {
        val tour = plan.tour
        if (next != null && (tour == null || abs(borderAt - tour.checkpoint) < TrailCourse.STEP)) {
            put("arch", 0f, 0f, borderAt - base)
        }
        fun slots(every: Float, block: (Int, Float, Float) -> Unit) {
            for (slot in floor(base / every).toInt() + 1..floor((base + LAST) / every).toInt()) {
                val at = slot * every
                // The land runs under a loop in a hurry, and a gorge has no ground, so leave them open.
                val special = plan.near(at, 3f, 3f)
                if (special != null && !special.splits) continue
                block(slot, at, ((LAST - (at - base)) / 16f).coerceIn(0f, 1f))
            }
        }
        // Cloud banks under the flight line, temple islands and pairs of small runway lights.
        // They sit outside the playable lanes and never turn into a wall of markers.
        if (tour != null) {
            // View through the bridge floor. Objects stay below the collision plane
            // and travel with the world, so a side step reveals real parallax.
            slots(24f) { slot, at, grown ->
                if (plan.glassAt(at) <= 0f) return@slots
                val side = if (slot % 2 == 0) 1f else -1f
                val x = side * (1f + chance(slot, 83) * 3f)
                val z = at - base
                when (tour.zoneAt(at)) {
                    TrailZone.SKY_SANCTUARY -> put("z2d", x, -4.2f, z, grown * .82f, slot * .67f)
                    TrailZone.STARLIGHT_CIRCUIT -> put("z8c", x, -8f, z, grown * .38f, .35f * slot)
                    TrailZone.EMERALD_COAST, TrailZone.TIDAL_ISLES ->
                        put("tide_skiff", x, -5.2f, z, grown * .42f, side * 1.18f, spin = .055f * sin(timeMs * .001f + slot))
                    else -> Unit
                }
            }
            slots(18f) { slot, at, grown ->
                if (!tour.inAir(at)) return@slots
                val dir = if (slot % 2 == 0) 1f else -1f
                val z = at - base
                val span = 13f + 32f * chance(slot, 30)
                val y = tour.lift(at)
                put("z2d", dir * span, y - 10f + 13f * chance(slot, 31), z,
                    grown * (1f + chance(slot, 32)), slot.toFloat())
                if (slot.mod(4) == 1) {
                    put("z2e", dir * -span, y - 5f, z, grown * 1.3f, slot * .72f)
                    put("z2c", dir * -span, y + 3f, z, grown * .65f, slot * .72f)
                }
                for (edge in listOf(-1f, 1f)) halo(edge * (4.3f + plan.extraWidth), y, z, .38f * grown, 0xA8F7FF, .85f)
            }
        }
        if (here.zone == TrailZone.TIDAL_ISLES || next?.zone == TrailZone.TIDAL_ISLES) {
            val t = timeMs / 1000f
            slots(12f) { slot, at, grown ->
                if (zoneAt(at) != TrailZone.TIDAL_ISLES) return@slots
                val s = at - base
                val spread = plan.extraWidth + (plan.at(at)?.spread(at) ?: 0f)
                val side = if (slot % 2 == 0) -1f else 1f
                if (plan.glassAt(at) > 0f) {
                    put("shore_stack", side * (spread + 18f), -2f, s, grown, side * .42f, Scene.SEA)
                    return@slots
                }
                val wide = spread + 6f
                val r = chance(slot, 91)
                when (plan.act) {
                    1 -> {
                        put("shore_tree", side * (wide+2f), -.95f, s, grown * (.89f + r*.43f), -side*.48f)
                        put("shore_stack", -side*(wide+14f), -2f, s, grown*(.65f+r*.8f), side*.42f, Scene.SEA)
                        put("shore_bloom", -side*(wide+.55f), -.91f, s+2f, grown, side*.62f)
                    }
                    2 -> {
                        put("tide_piles", 0f, 0f, s, grown)
                        if (slot.mod(3) == 0 && plan.near(at, 10f, 10f) == null) put("tide_flags", 0f, 0f, s, grown)
                        put("tide_skiff", side*(wide+5f+r*8f), .3f*sin(t*1.67f+slot), s, grown,
                            side*.72f, Scene.SEA, spin = .045f*sin(t*1.2f+slot))
                    }
                    else -> {
                        put("tide_wall", side*(wide+1f), -1f, s, grown)
                        put("tide_piles", 0f, 0f, s, grown)
                        if (slot.mod(3) == 0) {
                            val x = -side*(wide + 4f)
                            put("tide_beacon", x, -1f, s, grown)
                            val angle = t*1.14f + slot
                            put("tide_lens", x, 8.9f, s, grown, angle)
                            halo(x, 8.9f, s, 4.3f*grown, 0xFFD171, .48f+.32f*cos(angle))
                        }
                    }
                }
                if (slot.mod(4) == 0) {
                    put("tide_islet", side * (wide+32f+r*21f), -1.1f, s, grown*(.78f+r*.42f), side*r, Scene.SEA)
                }
            }
        }
        // Rails stay clear at switches, even when a sky track runs alongside.
        slots(12f) { slot, at, grown ->
            if (tour?.inAir(at) == true || (plan.bridgeDetail > 0 && tour?.zoneAt(at) == TrailZone.EMERALD_COAST)) return@slots
            val z = zoneAt(at).sceneryNumber
            if (z != 5 && z != 7) return@slots
            val s = at - base
            val spread = plan.extraWidth + (plan.at(at)?.spread(at) ?: 0f)
            for (dir in listOf(-1f, 1f)) {
                if (z == 5) {
                    val block = slot * 2 + dir.toInt()
                    val building = when ((slot + dir.toInt()).mod(3)) {
                        0 -> "z5a"
                        1 -> "z5b"
                        else -> "z5d"
                    }
                    val plaza = chance(block, 32) < .28f
                    val setback = if (plaza) 6f else 0f
                    put(building, dir * (11.3f + spread + setback), -.15f, s, grown)
                    if (plaza) {
                        put("snow_pine", dir * (8.4f + spread), -.3f, s, grown * 1.35f)
                        put("snow_pine", dir * (9.5f + spread), -.3f, s + 3f, grown * .84f)
                    }
                } else {
                    put(if (slot % 2 == 0) "z7a" else "z7b", dir * (8.8f + spread), -.75f, s, grown)
                    if (slot % 3 == 0) put("z7e", dir * (5.6f + spread), -.4f, s + 4f, grown)
                }
            }
            if (plan.near(at, 8f, 8f) == null && (z == 7 || slot % 2 == 0)) {
                put("z${z}c", 0f, 0f, s, grown)
                // Never run a cable across a fork or leave a loose end over a gap.
                val span = if (z == 7) 12f else 24f
                val wired = s + span < LAST && zoneAt(at + span).sceneryNumber == z && plan.near(at, span + 8f, 8f) == null
                if (wired) put(if (z == 7) "lift_span" else "metro_wire", 0f, 0f, s)
                for (side in listOf(-1f, 1f)) {
                    if (z == 7) halo(side * 4.19f * plan.widthScale, 4.4f, s, 2.45f * grown, 0xFF9B32, .62f)
                    else halo(side * 4.06f * plan.widthScale, 5.48f, s - .3f, .84f * grown, 0x32FFCA, .52f)
                    if (z == 7 && wired) {
                        // Opposite directions on the two sides of one continuous haul rope.
                        val travel = timeMs * .004f * side
                        val local = (travel + side * span - at).mod(4f * span)
                        if (local < span) put("ore_bucket", side * 3.2f * plan.widthScale, 6.42f, s + local)
                    }
                }
            }
        }
        // Tall landmarks far out, a row of props along the road, and small plants at its edge.
        slots(17f) { slot, at, grown ->
            if (tour?.inAir(at) == true || (plan.bridgeDetail > 0 && tour?.zoneAt(at) == TrailZone.EMERALD_COAST)) return@slots
            val z = zoneAt(at).sceneryNumber
            val side = if (slot % 2 == 0) -1f else 1f
            val r = chance(slot, 1)
            val spread = plan.extraWidth + (plan.at(at)?.spread(at) ?: 0f)
            val far = 34f + spread * 1.4f + chance(slot, 2) * 52f
            val size = (0.9f + chance(slot, 3) * 0.7f) * grown
            val yaw = chance(slot, 4) * 6.28f
            val face = side * 1.1f
            when (z) {
                1 -> if (r < 0.62f) put("z1e", side * far, -2f, at - base, size * 1.1f, yaw, 2f, 0f, 0f) else put("z1d", side * (13f + spread + far * 0.12f), -0.9f, at - base, 1.25f * grown, face, 1f, 0f, 0f)
                2 -> when {
                    r < 0.45f -> put("z2c", side * (far * 0.75f + 4f), 2f + 14f * chance(slot, 5), at - base, size * 1.2f, yaw, 2f, 0f, 0f)
                    else -> put("z2e", side * far * 0.8f, -4f + 16f * chance(slot, 5), at - base, size, yaw, 2f, 0f, 0f)
                }
                3 -> if (r < 0.72f) put("z3a", side * far * 0.7f, 0f, at - base, size * 1.9f, yaw, 2f, 0f, 0f) else put("z3c", side * (13.5f + spread), -0.9f, at - base, 1.5f * grown, face, 1f, 0f, 0f)
                4 -> put(if (r < 0.55f) "z4c" else "z4b", side * far, -2f, at - base, size * if (r < 0.55f) 1.3f else 2.6f, yaw, 2f, 0f, 0f)
                5 -> if (slot.mod(3) == 0) put("z5e", side * (5.56f + spread), 0f, at - base, grown)
                    else put("snow_pine", side * (6.18f + spread), -.15f, at - base, size * .78f)
                6 -> if (r < 0.6f) put("z6b", side * far * 0.75f, 0.2f, at - base, size * 1.25f, face, 2f, 0f, 0f) else put("z6c", side * far * 0.8f, 0f, at - base, size * 1.6f, yaw, 2f, 0f, 0f)
                7, 9 -> Unit
                else -> put(if (r < 0.4f) "z8a" else if (r < 0.7f) "z8e" else "z8c", side * far * 0.9f, -5f, at - base, size * 1.35f, yaw, 2f, 0f, 0f)
            }
        }
        slots(8.5f) { slot, at, grown ->
            if (tour?.inAir(at) == true || (plan.bridgeDetail > 0 && tour?.zoneAt(at) == TrailZone.EMERALD_COAST)) return@slots
            val z = zoneAt(at).sceneryNumber
            if (plan.glassAt(at) > 0f) {
                if (z == 1 && slot.mod(3) == 0) {
                    val beach = (if (slot % 2 == 0) -1 else 1) * (20f + (plan.at(at)?.spread(at) ?: 0f))
                    put("tide_islet", beach, -1.1f, at - base, grown, slot.toFloat(), Scene.SEA)
                }
                return@slots
            }
            // Where the road splits, everything beside it moves out of the way.
            val spread = plan.extraWidth + (plan.at(at)?.spread(at) ?: 0f)
            for (side in listOf(-1f, 1f)) {
                val key = slot * 2 + if (side > 0) 1 else 0
                val r = chance(key, 11)
                val x = side * (6.2f + spread + chance(key, 12) * 3.6f)
                val size = (0.82f + chance(key, 13) * 0.42f) * grown
                val yaw = chance(key, 14) * 6.28f
                val s = at - base + chance(key, 15) * 5f
                when (z) {
                    1 -> if (r < 0.7f) put(if (r < 0.4f) "z1a" else "z1b", x, -0.8f, s, size * 1.1f, yaw, 1f, 0f, 0f) else put("z1c", x, -0.7f, s, size, side * 0.5f, 1f, 0f, 0f)
                    2 -> if (r < 0.62f) put(if (r < 0.42f) "z2a" else "z2b", side * (6.6f + spread), -0.8f, s, 0.95f * grown, 0f, 1f, 0f, 0f) else put("z2d", x * 1.9f, -3f + 7f * chance(key, 16), s, size * 0.8f, 0f, 1f, 0f, 0f)
                    3 -> if (r < 0.3f) put("z3d", x * 1.25f, -0.8f, s, size, yaw, 1f, 0f, 0f) else {
                        put(if (r < 0.65f) "z3b" else "z3e", x, -0.8f, s, size * 1.1f, yaw, 1f, 0f, 0f)
                        halo(x, 1.6f, s, 2.2f * grown, if (r < 0.65f) 0x8A3BFF else 0x22C8D8, 0.20f)
                    }
                    4 -> put(if (r < 0.62f) if (r < 0.35f) "z4a" else "z4d" else "z4e", x, -0.8f, s, size, yaw, 1f, 0f, 0f)
                    5 -> Unit
                    6 -> if (r < 0.72f) {
                        // The lamps lean over the road.
                        put(if (side > 0) "z6a" else "z6d", side * (5.9f + spread), -0.75f, s, grown, if (side > 0) PI.toFloat() else 0f, 1f, 0f, 0f)
                        halo(side * (4.45f + spread), 3.4f, s, 1.9f * grown, 0xFF7A2E, 0.36f)
                    } else put("z6e", x * 1.2f, -0.8f, s, size, yaw, 1f, 0f, 0f)
                    7 -> Unit
                    9 -> if (plan.act == 1) put("shore_grass", side*(5.48f+spread), -.87f, s, size, -side*.81f)
                    else -> if (r < 0.2f && side > 0) {
                        if (runway) continue
                        // Small beacons in the skyline, well clear of every running lane.
                        put(if (r < 0.1f) "z8b" else "z8d", 18f + spread, 8f, s, .34f * grown, yaw)
                    } else if (r > 0.6f) {
                        put("z8f", side * (5.6f + spread), -0.9f, s, 1.4f * grown, yaw, 1f, 0f, 0f)
                        halo(side * (5.6f + spread), 0.6f, s, 1.5f * grown, 0x7F8DFF, 0.35f)
                    }
                }
            }
        }
        if (LAST > distance - base) slots(2.6f) { slot, at, grown ->
            if (at - base > 85f || plan.glassAt(at) > 0f) return@slots
            if (tour?.inAir(at) == true || (plan.bridgeDetail > 0 && tour?.zoneAt(at) == TrailZone.EMERALD_COAST)) return@slots
            val z = zoneAt(at).sceneryNumber
            if (z == 8 || z == 9) return@slots
            val spread = plan.extraWidth + (plan.at(at)?.spread(at) ?: 0f)
            for (side in listOf(-1f, 1f)) {
                val key = slot * 2 + if (side > 0) 1 else 0
                if (chance(key, 21) < 0.45f) continue
                put("z${z}f", side * (4.7f + spread + chance(key, 22) * 2.6f), -0.8f, at - base, (0.7f + chance(key, 23) * 0.7f) * grown, chance(key, 24) * 6.28f, 1f, 0f, 0f)
            }
        }
    }

    private fun wakeOf(runner: Int, base: Float, at: Float, strength: Float, color: FloatArray, out: Floats) {
        val points = wake[runner]
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (b[2] - a[2] > 8f || a[2] - base < 0.5f) continue
            // Thins out before it reaches the camera.
            val clear = ((a[2] - base - at + 5f) / 3.5f).coerceIn(0f, 1f)
            if (clear == 0f) continue
            val age = i / points.size.toFloat()
            out.add(a[0], a[1], a[2] - base, 0.42f * age, b[0], b[1], b[2] - base, 0.42f * (age + 1f / points.size))
            out.add(color[0], color[1], color[2], strength * age * age * clear * 0.75f)
        }
    }

    /** Thin lines of air rushing by, stronger the faster it goes. */
    private fun wind(at: Float, timeMs: Long, out: Floats) {
        val strength = 0.05f + 0.5f * boost
        for (i in 0 until 26) {
            val a = chance(i, 31) * 6.28f
            val r = 4.2f + chance(i, 32) * 5f
            val s = at + 46f - ((timeMs * (0.055f + 0.03f * chance(i, 33)) + chance(i, 34) * 60f) % 60f)
            if (s < 1f) continue
            val x = cameraX + cos(a) * r
            val y = cameraY + 2.4f + sin(a) * r * 0.75f
            out.add(x, y, s, 0.012f, x, y, s + 3.5f + 5f * boost, 0.03f)
            out.add(0.75f, 0.9f, 1f, strength)
        }
    }

    companion object {
        const val VIEW_BEHIND = 12f
        const val LAST = (TrailCourse.NODES - 2) * TrailCourse.STEP
        const val VIEW_AHEAD = LAST - VIEW_BEHIND - 6f
        const val THING_FLOATS = 12
        const val LANE = 2.3f
        const val CAMERA_FOLLOW = 0.62f
        /** Width to height of a view that shows all lanes beside the runner. */
        private const val WIDE_ENOUGH = 1.25f
        /** Added to the strength of a glow that is drawn as a shield. */
        const val SHIELD = 4f
        const val WAKE_POINTS = 22
        const val RUN_POSES = 24
        const val BOOST_POSES = 16
        const val SLIDE = 40f
        const val LAND = 41f
        const val KICK = 42f
        private const val TUMBLE_TURNS = 4f * PI.toFloat()
        const val BODY = 0.98f

        /** 0..1 for something [s] metres from the first node, so it rises out of the distance. */
        fun grown(s: Float) = ((LAST - s) / 14f).coerceIn(0f, 1f)
    }
}
