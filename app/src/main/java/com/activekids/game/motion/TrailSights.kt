package com.activekids.game.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * What belongs to the special stretches of the road, and the animals beside it: signs before a fork, tunnels, piers
 * under the roads in the sky, a whale or a dragon at a gorge. Everything follows the clock of the round, so it stands still on pause.
 */
internal class TrailSights(private val plan: TrailPlan, private val seed: Int) {
    private fun chance(slot: Int, salt: Int): Float {
        var h = slot * 374_761_393 + salt * 668_265_263 + seed
        h = (h xor (h ushr 13)) * 1_274_126_177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65_536f
    }

    fun draw(scene: Scene, base: Float, distance: Float, timeMs: Long, zoneAt: (Float) -> TrailZone, aim: Pair<TrailSection, TrailRoad>?) {
        val t = timeMs / 1000f
        for (section in plan.between(base - 10f, base + TrailWorld.LAST + SIGN_METRES)) {
            val z = zoneAt(section.start).sceneryNumber
            if (section.splits) crossing(scene, section, section.start - SIGN_METRES - base, section.start - SIGN_METRES - distance, t, aim?.takeIf { it.first === section }?.second, z)
            if (section.kind == TrailSpecial.FORK) island(scene, section, base, z)
            if (section.kind == TrailSpecial.BIG_JUMP) spectacle(scene, section, base, distance, t, z)
            for ((road, kind) in section.roads) when (kind) {
                TrailRoadKind.CAVE -> cave(scene, section, road, base, z)
                TrailRoadKind.SKY -> piers(scene, section, road, base, z)
                else -> Unit
            }
        }
        animals(scene, base, distance, t, zoneAt)
    }

    /**
     * A board for every road hangs over the lane that leads to it. The one the runner is heading for swings and lights up.
     * They fold up over the beam as the runner comes, so they never hide the road.
     */
    private fun crossing(scene: Scene, section: TrailSection, s: Float, ahead: Float, t: Float, chosen: TrailRoad?, z: Int) {
        if (s < 1f || s > TrailWorld.LAST) return
        val grown = TrailWorld.grown(s)
        val gantry = when (z) {
            5, 7 -> "z${z}c"
            9 -> "tide_flags"
            else -> "gantry"
        }
        scene.put(gantry, 0f, 0f, s, grown)
        val folded = TrailSection.smooth((FOLD_METRES - ahead) / 9f)
        if (folded >= 1f) return
        val shown = if (section.kind == TrailSpecial.HIGH_ROAD) section.roads.filterKeys { it == section.sky } else section.roads
        for ((road, kind) in shown) {
            val side = if (shown.size == 1) 0f else (road.ordinal - 1) * if (shown.size == 3) 2.75f else 1.75f
            val mine = road == chosen
            val size = (if (shown.size == 3) 0.88f else 1.08f) * if (mine) 1.14f else 1f
            scene.put(
                "sign_${kind.name.lowercase()}", side, (6.3f - 1.9f * size * (1f - 2f * folded)) * grown, s - 0.3f, size * grown * (1f - 0.6f * folded),
                yaw = if (mine) 0.12f * sin(t * 6f) else 0f, spin = -1.5f * folded, glow = if (mine) 0.45f + 0.2f * sin(t * 9f) else 0f,
            )
        }
    }

    /** Plants on the ground between two roads. */
    private fun island(scene: Scene, section: TrailSection, base: Float, z: Int) {
        for (slot in ceil(section.start / 9f).toInt()..floor(section.end / 9f).toInt()) {
            val at = slot * 9f
            val s = at - base
            val room = section.spread(at) - 7f - plan.extraWidth
            if (s < 1f || s > TrailWorld.LAST || room < 0.5f) continue
            val mesh = ISLAND[z - 1].let { it[(chance(slot, 51) * it.size).toInt()] }
            scene.put(mesh, (chance(slot, 52) * 2f - 1f) * room, -0.8f, s, (0.85f + 0.4f * chance(slot, 53)) * TrailWorld.grown(s), chance(slot, 54) * 6.28f, Scene.LAND)
        }
    }

    private fun cave(scene: Scene, section: TrailSection, road: TrailRoad, base: Float, z: Int) {
        // Starts where the other roads are far enough away for its walls.
        fun apart(s: Float) = section.spread(s) * if (section.kind == TrailSpecial.FORK) 2f else 1f
        var from = section.start
        while (apart(from) < CAVE_ROOM + 2f * plan.extraWidth && from < section.end) from += 2f
        val pieces = ((section.start + section.end - from - from) / PIECE).toInt()
        val ground = Scene.on(road)
        for (i in 0 until pieces) {
            val at = from + PIECE * (i + 0.5f)
            val s = at - base
            if (s < -6f || s > TrailWorld.LAST - 6f) continue
            scene.put("cave$z", 0f, 0f, s, ground = ground)
            if (i % 2 == 0 && s > 1f) for (side in listOf(-1f, 1f)) {
                scene.halo(side * 4.2f * plan.widthScale + section.offset(road, at), 1.7f + section.height(road, at), s, 2.4f, LAMPS[z - 1], 0.30f)
            }
        }
    }

    private fun piers(scene: Scene, section: TrailSection, road: TrailRoad, base: Float, z: Int) {
        for (slot in ceil(section.start / 12f).toInt()..floor(section.end / 12f).toInt()) {
            val at = slot * 12f
            val s = at - base
            if (s < 1f || s > TrailWorld.LAST || section.height(road, at) < 2.5f || !section.paved(road, at) || section.gaps.any { abs(it - at) < section.gapHalf + 2f }) continue
            if (z == 5 && s > 5.5f && section.gaps.none { abs(it - at) < section.gapHalf + 6f }) {
                for (lane in plan.lanes) scene.put("z5e", lane.offset * TrailWorld.LANE, -3.24f, s - 5.5f, ground = Scene.on(road))
            }
            scene.put("pier", 0f, -1.2f, s, ground = Scene.on(road))
        }
    }

    /** Something big happens at every gorge, just when the runner takes off. */
    private fun spectacle(scene: Scene, section: TrailSection, base: Float, distance: Float, t: Float, z: Int) {
        val middle = section.start + TrailSection.RAMP + section.flight * 0.55f
        val p = (distance - (middle - 115f)) / 130f
        if (p <= 0f || p >= 1f) return
        val way = if (chance(section.start.toInt(), 61) < 0.5f) -1f else 1f
        when (z) {
            1, 4, 9 -> {
                leap(scene, "whale", way * 15f, middle + 14f - 22f * p - base, (p - 0.12f) / 0.8f, 23f, 1.15f)
                val small = if (z == 4) "penguin" else "dolphin"
                for (i in 0..3) leap(scene, small, -way * (9.5f + i * 2.4f), middle + 20f - 9f * i - base, (p - 0.25f - i * 0.06f) / 0.5f, 15f, 1.5f)
            }
            2, 6 -> {
                val head = middle + 105f - 125f * p
                fun side(s: Float) = way * (9f + 5f * sin(s * 0.055f))
                fun height(s: Float) = 7.5f + 3f * sin(s * 0.085f + t * 0.4f)
                for (i in 15 downTo 0) {
                    val at = head + 3f + i * 1.9f
                    if (at - base in 1f..TrailWorld.LAST) scene.put("dragonbody", side(at), height(at), at - base, 1.9f * (1f - i / 19f), yaw = way * 0.3f * cos(at * 0.055f))
                }
                if (head - base in 1f..TrailWorld.LAST) scene.put("dragon", side(head), height(head), head - base, 2.1f, yaw = way * 0.3f * cos(head * 0.055f), sway = 0.12f * sin(t * 5f))
            }
            5, 7 -> if (middle - base in 1f..TrailWorld.LAST) {
                val spacing = if (z == 5) 11.5f else 2.6f
                for (i in 0..4) scene.put(
                    if (z == 5) "z5e" else "block7", way * (p * 46f - 22f + i * spacing),
                    -4f, middle - base, yaw = PI.toFloat() * .5f,
                )
            }
            else -> for (i in 0 until 9) {
                // A flock in a loose arrow.
                val row = (i + 1) / 2
                val s = middle + 100f - 135f * p + row * 3.4f - base
                if (s < 1f || s > TrailWorld.LAST) continue
                scene.put("duck$z", way * (4f - 14f * p) + (if (i % 2 == 0) 1f else -1f) * row * 2.6f, 6.5f + 1.2f * sin(t * 1.7f + i) + row * 0.35f, s, 1.9f, wing = 0.4f * sin(t * 9f + i * 1.3f), sway = 0.2f * sin(t * 4f + i))
            }
        }
    }

    /** One leap out of the deep, nose first both ways. */
    private fun leap(scene: Scene, mesh: String, side: Float, s: Float, p: Float, height: Float, size: Float) {
        if (p <= 0f || p >= 1f || s < 1f || s > TrailWorld.LAST) return
        val a = PI.toFloat() * p
        scene.put(mesh, side, -8f + height * sin(a), s, size, ground = Scene.SEA, spin = cos(a) * 0.95f, sway = 0.25f * sin(p * 25f))
    }

    /** Animals beside the plain road. They notice the runner: some hop and wave, some fly up, some leap right over the road. */
    private fun animals(scene: Scene, base: Float, distance: Float, t: Float, zoneAt: (Float) -> TrailZone) {
        for (slot in floor(base / EVERY).toInt() + 1..floor((base + TrailWorld.LAST) / EVERY).toInt()) {
            val at = slot * EVERY
            if (plan.near(at, 20f, 14f) != null) continue
            if (plan.bridgeDetail > 0 && plan.tour?.zoneAt(at) == TrailZone.EMERALD_COAST) continue
            val s = at - base
            val ahead = at - distance
            val near = ((62f - ahead) / 30f).coerceIn(0f, 1f)
            val way = if (slot % 2 == 0) -1f else 1f
            val grown = TrailWorld.grown(s)
            fun friends(mesh: String, count: Int, size: Float) = repeat(count) { i ->
                val hop = abs(sin(t * 6.5f + i * 1.1f + slot)) * 0.7f * near
                val side = way * (5.1f + plan.extraWidth + i * 1.15f + chance(slot * 8 + i, 71) * 0.5f)
                scene.put(mesh, side, -0.75f + hop, s + i * 1.3f, size * (1f + 0.2f * chance(slot * 8 + i, 72)) * grown, yaw = way * 0.5f * near, ground = Scene.LAND,
                    sway = 0.28f * sin(t * 9f + i) * (0.25f + 0.75f * near), stretch = 0.12f * near * sin(t * 13f + i * 2.2f))
            }
            fun over(mesh: String, count: Int, size: Float) = repeat(count) { i ->
                val p = (78f - ahead - i * 9f) / 50f
                if (p > 0f && p < 1f) scene.put(mesh, way * (-10f + 20f * p), -1.6f + 7.6f * sin(PI.toFloat() * p), s + i * 5f, size,
                    yaw = -way * PI.toFloat() / 2f, spin = cos(PI.toFloat() * p) * 0.95f, sway = 0.2f * sin(t * 12f + i))
            }
            fun flutter(mesh: String, count: Int, size: Float, height: Float, beat: Float) = repeat(count) { i ->
                val a = t * (0.9f + 0.2f * i) + i * 2.1f + slot
                scene.put(mesh, way * (5.6f + plan.extraWidth + 1.6f * i / count) + 0.9f * cos(a), height + 0.6f * sin(a * 1.7f) + 3.5f * near * near, s + 1.5f * sin(a), size * grown, yaw = a, wing = beat * sin(t * 17f + i * 2f))
            }
            val r = chance(slot, 73)
            when (zoneAt(at).sceneryNumber) {
                1 -> if (r < 0.4f) over("dolphin", 3, 1.25f) else if (r < 0.75f) friends("bunny", 3, 0.95f) else flutter("butterfly", 5, 1.3f, 1f, 0.24f)
                2 -> if (r < 0.4f) over("koi", 3, 1.2f) else if (r < 0.7f) friends("bunny", 3, 0.95f) else flutter("butterfly", 5, 1.3f, 1f, 0.24f)
                3 -> if (r < 0.5f) friends("bunny", 3, 0.95f) else flutter("duck3", 3, 0.55f, 1.3f, 0.4f)
                4 -> if (r < 0.7f) friends("penguin", 4, 0.8f) else over("dolphin", 2, 1.25f)
                5 -> friends("penguin", 2, .8f)
                6 -> if (r < 0.6f) over("koi", 4, 1.2f) else friends("chick", 3, 0.9f)
                7 -> Unit
                9 -> flutter("tide_tern", 3, 1.2f, 3.7f, .39f)
                else -> if (r < 0.5f) flutter("duck8", 2, 0.7f, 3f, 0f) else friends("chick", 3, 0.9f)
            }
        }
    }

    companion object {
        /** The signs stand this far before the roads part. */
        const val SIGN_METRES = 16f
        /** Where the boards begin to fold up, metres before the runner reaches them. */
        const val FOLD_METRES = 17f
        private const val PIECE = 12f
        private const val CAVE_ROOM = 11f
        private const val EVERY = 58f
        private val ISLAND = listOf(
            listOf("z1a", "z1b", "z1c"), listOf("z2a", "z2b"), listOf("z3b", "z3e", "z3d"), listOf("z4a", "z4d", "z4e"),
            listOf("z5f"), listOf("z6e"), listOf("z7e", "z7f"), listOf("z8f"), listOf("z9f"),
        )
        private val LAMPS = longArrayOf(0xFFC04A, 0x7FD8FF, 0x3CFFC0, 0x8FE8FF, 0xFFA23C, 0xFF8A3C, 0x55E4FF, 0xFF62C8, 0x51EBD7)
    }
}
