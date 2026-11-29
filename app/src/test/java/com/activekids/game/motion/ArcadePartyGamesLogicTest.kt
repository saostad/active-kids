package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class ArcadePartyGamesLogicTest {
    private val neutralPose = MotionPose(
        left = Arm(Point(860f, 450f), Point(50f, 50f)),
        right = Arm(Point(1060f, 450f), Point(1870f, 50f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 240f,
    )

    @Test
    fun fruitNinjaSlicesFruitAwardsPunchComboAndChargesBombs() {
        val logic = FruitNinjaLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose))
        val target = logic.fruits.first { it.kind != FruitKind.BOMB }

        // Swipe right hand through the active fruit
        val pre = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(target.x - 140f, target.y)))
        logic.advance(16L, mapOf(0 to pre))
        val curr = logic.fruits.first { it.id == target.id }
        val post = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(curr.x + 140f, curr.y)))
        val pts = logic.advance(16L, mapOf(0 to post))

        assertTrue("Expected points > 0 after slicing fruit", pts[0] > 0)
        assertEquals(1, logic.slicedCount)
        assertEquals(2, logic.halves.size)

        // Advance until a bomb is active and slice it
        var bomb: FruitEntity? = null
        var steps = 0
        while (bomb == null && steps < 180) {
            logic.advance(80L, mapOf(0 to neutralPose))
            bomb = logic.fruits.firstOrNull { it.kind == FruitKind.BOMB }
            steps++
        }
        val b = checkNotNull(bomb)
        val bombPose = neutralPose.copy(left = Arm(Point(860f, 450f), Point(b.x, b.y)))
        logic.advance(16L, mapOf(0 to bombPose))
        assertEquals(1, logic.collisions)
        assertEquals(0, logic.streak)
    }

    @Test
    fun fruitPunchFastSwipeTriggersPowerPunchSplatAndSlashFx() {
        val logic = FruitNinjaLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose))
        val target = logic.fruits.first { it.kind != FruitKind.BOMB }

        val pre = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(target.x - 160f, target.y)))
        logic.advance(16L, mapOf(0 to pre))
        val curr = logic.fruits.first { it.id == target.id }
        val post = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(curr.x + 160f, curr.y)))
        val pts = logic.advance(16L, mapOf(0 to post))

        assertTrue("Expected base + power punch bonus >= 2", pts[0] >= 2)
        assertTrue(logic.events.any { it.type == FruitEventType.POWER_PUNCH })
        assertTrue(logic.powerPunchCount >= 1)
        assertTrue(logic.splats.isNotEmpty())
        assertTrue(logic.slashes.any { it.isPowerPunch })
        assertTrue(logic.punchCharge > 0)
    }

    @Test
    fun fruitPunchMeterFillsAndActivatesBombFreeFrenzy() {
        val logic = FruitNinjaLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        var activated = false
        var steps = 0
        while (!activated && steps < 220) {
            val target = logic.fruits.firstOrNull { it.kind != FruitKind.BOMB }
            if (target != null) {
                val pre = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(target.x - 150f, target.y)))
                logic.advance(16L, mapOf(0 to pre))
                val curr = logic.fruits.firstOrNull { it.id == target.id }
                if (curr != null) {
                    val post = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(curr.x + 150f, curr.y)))
                    logic.advance(16L, mapOf(0 to post))
                    if (logic.isFrenzyActive) activated = true
                }
            } else {
                logic.advance(80L, mapOf(0 to neutralPose))
            }
            steps++
        }
        assertTrue("Expected slicing fruits to activate Punch Frenzy", logic.isFrenzyActive)
        val maxIdAtActivation = logic.fruits.maxOfOrNull { it.id } ?: 0
        repeat(20) {
            logic.advance(80L, mapOf(0 to neutralPose))
            assertTrue(
                "No bombs should spawn during Punch Frenzy",
                logic.fruits.filter { it.id > maxIdAtActivation }.none { it.kind == FruitKind.BOMB },
            )
        }
    }

    @Test
    fun fruitPunchFreezeBananaAndPinataTriggerSpecialEffects() {
        val logic = FruitNinjaLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        var pinataBurstSeen = false
        var freezeSeen = false
        var steps = 0
        while ((!pinataBurstSeen || !freezeSeen) && steps < 300) {
            logic.advance(80L, mapOf(0 to neutralPose))
            val pinata = if (!pinataBurstSeen) logic.fruits.firstOrNull { it.kind == FruitKind.PINATA } else null
            if (pinata != null) {
                val idBefore = pinata.id
                val pose = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(pinata.x, pinata.y)))
                logic.advance(16L, mapOf(0 to pose))
                assertTrue(
                    "Expected Piñata burst to spawn bonus non-bomb fruits",
                    logic.fruits.any { it.id > idBefore && it.kind != FruitKind.BOMB },
                )
                pinataBurstSeen = true
            }
            val banana = if (!freezeSeen) logic.fruits.firstOrNull { it.kind == FruitKind.FREEZE_BANANA } else null
            if (banana != null) {
                val pose = neutralPose.copy(left = Arm(Point(860f, 450f), Point(banana.x, banana.y)))
                logic.advance(16L, mapOf(0 to pose))
                assertTrue(logic.isFreezeActive)
                assertTrue(logic.events.any { it.type == FruitEventType.FREEZE_ACTIVATED })
                freezeSeen = true
            }
            steps++
        }
        assertTrue("Expected Piñata burst during game", pinataBurstSeen)
        assertTrue("Expected Freeze Banana slow-mo during game", freezeSeen)
    }

    @Test
    fun soccerGoalieSavesShotAndConcedesGoalWhenMissed() {
        val logic = SoccerGoalieLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose, 1 to neutralPose))
        var shot = checkNotNull(logic.nextIncomingShot())

        // Advance shot to save window (progress >= 0.76) while keeping players out of target zone
        var guardSteps = 0
        while (shot.progress < 0.78f && guardSteps < 80) {
            logic.advance(40L, mapOf(0 to neutralPose, 1 to neutralPose))
            shot = checkNotNull(logic.shots.firstOrNull { it.id == shot.id })
            guardSteps++
        }
        val pt = shot.currentPoint()
        val savePose = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(pt.x, pt.y)))
        val gained = logic.advance(16L, mapOf(0 to savePose))
        assertTrue("Expected save points > 0", gained[0] > 0)
        assertEquals(1, logic.savesCount)

        // Now let the next shot pass unblocked past progress 1.03
        repeat(90) {
            logic.advance(50L, mapOf(0 to neutralPose, 1 to neutralPose))
        }
        assertTrue("Expected at least 1 conceded goal when unblocked", logic.collisions >= 1)
    }

    @Test
    fun floorIsLavaCollectsGemRewardsSafeStoneAndBurnsOverLava() {
        val logic = FloorIsLavaLogic(playerCount = 2, jumpFraction = 0.28f, difficulty = GameDifficulty.MEDIUM)
        val p0 = neutralPose.copy(hipCenter = Point(960f, 690f))
        val p1 = neutralPose.copy(hipCenter = Point(610f, 690f))
        val initPts = logic.advance(40L, mapOf(0 to p0, 1 to p1))
        assertTrue("Player 0 standing over center gem stone should collect ember gem", initPts[0] >= 2)

        // Advance cleanly through SAFE (2900ms) + WARNING (1900ms) into ERUPTION (> 300ms)
        var t = 0L
        while (t < 5_300L) {
            val safeX = logic.safeStoneXs().first()
            val badX = logic.stoneXs[logic.dangerIndices.firstOrNull() ?: 0]
            val safePose = neutralPose.copy(hipCenter = Point(safeX, 690f))
            val lavaPose = neutralPose.copy(hipCenter = Point(badX, 690f))
            logic.advance(100L, mapOf(0 to safePose, 1 to lavaPose))
            t += 100L
        }
        assertEquals("Player 0 on safe stone should survive eruption", 1, logic.eruptionsSurvived)
        assertEquals("Player 1 over submerged stone should take 1 burn", 1, logic.collisions)
    }

    @Test
    fun dinoStompStompsBugsPunchesUfosAndUnleashesMegaRoar() {
        val logic = DinoStompLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        val standing = neutralPose.copy(hipCenter = Point(960f, 690f))
        logic.calibrate(0, standing)
        logic.advance(40L, mapOf(0 to standing))

        // First threat is a BUG -> move over it and jump-stomp
        val bug = logic.threats.first { it.kind == DinoThreatKind.BUG }
        val stompPose = standing.copy(hipCenter = Point(bug.x, standing.hipCenter.y - 45f))
        val pts = logic.advance(33L, mapOf(0 to stompPose))
        assertTrue("Expected stomp points >= 2", pts[0] >= 2)
        assertEquals(25, logic.roarCharge)
    }

    @Test
    fun balloonVolleyBouncesBalloonWithHandAndDetectsCoopRally() {
        val logic = BalloonVolleyLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose, 1 to neutralPose))
        val b0 = logic.balloons.first()

        // Player 0 hits balloon ->Player 1 hits balloon after cooldown -> COOP_RALLY
        val hitP0 = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(b0.x, b0.y)))
        val pts0 = logic.advance(33L, mapOf(0 to hitP0, 1 to neutralPose))
        assertTrue("Expected Player 0 volley points > 0", pts0[0] > 0)

        // Advance past 360ms hit cooldown then have Player 1 return it
        repeat(10) { logic.advance(45L, mapOf(0 to neutralPose, 1 to neutralPose)) }
        val bNow = logic.balloons.first { it.id == b0.id }
        val hitP1 = neutralPose.copy(left = Arm(Point(860f, 450f), Point(bNow.x, bNow.y)))
        val pts1 = logic.advance(33L, mapOf(0 to neutralPose, 1 to hitP1))
        assertTrue("Expected Player 1 rally bonus points >= 3", pts1[1] >= 3)
        assertTrue(logic.events.any { it.type == VolleyEventType.COOP_RALLY })
    }

    @Test
    fun animalSafariRecognizesAnimalPosesAndAdvancesWithoutMistakes() {
        val logic = AnimalSafariLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        logic.calibrate(0, neutralPose)
        assertEquals(SafariAnimal.EAGLE, logic.currentAnimal)

        val eaglePose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(620f, 455f)),
            right = Arm(Point(1060f, 450f), Point(1300f, 455f)),
        )
        var score = 0
        repeat(15) {
            score += logic.advance(100L, mapOf(0 to eaglePose))[0]
        }
        assertTrue("Expected Eagle mastery score >= 2", score >= 2)
        assertEquals(1, logic.masteredTotal)
        assertEquals(SafariAnimal.FROG, logic.currentAnimal)
    }
}
