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

/** One finished picture of the Trail Dash world. The renderers only read it, so any display can draw it at its own pace. */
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
    /** Eight floats each: side, height, distance, size, yaw, kind of ground, glow, forward spin. */
    val things: FloatArray,
    val runners: List<Body>,
    /** Eight floats each: side, height, distance, size, colour, strength. Shadows come first. */
    val glows: FloatArray,
    val shadows: Int,
    /** Twelve floats each: two ends with half widths, colour and strength. */
    val streaks: FloatArray,
) {
    class Body(val mesh: String, val character: Int, val place: FloatArray, val pose: Float, val tint: FloatArray)

    /** Where a spot on the road is on the screen in game space, with pixels per metre in z. Null behind the camera. */
    fun project(side: Float, height: Float, ahead: Float): FloatArray? {
        val n = (ahead / TrailCourse.STEP).coerceIn(0f, TrailCourse.NODES - 1.001f)
        val a = n.toInt() * TrailCourse.NODE_FLOATS
        val b = a + TrailCourse.NODE_FLOATS
        val t = n - n.toInt()
        val p = FloatArray(3) { k ->
            fun at(part: Int) = path[a + part + k] * (1 - t) + path[b + part + k] * t
            at(0) + at(4) * side + at(8) * height - view[k]
        }
        fun dot(o: Int) = p[0] * view[o] + p[1] * view[o + 1] + p[2] * view[o + 2]
        val z = dot(12)
        if (z < 0.3f) return null
        return floatArrayOf(
            GameSpace.WIDTH / 2f * (1f + dot(4) / (view[7] * z)),
            GameSpace.HEIGHT / 2f * (1f - dot(8) / (view[11] * z)),
            GameSpace.HEIGHT / 2f / (view[11] * z),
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

    val sky: FloatArray = run {
        val flat = cos(sunHeight)
        floatArrayOf(
            high[0], high[1], high[2], stars, low[0], low[1], low[2], clouds,
            light[0] * sunPower, light[1] * sunPower, light[2] * sunPower, sunSize,
            sin(sunAngle) * flat, sin(sunHeight), cos(sunAngle) * flat, ridgeHeight,
            shade[0], shade[1], shade[2], aurora, far[0], far[1], far[2], ridgeJag,
        )
    }

    companion object {
        const val LAND_FLOATS = 32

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
            TrailZone.SUNSET_CANYON to TrailLook(
                0x5A2C78, 0xFFA45C, 0xFFC27A, 0xB88AA8, 0x8A3340, 0.28f, 0.17f, 0.0060f, 0.15f, 0.42f, 0f, 0.17f, 0.35f, 1.15f,
                land(0xE8A05E, 0xA04A34, SLABS, 0f, 0xFFE0A0, 0x9C2F36, 0f, 0xE0925A, 0xB4482E, 0xD98A56, 0xFFD27A, 30f, 26f, -1f, SOLID),
            ),
            TrailZone.LANTERN_HARBOR to TrailLook(
                0x0A1440, 0x7A4A78, 0xFFC9A0, 0x5A6AA8, 0x241F4C, -0.4f, 0.36f, 0.0050f, 0.9f, 0.34f, 0f, 0.12f, 0.6f, 0.62f,
                land(0xA8693F, 0x5F3626, PANELS, 0.0f, 0xC93A2C, 0xFFC75A, 0.6f, 0x33725C, 0x54506C, 0x123A66, 0xFFB55A, 16f, 17f, 0f, WATER),
            ),
            TrailZone.CRYSTAL_CAVERNS to TrailLook(
                0x120A2C, 0x52268A, 0xD9B2FF, 0x7A56C8, 0x2B1252, 0.9f, 0.8f, 0.0f, 0.75f, 0f, 0f, 0.34f, 1f, 0.75f,
                land(0x7B5BB8, 0x3C2A70, PANELS, 0.6f, 0x2FE0FF, 0xC060FF, 0.7f, 0x5B3F92, 0x3F2B6C, 0x0A7C98, 0x5CF0FF, 42f, 22f, 0f, WATER),
            ),
            TrailZone.STARLIGHT_CIRCUIT to TrailLook(
                0x05061C, 0x3A1C66, 0xFFB0E8, 0x5A5AC0, 0x1C1450, 0.3f, 0.34f, 0.0085f, 1f, 0f, 0.45f, 0.10f, 0.2f, 0.7f,
                land(0x2C3478, 0x141A44, PANELS, 0.9f, 0xFF5FC0, 0x59E6FF, 0.9f, 0x20265C, 0x161A44, 0x080A22, 0xFF6AD0, 7f, 9f, 1.5f, GRID),
            ),
        )

        fun of(zone: TrailZone) = looks.getValue(zone)
    }
}

/** Sparks, dust and flung coins that live on the road. */
internal class TrailSparks(private val random: Random) {
    private class Spark(
        var x: Float, var y: Float, var s: Float, val vx: Float, var vy: Float, val vs: Float,
        val size: Float, val color: FloatArray, val lifeMs: Float, val gravity: Float,
    ) {
        var ageMs = 0f
    }

    private val sparks = ArrayDeque<Spark>()

    fun burst(count: Int, x: Float, y: Float, s: Float, color: Long, speed: Float, size: Float, lifeMs: Float, along: Float = 0f, gravity: Float = 9f) {
        val rgb = TrailLook.linear(color)
        repeat(count) {
            val a = random.nextFloat() * 2f * PI.toFloat()
            val v = speed * (0.35f + 0.65f * random.nextFloat())
            sparks.addLast(Spark(x, y, s, cos(a) * v, abs(sin(a)) * v * 1.1f, along + (random.nextFloat() - 0.5f) * v, size * (0.6f + 0.7f * random.nextFloat()), rgb, lifeMs * (0.6f + 0.4f * random.nextFloat()), gravity))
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
            p.vy -= p.gravity * sec
            p.x += p.vx * sec
            p.y += p.vy * sec
            p.s += p.vs * sec
            if (p.y < 0.05f) {
                p.y = 0.05f
                p.vy = abs(p.vy) * 0.45f
            }
        }
    }

    fun draw(base: Float, out: Floats) = sparks.forEach {
        val left = 1f - it.ageMs / it.lifeMs
        out.add(it.x, it.y, it.s - base, it.size * (0.4f + 0.6f * left), it.color[0], it.color[1], it.color[2], left * 1.4f)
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

    fun add(vararg v: Float) {
        if (size + v.size > values.size) values = values.copyOf(max(values.size * 2, size + v.size))
        v.copyInto(values, size)
        size += v.size
    }

    fun toArray() = values.copyOf(size)
}

/** Collects what one picture is made of. */
private class Scene {
    val byMesh = LinkedHashMap<String, Floats>()
    val glows = Floats(1024)

    fun put(mesh: String, side: Float, height: Float, s: Float, size: Float, yaw: Float, ground: Float, glow: Float, spin: Float) =
        byMesh.getOrPut(mesh) { Floats(128) }.add(side, height, s, size, yaw, ground, glow, spin)

    fun halo(side: Float, height: Float, s: Float, size: Float, color: Long, strength: Float) {
        val c = TrailLook.linear(color)
        glows.add(side, height, s, size, c[0], c[1], c[2], strength)
    }
}

/** Turns the state of a run into [TrailFrame]s: the camera, the scenery of each level and everything on the road. */
internal class TrailWorld(private val course: TrailCourse, private val seed: Int) {
    class RunnerView(
        val character: TrailCharacter, val side: Float, val behind: Float, val hop: Float, val airborne: Boolean, val ducking: Boolean, val landing: Boolean,
        val boosting: Boolean, val stride: Float, val bank: Float, val shield: Long?, val blink: Boolean, val accent: Long, val spin: Float,
    )

    /** A thing with a place on the road, [at] metres from the start of the course. */
    class Item(val mesh: String, val side: Float, val height: Float, val at: Float, val size: Float = 1f, val yaw: Float = 0f, val spin: Float = 0f, val glow: Float = 0f, val halo: Long? = null, val haloSize: Float = 0f)

    private var cameraSide = 0f
    private var cameraRoll = 0f
    private var boost = 0f
    private val wake = Array(2) { ArrayDeque<FloatArray>() }

    /** The level the scenery shows up to [borderAt] metres, and the one that follows. */
    private var here = TrailZone.EMERALD_COAST
    private var next: TrailZone? = null
    private var borderAt = Float.MAX_VALUE

    fun start(zone: TrailZone, distance: Float) {
        course.restart(distance)
        here = zone
        next = null
        borderAt = Float.MAX_VALUE
        wake.forEach { it.clear() }
    }

    /**
     * Follows the runners. [zone] is the current level and [msToNext] the time until the next one, if any,
     * so its arch and its scenery stand exactly where the level will begin.
     */
    fun advance(dtMs: Long, distance: Float, metresPerMs: Float, zone: TrailZone, msToNext: Long?, runners: List<RunnerView>, boosting: Boolean) {
        val border = next
        if (border != null && distance > borderAt + 30f) {
            here = border
            next = null
            borderAt = Float.MAX_VALUE
        }
        if (next == null) {
            val after = TrailZone.entries.getOrNull(zone.ordinal + 1)
            if (zone != here) {
                next = zone
                borderAt = distance + VIEW_AHEAD
            } else if (after != null && msToNext != null && msToNext * metresPerMs < VIEW_AHEAD) {
                next = after
                borderAt = distance + msToNext * metresPerMs
            }
        }
        val follow = dtMs / (dtMs + 90f)
        val middle = if (runners.isEmpty()) 0f else runners.map { it.side }.average().toFloat()
        cameraSide += (middle * CAMERA_FOLLOW - cameraSide) * follow
        cameraRoll += ((runners.singleOrNull()?.bank ?: 0f) * 0.035f - cameraRoll) * follow
        boost += ((if (boosting) 1f else 0f) - boost) * (dtMs / (dtMs + 220f))
        runners.forEachIndexed { i, r ->
            val trail = wake[i]
            trail.addLast(floatArrayOf(r.side, r.hop + if (r.ducking) 0.35f else 0.62f, distance - r.behind))
            while (trail.size > WAKE_POINTS) trail.removeFirst()
        }
        for (i in runners.size until wake.size) wake[i].clear()
    }

    fun frame(distance: Float, timeMs: Long, speed: Float, items: List<Item>, runners: List<RunnerView>, sparks: TrailSparks, shake: Pair<Float, Float>): TrailFrame {
        val firstNode = floor((distance - VIEW_BEHIND) / TrailCourse.STEP).toInt()
        val base = firstNode * TrailCourse.STEP
        val path = FloatArray(TrailCourse.NODES * TrailCourse.NODE_FLOATS)
        course.copyNodes(firstNode, path)
        val at = distance - base
        val view = camera(path, at, speed, shake)
        view[3] = timeMs / 1000f
        view[15] = if (next == null) 1e6f else borderAt - base
        view[16] = at
        view[17] = runners.firstOrNull()?.side ?: 0f
        view[18] = speed
        view[19] = boost

        val scene = Scene()
        val byMesh = scene.byMesh
        val glows = scene.glows
        val shadows = Floats(256)
        val streaks = Floats(1024)
        scenery(base, distance, scene)
        for (item in items) {
            val s = item.at - base
            if (s < 1f || s > LAST) continue
            // Things rise out of the distance instead of popping up.
            val grown = ((LAST - s) / 14f).coerceIn(0f, 1f)
            scene.put(item.mesh, item.side, item.height, s, item.size * grown, item.yaw, 0f, item.glow, item.spin)
            if (s < 90f) shadows.add(item.side, 0.035f, s, item.size * if (item.mesh == "ring") 0.45f else 1.15f, 0f, 0f, 0f, -0.45f / (1f + item.height))
            item.halo?.let { scene.halo(item.side, item.height + item.haloSize * 0.6f, s, item.haloSize * grown, it, 0.30f) }
        }

        val bodies = ArrayList<TrailFrame.Body>(2)
        runners.forEachIndexed { i, r ->
            val s = at - r.behind
            val c = TrailLook.linear(r.accent)
            shadows.add(r.side, 0.04f, s, 0.85f * (1f - 0.16f * r.hop), 0f, 0f, 0f, -0.62f * (1f - 0.22f * r.hop).coerceAtLeast(0.2f))
            // Blinking after a hit shows that the runner is protected.
            if (!r.blink) {
                val name = r.character.name.lowercase()
                val glow = if (r.boosting) 0.24f + 0.08f * sin(timeMs / 45f) else 0f
                val size = 0.98f
                bodies += if (r.airborne) {
                    TrailFrame.Body("${name}_ball", r.character.ordinal, floatArrayOf(r.side, r.hop + 0.66f, s, size, r.bank * 0.4f, 0f, 0f, r.spin), -1f, c + glow)
                } else {
                    val pose = when {
                        r.ducking -> SLIDE
                        r.landing -> LAND
                        r.boosting -> RUN_POSES + r.stride * BOOST_POSES
                        else -> r.stride * RUN_POSES
                    }
                    TrailFrame.Body(name, r.character.ordinal, floatArrayOf(r.side, r.hop, s, size, r.bank * 0.55f, 0f, 0f, 0f), pose, c + glow)
                }
            }
            r.shield?.let { scene.halo(r.side, 0.95f + r.hop, s, 1.45f + 0.05f * sin(timeMs / 90f), it, SHIELD + 0.9f) }
            if (r.boosting) scene.halo(r.side, 0.7f + r.hop, s + 0.6f, 1.9f, r.accent, 0.3f)
            wakeOf(i, base, at, if (r.boosting) 1f else if (r.airborne) 0.5f else 0.16f, c, streaks)
        }
        sparks.draw(base, glows)
        wind(at, timeMs, streaks)

        val meshes = byMesh.keys.toList()
        val things = Floats(byMesh.values.sumOf { it.size })
        val counts = IntArray(meshes.size) { i -> byMesh.getValue(meshes[i]).also { things.add(*it.toArray()) }.size / THING_FLOATS }
        val shadowCount = shadows.size / 8
        val nextLook = TrailLook.of(next ?: here)
        val look = TrailLook.of(here)
        val mix = if (next == null) 0f else smooth((distance - borderAt + 75f) / 90f)
        return TrailFrame(
            view, FloatArray(look.sky.size) { look.sky[it] * (1f - mix) + nextLook.sky[it] * mix }, look.land + nextLook.land,
            path, base.mod(96f), meshes, counts, things.toArray(), bodies, shadows.toArray() + glows.toArray(), shadowCount, streaks.toArray(),
        )
    }

    private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** Behind and above the runner, following the road through bends and loops. */
    private fun camera(path: FloatArray, at: Float, speed: Float, shake: Pair<Float, Float>): FloatArray {
        fun spot(s: Float, side: Float, height: Float, part: Int = -1): FloatArray {
            val n = (s / TrailCourse.STEP).coerceIn(0f, TrailCourse.NODES - 1.001f)
            val a = n.toInt() * TrailCourse.NODE_FLOATS
            val b = a + TrailCourse.NODE_FLOATS
            val t = n - n.toInt()
            return FloatArray(3) { k ->
                fun v(o: Int) = path[a + o + k] * (1f - t) + path[b + o + k] * t
                if (part >= 0) v(part) else v(0) + v(4) * side + v(8) * height
            }
        }
        // Speed pulls the camera back and opens the lens.
        val eye = spot(at - 5.4f - boost * 0.9f, cameraSide + shake.first * 0.004f, 3.15f - boost * 0.3f + shake.second * 0.004f)
        val lean = spot(at - 1f, 0f, 0f, 8)
        // The road climbs over the runner in a loop. Looking closer keeps the runner in the picture.
        val curl = listOf(at - 7f, at + 7f).maxOf { s ->
            val other = spot(s, 0f, 0f, 8)
            ((1f - lean[0] * other[0] - lean[1] * other[1] - lean[2] * other[2]) * 9f).coerceIn(0f, 1f)
        }
        val target = spot(at + 9f - 7f * curl, cameraSide * 0.75f, 0.95f)
        val ahead = unit(FloatArray(3) { target[it] - eye[it] })
        var right = unit(cross(lean, ahead))
        var up = cross(ahead, right)
        val c = cos(cameraRoll)
        val s = sin(cameraRoll)
        val rolled = FloatArray(3) { right[it] * c + up[it] * s }
        up = FloatArray(3) { up[it] * c - right[it] * s }
        right = rolled
        val tall = tan((56f + 5f * speed + 12f * boost) * PI.toFloat() / 360f)
        return floatArrayOf(
            eye[0], eye[1], eye[2], 0f, right[0], right[1], right[2], tall * GameSpace.WIDTH / GameSpace.HEIGHT,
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

    private fun zoneAt(s: Float) = if (s < borderAt) here else next ?: here

    private fun scenery(base: Float, distance: Float, scene: Scene) = with(scene) {
        if (next != null) put("arch", 0f, 0f, borderAt - base, 1f, 0f, 0f, 0f, 0f)
        fun slots(every: Float, block: (Int, Float, Float) -> Unit) {
            for (slot in floor(base / every).toInt() + 1..floor((base + LAST) / every).toInt()) {
                val at = slot * every
                // The land runs under a loop in a hurry, so leave it open.
                if (course.loopAt(at)) continue
                block(slot, at, ((LAST - (at - base)) / 16f).coerceIn(0f, 1f))
            }
        }
        // Tall landmarks far out, a row of props along the road, and small plants at its edge.
        slots(17f) { slot, at, grown ->
            val z = zoneAt(at).ordinal + 1
            val side = if (slot % 2 == 0) -1f else 1f
            val r = chance(slot, 1)
            val far = 34f + chance(slot, 2) * 52f
            val size = (0.9f + chance(slot, 3) * 0.7f) * grown
            val yaw = chance(slot, 4) * 6.28f
            val face = side * 1.1f
            when (z) {
                1 -> if (r < 0.62f) put("z1e", side * far, -2f, at - base, size * 1.1f, yaw, 2f, 0f, 0f) else put("z1d", side * (13f + far * 0.12f), -0.9f, at - base, 1.25f * grown, face, 1f, 0f, 0f)
                2 -> when {
                    r < 0.45f -> put("z2c", side * (far * 0.75f + 4f), 2f + 14f * chance(slot, 5), at - base, size * 1.2f, yaw, 2f, 0f, 0f)
                    else -> put("z2e", side * far * 0.8f, -4f + 16f * chance(slot, 5), at - base, size, yaw, 2f, 0f, 0f)
                }
                3 -> if (r < 0.72f) put("z3a", side * far * 0.7f, 0f, at - base, size * 1.9f, yaw, 2f, 0f, 0f) else put("z3c", side * 13.5f, -0.9f, at - base, 1.5f * grown, face, 1f, 0f, 0f)
                4 -> put(if (r < 0.55f) "z4c" else "z4b", side * far, -2f, at - base, size * if (r < 0.55f) 1.3f else 2.6f, yaw, 2f, 0f, 0f)
                5 -> put(if (r < 0.6f) "z5a" else "z5d", side * (far + 6f), -2f, at - base, size * 1.35f, yaw, 2f, 0f, 0f)
                6 -> if (r < 0.6f) put("z6b", side * far * 0.75f, 0.2f, at - base, size * 1.25f, face, 2f, 0f, 0f) else put("z6c", side * far * 0.8f, 0f, at - base, size * 1.6f, yaw, 2f, 0f, 0f)
                7 -> if (r < 0.5f) put("z7a", side * far * 0.7f, 0f, at - base, size * 2.3f, yaw, 2f, 0f, 0f) else put("z7b", side * far * 0.7f, 0f, at - base, size * 1.8f, yaw, 2f, 0f, 0f)
                else -> put(if (r < 0.4f) "z8a" else if (r < 0.7f) "z8e" else "z8c", side * far * 0.9f, -5f, at - base, size * 1.35f, yaw, 2f, 0f, 0f)
            }
        }
        slots(8.5f) { slot, at, grown ->
            val z = zoneAt(at).ordinal + 1
            for (side in listOf(-1f, 1f)) {
                val key = slot * 2 + if (side > 0) 1 else 0
                val r = chance(key, 11)
                val x = side * (6.2f + chance(key, 12) * 3.6f)
                val size = (0.82f + chance(key, 13) * 0.42f) * grown
                val yaw = chance(key, 14) * 6.28f
                val s = at - base + chance(key, 15) * 5f
                when (z) {
                    1 -> if (r < 0.7f) put(if (r < 0.4f) "z1a" else "z1b", x, -0.8f, s, size * 1.1f, yaw, 1f, 0f, 0f) else put("z1c", x, -0.7f, s, size, side * 0.5f, 1f, 0f, 0f)
                    2 -> if (r < 0.62f) put(if (r < 0.42f) "z2a" else "z2b", side * 6.6f, -0.8f, s, 0.95f * grown, 0f, 1f, 0f, 0f) else put("z2d", x * 1.9f, -3f + 7f * chance(key, 16), s, size * 0.8f, 0f, 1f, 0f, 0f)
                    3 -> if (r < 0.3f) put("z3d", x * 1.25f, -0.8f, s, size, yaw, 1f, 0f, 0f) else {
                        put(if (r < 0.65f) "z3b" else "z3e", x, -0.8f, s, size * 1.1f, yaw, 1f, 0f, 0f)
                        halo(x, 1.6f, s, 2.2f * grown, if (r < 0.65f) 0x8A3BFF else 0x22C8D8, 0.20f)
                    }
                    4 -> put(if (r < 0.62f) if (r < 0.35f) "z4a" else "z4d" else "z4e", x, -0.8f, s, size, yaw, 1f, 0f, 0f)
                    // Now and then the road runs through an arch of rock.
                    5 -> if (r < 0.12f && side > 0) put("z5c", 0f, -0.6f, at - base, grown, 0f, 0f, 0f, 0f) else if (r < 0.62f) put(if (r < 0.31f) "z5b" else "z5e", x, -0.8f, s, size, yaw, 1f, 0f, 0f) else put("z5d", x * 1.8f, -1.5f, s, size * 0.32f, yaw, 1f, 0f, 0f)
                    6 -> if (r < 0.72f) {
                        // The lamps lean over the road.
                        put(if (side > 0) "z6a" else "z6d", side * 5.9f, -0.75f, s, grown, if (side > 0) PI.toFloat() else 0f, 1f, 0f, 0f)
                        halo(side * 4.45f, 3.4f, s, 1.9f * grown, 0xFF7A2E, 0.36f)
                    } else put("z6e", x * 1.2f, -0.8f, s, size, yaw, 1f, 0f, 0f)
                    7 -> when {
                        r < 0.55f -> {
                            put(if (r < 0.28f) "z7c" else "z7a", x, -0.9f, s, size * 0.72f, yaw, 1f, 0f, 0f)
                            halo(x, 1.4f, s, 2.4f * grown, if (r < 0.28f) 0x38D9FF else 0xC05BFF, 0.22f)
                        }
                        r < 0.75f -> put("z7e", x, -0.8f, s, size, yaw, 1f, 0f, 0f)
                        else -> put("z7d", x * 1.4f, 19f, s, size * 1.2f, yaw, 1f, 0f, 0f)
                    }
                    else -> if (r < 0.2f && side > 0) {
                        // Rings of light to run through.
                        put(if (r < 0.1f) "z8b" else "z8d", 0f, -4.4f, at - base, 1.35f * grown, 0f, 0f, 0f, 0f)
                    } else if (r > 0.6f) {
                        put("z8f", side * 5.6f, -0.9f, s, 1.4f * grown, yaw, 1f, 0f, 0f)
                        halo(side * 5.6f, 0.6f, s, 1.5f * grown, 0x7F8DFF, 0.35f)
                    }
                }
            }
        }
        if (LAST > distance - base) slots(2.6f) { slot, at, grown ->
            if (at - base > 85f) return@slots
            val z = zoneAt(at).ordinal + 1
            if (z == 8) return@slots
            for (side in listOf(-1f, 1f)) {
                val key = slot * 2 + if (side > 0) 1 else 0
                if (chance(key, 21) < 0.45f) continue
                put("z${z}f", side * (4.7f + chance(key, 22) * 2.6f), -0.8f, at - base, (0.7f + chance(key, 23) * 0.7f) * grown, chance(key, 24) * 6.28f, 1f, 0f, 0f)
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
            out.add(a[0], a[1], a[2] - base, 0.42f * age, b[0], b[1], b[2] - base, 0.42f * (age + 1f / points.size), color[0], color[1], color[2], strength * age * age * clear * 0.75f)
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
            out.add(cos(a) * r, 2.4f + sin(a) * r * 0.75f, s, 0.012f, cos(a) * r, 2.4f + sin(a) * r * 0.75f, s + 3.5f + 5f * boost, 0.03f, 0.75f, 0.9f, 1f, strength)
        }
    }

    companion object {
        const val VIEW_BEHIND = 12f
        const val LAST = (TrailCourse.NODES - 2) * TrailCourse.STEP
        const val VIEW_AHEAD = LAST - VIEW_BEHIND - 6f
        const val THING_FLOATS = 8
        const val LANE = 2.3f
        const val CAMERA_FOLLOW = 0.62f
        /** Added to the strength of a glow that is drawn as a shield. */
        const val SHIELD = 4f
        const val WAKE_POINTS = 22
        const val RUN_POSES = 24
        const val BOOST_POSES = 16
        const val SLIDE = 40f
        const val LAND = 41f
    }
}
