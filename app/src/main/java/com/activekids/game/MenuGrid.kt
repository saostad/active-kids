package com.activekids.game

import android.graphics.RectF
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.shoulderCenter
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.floor

/**
 * The app-store game picker: every game as a card in a three-row grid, filled column by column, with three columns on
 * screen at a time. Holding the left or right arm out scrolls one column at a time, so a kid only ever chooses among
 * the nine cards they can see.
 */
internal object MenuGrid {
    enum class Page(val count: Int) {
        GAMES(GameKind.entries.size), WORLDS(TrailZone.entries.size), RUNNERS(TrailCharacter.entries.size)
    }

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
    fun indexAt(column: Int, row: Int, total: Int): Int? {
        if (row !in 0 until ROWS) return null
        val resolved = if (canScroll(total)) wrappedColumn(column, total) else column
        return (resolved * ROWS + row).takeIf { it in 0 until total }
    }

    fun gameAt(column: Int, row: Int) = indexAt(column, row, GameKind.entries.size)?.let { GameKind.entries[it] }
    fun indexInCell(firstColumn: Int, cell: Int, total: Int): Int? =
        if (cell !in 0 until CELLS) null else indexAt(firstColumn + cell % VISIBLE_COLUMNS, cell / VISIBLE_COLUMNS, total)

    fun gameInCell(firstColumn: Int, cell: Int): GameKind? =
        indexInCell(firstColumn, cell, GameKind.entries.size)?.let { GameKind.entries[it] }

    fun worldInCell(firstColumn: Int, cell: Int): TrailZone? =
        indexInCell(firstColumn, cell, TrailZone.entries.size)?.let { TrailZone.entries[it] }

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
    fun gameAtPoint(scroll: Float, x: Float, y: Float): GameKind? =
        indexAtPoint(scroll, x, y, GameKind.entries.size)?.let { GameKind.entries[it] }

    fun worldAtPoint(scroll: Float, x: Float, y: Float): TrailZone? =
        indexAtPoint(scroll, x, y, TrailZone.entries.size)?.let { TrailZone.entries[it] }

    fun indexAtPoint(scroll: Float, x: Float, y: Float, total: Int): Int? {
        if (x < LEFT || x > GameSpace.WIDTH - LEFT || y < TOP || y > BOTTOM) return null
        val gridX = x - LEFT + scroll * COLUMN_PITCH
        val gridY = y - TOP
        val column = floor(gridX / COLUMN_PITCH).toInt()
        val row = floor(gridY / ROW_PITCH).toInt()
        if (gridX - column * COLUMN_PITCH > CARD_WIDTH || gridY - row * ROW_PITCH > CARD_HEIGHT) return null
        return indexAt(column, row, total)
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
    val aimToleranceFraction: Float = AppSettings().menuGridAimTolerancePercent / 100f,
)

/**
 * The player in the middle can preview a target immediately. Resting their hands or deliberately
 * pointing to a different card enables selection. A carried-over hand cannot open a card by itself.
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

    private var lastFrameMs: Long? = null
    private var controllerSeenMs = 0L
    private var pointingLeft: Boolean? = null
    private var entryAim: Point? = null
    private var entryCell: Int? = null
    private var heldMs = 0L
    private var neutralHeldMs: Long? = null
    private var scrollHeldMs = 0L
    private var scrollCooldownUntilMs = 0L
    private var lastScrolledDir = 0

    fun reset() {
        controller = null
        armed = false
        lastFrameMs = null
        clearPoint()
        clearScroll(clearCooldown = true)
    }

    fun advance(candidates: List<GridCandidate>, frameMs: Long, tuning: GridTuning): GridCommand? {
        val last = lastFrameMs
        if (last != null && frameMs <= last) return null
        if (controller != null && frameMs - controllerSeenMs > tuning.gapMs) reset()
        lastFrameMs = frameMs

        // During a short tracking gap the same person keeps the ring, but earns no hold time.
        // Never give an in-progress selection to another person walking through the centre.
        val chosen = candidates.asSequence().filter {
            (controller == null || it.trackId == controller) && it.distanceFromCenter <= tuning.centerRadius &&
                (it.pose.left.hand != null || it.pose.right.hand != null)
        }.minByOrNull { it.distanceFromCenter } ?: return null
        val pose = chosen.pose
        val torso = pose.torsoHeight
        if (torso <= 0f) return null
        val elapsed = if (controller != null && controllerSeenMs == last) frameMs - controllerSeenMs else 0L
        controller = chosen.trackId
        val restY = pose.hipCenter.y - tuning.rowFraction * torso
        val left = pose.left.hand?.takeIf { it.y < restY }
        val right = pose.right.hand?.takeIf { it.y < restY }
        if (left == null && right == null) {
            // One obscured pointing wrist and one relaxed wrist are not a confirmed hands-down pose.
            if ((pointingLeft == true || scrollDirection < 0) && pose.left.hand == null ||
                (pointingLeft == false || scrollDirection > 0) && pose.right.hand == null
            ) return null
            controllerSeenMs = frameMs
            val rested = neutralHeldMs?.plus(elapsed) ?: 0L
            neutralHeldMs = rested
            if (rested >= tuning.neutralMs) {
                armed = true
                clearPoint()
                clearScroll(clearCooldown = true)
            }
            return null
        }

        controllerSeenMs = frameMs
        val heldDelta = if (neutralHeldMs == null) elapsed else 0L
        neutralHeldMs = null
        val useLeft = when {
            left == null -> false
            right == null -> true
            else -> pointingLeft ?: (left.y <= right.y)
        }
        val arm = if (useLeft) pose.left else pose.right
        val wrist = arm.hand ?: return null
        val sameHand = pointingLeft == useLeft
        val previous = cell.takeIf { sameHand }
        val dx = (wrist.x - arm.shoulder.x) / torso
        val dy = (wrist.y - arm.shoulder.y) / torso
        val margin = tuning.aimToleranceFraction
        val row = band(dy, -tuning.rowFraction, tuning.rowFraction, previous?.div(MenuGrid.VISIBLE_COLUMNS), margin)
        // The centre always includes the chest, even if the shoulders are wider than the centre band.
        val mid = (pose.shoulderCenter.x - arm.shoulder.x) / torso
        val column = band(
            dx, minOf(-tuning.columnFraction, mid - margin), maxOf(tuning.columnFraction, mid + margin),
            previous?.rem(MenuGrid.VISIBLE_COLUMNS), margin,
        )
        val pointed = row * MenuGrid.VISIBLE_COLUMNS + column

        // Only a full, level outward reach scrolls. A diagonal reach belongs to a corner card.
        val dir = if (useLeft) -1 else 1
        val reach = maxOf(tuning.scrollReachFraction, tuning.columnFraction + margin)
        val alreadyScrolling = scrollDirection == dir
        val threshold = when {
            alreadyScrolling -> reach - margin
            previous == pointed -> reach + margin
            else -> reach
        }
        val canScroll = if (useLeft) tuning.canScrollLeft else tuning.canScrollRight
        val bothOut = left != null && right != null && pose.left.shoulder.x - left.x >= reach * torso &&
            right.x - pose.right.shoulder.x >= reach * torso
        if (bothOut) {
            clearPoint()
            clearScroll(clearCooldown = true)
            return null
        }
        val level = row == 1 || (alreadyScrolling && abs(dy) <= tuning.rowFraction + margin)
        if (canScroll && level && dx * dir >= threshold) {
            clearPoint()
            return scroll(dir, wrist, frameMs, heldDelta, tuning)
        }

        clearScroll(clearCooldown = false)
        val wasArmed = armed
        if (!armed) {
            // A new, deliberate point also works when lowered wrists were outside the camera.
            val origin = entryAim
            if (!sameHand || origin == null) {
                entryAim = Point(dx, dy)
                entryCell = pointed
            } else if (entryCell != pointed &&
                (abs(dx - origin.x) >= tuning.columnFraction || abs(dy - origin.y) >= tuning.rowFraction)
            ) {
                armed = true
            }
        }
        pointingLeft = useLeft
        cell = pointed
        hand = wrist
        heldMs = if (wasArmed && previous == pointed) heldMs + heldDelta else 0L
        progress = (heldMs.toFloat() / tuning.holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (progress < 1f) return null
        armed = false
        clearPoint()
        return GridCommand.Pick(pointed, chosen.trackId)
    }

    /** Stay on the highlighted side of a boundary until the hand clearly crosses it. */
    private fun band(offset: Float, low: Float, high: Float, previous: Int?, margin: Float): Int {
        val left = when (previous) {
            0 -> low + margin
            1 -> low - margin
            else -> low
        }
        val right = when (previous) {
            2 -> high - margin
            1 -> high + margin
            else -> high
        }
        return when {
            offset < left -> 0
            offset > right -> 2
            else -> 1
        }
    }

    private fun scroll(dir: Int, wrist: Point, frameMs: Long, elapsed: Long, tuning: GridTuning): GridCommand? {
        if (dir != lastScrolledDir) scrollCooldownUntilMs = 0L
        val continuing = scrollDirection == dir && armed && frameMs >= scrollCooldownUntilMs
        scrollHeldMs = if (continuing) scrollHeldMs + elapsed else 0L
        scrollDirection = dir
        scrollHand = wrist
        scrollProgress = (scrollHeldMs.toFloat() / tuning.scrollHoldMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (scrollProgress < 1f) return null
        lastScrolledDir = dir
        scrollCooldownUntilMs = frameMs + tuning.scrollCooldownMs
        scrollHeldMs = 0L
        scrollProgress = 0f
        return GridCommand.Scroll(dir)
    }

    fun clearPoint() {
        cell = null
        hand = null
        pointingLeft = null
        entryAim = null
        entryCell = null
        heldMs = 0L
        progress = 0f
        neutralHeldMs = null
    }

    private fun clearScroll(clearCooldown: Boolean) {
        scrollDirection = 0
        scrollProgress = 0f
        scrollHand = null
        scrollHeldMs = 0L
        if (clearCooldown) {
            scrollCooldownUntilMs = 0L
            lastScrolledDir = 0
        }
    }
}
