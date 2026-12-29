package com.activekids.game.motion

import kotlin.math.floor
import kotlin.math.sin

/** Render-only weather on the coastal part of World Tour. Everything uses the race clock.
 * The lamp position is sampled from the same road basis as the watchtower mesh. */
internal class BridgeStorm private constructor(
    val level: Int, val weight: Float, val lamp: FloatArray, private val daylight: Float,
) {
    fun light(sky: FloatArray) {
        if (level < 3) return
        fun blend(index: Int, target: Float) {
            sky[index] += (target - sky[index]) * weight
        }
        for (i in 0..2) {
            blend(i, HIGH[i] * daylight)
            blend(i + 4, LOW[i] * daylight)
            blend(i + 8, SUN[i] * daylight)
            blend(i + 16, SHADE[i] * daylight)
            blend(i + 20, RIDGE[i])
        }
        blend(11, 0f)
    }

    companion object {
        private val HIGH = TrailLook.linear(0x1F3857)
        private val LOW = TrailLook.linear(0x95B6C7)
        private val SUN = TrailLook.linear(0xACBDD5)
        private val SHADE = TrailLook.linear(0x82A1B8)
        private val RIDGE = TrailLook.linear(0x33586A)
        private const val SIDE = 10.8f
        private const val LENS = 8.46f

        fun build(plan: TrailPlan, tour: WorldTour, base: Float, distance: Float, time: Long,
                  path: FloatArray, scene: Scene): BridgeStorm? {
            if (base > tour.coastEnd || base + TrailWorld.LAST < tour.coastStart) return null
            val layer = plan.bridgeDetail
            val enter = if (tour.coastStart <= 0f) 1f else TrailSection.smooth((distance - tour.coastStart + 56f) / 56f)
            val strength = enter * TrailSection.smooth((tour.coastEnd - distance) / 56f)
            val tower = tour.coastStart + minOf(75f, (tour.coastEnd - tour.coastStart) * .64f)
            val lamp = FloatArray(4)
            val s = tower - base
            if (s in -3f..TrailWorld.LAST) {
                val x = SIDE + plan.extraWidth + (plan.at(tower)?.spread(tower) ?: 0f)
                val grow = TrailWorld.grown(s)
                scene.put("storm_watch", x, 0f, s, grow)
                scene.put(if (layer >= 5) "storm_lens" else "storm_pane", x, LENS * grow, s, grow)
                if (layer >= 5) {
                    val node = (s / TrailCourse.STEP).coerceAtLeast(0f)
                    val a = node.toInt() * TrailCourse.NODE_FLOATS
                    val f = node - node.toInt()
                    fun part(offset: Int) = path[a + offset] * (1f - f) + path[a + offset + TrailCourse.NODE_FLOATS] * f
                    for (i in 0..2) lamp[i] = part(i) + x * part(4 + i) + LENS * grow * part(8 + i)
                    lamp[3] = strength * grow * TrailSection.smooth(s / 9f)
                    scene.halo(x, LENS, s, 5.5f * grow, 0xFF8A29, .76f)
                }
            }
            // Leave all traveled surfaces, gaps and branch choices untouched.
            val bay = 4f
            val first = floor(maxOf(base, tour.coastStart) / bay).toInt() + 1
            val last = floor(minOf(base + TrailWorld.LAST, tour.coastEnd) / bay).toInt()
            for (i in first..last) {
                val at = i * bay
                val ahead = at - base
                val section = plan.at(at)
                val spread = section?.spread(at) ?: 0f
                if (i.mod(5) == 0 && section?.kind != TrailSpecial.BIG_JUMP) {
                    val sign = if (i.mod(2) == 0) -1f else 1f
                    val x = sign * (19f + plan.extraWidth + spread + 8f * sin(i * 2.37f))
                    if (sign < 0f || kotlin.math.abs(at - tower) > 18f) {
                        scene.put(if (i.mod(3) == 0) "storm_stack" else "storm_reef", x, -1f, ahead,
                            TrailWorld.grown(ahead) * (1.1f + .45f * sin(i * 4.21f)), i * 1.67f, Scene.SEA)
                    }
                }
                if (ahead > 84f || section != null || plan.glassAt(at) <= 0f) continue
                val fade = TrailSection.smooth((84f - ahead) / 18f)
                for (dir in listOf(-1f, 1f)) scene.put("storm_railing", dir * (3.95f + plan.extraWidth), 0f, ahead, fade)
                if (i.mod(2) == 0) scene.put("storm_brace", 0f, 0f, ahead, fade)
            }
            val daylight = 1f + .12f * sin(time * .00093f) + .11f * sin(time * .0017f)
            return BridgeStorm(layer, strength, lamp, daylight)
        }
    }
}
