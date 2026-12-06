package com.activekids.game

import android.graphics.RectF
import com.activekids.game.motion.DuckControls
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.shoulderCenter
import kotlin.math.abs

/**
 * The app-store game picker: every game as a card in a three-row grid, filled column by column, with three columns on
 * screen at a time. Swiping moves the grid one column, so a kid only ever chooses among the nine cards they can see.
 */
internal object MenuGrid {
    const val ROWS = 3
    const val VISIBLE_COLUMNS = 3
    const val CELLS = ROWS * VISIBLE_COLUMNS

    const val CARD_WIDTH = 520f
    const val IMAGE_HEIGHT = 222f
    const val NAME_HEIGHT = 50f
    const val CARD_HEIGHT = IMAGE_HEIGHT + NAME_HEIGHT
    const val COLUMN_GAP = 40f
    const val ROW_GAP = 16f
    const val TOP = 128f
    const val COLUMN_PITCH = CARD_WIDTH + COLUMN_GAP
    const val ROW_PITCH = CARD_HEIGHT + ROW_GAP
    val LEFT = (GameSpace.WIDTH - (VISIBLE_COLUMNS * CARD_WIDTH + (VISIBLE_COLUMNS - 1) * COLUMN_GAP)) / 2f
    val BOTTOM = TOP + ROWS * CARD_HEIGHT + (ROWS - 1) * ROW_GAP

    /** Touch targets for the scroll arrows in the side margins. */
    val LEFT_ARROW = RectF(10f, TOP + ROW_PITCH - 40f, LEFT - 10f, TOP + ROW_PITCH + CARD_HEIGHT + 40f)
    val RIGHT_ARROW = RectF(GameSpace.WIDTH - LEFT + 10f, LEFT_ARROW.top, GameSpace.WIDTH - 10f, LEFT_ARROW.bottom)

    fun columnCount(total: Int = GameKind.entries.size) = (total + ROWS - 1) / ROWS

    fun maxFirstColumn(total: Int = GameKind.entries.size) = (columnCount(total) - VISIBLE_COLUMNS).coerceAtLeast(0)

    fun columnOf(kind: GameKind) = kind.ordinal / ROWS

    /** The game in grid [column] (counted from the first game) and [row], or null past the last game. */
    fun gameAt(column: Int, row: Int): GameKind? =
        if (column < 0 || row !in 0 until ROWS) null else GameKind.entries.getOrNull(column * ROWS + row)

    /** The game on screen in [cell] (0..8, row by row) when the grid starts at [firstColumn]. */
    fun gameInCell(firstColumn: Int, cell: Int): GameKind? =
        if (cell !in 0 until CELLS) null else gameAt(firstColumn + cell % VISIBLE_COLUMNS, cell / VISIBLE_COLUMNS)

    /** The first column that keeps [current] where it is when [kind] is already on screen, or scrolls just enough. */
    fun firstColumnShowing(kind: GameKind, current: Int): Int {
        val column = columnOf(kind)
        val first = when {
            column < current -> column
            column >= current + VISIBLE_COLUMNS -> column - VISIBLE_COLUMNS + 1
            else -> current
        }
        return first.coerceIn(0, maxFirstColumn())
    }

    /** The card for on-screen column [visibleColumn] (fractional while the grid slides) and [row]. */
    fun cardRect(visibleColumn: Float, row: Int, out: RectF): RectF {
        val left = LEFT + visibleColumn * COLUMN_PITCH
        val top = TOP + row * ROW_PITCH
        out.set(left, top, left + CARD_WIDTH, top + CARD_HEIGHT)
        return out
    }

    /** Hit-test the same fractional column offset the view last painted, including a swipe in progress. */
    fun gameAtPoint(scroll: Float, x: Float, y: Float): GameKind? {
        if (x < LEFT || x > GameSpace.WIDTH - LEFT || y < TOP || y > BOTTOM) return null
        val gridX = x - LEFT + scroll * COLUMN_PITCH
        val gridY = y - TOP
        val column = (gridX / COLUMN_PITCH).toInt()
        val row = (gridY / ROW_PITCH).toInt()
        if (gridX - column * COLUMN_PITCH > CARD_WIDTH || gridY - row * ROW_PITCH > CARD_HEIGHT) return null
        return gameAt(column, row)
    }

}

internal data class GridCandidate(val trackId: Int, val pose: MotionPose, val distanceFromCenter: Float)

internal sealed interface GridCommand {
    /** The controller held their point on [cell] for the full hold time. */
    data class Pick(val cell: Int, val trackId: Int) : GridCommand

    /** A swipe: +1 shows the next column (hand swept left, like a tablet), -1 the previous one. */
    data class Scroll(val columns: Int) : GridCommand
}

/** The Settings values the grid gestures read, gathered once per frame. */
internal data class GridTuning(
    val columnFraction: Float,
    val rowFraction: Float,
    val holdMs: Long,
    val gapMs: Long,
    val neutralMs: Long,
    val centerRadius: Float,
    val swipeFraction: Float,
    val swipeMs: Long,
    val swipeCooldownMs: Long,
)

/**
 * Hands-free control of the game grid. The player nearest the centre points at a card the way Duck Pond aims (the
 * direction of the pointing hand from its shoulder picks one of nine cells); holding the point fills a ring and opens
 * the game. A quick sideways sweep of a raised hand scrolls one column instead. Hands must be lowered once before the
 * first pick, so a hand still raised from the previous screen never opens a game by accident.
 */
internal class MenuGridPointer {
    var controller: Int? = null
        private set
    /** The cell the controller is pointing at, for the highlight. */
    var cell: Int? = null
        private set
    var progress = 0f
        private set
    var armed = false
        private set
    /** The pointing hand in menu space (mirrored, like the player's reflection), for the aim beam. */
    var hand: Point? = null
        private set

    private var controls: DuckControls? = null
    private var controlsKey: Pair<Float, Float>? = null
    private val swipe = MenuSwipeDetector()
    private var lastFrameMs: Long? = null
    private var controllerSeenMs = 0L
    private var dwellCell: Int? = null
    private var heldMs = 0L
    private var neutralSinceMs: Long? = null

    fun reset() {
        controller = null
        armed = false
        controls = null
        lastFrameMs = null
        swipe.reset()
        clearPoint()
    }

    fun advance(candidates: List<GridCandidate>, frameMs: Long, tuning: GridTuning): GridCommand? {
        val last = lastFrameMs
        if (last != null && frameMs <= last) return null
        if (last != null && frameMs - last > tuning.gapMs) reset()
        val elapsed = lastFrameMs?.let { frameMs - it } ?: 0L
        lastFrameMs = frameMs

        val inZone = candidates.filter { it.distanceFromCenter <= tuning.centerRadius }
        val chosen = inZone.firstOrNull { it.trackId == controller } ?: inZone.minByOrNull { it.distanceFromCenter }
        if (chosen == null) {
            clearPoint()
            if (controller != null && frameMs - controllerSeenMs > tuning.gapMs) {
                controller = null
                armed = false
                swipe.reset()
            }
            return null
        }
        if (chosen.trackId != controller) {
            controller = chosen.trackId
            armed = false
            controls = null
            swipe.reset()
            clearPoint()
        }
        controllerSeenMs = frameMs

        val key = tuning.columnFraction to tuning.rowFraction
        val aim = controls?.takeIf { controlsKey == key }
            ?: DuckControls(tuning.columnFraction, tuning.rowFraction, 0f, 0f).also { controls = it; controlsKey = key }
        aim.update(chosen.pose, aimOnly = true)
        if (chosen.pose.left.hand == null && chosen.pose.right.hand == null) {
            clearPoint()
            swipe.reset()
            return null
        }
        // Relaxed wrists often sit just above the hips. This space lets a child read the cards hands down.
        val handAtRest = aim.pointingHand?.let { hand ->
            hand.y >= chosen.pose.hipCenter.y - tuning.rowFraction * chosen.pose.torsoHeight &&
                abs(aim.horizontalReach ?: 0f) <= tuning.columnFraction
        } == true
        val pointed = aim.aim.takeUnless { handAtRest }

        val scroll = swipe.advance(chosen.pose, frameMs, tuning.swipeFraction, tuning.swipeMs, tuning.swipeCooldownMs)
        if (scroll != 0) {
            clearPoint()
            return GridCommand.Scroll(scroll)
        }

        if (pointed == null) {
            val since = neutralSinceMs ?: frameMs.also { neutralSinceMs = it }
            // A short gap is tracking flicker: keep the hold. A real pause lowers the hands and arms the grid.
            if (frameMs - since >= tuning.neutralMs) {
                armed = true
                clearPoint()
            }
            return null
        }
        neutralSinceMs = null
        cell = pointed
        hand = aim.pointingHand
        if (!armed || swipe.cooling(frameMs)) {
            dwellCell = null
            heldMs = 0L
            progress = 0f
            return null
        }
        if (pointed != dwellCell) {
            dwellCell = pointed
            heldMs = 0L
        } else {
            heldMs += elapsed
        }
        progress = (heldMs.toFloat() / tuning.holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (progress < 1f) return null
        armed = false
        clearPoint()
        return GridCommand.Pick(pointed, chosen.trackId)
    }

    fun clearPoint() {
        cell = null
        hand = null
        dwellCell = null
        heldMs = 0L
        progress = 0f
        neutralSinceMs = null
    }

}

/**
 * Spots a quick sideways sweep of a raised hand, measured from the shoulders so walking sideways doesn't count. One
 * swipe scrolls one column, then the detector rests so the hand swinging back doesn't scroll the grid back again.
 */
internal class MenuSwipeDetector {
    private class Sample(val t: Long, val x: Float, val y: Float)

    private val hands = arrayOf(ArrayDeque<Sample>(), ArrayDeque<Sample>())
    private var cooldownUntilMs = 0L

    fun reset() {
        hands.forEach { it.clear() }
        cooldownUntilMs = 0L
    }

    fun cooling(frameMs: Long) = frameMs < cooldownUntilMs

    /** +1 when a hand swept left (show the next column), -1 when it swept right, 0 otherwise. */
    fun advance(pose: MotionPose, frameMs: Long, distanceFraction: Float, windowMs: Long, cooldownMs: Long): Int {
        val torso = pose.torsoHeight
        if (torso <= 1f) return 0
        if (cooling(frameMs)) {
            hands.forEach { it.clear() }
            return 0
        }
        val center = pose.shoulderCenter
        var result = 0
        for ((index, hand) in listOf(pose.left.hand, pose.right.hand).withIndex()) {
            val samples = hands[index]
            // Only a raised hand swipes: arms swinging at the sides while walking never scroll.
            if (hand == null || hand.y >= pose.hipCenter.y) {
                samples.clear()
                continue
            }
            samples.addLast(Sample(frameMs, (hand.x - center.x) / torso, (hand.y - center.y) / torso))
            while (frameMs - samples.first().t > windowMs) samples.removeFirst()
            if (result != 0) continue
            val now = samples.last()
            for (start in samples) {
                val dx = now.x - start.x
                val dy = now.y - start.y
                if (abs(dx) >= distanceFraction && abs(dy) < abs(dx)) {
                    result = if (dx < 0f) 1 else -1
                    break
                }
            }
        }
        if (result != 0) {
            cooldownUntilMs = frameMs + cooldownMs
            hands.forEach { it.clear() }
        }
        return result
    }

}
