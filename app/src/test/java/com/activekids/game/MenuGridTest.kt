package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGridTest {
    private val tuning = GridTuning(
        columnFraction = 0.38f, rowFraction = 0.28f, holdMs = 1200L, neutralMs = 220L, gapMs = 450L, centerRadius = 384f,
        swipeFraction = 0.8f, swipeMs = 500L, swipeCooldownMs = 900L,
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

    private fun frame(time: Long, pose: MotionPose, distance: Float = 0f, trackId: Int = 7) =
        pointer.advance(listOf(GridCandidate(trackId, pose, distance)), time, tuning)

    private fun arm(until: Long = 300L) {
        for (t in 0L..until step 50L) assertNull(frame(t, handsDown))
    }

    @Test
    fun gamesFillTheGridColumnByColumnAndTheLastColumnStopsTheScroll() {
        val games = GameKind.entries
        assertEquals(games[0], MenuGrid.gameInCell(0, 0))
        assertEquals(games[1], MenuGrid.gameInCell(0, 3))
        assertEquals(games[2], MenuGrid.gameInCell(0, 6))
        assertEquals(games[3], MenuGrid.gameInCell(0, 1))
        assertEquals(games[MenuGrid.ROWS + 1], MenuGrid.gameInCell(1, 3))
        assertEquals((games.size + 2) / 3 - 3, MenuGrid.maxFirstColumn())
        // Every game appears exactly once across all scroll positions.
        val seen = (0 until MenuGrid.columnCount()).flatMap { col -> (0 until MenuGrid.ROWS).mapNotNull { MenuGrid.gameAt(col, it) } }
        assertEquals(games.toList(), seen)
        assertNull(MenuGrid.gameInCell(0, 9))
    }

    @Test
    fun choosingAGameOffScreenScrollsOnlyAsFarAsNeeded() {
        val last = GameKind.entries.last()
        assertEquals(MenuGrid.maxFirstColumn(), MenuGrid.firstColumnShowing(last, 0))
        // Columns 1..3 are on screen: a game in column 3 stays put, one in column 4 scrolls by one.
        assertEquals(1, MenuGrid.firstColumnShowing(MenuGrid.gameAt(3, 0)!!, 1))
        assertEquals(2, MenuGrid.firstColumnShowing(MenuGrid.gameAt(4, 2)!!, 1))
        assertEquals(1, MenuGrid.firstColumnShowing(MenuGrid.gameAt(1, 1)!!, 1))
        assertEquals(0, MenuGrid.firstColumnShowing(GameKind.entries.first(), 4))
    }

    @Test
    fun tapsLandOnTheCardUnderTheFingerAndNotInTheGaps() {
        val l = MenuGrid.LEFT
        assertEquals(GameKind.BUBBLE_POP, MenuGrid.gameAtPoint(0f, l + 10f, MenuGrid.TOP + 10f))
        val middleOfBottomRight = MenuGrid.gameAtPoint(0f, l + 2 * MenuGrid.COLUMN_PITCH + 200f, MenuGrid.TOP + 2 * MenuGrid.ROW_PITCH + 100f)
        assertEquals(MenuGrid.gameInCell(0, 8), middleOfBottomRight)
        assertNull(MenuGrid.gameAtPoint(0f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f))
        // Halfway through a slide, the next column is already at this touch coordinate.
        assertEquals(MenuGrid.gameAt(1, 0), MenuGrid.gameAtPoint(0.5f, l + MenuGrid.COLUMN_PITCH * 0.7f, MenuGrid.TOP + 10f))
        assertNull(MenuGrid.gameAtPoint(0f, l - 20f, MenuGrid.TOP + 50f))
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
    fun aQuickSidewaysSweepScrollsOneColumnAndTheSwingBackIsIgnored() {
        arm()
        // Right hand at shoulder height sweeps 1.2 torsos to the left in 300 ms: show the next column.
        val xs = listOf(1340f, 1260f, 1180f, 1100f, 1020f, 980f)
        var scrolled: GridCommand? = null
        xs.forEachIndexed { i, x -> frame(350L + i * 60L, pose(Point(900f, 760f), Point(x, 420f)))?.let { scrolled = it } }
        assertEquals(GridCommand.Scroll(1), scrolled)
        // The hand swings straight back: no scroll the other way while the detector rests.
        val back = listOf(1060f, 1140f, 1220f, 1300f, 1340f)
        back.forEachIndexed { i, x -> assertNull(frame(700L + i * 60L, pose(Point(900f, 760f), Point(x, 420f)))) }
    }

    @Test
    fun slowArmMovesAndWalkingSidewaysDoNotScroll() {
        arm()
        // The same distance over 1.5 s only points at different cards.
        for (i in 0..30) {
            val command = frame(350L + i * 50L, pose(Point(900f, 760f), Point(1340f - i * 12f, 420f)))
            assertTrue(command !is GridCommand.Scroll)
        }
        pointer.reset()
        arm()
        // Walking two torsos to the side with the hand held still against the body is not a swipe.
        for (i in 0..10) {
            val command = frame(350L + i * 50L, pose(Point(900f, 760f), Point(1240f, 420f), shift = -i * 60f))
            assertTrue(command !is GridCommand.Scroll)
        }
    }

    @Test
    fun theGridCueSaysWhatToDoNext() {
        assertTrue(gridStatusCue(0, false, false, null).text.contains("Step in front"))
        assertTrue(gridStatusCue(1, false, false, null).text.contains("middle"))
        assertTrue(gridStatusCue(1, true, false, null).text.contains("hands down"))
        assertTrue(gridStatusCue(1, true, true, null).text.contains("Swipe"))
        assertTrue(gridStatusCue(1, true, true, GameKind.DUCK_POND).text.contains(GameKind.DUCK_POND.title))
    }
}
