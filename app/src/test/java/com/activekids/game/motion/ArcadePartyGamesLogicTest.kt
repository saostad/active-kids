package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArcadePartyGamesLogicTest {
    private val neutralPose = MotionPose(
        left = Arm(Point(860f, 450f), Point(50f, 50f)),
        right = Arm(Point(1060f, 450f), Point(1870f, 50f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 240f,
    )

    @Test
    fun tossesCoverAllFourEdgesInRandomOrderAndCrossThePlayfield() {
        fun simulate(seed: Int): List<FruitEdge> {
            val logic = FruitNinjaLogic(random = Random(seed))
            val launches = linkedMapOf<Int, FruitEntity>()
            val crossed = mutableSetOf<Int>()
            repeat(900) {
                logic.advance(16L, emptyMap())
                for (fruit in logic.fruits) {
                    if (fruit.id !in launches) {
                        launches[fruit.id] = fruit
                        assertTrue("Fruit ${fruit.id} should begin outside its entry edge", when (fruit.launchEdge) {
                            FruitEdge.TOP -> fruit.y < 0f
                            FruitEdge.RIGHT -> fruit.x > GameSpace.WIDTH
                            FruitEdge.BOTTOM -> fruit.y > GameSpace.HEIGHT
                            FruitEdge.LEFT -> fruit.x < 0f
                            null -> false
                        })
                    }
                    if (fruit.x in 320f..1600f && fruit.y in 300f..720f) crossed += fruit.id
                }
            }
            val firstFourWaves = listOf(1, 2, 3, 5).map { checkNotNull(launches.getValue(it).launchEdge) }
            assertEquals(FruitEdge.entries.toSet(), firstFourWaves.toSet())
            val stillFlying = logic.fruits.map { it.id }
            assertTrue("The opening tosses should be cleared", stillFlying.none { it <= 5 })
            assertTrue("Every completed toss should reach the playfield", (launches.keys - stillFlying).all { it in crossed })
            return firstFourWaves
        }

        assertTrue((1..6).map(::simulate).distinct().size > 1)
    }

    @Test
    fun loweringFlightSpeedGivesMoreTimeBeforeTheSameTossArrives() {
        val faster = FruitNinjaLogic(flightSpeedPercent = 125f, random = Random(3))
        val slower = FruitNinjaLogic(flightSpeedPercent = 65f, random = Random(3))

        assertEquals(waitForFirstFruit(faster).launchEdge, waitForFirstFruit(slower).launchEdge)
        assertTrue("The slower toss should take longer to enter", slower.elapsedMs > faster.elapsedMs)
    }

    @Test
    fun aSingleSweepCanClearThePairedToss() {
        val logic = FruitNinjaLogic(random = Random(3))
        fun pairOnScreen() = logic.fruits.filter { it.id in 3..4 && it.isOnScreen }
        while (logic.elapsedMs < 5000 && pairOnScreen().size < 2) logic.advance(16, emptyMap())
        val pair = pairOnScreen()
        assertEquals(2, pair.size)
        val (first, second) = pair
        val dx = second.x - first.x
        val dy = second.y - first.y
        fun swipeAt(x: Float, y: Float) = mapOf(0 to neutralPose.copy(right = neutralPose.right.copy(hand = Point(x, y))))
        logic.advance(16, swipeAt(first.x - dx, first.y - dy))
        logic.advance(16, swipeAt(second.x + dx, second.y + dy))
        assertTrue(logic.fruits.none { it.id == 3 || it.id == 4 })
        assertTrue(logic.events.any { it.type == FruitEventType.COMBO_BONUS && it.comboCount >= 2 })
    }

    @Test
    fun aBombCostsOnlyThePlayerWhoSwipedItAHeart() {
        val logic = FruitNinjaLogic(playerCount = 2, random = Random(3))
        while (logic.elapsedMs < 10000 && logic.fruits.none { it.kind == FruitKind.BOMB && it.isOnScreen }) {
            logic.advance(16, mapOf(0 to neutralPose, 1 to neutralPose))
        }
        val bomb = logic.fruits.first { it.kind == FruitKind.BOMB && it.isOnScreen }
        val hitter = neutralPose.copy(right = neutralPose.right.copy(hand = Point(bomb.x, bomb.y)))
        logic.advance(16, mapOf(0 to neutralPose, 1 to hitter))
        assertEquals(0, logic.mistakesFor(0))
        assertEquals(1, logic.mistakesFor(1))
    }

    @Test
    fun restingHandAndReacquiredHandDoNotCutFruit() {
        val logic = FruitNinjaLogic(random = Random(3))
        val fruit = waitForFirstFruit(logic)
        val hand = Point(fruit.x, fruit.y)
        fun pose(x: Float) = neutralPose.copy(right = neutralPose.right.copy(hand = Point(x, hand.y)))
        repeat(4) { tick ->
            logic.advance(16, mapOf(0 to pose(hand.x + tick % 2)))
            assertEquals(0, logic.slicedCount)
        }
        logic.advance(16, emptyMap())
        logic.advance(16, mapOf(0 to pose(hand.x + 32)))
        assertEquals(0, logic.slicedCount)
        logic.advance(16, mapOf(0 to pose(hand.x - 32)))
        assertEquals(1, logic.slicedCount)
    }

    @Test
    fun smallMovementsCanBuildASingleSwipe() {
        val logic = FruitNinjaLogic(swipeDistance = 18f, random = Random(3))
        val fruit = waitForFirstFruit(logic)
        for (offset in listOf(0f, 8f, 16f, 24f)) {
            val pose = neutralPose.copy(right = neutralPose.right.copy(hand = Point(fruit.x + offset, fruit.y)))
            logic.advance(16, mapOf(0 to pose))
            assertEquals(if (offset < 18f) 0 else 1, logic.slicedCount)
        }
    }

    @Test
    fun fruitNinjaSlicesFruitAwardsPunchComboAndChargesBombs() {
        val logic = FruitNinjaLogic(random = Random(3))
        val target = waitForFirstFruit(logic)

        // Swipe through the fruit once both hand positions have been sampled.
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
            bomb = logic.fruits.firstOrNull { it.kind == FruitKind.BOMB && it.isOnScreen }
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
        val logic = FruitNinjaLogic(random = Random(3))
        val target = waitForFirstFruit(logic)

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
        val logic = FruitNinjaLogic(random = Random(3))
        var activated = false
        var steps = 0
        while (!activated && steps < 220) {
            val target = logic.fruits.firstOrNull { it.kind != FruitKind.BOMB && it.isOnScreen }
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
        val logic = FruitNinjaLogic(random = Random(3))
        var pinataBurstSeen = false
        var freezeSeen = false
        var steps = 0
        while ((!pinataBurstSeen || !freezeSeen) && steps < 300) {
            logic.advance(80L, mapOf(0 to neutralPose))
            val pinata = if (!pinataBurstSeen) logic.fruits.firstOrNull { it.kind == FruitKind.PINATA && it.isOnScreen } else null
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
            val banana = if (!freezeSeen) logic.fruits.firstOrNull { it.kind == FruitKind.FREEZE_BANANA && it.isOnScreen } else null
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

    private fun waitForFirstFruit(logic: FruitNinjaLogic): FruitEntity {
        repeat(60) {
            logic.advance(16L, emptyMap())
            logic.fruits.firstOrNull { it.isOnScreen }?.let { return it }
        }
        error("The first toss did not enter the screen")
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
        var rippleSeen = false
        repeat(90) {
            logic.advance(50L, mapOf(0 to neutralPose, 1 to neutralPose))
            if (logic.netRipples.isNotEmpty()) rippleSeen = true
        }
        assertTrue("Expected at least 1 conceded goal when unblocked", logic.collisions >= 1)
        assertTrue("Expected net ripple on conceded goal", rippleSeen)
    }

    @Test
    fun soccerGoalieWindupPunchClearAndGoldenGloveWorkCleanly() {
        val logic = SoccerGoalieLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose))
        var kicked = false
        var steps = 0
        while (!kicked && steps < 30) {
            logic.advance(40L, mapOf(0 to neutralPose))
            if (logic.events.any { it.type == SoccerEventType.SHOT_KICKED }) kicked = true
            steps++
        }
        assertTrue("Expected striker windup to emit SHOT_KICKED", kicked)

        // Advance until shot enters save window, then fast-punch clear to earn bonus & charge keeperMeter
        var goldenActivated = false
        var punchSeen = false
        var saveBurstSeen = false
        var totalSteps = 0
        while (!goldenActivated && totalSteps < 400) {
            val s = logic.nextIncomingShot()
            if (s != null && s.inFlight && s.progress in 0.74f..0.98f) {
                val pt = s.currentPoint()
                val pre = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(pt.x - 140f, pt.y)))
                logic.advance(16L, mapOf(0 to pre))
                val nowS = logic.shots.firstOrNull { it.id == s.id }
                if (nowS != null) {
                    val curPt = nowS.currentPoint()
                    val punch = neutralPose.copy(right = Arm(Point(1060f, 450f), Point(curPt.x, curPt.y)))
                    val gained = logic.advance(16L, mapOf(0 to punch))
                    if (gained[0] >= 3) punchSeen = true
                    if (logic.events.any { it.saveStyle == SaveStyle.PUNCH_CLEAR }) punchSeen = true
                    if (logic.saveBursts.isNotEmpty()) saveBurstSeen = true
                    if (logic.isGoldenGloveActive) goldenActivated = true
                }
            } else {
                logic.advance(40L, mapOf(0 to neutralPose))
            }
            totalSteps++
        }
        assertTrue("Expected fast hand parry to trigger PUNCH_CLEAR", punchSeen)
        assertTrue("Expected saving shots to fill keeperCharge and activate Golden Glove", goldenActivated)
        assertTrue("Expected visual save burst on parry", saveBurstSeen)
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
    fun floorIsLavaStoneSinksAirborneJumpSavesAndMagmaShieldAbsorbsBurn() {
        val logic = FloorIsLavaLogic(playerCount = 1, jumpFraction = 0.28f, difficulty = GameDifficulty.MEDIUM)
        val standingCenter = neutralPose.copy(hipCenter = Point(960f, 690f))
        logic.calibrate(0, standingCenter)
        logic.advance(40L, mapOf(0 to standingCenter))

        // Step through SAFE into WARNING -> verify PHASE_WARNING fires
        var warningSeen = false
        var eruptionSeen = false
        var airSaveSeen = false
        var shieldReadySeen = false
        var shieldSavedSeen = false
        var t = 0L
        while (t < 24_000L && (!shieldSavedSeen || !airSaveSeen || !warningSeen || !eruptionSeen)) {
            val badIdx = logic.dangerIndices.firstOrNull() ?: 0
            val dangerX = logic.stoneXs[badIdx]
            val gemX = logic.gemStoneIndex?.let { logic.stoneXs[it] } ?: 960f

            val pose = when {
                logic.magmaShieldCount > 0 && logic.phase != LavaPhase.SAFE ->
                    standingCenter.copy(hipCenter = Point(dangerX, 690f))
                !airSaveSeen && logic.phase != LavaPhase.SAFE ->
                    standingCenter.copy(hipCenter = Point(dangerX, 690f - 52f))
                logic.phase == LavaPhase.SAFE ->
                    standingCenter.copy(hipCenter = Point(gemX, 690f))
                else ->
                    standingCenter.copy(hipCenter = Point(logic.safeStoneXs().first(), 690f))
            }
            logic.advance(80L, mapOf(0 to pose))
            for (ev in logic.events) {
                if (ev.type == LavaEventType.PHASE_WARNING) warningSeen = true
                if (ev.type == LavaEventType.PHASE_ERUPTION) eruptionSeen = true
                if (ev.type == LavaEventType.WAVE_SAFE && ev.airborneSave) airSaveSeen = true
                if (ev.type == LavaEventType.SHIELD_READY) shieldReadySeen = true
                if (ev.type == LavaEventType.SHIELD_SAVED) shieldSavedSeen = true
            }
            if (logic.phase == LavaPhase.ERUPTION && logic.phaseProgress > 0.35f) {
                assertTrue("Danger stone should sink during eruption", logic.stoneSink[badIdx] > 0.3f)
            }
            t += 80L
        }
        assertTrue("Expected PHASE_WARNING event", warningSeen)
        assertTrue("Expected PHASE_ERUPTION event", eruptionSeen)
        assertTrue("Expected airborne jump over lava to score air save", airSaveSeen)
        assertTrue("Expected collecting gems/waves to charge Magma Shield", shieldReadySeen)
        assertTrue("Expected Magma Shield to absorb a burn safely", shieldSavedSeen)
        assertEquals("Shielded player should have zero burn collisions", 0, logic.collisions)
    }

    @Test
    fun highVolleyRisesAboveTheOldCeilingAndFloatsBackToContactHeight() {
        val logic = BalloonVolleyLogic()
        logic.advance(16, emptyMap())
        val target = logic.balloons.first()
        val hand = neutralPose.copy(right = neutralPose.right.copy(hand = Point(target.x, target.y)))
        logic.advance(16, mapOf(0 to hand))
        val hit = logic.balloons.first { it.id == target.id }
        assertTrue(logic.events.any { it.type == VolleyEventType.BOUNCED })

        var peakY = hit.y
        var returnMs = 0
        for (ms in 16..5000 step 16) {
            logic.advance(16, emptyMap())
            val ball = logic.balloons.first { it.id == hit.id }
            peakY = minOf(peakY, ball.y)
            if (ball.vy > 0f && ball.y >= hit.y) {
                returnMs = ms
                break
            }
        }
        assertTrue("Balloon apex was ${peakY}px", peakY in hit.radius..155f)
        assertTrue("Returned to hand height after ${returnMs}ms", returnMs in 3200..3600)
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
    fun balloonVolleyScoresHeadFootTrickBonusesHoopAndPartyFever() {
        val logic = BalloonVolleyLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        logic.advance(33L, mapOf(0 to neutralPose))
        val b0 = logic.balloons.first()

        // Head trick hit awards head bonus and records VolleyHitPart.HEAD
        val headShoulderY = b0.y + neutralPose.torsoHeight * 0.25f
        val headPose = neutralPose.copy(
            left = Arm(Point(b0.x - 100f, headShoulderY), Point(b0.x - 160f, 900f)),
            right = Arm(Point(b0.x + 100f, headShoulderY), Point(b0.x + 160f, 900f)),
        )
        val pts = logic.advance(33L, mapOf(0 to headPose))
        assertTrue("Expected header hit points >= 2", pts[0] >= 2)
        assertTrue(logic.events.any { it.type == VolleyEventType.BOUNCED && it.hitPart == VolleyHitPart.HEAD })
        assertTrue(logic.ripples.isNotEmpty())

        // Keep bouncing active balloons until HOOP_BONUS and PARTY_FEVER_STARTED trigger
        var feverSeen = false
        var hoopSeen = false
        var steps = 0
        while ((!feverSeen || !hoopSeen) && steps * 45 < 60_000) {
            val target = logic.balloons.maxByOrNull { it.y }
            val pose = if (target != null && target.y >= 450f) {
                val pushDx = ((logic.hoopX - target.x) * 0.55f).coerceIn(-220f, 220f)
                neutralPose.copy(
                    hipCenter = Point(target.x - pushDx, 690f),
                    right = Arm(Point(target.x + 80f, 450f), Point(target.x, target.y)),
                )
            } else {
                neutralPose
            }
            logic.advance(45L, mapOf(0 to pose))
            for (ev in logic.events) {
                if (ev.type == VolleyEventType.HOOP_BONUS) hoopSeen = true
                if (ev.type == VolleyEventType.PARTY_FEVER_STARTED) feverSeen = true
            }
            steps++
        }
        assertTrue("Expected Party Fever activation from repeated volleys", feverSeen)
        assertTrue("Expected solo Sky Hoop bonus", hoopSeen)
    }

    @Test
    fun safariDealsEveryAnimalBeforeReshufflingAndNeverRepeatsAtTheBoundary() {
        val logic = AnimalSafariLogic(random = Random(8))
        fun collectDeck() = List(SafariAnimal.entries.size) {
            val dealt = logic.currentAnimal
            logic.advance(12_000L, emptyMap())
            dealt
        }
        val first = collectDeck()
        val second = collectDeck()
        assertEquals(SafariAnimal.entries.toSet(), first.toSet())
        assertEquals(first.toSet(), second.toSet())
        assertTrue(first != second)
        assertTrue(first.last() != second.first())
    }

    @Test
    fun clappingSealRequiresOpenThenClosedHandsFromTheSamePlayer() {
        val logic = AnimalSafariLogic(playerCount = 2, random = Random(24))
        repeat(SafariAnimal.entries.size) { if (logic.currentAnimal != SafariAnimal.SEAL) logic.advance(12_000L, emptyMap()) }
        assertEquals(SafariAnimal.SEAL, logic.currentAnimal)
        val open = neutralPose.copy(left = neutralPose.left.copy(hand = Point(705f, 532f)),
            right = neutralPose.right.copy(hand = Point(1215f, 532f)))
        val closed = neutralPose.copy(left = neutralPose.left.copy(hand = Point(935f, 524f)),
            right = neutralPose.right.copy(hand = Point(985f, 524f)))
        // The second player is using the opposite camera orientation.
        val mirroredOpen = open.copy(left = open.right, right = open.left)
        val mirroredClosed = closed.copy(left = closed.right, right = closed.left)
        repeat(15) { logic.advance(100L, mapOf(0 to open, 1 to mirroredClosed)) }
        assertTrue(logic.completedSlots.isEmpty())
        // Holding only the closed pose cannot complete the second player's card, even if Player 1 claps.
        repeat(2) { logic.advance(100L, mapOf(0 to closed, 1 to mirroredClosed)) }
        assertEquals(setOf(0), logic.completedSlots)
        repeat(2) { logic.advance(100L, mapOf(0 to closed, 1 to mirroredOpen)) }
        repeat(2) { logic.advance(100L, mapOf(0 to closed, 1 to mirroredClosed)) }
        assertEquals(setOf(0, 1), logic.completedSlots)
        assertEquals(setOf(SafariAnimal.SEAL), logic.masteredAnimals)
    }

    @Test
    fun animalSafariRecognizesAnimalPosesAndAdvancesWithoutMistakes() {
        val logic = AnimalSafariLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM, random = Random(47))
        logic.calibrate(0, neutralPose)
        repeat(SafariAnimal.entries.size) { if (logic.currentAnimal != SafariAnimal.EAGLE) logic.advance(12_000L, emptyMap()) }
        assertEquals(SafariAnimal.EAGLE, logic.currentAnimal)

        val eaglePose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(620f, 455f)),
            right = Arm(Point(1060f, 450f), Point(1300f, 455f)),
        )
        var score = 0
        repeat(20) {
            score += logic.advance(100L, mapOf(0 to eaglePose))[0]
        }
        assertTrue("Expected Eagle mastery score >= 2", score >= 2)
        assertEquals(1, logic.masteredTotal)
        assertTrue(logic.currentAnimal != SafariAnimal.EAGLE)
    }

    @Test
    fun animalSafariTracksMasteredAlbumStampsAndAwardsFullAlbumBonus() {
        val logic = AnimalSafariLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM, random = Random(47))
        logic.calibrate(0, neutralPose)
        val shY = neutralPose.shoulderCenter.y
        var albumCompleteSeen = false
        var steps = 0
        while (!albumCompleteSeen && steps < SafariAnimal.entries.size * 25) {
            val pose = when (logic.currentAnimal) {
                SafariAnimal.EAGLE -> neutralPose.copy(
                    left = Arm(Point(860f, shY), Point(610f, shY)),
                    right = Arm(Point(1060f, shY), Point(1310f, shY)),
                )
                SafariAnimal.FROG -> neutralPose.copy(hipCenter = Point(960f, neutralPose.hipCenter.y + 55f))
                SafariAnimal.FLAMINGO -> MotionPose(
                    left = Arm(Point(860f, shY), Point(640f, shY)),
                    right = Arm(Point(1100f, shY), Point(1360f, shY)),
                    hipCenter = neutralPose.hipCenter,
                    torsoHeight = neutralPose.torsoHeight,
                )
                SafariAnimal.ELEPHANT -> neutralPose.copy(
                    right = Arm(Point(1060f, shY), Point(960f, shY + 140f)),
                )
                SafariAnimal.GIRAFFE -> neutralPose.copy(
                    left = Arm(Point(860f, shY), Point(820f, shY - 120f)),
                    right = Arm(Point(1060f, shY), Point(1100f, shY - 120f)),
                )
                SafariAnimal.CRAB -> neutralPose.copy(
                    left = Arm(Point(860f, shY), Point(640f, shY)),
                    right = Arm(Point(1060f, shY), Point(1280f, shY)),
                    hipCenter = Point(960f, neutralPose.hipCenter.y + 30f),
                )
                else -> {
                    val hands = checkNotNull(logic.targetHands(0))
                    neutralPose.copy(
                        left = neutralPose.left.copy(hand = hands.left(neutralPose.shoulderCenter, neutralPose.torsoHeight)),
                        right = neutralPose.right.copy(hand = hands.right(neutralPose.shoulderCenter, neutralPose.torsoHeight)),
                    )
                }
            }
            logic.advance(100L, mapOf(0 to pose))
            if (logic.events.any { it.type == SafariEventType.ALBUM_COMPLETE }) albumCompleteSeen = true
            steps++
        }
        assertTrue("Expected mastering all animals to complete album", albumCompleteSeen)
        assertEquals(1, logic.albumCompleteCount)
        assertEquals(SafariAnimal.entries.size, logic.masteredTotal)
    }
}
