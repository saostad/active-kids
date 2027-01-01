package com.activekids.game.motion

import kotlin.math.abs

/** All distances are in course milliseconds, as in TrailIncoming.Direct.crossing. */
internal object TrailRocket {
    data class Contact(val obstacle: TrailObstacle, val fraction: Double, val at: Double, val side: Float)

    /** Swept contact with stationary and oncoming objects. A fast step may span a whole row. */
    fun firstObstacle(
        source: TrailRun, route: TrailRun, shot: TrailIncoming, start: Double, end: Double,
    ): Contact? {
        var first: Contact? = null
        fun scan(obstacles: Iterable<TrailObstacle>) {
            for (o in obstacles) {
                if (o.kind == TrailObstacleKind.GAP || !route.trail.onPath(o.road, o.arrivesAtMs)) continue
                val before = source.obstacleCourse(o, source.previousCourse)
                val after = source.obstacleCourse(o, source.trail.course)
                val closing = (end - start) - (after - before)
                if (closing == 0.0) continue
                val fraction = (before - start) / closing
                if (fraction !in 0.0..1.0 || fraction >= (first?.fraction ?: Double.POSITIVE_INFINITY)) continue
                // The launcher's foot offset is cosmetic. Follow the centre of the curved
                // lane change for guided shots, and the firing lane for a straight shot.
                val side = if (shot.direct != null) shot.lane.offset.toFloat() else {
                    val t = fraction.toFloat()
                    val progress = shot.previousTravel + t * (shot.travel - shot.previousTravel)
                    val aim = shot.previousSide + t * (shot.side - shot.previousSide)
                    shot.fromSide + (aim - shot.fromSide) * TrailSection.smooth(progress)
                }
                if (!o.fullWidth && abs(o.lane.offset - side) * TrailWorld.LANE > TrailSection.LANE_LINE) continue
                first = Contact(o, fraction, start + (end - start) * fraction, side)
            }
        }
        // A leader may have passed a row which still exists for the launcher, or
        // loaded the next section before the launcher gets close enough to see it.
        scan(source.trail.obstacles)
        if (route !== source) scan(route.trail.obstacles)
        return first
    }
}
