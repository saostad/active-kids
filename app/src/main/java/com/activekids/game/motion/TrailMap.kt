package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.random.Random

/**
 * Fixed strip map of a race. Along-track distance runs bottom to top, with lateral
 * bends exaggerated for legibility. Never regenerate the route from a moving camera.
 */
internal class TrailMapRoute private constructor(
    val course: RaceCourse,
    val tour: WorldTour? = null,
) {
    val path = FloatArray(SAMPLES)
    val forks = FloatArray(SAMPLES)
    private val length = course.length
    val xs = FloatArray(TrailCharacter.entries.size)
    val ys = FloatArray(xs.size)
    val anchorsX = FloatArray(xs.size)
    val anchorsY = FloatArray(xs.size)
    val radius = FloatArray(xs.size)
    private val bySlot = arrayOfNulls<TrailRacer>(xs.size)

    private fun normalize() {
        val min = path.min()
        val max = path.max()
        val scale = 2f * WIDTH / (max - min).coerceAtLeast(TrailSection.SIDE)
        for (i in path.indices) path[i] = (path[i] - (max + min) / 2f) * scale
    }

    fun y(share: Float) = HEIGHT * (1f - 2f * share)
    fun x(share: Float, branch: Int = 0): Float {
        val at = share.coerceIn(0f, 1f) * path.lastIndex
        val i = at.toInt().coerceAtMost(path.lastIndex - 1)
        val t = at - i
        return path[i] + (path[i+1] - path[i]) * t + branch * (forks[i] + (forks[i+1] - forks[i]) * t)
    }

    fun progress(distance: Float) = course.progress(distance)

    // Reserve the true position for the camera player. Pack neighbours in slot order, never
    // standings order, so an overtake cannot make a whole group switch sides.
    fun placeMarkers(racers: List<TrailRacer>, focus: TrailRacer) {
        radius.fill(0f)
        bySlot.fill(null)
        for (racer in racers) if (racer.running) bySlot[racer.slot] = racer
        val large = racers.size > GameKind.TRAIL_DASH.supportedPlayers
        for (i in bySlot.indices) {
            val slot = (focus.slot + i) % bySlot.size
            val racer = bySlot[slot] ?: continue
            val share = progress(racer.distance)
            val branch = when (racer) {
                is TrailRun -> racer.trail.road.ordinal - TrailRoad.MAIN.ordinal
                is TrailFlightRun -> racer.race.road.ordinal - TrailRoad.MAIN.ordinal
                else -> 0
            }
            val y = y(share)
            val center = x(share, branch)
            anchorsX[slot] = center
            anchorsY[slot] = y
            val r = if (large && racer.computer != null) 10f else 19f
            val step = r * 2f + 2f
            // Find the closest free spot to each lane. A dense group expands in both
            // dimensions instead of becoming a line across the entire map.
            var best = Float.POSITIVE_INFINITY
            for (row in 0..2 * bySlot.size) {
                val dy = ((row + 1) / 2) * step * (if (row % 2 == 0) 1 else -1)
                val cost = dy * dy * (if (large) 1.5f else 6f)
                if (cost >= best) break
                for (col in 0..2 * bySlot.size) {
                    val dx = ((col + 1) / 2) * step * (if ((col + slot) % 2 == 0) 1 else -1)
                    if (cost + dx * dx >= best) break
                    val cx = center + dx
                    val cy = y + dy
                    if (abs(cx) + r > BOX_X - 4f || abs(cy) + r > BOX_Y - 4f || overlaps(cx, cy, r)) continue
                    xs[slot] = cx
                    ys[slot] = cy
                    radius[slot] = r
                    best = cost + dx * dx
                }
            }
        }
    }

    private fun overlaps(x: Float, y: Float, r: Float): Boolean {
        for (slot in radius.indices) {
            if (radius[slot] == 0f) continue
            val dx = xs[slot] - x
            val dy = ys[slot] - y
            val gap = radius[slot] + r
            if (dx * dx + dy * dy < gap * gap) return true
        }
        return false
    }

    companion object {
        fun focus(racers: List<TrailRacer>): TrailRacer? {
            var first: TrailRacer? = null
            for (racer in racers) if (racer.running && racer.computer == null &&
                (first == null || racer.slot < first.slot)) first = racer
            return first
        }
        const val BOX_X = 157f
        const val BOX_Y = 213f
        private const val WIDTH = 88f
        private const val HEIGHT = 158f
        private const val SAMPLES = 193

        fun ground(round: TrailRound): TrailMapRoute {
            val plan = round.plan(false)
            val map = TrailMapRoute(round.course, plan.tour)
            val north = FloatArray(SAMPLES)
            TrailCourse(Random(round.seed), plan).outline(map.length, map.path, north)
            // Rotate the map onto the line from start to finish before stretching sideways.
            val east = map.path.last() - map.path.first()
            val forward = north.last() - north.first()
            for (i in map.path.indices) {
                map.path[i] = map.path[i] * forward - north[i] * east
                val d = map.length * i / map.path.lastIndex
                val section = plan.at(d)
                if (section != null && section.splits) map.forks[i] = section.spread(d)
            }
            map.normalize()
            return map
        }

        fun flight(stage: TrailStage, settings: AppSettings, actMs: Long, startMs: Long): TrailMapRoute {
            val rules = stage.flightSettings(settings, settings.difficultyFor(GameKind.TRAIL_DASH.name))
            val map = TrailMapRoute(RaceCourse.flight(actMs, startMs, rules))
            val plan = FlightPlan(rules, map.course.finish)
            val first = stage.flightSector(false)
            val second = stage.flightSector(true)
            // Each sector contributes one broad profile. Preserve the actual split and
            // merge positions while omitting the small steering oscillations between gates.
            val span = rules.jetSpacingMeters * FlightPlan.SCALE * 2f
            for (i in map.path.indices) {
                val share = i.toFloat() / map.path.lastIndex
                map.path[i] = if (share <= .5f) first.bend(share * 2f * span)
                    else first.bend(span) + second.bend((share * 2f - 1f) * span)
                val row = (share * map.length - map.course.offset) / rules.jetSpacingMeters
                for (n in row.toInt()-1..row.toInt()+1) {
                    val fork = plan.entry(n) ?: continue
                    map.forks[i] = fork.section.spread((row - n) * fork.span)
                }
            }
            map.normalize()
            return map
        }
    }
}

internal class TrailMap(private val assets: TrailDashAssets, private val route: TrailMapRoute) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val track = Path().apply {
        for (branch in -1..1) {
            moveTo(route.x(0f), route.y(0f))
            for (i in 1..route.path.lastIndex) {
                val t = i.toFloat() / route.path.lastIndex
                lineTo(route.x(t, branch), route.y(t))
            }
        }
    }
    private val skyLeg = route.tour?.let { tour ->
        Path().apply {
            val start = route.progress(tour.takeoff)
            val end = route.progress(tour.landing)
            moveTo(route.x(start), route.y(start))
            for (i in 1..route.path.lastIndex) {
                val at = start + (end - start) * i / route.path.lastIndex
                lineTo(route.x(at), route.y(at))
            }
        }
    }
    private val arrow = Path().apply {
        moveTo(0f, -24f)
        lineTo(17f, 17f)
        lineTo(0f, 10f)
        lineTo(-17f, 17f)
        close()
    }
    private val portrait = RectF()
    private val xs get() = route.xs
    private val ys get() = route.ys

    fun draw(canvas: Canvas, racers: List<TrailRacer>, split: Boolean, pace: TrailPace? = null) {
        val focus = TrailMapRoute.focus(racers) ?: return
        val width = TrailMapRoute.BOX_X
        val height = TrailMapRoute.BOX_Y
        val scale = if (split) .56f else .92f
        canvas.withSave {
            translate(GameSpace.WIDTH - 38f - width * scale, (if (split) 210f else 92f) + height * scale)
            scale(scale, scale)
            paint.style = Paint.Style.FILL
            paint.color = 0xAC04122A.toInt()
            drawRoundRect(-width, -height, width, height, 40f, 40f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0x596DC4F3
            paint.strokeWidth = 3f
            drawRoundRect(-width, -height, width, height, 40f, 40f, paint)
            stroke(this, track, 21f, 0x3500CAFF)
            stroke(this, track, 12f, 0xFFBFEFFF.toInt())
            stroke(this, track, 6f, 0xFF32739C.toInt())
            skyLeg?.let { stroke(this, it, 9f, 0xFF00EBFF.toInt()) }
            paint.style = Paint.Style.FILL
            paint.color = 0xFF65FFC1.toInt()
            drawCircle(route.x(0f), route.y(0f), 11f, paint)
            paint.color = 0xFFFFCE55.toInt()
            drawCircle(route.x(.5f), route.y(.5f), 8f, paint)
            val endX = route.x(1f)
            val endY = route.y(1f)
            paint.color = Color.WHITE
            drawRect(endX - 2f, endY - 36f, endX + 2f, endY, paint)
            for (i in 0..3) for (j in 0..2) {
                paint.color = if ((i+j)%2 == 0) Color.WHITE else Color.BLACK
                drawRect(endX + i*8f, endY - 36f + j*8f, endX + (i+1)*8f, endY - 28f + j*8f, paint)
            }
            pace?.ghost?.let { ghost ->
                val x = route.x(ghost)
                val y = route.y(ghost)
                paint.style = Paint.Style.STROKE
                paint.color = Color.argb(255 * pace.opacity / 100, 255, 255, 255)
                paint.strokeWidth = 5f
                drawCircle(x, y, 25f, paint)
                drawLine(x - 34f, y, x - 20f, y, paint)
                drawLine(x + 20f, y, x + 34f, y, paint)
                paint.style = Paint.Style.FILL
            }
            route.placeMarkers(racers, focus)
            for (racer in racers) if (racer.running) {
                val slot = racer.slot
                paint.color = racer.character.accent.toInt()
                paint.strokeWidth = 2f
                drawLine(route.anchorsX[slot], route.anchorsY[slot], xs[slot], ys[slot], paint)
            }
            throws(this, racers)
            for (racer in racers) {
                if (!racer.running || racer === focus) continue
                val x = xs[racer.slot]
                val y = ys[racer.slot]
                paint.style = Paint.Style.FILL
                val r = route.radius[racer.slot]
                if (racer.blastProgress < 1f) {
                    val arc = TrailMotion.arc(racer.blastProgress)
                    paint.style = Paint.Style.STROKE
                    paint.color = 0xFFFF871C.toInt()
                    paint.strokeWidth = 5f
                    drawCircle(x, y, r + 4f + 9f * arc, paint)
                    paint.style = Paint.Style.FILL
                }
                if (r < 19f) {
                    paint.color = 0xFF071931.toInt()
                    drawCircle(x, y, r + 1f, paint)
                    paint.color = racer.character.accent.toInt()
                    drawCircle(x, y, r - 2f, paint)
                    continue
                }
                paint.color = 0xFF071931.toInt()
                drawCircle(x, y, r, paint)
                paint.style = Paint.Style.STROKE
                paint.color = racer.character.accent.toInt()
                paint.strokeWidth = 4f
                drawCircle(x, y, r - 2f, paint)
                assets.portrait(racer.character)?.let {
                    portrait.set(x - 16f, y - 16f, x + 16f, y + 16f)
                    drawBitmap(it, null, portrait, paint)
                }
            }
            translate(xs[focus.slot], ys[focus.slot])
            scale(.77f,.77f)
            stroke(this, arrow, 12f, 0xFF06152A.toInt())
            stroke(this, arrow, 7f, Color.WHITE)
            paint.style = Paint.Style.FILL
            paint.color = focus.character.accent.toInt()
            drawPath(arrow, paint)
        }
    }

    private fun stroke(canvas: Canvas, path: Path, width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private fun throws(canvas: Canvas, racers: List<TrailRacer>) {
        fun shot(from: Int, to: Int, t: Float, kind: TrailThrow) {
            if (t >= 1f || racers.none { it.running && it.slot == from }) return
            val x = xs[from] + t * (xs[to] - xs[from])
            val y = ys[from] + t * (ys[to] - ys[from]) - 112f * t * (1f - t)
            paint.color = kind.accentColor
            paint.strokeWidth = 4f
            paint.style = Paint.Style.STROKE
            canvas.drawLine(xs[from], ys[from], x, y, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x, y, 9f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, 5f, paint)
        }
        for (racer in racers) if (racer.running) when (racer) {
            is TrailRun -> for (it in racer.trail.incoming) shot(it.by, racer.slot, it.flown, it.kind)
            is TrailFlightRun -> racer.moves.incoming?.let { shot(it.by, racer.slot, it.progress, it.kind) }
        }
    }
}
