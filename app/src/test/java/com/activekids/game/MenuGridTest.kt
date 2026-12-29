package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.TrailCharacter
import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGridTest {
    private val tuning = GridTuning(
        columnFraction = 0.38f, rowFraction = 0.28f, holdMs = 1200L, neutralMs = 220L, gapMs = 450L, centerRadius = 384f,
        scrollReachFraction = 0.74f, scrollHoldMs = 750L, scrollCooldownMs = 450L,
    )
    private val pointer = MenuGridPointer()

    // Shoulders at y=400, hips at y=700: torso 300. Screen-left arm first.
    private fun pose(left: Point?, right: Point?, shift: Float = 0f) = MotionPose(
        Arm(Point(900f + shift, 400f), left?.let { Point(it.x + shift, it.y) }),
        Arm(Point(1020f + shift, 400f), right?.let { Point(it.x + shift, it.y) }),
        Point(960f + shift, 700f), 300f,
    )

    private val handsDown = pose(Point(900f, 760f), Point(1020f, 760f))
    /** Right hand up and out: well past the column band and above the row band, so the top-right card. */
    private val pointTopRight = pose(Point(900f, 760f), Point(1240f, 250f))
    /** Right hand up and in front of its shoulder: the top-middle card. */
    private val pointTopMiddle = pose(Point(900f, 760f), Point(1030f, 250f))

    private fun frame(time: Long, pose: MotionPose, distance: Float = 0f, trackId: Int = 7, customTuning: GridTuning = tuning) =
        pointer.advance(listOf(GridCandidate(trackId, pose, distance)), time, customTuning)

    private fun arm(until: Long = 300L) {
        for (t in 0L..until step 50L) assertNull(frame(t, handsDown))
    }

    @Test
    fun gamesFillTheGridColumnByColumnAndWrapInfinitelyInBothDirections() {
        val games = GameKind.entries
        val cols = MenuGrid.columnCount()
        assertTrue(MenuGrid.canScroll())
        assertTrue(!MenuGrid.canScroll(MenuGrid.CELLS))
        assertEquals(games[0], MenuGrid.gameInCell(0, 0))
        assertEquals(games[1], MenuGrid.gameInCell(0, 3))
        assertEquals(games[2], MenuGrid.gameInCell(0, 6))
        assertEquals(games[3], MenuGrid.gameInCell(0, 1))
        assertEquals(games[MenuGrid.ROWS + 1], MenuGrid.gameInCell(1, 3))
        // Scrolling left from column 0 immediately wraps to the last column!
        assertEquals(MenuGrid.gameAt(cols - 1, 0), MenuGrid.gameInCell(-1, 0))
        assertEquals(games[0], MenuGrid.gameInCell(-1, 1))
        assertEquals(MenuGrid.gameAt(cols - 2, 0), MenuGrid.gameInCell(-2, 0))
        // Scrolling right past the last column wraps back to column 0!
        assertEquals(games[0], MenuGrid.gameInCell(cols, 0))
        assertEquals(games[0], MenuGrid.gameInCell(cols - 1, 1))
        // Every game appears exactly once across one full loop of columns.
        val seen = (0 until cols).flatMap { col -> (0 until MenuGrid.ROWS).mapNotNull { MenuGrid.gameAt(col, it) } }
        assertEquals(games.toList(), seen)
        assertNull(MenuGrid.gameInCell(0, 9))
    }

    @Test
    fun choosingAGameOffScreenTakesTheShortestCircularScroll() {
        val last = GameKind.entries.last()
        // From column 0 (showing 0, 1, 2), the last column wraps in 1 step left (-1) instead of 4 steps right.
        assertEquals(-1, MenuGrid.firstColumnShowing(last, 0))
        val lastRowCell = (last.ordinal % MenuGrid.ROWS) * MenuGrid.VISIBLE_COLUMNS
        assertEquals(last, MenuGrid.gameInCell(-1, lastRowCell))
        // Columns 1..3 are on screen: a game in column 3 stays put, one in column 4 scrolls right by one.
        assertEquals(1, MenuGrid.firstColumnShowing(MenuGrid.gameAt(3, 0)!!, 1))
        assertEquals(2, MenuGrid.firstColumnShowing(MenuGrid.gameAt(4, 2)!!, 1))
        assertEquals(1, MenuGrid.firstColumnShowing(MenuGrid.gameAt(1, 1)!!, 1))
        // From the last non-wrapping window (showing cols-3, cols-2, cols-1), column 0 is 1 step right.
        val lastWindow = MenuGrid.columnCount() - MenuGrid.VISIBLE_COLUMNS
        assertEquals(lastWindow + 1, MenuGrid.firstColumnShowing(GameKind.entries.first(), lastWindow))
        assertEquals(GameKind.entries.first(), MenuGrid.gameInCell(lastWindow + 1, 2))
        // Already visible across a negative wrap stays put.
        assertEquals(-1, MenuGrid.firstColumnShowing(last, -1))
        assertEquals(-1, MenuGrid.firstColumnShowing(GameKind.entries.first(), -1))
    }

    @Test
    fun tapsLandOnTheCardUnderTheFingerAcrossPositiveAndNegativeScrolls() {
        val l = MenuGrid.LEFT
        assertEquals(GameKind.BUBBLE_POP, MenuGrid.gameAtPoint(0f, l + 10f, MenuGrid.TOP + 10f))
        val middleOfBottomRight = MenuGrid.gameAtPoint(0f, l + 2 * MenuGrid.COLUMN_PITCH + 200f, MenuGrid.TOP + 2 * MenuGrid.ROW_PITCH + 100f)
        assertEquals(MenuGrid.gameInCell(0, 8), middleOfBottomRight)
        assertNull(MenuGrid.gameAtPoint(0f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f))
        // Halfway through a slide, the next column is already at this touch coordinate.
        assertEquals(MenuGrid.gameAt(1, 0), MenuGrid.gameAtPoint(0.5f, l + MenuGrid.COLUMN_PITCH * 0.7f, MenuGrid.TOP + 10f))
        assertNull(MenuGrid.gameAtPoint(0f, l - 20f, MenuGrid.TOP + 50f))
        // Negative scroll (wrapped left to the last column) hit-tests cards and gaps accurately.
        val lastColTop = MenuGrid.gameAt(MenuGrid.columnCount() - 1, 0)!!
        assertEquals(lastColTop, MenuGrid.gameAtPoint(-1f, l + 10f, MenuGrid.TOP + 10f))
        assertEquals(GameKind.BUBBLE_POP, MenuGrid.gameAtPoint(-1f, l + MenuGrid.COLUMN_PITCH + 10f, MenuGrid.TOP + 10f))
        assertNull(MenuGrid.gameAtPoint(-1f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f))
        assertEquals(lastColTop, MenuGrid.gameAtPoint(-0.5f, l + 100f, MenuGrid.TOP + 10f))
    }

    @Test
    fun allRunnersUseTheSamePointAndTouchTargetsAsGamesAndWorlds() {
        val count = MenuGrid.Page.RUNNERS.count
        assertEquals(TrailCharacter.entries.size, count)
        val seen = mutableSetOf<Int>()
        for (first in 0..MenuGrid.maxFirstColumn(count)) {
            for (cell in 0 until MenuGrid.CELLS) {
                val col = cell % MenuGrid.VISIBLE_COLUMNS
                val row = cell / MenuGrid.VISIBLE_COLUMNS
                val x = MenuGrid.LEFT + col * MenuGrid.COLUMN_PITCH + MenuGrid.CARD_WIDTH / 2
                val y = MenuGrid.TOP + row * MenuGrid.ROW_PITCH + MenuGrid.CARD_HEIGHT / 2
                val index = checkNotNull(MenuGrid.indexAtPoint(first.toFloat(), x, y, count))
                assertEquals(index, MenuGrid.indexInCell(first, cell, count))
                seen += index
            }
        }
        assertEquals((0 until 12).toSet(), seen)
    }

    @Test
    fun everyWorldCanBePointedAtAndTappedOnTheSameCardIncludingAfterScrolling() {
        val reached = mutableSetOf<TrailZone>()
        for (first in 0..MenuGrid.maxFirstColumn(TrailZone.entries.size)) {
            for (cell in 0 until MenuGrid.CELLS) {
                pointer.reset()
                arm()
                val column = cell % MenuGrid.VISIBLE_COLUMNS
                val row = cell / MenuGrid.VISIBLE_COLUMNS
                val target = Point(1020f + (column - 1) * 190f, 400f + (row - 1) * 145f)
                val aim = pose(Point(900f, 760f), target)
                for (t in 350L until 1550L step 50L) assertNull(frame(t, aim))
                val pick = frame(1550L, aim) as GridCommand.Pick
                val world = MenuGrid.worldInCell(first, pick.cell)
                val x = MenuGrid.LEFT + column * MenuGrid.COLUMN_PITCH + MenuGrid.CARD_WIDTH / 2
                val y = MenuGrid.TOP + row * MenuGrid.ROW_PITCH + MenuGrid.CARD_HEIGHT / 2
                assertEquals(world, MenuGrid.worldAtPoint(first.toFloat(), x, y))
                assertEquals(TrailZone.entries.getOrNull((first + column) * MenuGrid.ROWS + row), world)
                if (world != null) reached += world
            }
        }
        assertEquals(TrailZone.entries.toSet(), reached)
        val lastRow = TrailZone.entries.lastIndex % MenuGrid.ROWS
        assertEquals(TrailZone.entries.last(), MenuGrid.worldInCell(-1, lastRow * MenuGrid.VISIBLE_COLUMNS))
    }

    @Test
    fun holdingAPointOpensThatCardOnlyAfterTheFullHold() {
        arm()
        var command: GridCommand? = null
        var t = 350L
        while (command == null && t < 3000L) {
            command = frame(t, pointTopRight)
            if (command == null) assertEquals(2, pointer.cell)
            t += 50L
        }
        assertEquals(GridCommand.Pick(2, 7), command)
        // The pick lands once the hold time has passed since the point began, not sooner.
        assertTrue(t - 50L - 350L >= tuning.holdMs)
    }

    @Test
    fun eitherHandCanSelectEachOfTheNineVisibleCards() {
        for (cell in 0 until MenuGrid.CELLS) {
            for (leftHand in listOf(true, false)) {
                pointer.reset()
                arm()
                val shoulderX = if (leftHand) 900f else 1020f
                val target = Point(shoulderX + (cell % 3 - 1) * 190f, 400f + (cell / 3 - 1) * 145f)
                val pointing = if (leftHand) pose(target, Point(1020f, 760f)) else pose(Point(900f, 760f), target)
                var command: GridCommand? = null
                for (t in 350L..1650L step 50L) frame(t, pointing)?.let { command = it }
                assertEquals("cell=$cell leftHand=$leftHand", GridCommand.Pick(cell, 7), command)
            }
        }
    }

    @Test
    fun aHandStillRaisedFromThePreviousScreenNeverOpensAGame() {
        for (t in 0L..4000L step 50L) assertNull(frame(t, pointTopRight))
        assertEquals(2, pointer.cell)
        assertEquals(0f, pointer.progress)
    }

    @Test
    fun aCarriedHandShowsItsTargetAndASlowMoveToAnotherCardStartsAFreshHold() {
        fun point(x: Float) = pose(Point(900f, 760f), Point(x, 400f))
        for (t in 0L..500L step 50L) assertNull(frame(t, point(1180f)))
        assertEquals(5, pointer.cell)
        assertTrue(!pointer.armed)
        assertTrue(gridStatusCue(1, true, false, GameKind.DUCK_POND).text.contains("another game"))
        assertNull(frame(550L, point(1090f)))
        assertEquals(4, pointer.cell)
        assertTrue(!pointer.armed)
        assertNull(frame(600L, point(1030f)))
        assertTrue(pointer.armed)
        assertEquals(0f, pointer.progress)
        for (t in 650L..1750L step 50L) assertNull(frame(t, point(1030f)))
        assertEquals(GridCommand.Pick(4, 7), frame(1800L, point(1030f)))
        for (t in 1850L..3500L step 50L) assertNull(frame(t, point(1030f)))
    }

    @Test
    fun aTrackingBlinkKeepsTheHoldButMovingToAnotherCardStartsOver() {
        arm()
        for (t in 350L..900L step 50L) assertNull(frame(t, pointTopRight))
        val before = pointer.progress
        // One dropped hand for a single frame is a blink, not a pause.
        assertNull(frame(950L, handsDown))
        assertNull(frame(1000L, pointTopRight))
        assertTrue(pointer.progress >= before)
        assertNull(frame(1050L, pointTopMiddle))
        assertEquals(1, pointer.cell)
        assertEquals(0f, pointer.progress)
    }

    @Test
    fun relaxedWristsAboveTheHipsArmTheGridWithoutPickingTheBottomMiddleGame() {
        val resting = pose(Point(900f, 665f), Point(1020f, 665f))
        for (t in 0L..2400L step 50L) assertNull(frame(t, resting))
        assertTrue(pointer.armed)
        assertNull(pointer.cell)
        var pick: GridCommand? = null
        val bottomMiddle = pose(Point(900f, 760f), Point(1030f, 540f))
        for (t in 2450L..3750L step 50L) frame(t, bottomMiddle)?.let { pick = it }
        assertEquals(GridCommand.Pick(7, 7), pick)
    }

    @Test
    fun invisibleWristsCannotArmAHandThatReappearsAlreadyRaised() {
        for (t in 0L..600L step 50L) assertNull(frame(t, pose(null, null)))
        for (t in 650L..2400L step 50L) assertNull(frame(t, pointTopRight))
    }

    @Test
    fun onlyThePlayerInTheMiddleControlsTheGrid() {
        for (t in 0L..300L step 50L) assertNull(frame(t, handsDown, distance = 600f))
        for (t in 350L..3000L step 50L) assertNull(frame(t, pointTopRight, distance = 600f))
        assertNull(pointer.controller)
    }

    @Test
    fun handsRelaxedOutToTheSidesArmTheGridAndNeverChooseBottomCards() {
        val relaxed = pose(Point(745f, 730f), Point(1175f, 690f))
        for (t in 0L..2000L step 50L) assertNull(frame(t, relaxed))
        assertTrue(pointer.armed)
        assertNull(pointer.cell)
        val middle = pose(Point(745f, 730f), Point(1020f, 400f))
        for (t in 2050L..3200L step 50L) assertNull(frame(t, middle))
        assertEquals(GridCommand.Pick(4, 7), frame(3250L, middle))
    }

    @Test
    fun aCenteredPointWorksWithEitherHandEvenWhenShouldersAreWide() {
        for (useLeft in listOf(true, false)) {
            pointer.reset()
            arm()
            val middle = Point(960f, 400f)
            val pointing = handsDown.copy(
                left = Arm(Point(825f, 400f), if (useLeft) middle else Point(825f, 760f)),
                right = Arm(Point(1095f, 400f), if (useLeft) Point(1095f, 760f) else middle),
            )
            for (t in 350L..1500L step 50L) assertNull(frame(t, pointing))
            assertEquals(GridCommand.Pick(4, 7), frame(1550L, pointing))
        }
    }

    @Test
    fun aWristOrPoseBlinkPausesTheRingAndCannotCompleteAHold() {
        arm()
        for (t in 350L..950L step 50L) assertNull(frame(t, pointTopRight))
        assertEquals(0.5f, pointer.progress, 0.001f)
        assertNull(frame(1000L, pose(null, null)))
        assertNull(pointer.advance(emptyList(), 1050L, tuning))
        assertNull(frame(1100L, pointTopRight))
        assertEquals(0.5f, pointer.progress, 0.001f)
        for (t in 1150L..1650L step 50L) assertNull(frame(t, pointTopRight))
        assertEquals(GridCommand.Pick(2, 7), frame(1700L, pointTopRight))
    }

    @Test
    fun aBystanderCannotInheritOrInterruptABrieflyMissingControllersPoint() {
        arm()
        for (t in 350L..950L step 50L) assertNull(frame(t, pointTopMiddle))
        assertNull(frame(1000L, handsDown, trackId = 8))
        assertNull(frame(1050L, pointTopRight, trackId = 8))
        assertEquals(7, pointer.controller)
        assertEquals(0.5f, pointer.progress, 0.001f)
        assertNull(frame(1100L, pointTopMiddle))
        for (t in 1150L..1650L step 50L) assertNull(frame(t, pointTopMiddle))
        assertEquals(GridCommand.Pick(1, 7), frame(1700L, pointTopMiddle))
        for (t in 1750L..3350L step 50L) assertNull(frame(t, pointTopMiddle, trackId = 8))
    }

    @Test
    fun lostWristsPastTheTrackingGapCannotReuseProgressOrArmTheMenu() {
        arm()
        for (t in 350L..950L step 50L) assertNull(frame(t, pointTopRight))
        for (t in 1000L..1700L step 50L) assertNull(frame(t, pose(null, null)))
        assertNull(pointer.cell)
        assertEquals(0f, pointer.progress)
        for (t in 1750L..3300L step 50L) assertNull(frame(t, pointTopRight))
    }

    @Test
    fun modestJitterAtRowColumnAndScrollBoundariesKeepsTheIntendedCard() {
        for ((cell, first, second) in listOf(
            Triple(4, Point(1120f, 470f), Point(1145f, 495f)),
            Triple(5, Point(1150f, 400f), Point(1124f, 400f)),
            Triple(5, Point(1230f, 400f), Point(1250f, 400f)),
            Triple(3, Point(770f, 400f), Point(796f, 400f)),
        )) {
            pointer.reset()
            arm()
            fun aim(point: Point) = if (cell == 3) pose(point, Point(1020f, 740f)) else pose(Point(900f, 740f), point)
            for (i in 0 until 24) {
                assertNull(frame(350L + i * 50L, aim(if (i % 2 == 0) first else second)))
                assertEquals("Unstable card $cell on frame $i", cell, pointer.cell)
            }
            assertEquals(GridCommand.Pick(cell, 7), frame(1550L, aim(first)))
        }
    }

    @Test
    fun wideDiagonalPointsOpenCornerCardsWithoutScrolling() {
        for ((cell, point) in listOf(2 to Point(1280f, 300f), 8 to Point(1280f, 520f))) {
            pointer.reset()
            arm()
            val pointing = pose(Point(900f, 740f), point)
            for (t in 350L..1500L step 50L) assertNull(frame(t, pointing))
            assertEquals(GridCommand.Pick(cell, 7), frame(1550L, pointing))
        }
    }

    @Test
    fun holdingRightOrLeftArmOutScrollsSmoothlyAndRepeatsWhileHeld() {
        arm()
        // Hold right arm straight out (dx = +260 = 0.87 * torso) -> scrolls right (+1) after scrollHoldMs (750ms).
        val holdRight = pose(Point(900f, 760f), Point(1280f, 410f))
        var scrolled: GridCommand? = null
        var t = 350L
        while (scrolled == null && t <= 1600L) {
            scrolled = frame(t, holdRight)
            if (scrolled == null) {
                assertEquals(1, pointer.scrollDirection)
                assertNull(pointer.cell)
            }
            t += 50L
        }
        assertEquals(GridCommand.Scroll(1), scrolled)
        val firstScrollTime = t - 50L
        assertTrue("First scroll should respect scrollHoldMs", firstScrollTime - 350L >= tuning.scrollHoldMs)

        // During cooldown (450ms), holding right arm does not scroll immediately.
        for (dt in 50L..400L step 50L) {
            assertNull(frame(firstScrollTime + dt, holdRight))
            assertEquals(0f, pointer.scrollProgress, 0.001f)
        }
        // Continuing to hold past cooldown + scrollHoldMs scrolls another column!
        var secondScroll: GridCommand? = null
        var t2 = firstScrollTime + 450L
        while (secondScroll == null && t2 <= firstScrollTime + 1500L) {
            secondScroll = frame(t2, holdRight)
            t2 += 50L
        }
        assertEquals(GridCommand.Scroll(1), secondScroll)

        // Switching immediately to holding left arm out overrides cooldown and scrolls left (-1).
        val holdLeft = pose(Point(640f, 410f), Point(1020f, 760f))
        var leftScroll: GridCommand? = null
        var t3 = t2
        while (leftScroll == null && t3 <= t2 + 1200L) {
            leftScroll = frame(t3, holdLeft)
            if (leftScroll == null) assertEquals(-1, pointer.scrollDirection)
            t3 += 50L
        }
        assertEquals(GridCommand.Scroll(-1), leftScroll)
    }

    @Test
    fun quickSwipesAndTPoseDoNotScrollAndEdgesAllowCardPointing() {
        arm()
        // Quick sideways sweep (old swipe gesture) no longer triggers a scroll.
        val xs = listOf(1340f, 1260f, 1180f, 1100f, 1020f, 980f)
        xs.forEachIndexed { i, x ->
            val cmd = frame(350L + i * 60L, pose(Point(900f, 760f), Point(x, 420f)))
            assertTrue("Quick sweep should not scroll", cmd !is GridCommand.Scroll)
        }

        // Both arms out (T-pose) is ambiguous and never scrolls.
        val tPose = pose(Point(620f, 410f), Point(1300f, 410f))
        for (t in 800L..2000L step 50L) {
            val cmd = frame(t, tPose)
            assertTrue(cmd !is GridCommand.Scroll)
            assertEquals(0, pointer.scrollDirection)
        }

        // At column 0 (canScrollLeft = false), reaching left still picks middle-left card (cell 3) instead of scrolling.
        pointer.reset()
        arm()
        val atLeftEdge = tuning.copy(canScrollLeft = false)
        val farLeft = pose(Point(640f, 405f), Point(1020f, 760f))
        var edgeCmd: GridCommand? = null
        for (t in 350L..1800L step 50L) {
            frame(t, farLeft, customTuning = atLeftEdge)?.let { edgeCmd = it }
        }
        assertEquals(GridCommand.Pick(3, 7), edgeCmd)
    }

    @Test
    fun hysteresisAndBriefFlickerKeepScrollHoldSteady() {
        arm()
        val holdRight = pose(Point(900f, 760f), Point(1280f, 410f)) // dx = +0.87 torso (>= 0.74)
        for (t in 350L..750L step 50L) assertNull(frame(t, holdRight))
        assertEquals(1, pointer.scrollDirection)
        val before = pointer.scrollProgress
        assertTrue(before > 0.4f)

        // Slight inward jitter (dx = +0.64 torso, inside hysteresis 0.58..0.74) keeps scrolling!
        val slightJitter = pose(Point(900f, 760f), Point(1212f, 410f))
        assertNull(frame(800L, slightJitter))
        assertEquals(1, pointer.scrollDirection)
        assertTrue(pointer.scrollProgress > before)

        // Brief single-frame drop keeps scroll progress intact, then finishes cleanly.
        val beforeDrop = pointer.scrollProgress
        assertNull(frame(850L, handsDown))
        assertEquals(1, pointer.scrollDirection)
        assertEquals(beforeDrop, pointer.scrollProgress, 0.001f)

        var cmd: GridCommand? = null
        for (t in 900L..1400L step 50L) {
            frame(t, holdRight)?.let { cmd = it; break }
        }
        assertEquals(GridCommand.Scroll(1), cmd)
    }

    @Test
    fun theGridCueSaysWhatToDoNext() {
        assertTrue(gridStatusCue(0, false, false, null).text.contains("Step in front"))
        assertTrue(gridStatusCue(1, false, false, null).text.contains("middle"))
        assertTrue(gridStatusCue(1, true, false, null).text.contains("hands down"))
        assertTrue(gridStatusCue(1, true, true, null).text.contains("Hold left or right arm"))
        assertTrue(gridStatusCue(1, true, true, null, scrollDirection = -1).text.contains("scroll left"))
        assertTrue(gridStatusCue(1, true, true, null, scrollDirection = 1).text.contains("scroll right"))
        assertTrue(gridStatusCue(1, true, true, GameKind.DUCK_POND).text.contains(GameKind.DUCK_POND.title))
    }

    @Test
    fun gameDifficultyCyclesAndScrollSettingsHaveValidDefaults() {
        assertEquals(GameDifficulty.MEDIUM, GameDifficulty.EASY.offset(1))
        assertEquals(GameDifficulty.HARD, GameDifficulty.EASY.offset(-1))
        assertEquals(GameDifficulty.EASY, GameDifficulty.HARD.offset(1))
        assertEquals(GameDifficulty.MEDIUM, GameDifficulty.HARD.offset(-1))

        val defaults = com.activekids.settings.AppSettings()
        assertTrue(defaults.menuGridScrollReachPercent > defaults.menuGridColumnPercent)
        assertTrue(defaults.menuGridScrollHoldSeconds in 0.3f..1.5f)
        assertTrue(defaults.menuGridScrollCooldownSeconds in 0.2f..1.2f)
    }
}
