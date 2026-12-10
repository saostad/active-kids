package com.activekids.game

import android.graphics.RectF
import com.activekids.game.motion.DuckControls
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import kotlin.math.abs
import kotlin.math.floor

/**
 * The app-store game picker: every game as a card in a three-row grid, filled column by column, with three columns on
 * screen at a time. Holding the left or right arm out scrolls one column at a time, so a kid only ever chooses among
 * the nine cards they can see.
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

    fun canScroll(total: Int = GameKind.entries.size) = columnCount(total) > VISIBLE_COLUMNS

    fun maxFirstColumn(total: Int = GameKind.entries.size) = (columnCount(total) - VISIBLE_COLUMNS).coerceAtLeast(0)

    fun wrappedColumn(column: Int, total: Int = GameKind.entries.size): Int {
        val count = columnCount(total)
        return if (count <= 0) 0 else column.mod(count)
    }

    fun columnOf(kind: GameKind) = kind.ordinal / ROWS

    /** The game in grid [column] and [row], wrapping infinitely when there are more than [VISIBLE_COLUMNS] columns. */
    fun gameAt(column: Int, row: Int): GameKind? {
        if (row !in 0 until ROWS) return null
        val count = columnCount()
        if (count <= 0) return null
        val resolved = if (canScroll()) column.mod(count) else column
        return if (resolved !in 0 until count) null else GameKind.entries.getOrNull(resolved * ROWS + row)
    }

    /** The game on screen in [cell] (0..8, row by row) when the grid starts at [firstColumn]. */
    fun gameInCell(firstColumn: Int, cell: Int): GameKind? =
        if (cell !in 0 until CELLS) null else gameAt(firstColumn + cell % VISIBLE_COLUMNS, cell / VISIBLE_COLUMNS)

    /**
     * The virtual first column nearest to [current] that shows [kind] on screen, keeping [current] unchanged when
     * [kind] is already visible and wrapping across the loop ends when that is shorter.
     */
    fun firstColumnShowing(kind: GameKind, current: Int): Int {
        if (!canScroll()) return 0
        val count = columnCount()
        val offset = (columnOf(kind) - current).mod(count)
        if (offset < VISIBLE_COLUMNS) return current
        val stepsRight = offset - (VISIBLE_COLUMNS - 1)
        val stepsLeft = count - offset
        return if (stepsLeft < stepsRight) current - stepsLeft else current + stepsRight
    }

    /** The card for on-screen column [visibleColumn] (fractional while the grid slides) and [row]. */
    fun cardRect(visibleColumn: Float, row: Int, out: RectF): RectF {
        val left = LEFT + visibleColumn * COLUMN_PITCH
        val top = TOP + row * ROW_PITCH
        out.set(left, top, left + CARD_WIDTH, top + CARD_HEIGHT)
        return out
    }

    /** Hit-test the same fractional column offset the view last painted, including a scroll slide in progress. */
    fun gameAtPoint(scroll: Float, x: Float, y: Float): GameKind? {
        if (x < LEFT || x > GameSpace.WIDTH - LEFT || y < TOP || y > BOTTOM) return null
        val gridX = x - LEFT + scroll * COLUMN_PITCH
        val gridY = y - TOP
        val column = floor(gridX / COLUMN_PITCH).toInt()
        val row = floor(gridY / ROW_PITCH).toInt()
        if (gridX - column * COLUMN_PITCH > CARD_WIDTH || gridY - row * ROW_PITCH > CARD_HEIGHT) return null
        return gameAt(column, row)
    }

}

internal data class GridCandidate(val trackId: Int, val pose: MotionPose, val distanceFromCenter: Float)

internal sealed interface GridCommand {
    /** The controller held their point on [cell] for the full hold time. */
    data class Pick(val cell: Int, val trackId: Int) : GridCommand

    /** A side-arm hold: +1 shows the next column (right arm held out), -1 the previous one (left arm held out). */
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
    val scrollReachFraction: Float = 0.74f,
    val scrollHoldMs: Long = 750L,
    val scrollCooldownMs: Long = 450L,
    val canScrollLeft: Boolean = true,
    val canScrollRight: Boolean = true,
)

/**
 * Hands-free control of the game grid. The player nearest the centre points at a card the way Duck Pond aims (the
 * direction of the pointing hand from its shoulder picks one of nine cells); holding the point fills a ring and opens
 * the game. Holding the left arm out scrolls left (-1) and holding the right arm out scrolls right (+1), filling a
 * ring on the matching side arrow and repeating smoothly while held. Hands must be lowered once before the first
 * action, so a hand still raised from the previous screen never opens or scrolls by accident.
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
    /** -1 while holding left arm out to scroll left, +1 while holding right arm out to scroll right, 0 otherwise. */
    var scrollDirection = 0
        private set
    /** Fill progress (0..1) of the active left/right side-arm scroll hold. */
    var scrollProgress = 0f
        private set
    /** Hand position in menu space while holding out to scroll, for drawing the aim beam to the arrow. */
    var scrollHand: Point? = null
        private set

    private var controls: DuckControls? = null
    private var controlsKey: Pair<Float, Float>? = null
    private var lastFrameMs: Long? = null
    private var controllerSeenMs = 0L
    private var dwellCell: Int? = null
    private var heldMs = 0L
    private var neutralSinceMs: Long? = null
    private var scrollHeldMs = 0L
    private var scrollFlickerSinceMs: Long? = null
    private var scrollCooldownUntilMs = 0L
    private var lastScrolledDir = 0

    fun reset() {
        controller = null
        armed = false
        controls = null
        lastFrameMs = null
        clearPoint()
        clearScroll(clearCooldown = true)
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
            clearScroll(clearCooldown = false)
            if (controller != null && frameMs - controllerSeenMs > tuning.gapMs) {
                controller = null
                armed = false
                clearScroll(clearCooldown = true)
            }
            return null
        }
        if (chosen.trackId != controller) {
            controller = chosen.trackId
            armed = false
            controls = null
            clearPoint()
            clearScroll(clearCooldown = true)
        }
        controllerSeenMs = frameMs

        val key = tuning.columnFraction to tuning.rowFraction
        val aim = controls?.takeIf { controlsKey == key }
            ?: DuckControls(tuning.columnFraction, tuning.rowFraction, 0f, 0f).also { controls = it; controlsKey = key }
        aim.update(chosen.pose, aimOnly = true)
        if (chosen.pose.left.hand == null && chosen.pose.right.hand == null) {
            clearPoint()
            clearScroll(clearCooldown = false)
            return null
        }

        // Check hold-arm-left / hold-arm-right scrolling first so full horizontal arm extension scrolls reliably.
        val sideHold = detectSideScrollHold(chosen.pose, tuning, scrollDirection)
        if (sideHold != null) {
            val (dir, holdHand) = sideHold
            clearPoint()
            if (!armed) {
                scrollDirection = dir
                scrollHand = holdHand
                scrollHeldMs = 0L
                scrollProgress = 0f
                return null
            }
            if (dir != lastScrolledDir) {
                scrollCooldownUntilMs = 0L
                lastScrolledDir = 0
            }
            if (frameMs < scrollCooldownUntilMs) {
                scrollDirection = dir
                scrollHand = holdHand
                scrollHeldMs = 0L
                scrollProgress = 0f
                return null
            }
            if (dir != scrollDirection) {
                scrollDirection = dir
                scrollHeldMs = 0L
                scrollFlickerSinceMs = null
            } else if (scrollFlickerSinceMs != null) {
                scrollFlickerSinceMs = null
            } else {
                scrollHeldMs += elapsed
            }
            scrollHand = holdHand
            scrollProgress = (scrollHeldMs.toFloat() / tuning.scrollHoldMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            if (scrollProgress < 1f) return null
            lastScrolledDir = dir
            scrollCooldownUntilMs = frameMs + tuning.scrollCooldownMs
            scrollHeldMs = 0L
            scrollProgress = 0f
            return GridCommand.Scroll(dir)
        }

        // Relaxed wrists often sit just above the hips. This space lets a child read the cards hands down.
        val handAtRest = aim.pointingHand?.let { hand ->
            hand.y >= chosen.pose.hipCenter.y - tuning.rowFraction * chosen.pose.torsoHeight &&
                abs(aim.horizontalReach ?: 0f) <= tuning.columnFraction
        } == true
        val pointed = aim.aim.takeUnless { handAtRest }

        if (pointed == null) {
            if (scrollDirection != 0 && armed) {
                val since = scrollFlickerSinceMs ?: frameMs.also { scrollFlickerSinceMs = it }
                if (frameMs - since <= minOf(SCROLL_FLICKER_GRACE_MS, tuning.gapMs)) {
                    return null
                }
            }
            clearScroll(clearCooldown = true)
            val since = neutralSinceMs ?: frameMs.also { neutralSinceMs = it }
            // A short gap is tracking flicker: keep the hold. A real pause lowers the hands and arms the grid.
            if (frameMs - since >= tuning.neutralMs) {
                armed = true
                clearPoint()
            }
            return null
        }

        clearScroll(clearCooldown = false)
        neutralSinceMs = null
        cell = pointed
        hand = aim.pointingHand
        if (!armed) {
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

    /**
     * Detects a sustained sideways arm extension to scroll the game grid:
     * left arm stretched straight out left -> -1 (previous column),
     * right arm stretched straight out right -> +1 (next column).
     * Requires reach beyond the normal card-pointing band and roughly shoulder-level height so pointing at
     * top/bottom or inner cards never triggers an accidental scroll.
     */
    private fun detectSideScrollHold(
        pose: MotionPose,
        tuning: GridTuning,
        activeDir: Int,
    ): Pair<Int, Point>? {
        val torso = pose.torsoHeight
        if (torso <= 1f) return null
        val enterReach = maxOf(tuning.scrollReachFraction, tuning.columnFraction + 0.22f) * torso
        val leftThreshold = if (activeDir == -1) enterReach * HYSTERESIS_FACTOR else enterReach
        val rightThreshold = if (activeDir == 1) enterReach * HYSTERESIS_FACTOR else enterReach
        val upLimit = maxOf(tuning.rowFraction, 0.36f) * torso
        val downLimit = maxOf(tuning.rowFraction + 0.14f, 0.48f) * torso
        val leftUp = if (activeDir == -1) upLimit * 1.22f else upLimit
        val leftDown = if (activeDir == -1) downLimit * 1.20f else downLimit
        val rightUp = if (activeDir == 1) upLimit * 1.22f else upLimit
        val rightDown = if (activeDir == 1) downLimit * 1.20f else downLimit

        val lh = pose.left.hand
        val rh = pose.right.hand
        val leftOut = lh != null &&
            (pose.left.shoulder.x - lh.x) >= leftThreshold &&
            lh.y >= pose.left.shoulder.y - leftUp &&
            lh.y <= pose.left.shoulder.y + leftDown
        val rightOut = rh != null &&
            (rh.x - pose.right.shoulder.x) >= rightThreshold &&
            rh.y >= pose.right.shoulder.y - rightUp &&
            rh.y <= pose.right.shoulder.y + rightDown

        // Both arms out (T-pose) is ambiguous: do not scroll.
        if (leftOut && rightOut) return null
        if (leftOut && tuning.canScrollLeft) return -1 to lh
        if (rightOut && tuning.canScrollRight) return 1 to rh
        return null
    }

    fun clearPoint() {
        cell = null
        hand = null
        dwellCell = null
        heldMs = 0L
        progress = 0f
        neutralSinceMs = null
    }

    private fun clearScroll(clearCooldown: Boolean) {
        scrollDirection = 0
        scrollProgress = 0f
        scrollHand = null
        scrollHeldMs = 0L
        scrollFlickerSinceMs = null
        if (clearCooldown) {
            scrollCooldownUntilMs = 0L
            lastScrolledDir = 0
        }
    }

    companion object {
        private const val HYSTERESIS_FACTOR = 0.78f
        private const val SCROLL_FLICKER_GRACE_MS = 180L
    }
}
