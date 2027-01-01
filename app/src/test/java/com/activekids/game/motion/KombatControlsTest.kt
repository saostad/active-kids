package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test

class KombatControlsTest {
    private val a = GenesisButtons.A
    private val c = GenesisButtons.C
    private val strikes = a or c

    private fun pose(
        torso: Float = 200f, x: Float = 920f, rise: Float = 0f, arm: Float = 0f, foot: Float = 0f,
        guardY: Float = .17f, elbowY: Float = .5f, side: Int = 1,
    ): MotionPose {
        val y = 490f - torso * rise
        fun p(dx: Float, dy: Float) = Point(x + dx * torso, y + dy * torso)
        fun hand(i: Int): Arm {
            val moving = i == side
            return Arm(p(i * .31f, 0f), p(i * (.4f + if (moving) arm else 0f), if (moving) guardY else .17f),
                p(i * (.39f + if (moving) arm / 2 else 0f), if (moving) elbowY else .5f))
        }
        fun leg(i: Int): Leg {
            val h = if (i == side) foot else 0f
            return Leg(p(.2f*i, 1f), p(.2f*i, 1.66f-h), p(.3f*i, 2.3f-h))
        }
        return MotionPose(hand(-1), hand(1), p(0f, 1f), torso, leg(-1), leg(1))
    }

    @Test fun onlyTheIntendedGenesisCartridgeChangesLayouts() {
        fun game(title: String, file: String) = GenesisRomInfo("id", title, file, "", 256000, false)
        assertTrue(game("ULTIMATE MORTAL KOMBAT 3", "ultimate_mortal_kombat_3_206e.md").isKombat)
        assertTrue(game("umk3", "fight.bin").isKombat)
        assertFalse(game("SONIC THE HEDGEHOG 3", "sonic3.md").isKombat)
        assertFalse(game("Sky Relay", "sky_relay.bin").isKombat)
        assertFalse(game("UMK3", "umk3.gg").isKombat)
        assertFalse(game("MORTAL KOMBAT", "mk.md").isKombat)
    }

    @Test fun bothArmsAndFeetProduceOnePressEachAtDifferentSizesAndCameraRates() {
        for (size in listOf(95f, 160f, 280f)) for (side in listOf(-1, 1)) for (dt in listOf(8L, 16L, 33L, 50L, 67L)) {
            val pad = RetroSonicControls()
            val console = GenesisFrameClock()
            val seen = mutableListOf<Int>()
            fun sample(arm: Float = 0f, foot: Float = 0f, elbow: Float = .5f) {
                val input = pad.update(dt, pose(size, arm = arm, foot = foot, side = side, elbowY = elbow), kombat = true)
                repeat(console.advance(dt, 60.0)) { seen.add(pad.buttonsForFrame(input)) }
            }
            fun neutral() = repeat((300/dt).toInt()) { sample() }
            neutral()
            repeat(30) { sample(arm = .81f, elbow = .08f) }
            neutral()
            repeat(30) { sample(foot = .6f) }
            neutral()
            repeat(30) { sample(elbow = .07f) } // Toward the camera, with little sideways travel.
            neutral()
            val presses = seen.filterIndexed { i, mask -> mask != 0 && (i == 0 || seen[i-1] == 0) }
            assertEquals("size=$size side=$side dt=$dt", listOf(a,c,a), presses)
            assertEquals(3 * AppSettings().mechanics.segaStrikeFrames, seen.count { it != 0 })
        }
    }

    @Test fun idleStepsSmallMarchesJumpsAndHandsRaisedForStartDoNotAttack() {
        val pad = RetroSonicControls()
        val frames = mutableListOf<Int>()
        fun frame(p: MotionPose) {
            frames.add(pad.buttonsForFrame(pad.update(16, p, kombat = true)))
        }
        repeat(20) { frame(pose()) }
        repeat(60) { frame(pose(x = 920f + it*3f, foot = (it%5)*.03f)) }
        repeat(50) { frame(pose(x = 1100f, arm = (it%4)*.015f)) }
        repeat(10) { frame(pose(x = 1100f, rise = .24f)) }
        repeat(35) { frame(pose(x = 1100f)) }
        repeat(100) { frame(pose(x = 1100f, guardY = -.8f)) }
        repeat(30) { frame(pose(x = 1100f)) }
        assertTrue(frames.any { it and GenesisButtons.RIGHT != 0 })
        assertTrue(frames.any { it and GenesisButtons.UP != 0 })
        assertTrue(frames.any { it and GenesisButtons.START != 0 })
        assertTrue(frames.none { it and (strikes or GenesisButtons.B) != 0 })
    }

    @Test fun noPhantomHitAfterTrackingLossOrWhenOneFrameIsReused() {
        val pad = RetroSonicControls()
        fun frame(p: MotionPose?) = pad.buttonsForFrame(pad.update(16, p, kombat = true)) and strikes
        repeat(8) { frame(pose().copy(captureMs = it*16L)) }
        repeat(8) { assertEquals(0, frame(pose(foot = .6f).copy(captureMs = 130L))) }
        frame(null)
        repeat(12) { assertEquals(0, frame(pose(arm = .75f, elbowY = 0f))) }
        repeat(12) { frame(pose()) }
        assertEquals(a, frame(pose(arm = .75f, elbowY = 0f)))
        pad.reset()
        assertEquals(0, frame(pose()))
    }

    @Test fun alternatingFeetAndReturningToGuardRearmStrikes() {
        val pad = RetroSonicControls()
        val masks = mutableListOf<Int>()
        fun frame(p: MotionPose) {
            masks.add(pad.buttonsForFrame(pad.update(17, p, kombat = true)))
        }
        repeat(24) { frame(pose()) }
        repeat(8) { i ->
            repeat(10) { frame(pose(foot = .5f, side = if (i%2 == 0) -1 else 1)) }
        }
        assertEquals(8 * AppSettings().mechanics.segaStrikeFrames, masks.count { it == c })
        assertFalse(masks.any { it and a != 0 })
    }

    @Test fun isolatedJointNoiseAndAStandingReachDoNotStartACombo() {
        val pad = RetroSonicControls()
        fun frame(p: MotionPose) = pad.buttonsForFrame(pad.update(16, p, kombat = true)) and strikes
        repeat(30) { assertEquals(0, frame(pose())) }
        assertEquals(0, frame(pose(foot = .9f)))
        for (i in 0..65) assertEquals(0, frame(pose(arm = i * .01f)))
        repeat(24) { assertEquals(0, frame(pose(arm = .75f))) }
    }

    @Test fun aBadWristSampleDoesNotPunchWhileTheElbowIsStillDown() {
        val pad = RetroSonicControls()
        repeat(20) { pad.update(16, pose(), kombat = true) }
        val glitch = pad.update(16, pose(arm = .8f), kombat = true)
        assertEquals(0, pad.buttonsForFrame(glitch) and strikes)
        assertEquals(0, pad.buttonsForFrame(pad.update(16, pose(), kombat = true)) and strikes)
    }

    @Test fun guardNearTheFaceIsNotStartAndCanPunchAndKick() {
        val pad = RetroSonicControls()
        fun frame(pose: MotionPose) = pad.buttonsForFrame(pad.update(17, pose, kombat = true))
        repeat(10) { frame(pose()) }
        val guard = pose(side = -1, guardY = -.39f)
        repeat(120) { assertEquals(0, frame(guard)) }
        assertEquals(a, frame(pose(arm = .86f, elbowY = 0f).copy(left = guard.left)))
        repeat(14) { frame(guard) }
        val kick = guard.copy(rightLeg = pose(foot = .51f).rightLeg)
        frame(kick)
        assertEquals(c, frame(kick))
    }

    @Test fun eachPunchRearmsWhenReturningToAWiderGuard() {
        val pad = RetroSonicControls()
        val guard = pose(arm = .25f)
        val hit = pose(arm = .92f, elbowY = .12f)
        repeat(4) {
            repeat(10) { pad.buttonsForFrame(pad.update(17, guard, kombat = true)) }
            assertEquals(a, pad.buttonsForFrame(pad.update(17, hit, kombat = true)))
        }
    }

    @Test fun aFastCrossFromAHighGuardIsRecognized() {
        val pad = RetroSonicControls()
        repeat(30) { pad.update(16, pose(guardY = -.39f), kombat = true) }
        assertEquals(a, pad.buttonsForFrame(pad.update(16, pose(arm = .75f, elbowY = .05f), kombat = true)))
    }

    @Test fun balancingArmDoesNotStealAKick() {
        val pad = RetroSonicControls()
        repeat(30) { pad.update(16, pose(), kombat = true) }
        val kick = pose(foot = .51f).copy(left = pose(arm = .85f, elbowY = .10f, side = -1).left)
        assertEquals(0, pad.buttonsForFrame(pad.update(17, kick, kombat = true)))
        assertEquals(c, pad.buttonsForFrame(pad.update(17, kick, kombat = true)))
    }

    @Test fun anAttackAfterTakeoffCanConnectInTheAir() {
        val pad = RetroSonicControls()
        repeat(30) { pad.update(16, pose(), kombat = true) }
        val up = pad.update(16, pose(rise = .2f), kombat = true)
        assertTrue(up.jumping)
        repeat(5) { pad.update(16, pose(rise = .4f), kombat = true) }
        val punch = pad.update(16, pose(rise = .4f, arm = .83f, elbowY = .08f), kombat = true)
        assertEquals(a, punch.buttonMask and strikes)
    }

    @Test fun compactActionsAreSeenEvenWithOneMissedSample() {
        val errors = mutableListOf<String>()
        var matched = 0
        var total = 0
        for (side in listOf(-1,1)) for (size in listOf(105f, 240f)) for (dt in listOf(16L,33L,50L)) {
            val guard = pose(torso = size, side = side)
            fun lifted(amount: Float) = pose(torso = size, side = side, foot = amount)
            fun knees(p: MotionPose) = p.copy(
                leftLeg = p.leftLeg!!.copy(ankle = null, foot = null),
                rightLeg = p.rightLeg!!.copy(ankle = null, foot = null),
            )
            fun hit(amount: Float, y: Float, elbow: Float) =
                pose(torso = size, side = side, arm = amount, guardY = y, elbowY = elbow)
            fun checkMove(start: MotionPose, move: MotionPose, button: Int, samples: Int = 4) {
                val pad = RetroSonicControls()
                var edges = 0
                var previous = 0
                repeat(30 + samples) { i ->
                    val p = if (i in 20 until 20 + samples) move else start
                    val mask = pad.buttonsForFrame(pad.update(dt,p,kombat = true)) and strikes
                    if (mask != 0 && previous == 0) edges++
                    if (mask != 0 && mask != button) errors.add("wrong button")
                    previous = mask
                }
                total++
                if (edges == 1) matched++
            }
            checkMove(guard, hit(.32f, .18f, .42f), a)
            checkMove(guard, hit(0f, .13f, .31f), a)
            checkMove(guard, hit(.62f, .41f, .38f), a)
            checkMove(guard, lifted(.245f), c)
            checkMove(knees(guard), knees(lifted(.43f)), c)
            val snap = lifted(.52f)
            fun Leg.extend(): Leg = copy(ankle = ankle!!.copy(x = hip.x + side * size * .64f))
            checkMove(guard, if (side > 0) snap.copy(rightLeg = snap.rightLeg!!.extend())
                else snap.copy(leftLeg = snap.leftLeg!!.extend()), c, samples = 1)
        }
        assertTrue(errors.toString(), errors.isEmpty())
        assertEquals("compact motion samples", total, matched)
    }

    @Test fun aQuickPunchFollowedByAKickSurvivesTheButtonGap() {
        val pad = RetroSonicControls()
        val buttons = mutableListOf<Int>()
        fun sample(p: MotionPose) {
            val input = pad.update(17,p,kombat = true)
            buttons += pad.buttonsForFrame(input) and strikes
        }
        repeat(16) { sample(pose()) }
        sample(pose(arm = .85f, elbowY = .02f))
        repeat(3) { sample(pose()) }
        repeat(18) { sample(pose(foot = .5f)) }
        assertEquals(listOf(a, c), buttons.filterIndexed { i,v -> v != 0 && buttons[i-1] == 0 })
    }

    @Test fun uppercutIsADownThenHighPunchEvenWhenTickRunsSeveralConsoleFrames() {
        val rules = AppSettings().mechanics
        for (side in listOf(-1, 1)) for (size in listOf(105f, 245f)) for (step in listOf(8L, 17L, 33L, 49L)) {
            val pad = RetroSonicControls()
            val clock = GenesisFrameClock()
            val observed = mutableListOf<Int>()
            fun frame(y: Float, elbow: Float) {
                val input = pad.update(step,pose(torso = size, side = side, guardY = y, elbowY = elbow),kombat = true)
                repeat(clock.advance(step, 60.0)) { observed.add(pad.buttonsForFrame(input)) }
            }
            repeat(20) { frame(.57f, .65f) }
            frame(.36f, .55f)
            frame(.12f, .44f)
            repeat(40) { frame(-.16f, .31f) }
            repeat(15) { frame(.57f, .65f) }
            val expected = List(rules.segaUppercutFrames) { GenesisButtons.DOWN } +
                List(rules.segaStrikeFrames) { GenesisButtons.DOWN or GenesisButtons.X }
            assertEquals("side $side at $step ms",expected,observed.filter { it != 0 })
        }
    }

    @Test fun uprightStaysStillAndOneLeanMeansOneCellOnlyOnTheGrid() {
        val pad = RetroSonicControls()
        var tick = 0L
        fun control(tilt: Float, grid: Boolean, at: Long = ++tick): Int {
            val p = pose()
            fun lean(arm: Arm): Arm {
                fun shift(pt: Point) = pt.copy(x = pt.x + tilt*p.torsoHeight)
                return Arm(shift(arm.shoulder), arm.hand?.let(::shift), arm.elbow?.let(::shift))
            }
            val sample = p.copy(left = lean(p.left), right = lean(p.right), captureMs = at)
            return pad.buttonsForFrame(pad.update(17, sample, kombat = true, choosingFighter = grid))
        }
        repeat(120) { assertEquals(0, control(if (it%2 == 0) .06f else -.06f, true)) }
        val outlier = ++tick
        repeat(6) { assertEquals(0, control(.17f, true, outlier)) }
        repeat(4) { assertEquals(0, control(0f, true)) }
        for (side in listOf(1,1,-1,1,-1,-1)) {
            val expected = if (side < 0) GenesisButtons.LEFT else GenesisButtons.RIGHT
            val held = List(60) { control(.125f*side,true) }
            assertEquals(List(AppSettings().mechanics.segaStrikeFrames) { expected }, held.filter { it != 0 })
            repeat(5) { assertEquals(0, control(.096f*side,true)) }
            repeat(10) { assertEquals(0, control(.125f*side,true)) }
            repeat(5) { assertEquals(0, control(0f,true)) }
        }
        repeat(60) { assertEquals(0, control(.16f,false)) }
    }

    @Test fun oneHandHighDoesNotSilenceTheOtherHandOrBothFeet() {
        val pad = RetroSonicControls()
        val other = pose(side = -1,guardY = -.68f).left
        fun frame(p: MotionPose) = pad.buttonsForFrame(pad.update(17,p.copy(left = other),kombat = true))
        repeat(15) { pad.update(17,pose(),kombat = true) }
        repeat(10) { assertEquals(0,frame(pose())) }
        assertEquals(a,frame(pose(arm = .64f, elbowY = .13f)))
        repeat(12) { frame(pose()) }
        frame(pose(foot = .54f))
        assertEquals(c, frame(pose(foot = .54f)))
    }

    @Test fun removingThePoseOrResettingCancelsABufferedHit() {
        for (reset in listOf(false,true)) {
            val pad = RetroSonicControls()
            fun f(p: MotionPose?) = pad.buttonsForFrame(pad.update(16,p,kombat = true))
            repeat(20) { f(pose()) }
            assertEquals(a,f(pose(arm = .66f, elbowY = 0f)))
            repeat(2) { f(pose(foot = .55f)) }
            if (reset) pad.reset() else f(null)
            repeat(18) { assertEquals(0,f(pose())) }
        }
    }

    @Test fun aSlowRaiseForStartDoesNotTriggerUppercut() {
        val pad = RetroSonicControls()
        val keys = mutableListOf<Int>()
        repeat(190) { i ->
            val fraction = (i / 60f).coerceAtMost(1f)
            val raised = pose(guardY = .8f - 1.65f*fraction, elbowY = .55f - .99f*fraction)
            keys.add(pad.buttonsForFrame(pad.update(17,raised,kombat = true)))
        }
        assertTrue(keys.any { it == GenesisButtons.START })
        assertTrue(keys.all { it == 0 || it == GenesisButtons.START })
    }

    @Test fun phoneAndMotionUseTheSameButtonsAndFrameHold() {
        for (strike in KombatStrike.entries) {
            val pad = RetroSonicControls()
            repeat(10) { pad.update(8, pose(), kombat = true) }
            pad.strike(strike)
            val first = pad.update(8, pose(), kombat = true)
            val rules = AppSettings().mechanics
            val expected = if (strike == KombatStrike.UPPERCUT)
                List(rules.segaUppercutFrames) { GenesisButtons.DOWN } +
                    List(rules.segaStrikeFrames) { GenesisButtons.DOWN or GenesisButtons.X }
            else List(rules.segaStrikeFrames) { strike.mask }
            assertEquals(expected + listOf(0,0), List(expected.size + 2) { pad.buttonsForFrame(first) })
        }
    }
}
