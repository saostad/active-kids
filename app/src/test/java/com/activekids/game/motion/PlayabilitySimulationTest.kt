package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.bubblepop.BubblePopConfig
import com.activekids.game.bubblepop.BubblePopLogic
import com.activekids.game.bubblepop.HandPoint
import com.activekids.game.effectiveFor
import com.activekids.game.roundGoal
import com.activekids.settings.GameDifficulty
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sign
import kotlin.random.Random

class PlayabilitySimulationTest {
    private val settings = AppSettings(roundSeconds = 30, minimumWinSeconds = 0, hazardPracticeSeconds = 0)
    private val frames = longArrayOf(16, 33, 50, 24, 8, 9)
    private val body = MotionPose(
        Arm(Point(847f, 450f), Point(816f, 670f)),
        Arm(Point(1073f, 450f), Point(1104f, 670f)),
        Point(960f, 690f), 240f,
    )

    @Test
    fun meteorDefendersHaveTimeToReactAndCanRecoverFromAMissOnEveryDifficulty() {
        val game = GameKind.METEOR_SHIELD
        for (level in GameDifficulty.entries) for (count in 1..2) {
            val play = settings.withAllDifficulties(level)
            val tuned = play.effectiveFor(game)
            val radius = GameSpace.HEIGHT * tuned.meteorRadiusPercent / 100f
            val lane = GameSpace.WIDTH / count
            val margin = radius + 70f / count
            val zones = (0 until count).associateWith { (it * lane + margin)..((it + 1) * lane - margin) }
            for (moving in listOf(false, true)) {
                val field = MeteorShieldLogic(ms(tuned.meteorTravelSeconds), ms(tuned.meteorSpacingSeconds),
                    radius, Random(314), enableSpecialMeteors = true, movePercent = tuned.meteorGuardPercent)
                val objective = ObjectiveLogic(game.roundGoal(play))
                val scores = IntArray(count)
                val xs = FloatArray(count) { (it + 0.5f) * lane }
                var time = 0L
                var frame = 0
                while (time < 30_000L && objective.result == null) {
                    val dt = minOf(30_000L - time, frames[frame++ % frames.size])
                    val poses = zones.mapValues { (slot, _) ->
                        // Wait half a second, deliberately skip the opening rock and move at finite speed.
                        val rock = field.meteors.filter { it.slot == slot && it.impact > ms(tuned.meteorTravelSeconds) &&
                            time - (it.impact - it.travelDurationMs) >= 500L }.minByOrNull { it.impact }
                        if (rock != null && moving) {
                            val target = field.center(rock).x
                            val step = dt * 1.4f
                            xs[slot] += (target - xs[slot]).coerceIn(-step, step)
                        }
                        listOf(Point(xs[slot], 660f))
                    }
                    field.advance(dt, zones, poses, objective.heartRecoveryEligible(zones.keys))
                    field.events.forEach { scores[it.slot] += it.points }
                    time += dt
                    objective.advance(GameSummary("Playing", ((30_999L - time) / 1000).toInt(), scores.toList(),
                        field.baseHits, zones.keys.associateWith(field::baseHitsFor)), dt)
                }
                val note = "$level players=$count moving=$moving scores=${scores.toList()} misses=${field.baseHits}"
                if (moving) {
                    assertEquals(note, RoundResult.WON, objective.result)
                    assertTrue(note, scores.all { it > 0 })
                } else assertEquals(note, 0, scores.sum())
            }
        }
    }

    @Test
    fun keepingGoalRequiresMovementButAllowsLateReactionsAndMissedShots() {
        for (difficulty in GameDifficulty.entries) {
            val play = settings.withAllDifficulties(difficulty)
            val goal = GameKind.SOCCER_GOALIE.roundGoal(play)
            fun defend(move: Boolean): Int {
                val field = SoccerGoalieLogic(difficulty = difficulty)
                var points = 0
                var frame = 0
                while (field.elapsedMs < play.roundSeconds * 1000L) {
                    val shot = field.nextIncomingShot()
                    val pose = if (move && shot != null && shot.id % 4 != 0 && shot.progress >= .83f) {
                        val pt = shot.currentPoint()
                        if (pt.x < body.hipCenter.x) body.copy(left = body.left.copy(hand = pt))
                        else body.copy(right = body.right.copy(hand = pt))
                    } else body
                    points += field.advance(frames[frame++ % frames.size], mapOf(0 to pose))[0]
                }
                return points
            }
            val idle = defend(false)
            val moving = defend(true)
            val result = "$difficulty idle=$idle target=${goal.target} moving=$moving"
            assertTrue(result, idle < goal.target && moving >= goal.target)
        }
    }

    @Test
    fun bubblePopCanBeWonByReachingOnlyForBubblesWithinArmRange() {
        val cfg = BubblePopConfig(
            30_000, 0, settings.bubblesPerSecond, GameSpace.HEIGHT * settings.bubbleSizePercent / 100,
            GameSpace.HEIGHT * settings.handRadiusPercent / 100, ms(settings.bubbleRiseSeconds), 1,
        )
        val bubbles = BubblePopLogic(cfg, GameSpace.WIDTH, GameSpace.HEIGHT, Random(11))
        var hand = Point(860f, 670f)
        var choice = 0L
        var target = hand
        runToGoal(GameKind.BUBBLE_POP) { time, dt ->
            if (time >= choice) {
                target = bubbles.bubbles.filter { it.x in 700f..1220f && it.y in 355f..840f }
                    .minByOrNull { hand.distanceTo(Point(it.x, it.y)) }?.let { Point(it.x, it.y) } ?: body.hipCenter
                choice = time + 350
            }
            hand = Point(
                hand.x + (target.x - hand.x).coerceIn(-dt * 0.9f, dt * 0.9f),
                hand.y + (target.y - hand.y).coerceIn(-dt * 0.9f, dt * 0.9f),
            )
            bubbles.update(dt, listOf(HandPoint(0, hand.x, hand.y)))
            bubbles.scores.toList() to 0
        }
    }

    @Test
    fun trailDashCanRecoverFromACollisionAndAccumulatesMistakes() {
        val trail = TrailDashLogic(
            ms(settings.runnerApproachSeconds), ms(settings.runnerSpacingSeconds), settings.runnerStepPercent / 100f,
            settings.runnerJumpPercent / 100f, ms(settings.runnerJumpSeconds), Random(18),
        )
        val center = Point(950f, 690f)
        trail.calibrate(center, 240f)
        var score = 0
        runToGoal(GameKind.TRAIL_DASH) { _, dt ->
            val next = trail.obstacles.firstOrNull()
            val dodge = next != null && trail.collisions > 0 && trail.progress(next) > 0.77f
            val position = if (dodge && next.lane == TrailLane.CENTER) center.copy(x = 1120f) else center
            score += trail.advance(dt, position)
            listOf(score) to trail.collisions
        }
        assertEquals(1, trail.collisions)
    }

    /** Someone who needs half a second to react and 400 ms for a side step gets through every level at full speed. */
    @Test
    fun trailDashStaysPlayableAtItsFastest() {
        val fast = settings.copy(runnerSpeedGainPercent = 100)
        for (zone in TrailZone.running) {
            val duration = 240_000L
            val plan = TrailPlan(7, 0.03f, 270f, 210f, 270f, zone, finish = duration * .03f)
            val trail = TrailDashLogic(
                ms(fast.runnerApproachSeconds), ms(fast.runnerSpacingSeconds), fast.runnerStepPercent / 100f,
                fast.runnerJumpPercent / 100f, ms(fast.runnerJumpSeconds), Random(7), enableAdvancedFeatures = true,
                stage = TrailStage(zone, 1), actMs = duration, speedGain = fast.runnerSpeedGainPercent / 100f, plan = plan,
            )
            val center = Point(950f, 690f)
            trail.calibrate(center, 240f)
            var x = 0f
            var goal = 0f
            var row = -1L
            var decideAt = 0L
            var rows = 0
            var hits = 0
            var time = 0L
            while (time < 22_000L) {
                time += 16L
                val next = trail.obstacles.firstOrNull { it.arrivesAtMs > trail.courseMs && trail.onPath(it.road, it.arrivesAtMs) }
                if (next != null && next.arrivesAtMs != row) {
                    row = next.arrivesAtMs
                    decideAt = time + 500L
                    rows++
                    val special = plan.at(row * plan.metresPerMs)
                    assertTrue("$zone: an obstacle stands in a stunt", special == null || special.splits)
                }
                var height = 0f
                if (next != null && time >= decideAt && next.fullWidth) {
                    // A lane change cannot clear a pontoon or a low sail. The same
                    // reaction delay applies to these deliberate vertical moves.
                    val until = (row - trail.courseMs) / trail.courseRate
                    val progress = (1f - until / 300f).coerceIn(0f, 1f)
                    height = (if (next.kind == TrailObstacleKind.LOG) -.42f else .36f) * progress
                } else if (next != null && time >= decideAt) {
                    val blocked = trail.obstacles.filter { it.arrivesAtMs == row }.map { it.lane }
                    val free = TrailLane.entries - blocked.toSet()
                    goal = free.map { it.ordinal - 1f }.minByOrNull { kotlin.math.abs(it - x) } ?: x
                }
                x += (goal - x).coerceIn(-16f / 400f, 16f / 400f)
                trail.advance(16L, center.copy(x = center.x + x * 240f, y = center.y + height * 240f))
                // Only holes are handled separately by the sky-road tests.
                hits += trail.events.count { it.type == TrailEventType.HIT && it.obstacle != TrailObstacleKind.GAP }
            }
            assertTrue("$zone: only $rows rows", rows >= 8)
            assertTrue("$zone: $hits hits in $rows rows", hits <= 1)
            assertTrue("$zone: the course is ${trail.courseRate}x", trail.courseRate in 1f..2.4f)
        }
    }

    @Test
    fun freezeDanceAcceptsSmallJitterAndBriefTrackingGapsButRejectsMoves() {
        val dance = FreezeDanceLogic(
            ms(settings.danceSeconds), ms(settings.freezeSeconds), settings.freezeTolerancePercent / 100f,
            ms(settings.freezeTrackingGraceSeconds),
            reactionMs = ms(settings.freezeReactionSeconds),
        )
        var score = 0
        var previousWasMissing = false
        runToGoal(GameKind.FREEZE_DANCE) { time, dt ->
            val missing = !previousWasMissing && time % 991 < 42
            previousWasMissing = missing
            val hand = checkNotNull(body.left.hand)
            val smallJitter = if (dance.freezing) hand.copy(x = hand.x + ((time % 9) - 4))
                else hand.copy(y = hand.y - if (time % 850 < 425) 225 else 0)
            val honest = body.copy(left = body.left.copy(hand = smallJitter))
            val moving = body.copy(left = body.left.copy(hand = hand.copy(x = hand.x - if (time % 500 < 220) 185 else 0)))
            val poses = if (missing) mapOf(1 to moving) else mapOf(0 to honest, 1 to moving)
            val winners = dance.advance(dt, poses)
            assertFalse(1 in winners)
            if (0 in winners) score++
            listOf(score, 0) to 0
        }
    }

    @Test
    fun jetstreamCanBeWonWithDelayedSteeringAndActionsEvenOnTheFastestCourse() {
        val fast = settings.copy(jetSpeedKmh = 900f, jetSpacingMeters = 400f, jetBoostPercent = 50f,
            jetBoostSeconds = 3f, jetSteerSpeed = 2.5f, jetObstaclePercent = 55f)
        val actSeconds = 60
        for (course in listOf(settings, fast)) for (act in 1..TrailStage.ACTS) for (level in GameDifficulty.entries) {
            val stage = TrailStage(TrailZone.JETSTREAM, act)
            val tuned = stage.flightSettings(course, level)
            val target = RaceCourse.flight(actSeconds * 1000L, 0, tuned).finish
            val race = JetstreamRace(tuned, Random(5), stage.route)
            var reactAt = 0L
            var lean = 0f
            var time = 0L
            while (race.distance < target && time < 2 * actSeconds * 1000L) {
                time += 50L
                val checkpoint = race.checkpoint
                if (time - 50L >= reactAt) {
                    lean = when {
                        checkpoint % 2 == 0 -> 0f
                        stage.route == FlightRoute.SLALOM && race.entry == null -> -kotlin.math.sign(race.obstacle) * race.fullLean * .8f
                        else -> race.fullLean * (if (checkpoint % 4 == 1) .8f else -.8f)
                    }
                }
                val action = race.trick.takeIf { time - 50L >= reactAt && race.arrivalMs <= 550f }
                race.respond(
                    jumping = action == FlightTrick.CLIMB || action == FlightTrick.RELAY,
                    ducking = action == FlightTrick.DIVE, kicked = action == FlightTrick.BREAK, targeted = false,
                )
                race.advance(50L, lean, armsOut = checkpoint % 2 == 0)
                if (race.checkpoint != checkpoint) reactAt = time + 450L
            }
            assertTrue("Act $act ($level): distance ${race.distance} < target $target", race.distance >= target)
            assertTrue("Act $act ($level): too many hits (${race.hits})", race.hits <= course.mistakeLimit)
        }
    }

    @Test
    fun penguinHasTimeForAFullWidthTurnAfterReactingToTheNextRow() {
        val play = settings.copy(roundSeconds = 60)
        for ((speed, travel) in listOf(1.5f to 2.8f, 0.5f to 2f, 2.5f to 5f)) {
            for (seed in 0..15) {
                val custom = play.copy(penguinSteerSpeed = speed, penguinTravelSeconds = travel)
                val ice = PenguinParadeLogic(ms(travel), custom.penguinLeanPercent / 100f, speed, Random(seed))
                var score = 0
                var lastArrival = -1L
                var reactAt = 0L
                runToGoal(GameKind.PENGUIN_PARADE, custom) { time, dt ->
                    val next = ice.rows.firstOrNull()
                    if (next != null && next.arrives != lastArrival) {
                        lastArrival = next.arrives
                        reactAt = time + 450
                    }
                    val error = (next?.fish ?: 0) - ice.position
                    val lean = if (time < reactAt || abs(error) < 0.12f) 0f else sign(error) * custom.penguinLeanPercent / 100f
                    score += ice.advance(dt, lean)
                    listOf(score) to ice.snowbanks
                }
            }
        }
    }

    @Test
    fun meteorShieldCanBeWonAsATeamUsingReachableInterceptZones() {
        val field = MeteorShieldLogic(ms(settings.meteorTravelSeconds), ms(settings.meteorSpacingSeconds),
            GameSpace.HEIGHT * settings.meteorRadiusPercent / 100f, Random(5))
        val zones = linkedMapOf(0 to (435f..655f), 1 to (1265f..1485f))
        val scores = IntArray(2)
        runToGoal(GameKind.METEOR_SHIELD) { time, dt ->
            val hands = field.meteors.filter { field.center(it).y in 370f..760f && time % 2000 > 330 }
                .groupBy { it.slot }.mapValues { (_, meteors) -> listOf(field.center(meteors.first()).copy(x = meteors.first().x + 15f)) }
            field.advance(dt, zones, hands).forEach { scores[it]++ }
            scores.toList() to field.baseHits
        }
        assertTrue(scores.all { it > 0 })
    }

    @Test
    fun everyGameHasATimerLossAndHazardGamesCanLoseEarly() {
        GameKind.entries.forEach { kind ->
            val objective = ObjectiveLogic(kind.roundGoal(settings))
            objective.advance(GameSummary("Playing", 1, listOf(0)), 33)
            assertNull(kind.name, objective.result)
            objective.advance(GameSummary("Finished", 0, listOf(0)), 33)
            assertEquals(kind.name, RoundResult.TIME_OUT, objective.result)
        }
        for (kind in GameKind.entries) {
            val goal = kind.roundGoal(settings)
            val limit = goal.mistakeLimit ?: continue
            val objective = ObjectiveLogic(goal)
            for (hit in 1..limit) {
                assertNull(kind.name, objective.result)
                val secondsLeft = settings.roundSeconds - ((hit - 1) * goal.heartRecoveryMs / 1000L).toInt()
                objective.advance(GameSummary("Playing", secondsLeft, listOf(0), hit), goal.heartRecoveryMs)
            }
            assertEquals(kind.name, RoundResult.TOO_MANY_MISTAKES, objective.result)
        }
    }

    @Test
    fun horseJumpCanWinCourseAndChargesMissedFencesImmediately() {
        val jump = HorseJumpLogic(
            settings.runnerJumpPercent / 100f,
            ms(settings.runnerJumpSeconds),
            fences = HorseJumpCourse.fencesWithin(settings.roundSeconds * 1000L),
        )
        fun horsePose(hipY: Float) = MotionPose(
            body.left, body.right, Point(960f, hipY), 240f,
            leftLeg = Leg(Point(910f, hipY), Point(905f, hipY + 156f), Point(900f, hipY + 307f)),
            rightLeg = Leg(Point(1010f, hipY), Point(1015f, hipY + 156f), Point(1020f, hipY + 307f)),
        )
        val standing = horsePose(690f)
        val jumped = horsePose(610f)
        jump.calibrate(standing)
        var score = 0
        runToGoal(GameKind.HORSE_JUMP) { _, dt ->
            val cue = jump.activeCueFence()
            val shouldJump = cue != null && cue.msUntilTakeoff in -100L..120L
            score += jump.advance(dt, if (shouldJump) jumped else standing)
            listOf(score) to jump.collisions
        }
        assertEquals(0, jump.collisions)
        assertTrue(jump.clearedCount >= 2)
    }

    @Test
    fun coasterRushCanWinRoundGoal() {
        val coaster = CoasterRushLogic(playerCount = 1)
        coaster.calibrate(0, body)
        var coasterScore = 0
        runToGoal(GameKind.COASTER_RUSH) { _, dt ->
            val cue = coaster.activeCue()
            val pose = if (cue != null && cue.inActionWindow) {
                when (cue.cue.action) {
                    CoasterAction.HANDS_UP -> body.copy(
                        left = body.left.copy(hand = Point(820f, 290f)),
                        right = body.right.copy(hand = Point(1100f, 290f)),
                    )
                    CoasterAction.LEAN_LEFT -> MotionPose(
                        Arm(body.left.shoulder.copy(x = body.left.shoulder.x - 50f), body.left.hand),
                        Arm(body.right.shoulder.copy(x = body.right.shoulder.x - 50f), body.right.hand),
                        body.hipCenter, body.torsoHeight,
                    )
                    CoasterAction.LEAN_RIGHT -> MotionPose(
                        Arm(body.left.shoulder.copy(x = body.left.shoulder.x + 50f), body.left.hand),
                        Arm(body.right.shoulder.copy(x = body.right.shoulder.x + 50f), body.right.hand),
                        body.hipCenter, body.torsoHeight,
                    )
                    CoasterAction.DUCK -> body.copy(hipCenter = Point(body.hipCenter.x, body.hipCenter.y + 55f))
                }
            } else {
                body
            }
            coasterScore += coaster.advance(dt, mapOf(0 to pose))[0]
            listOf(coasterScore) to coaster.collisions
        }
    }

    @Test
    fun arcadePartyGamesCanAllWinRoundGoals() {
        val fruit = FruitNinjaLogic(playerCount = 1, random = Random(3))
        var fruitScore = 0
        runToGoal(GameKind.FRUIT_NINJA) { _, dt ->
            val target = fruit.fruits.firstOrNull { it.kind != FruitKind.BOMB && it.isOnScreen }
            val pose = if (target != null) {
                body.copy(right = body.right.copy(hand = Point(target.x, target.y)))
            } else {
                body
            }
            fruitScore += fruit.advance(dt, mapOf(0 to pose))[0]
            listOf(fruitScore) to fruit.collisions
        }

        val goalie = SoccerGoalieLogic(playerCount = 1)
        var goalieScore = 0
        runToGoal(GameKind.SOCCER_GOALIE) { _, dt ->
            val shot = goalie.nextIncomingShot()
            val pt = shot?.currentPoint()
            val pose = if (pt != null && shot.progress >= 0.74f) {
                body.copy(right = body.right.copy(hand = pt))
            } else {
                body
            }
            goalieScore += goalie.advance(dt, mapOf(0 to pose))[0]
            listOf(goalieScore) to goalie.collisions
        }

        val lava = FloorIsLavaLogic(playerCount = 1)
        lava.calibrate(0, body)
        var lavaScore = 0
        runToGoal(GameKind.FLOOR_IS_LAVA) { _, dt ->
            val targetX = when {
                lava.phase == LavaPhase.SAFE && lava.gemStoneIndex != null -> lava.stoneXs[lava.gemStoneIndex!!]
                else -> lava.safeStoneXs().first()
            }
            val pose = body.copy(hipCenter = Point(targetX, body.hipCenter.y))
            lavaScore += lava.advance(dt, mapOf(0 to pose))[0]
            listOf(lavaScore) to lava.collisions
        }

        val volley = BalloonVolleyLogic(maxPlayers = 1)
        var volleyScore = 0
        var swingReady = false
        runToGoal(GameKind.BALLOON_VOLLEY) { _, dt ->
            val ball = volley.ball
            val leftBody = body.copy(hipCenter = Point(480f, body.hipCenter.y))
            val pose = if (volley.phase == VolleyPhase.RALLY && ball.x < BalloonVolleyLogic.NET_X + 20f && ball.y > 460f) {
                // Wind up just behind the ball on frame 1, then drive a brisk swing away from the bot on frame 2.
                val botDeep = volley.bot.x > 1360f
                val hitHand = if (!swingReady) {
                    swingReady = true
                    Point(ball.x - 155f, ball.y + 110f)
                } else {
                    swingReady = false
                    if (botDeep) Point(ball.x - 36f, ball.y + 52f) else Point(ball.x - 58f, ball.y + 34f)
                }
                leftBody.copy(right = leftBody.right.copy(hand = hitHand))
            } else {
                swingReady = false
                leftBody.copy(right = leftBody.right.copy(hand = Point(320f, 760f)))
            }
            volleyScore += volley.advance(dt, mapOf(0 to pose))[0]
            listOf(volleyScore) to volley.collisions
        }

        val safari = AnimalSafariLogic(playerCount = 1)
        safari.calibrate(0, body)
        var safariScore = 0
        runToGoal(GameKind.ANIMAL_SAFARI) { _, dt ->
            val shY = body.shoulderCenter.y
            val pose = when (safari.currentAnimal) {
                SafariAnimal.EAGLE -> body.copy(
                    left = body.left.copy(hand = Point(620f, shY)),
                    right = body.right.copy(hand = Point(1300f, shY)),
                )
                SafariAnimal.FROG -> body.copy(
                    hipCenter = Point(960f, 850f),
                    left = Arm(Point(860f, shY + 160f), Point(825f, 845f)),
                    right = Arm(Point(1060f, shY + 160f), Point(1095f, 845f)),
                )
                SafariAnimal.FLAMINGO -> MotionPose(
                    Arm(Point(890f, shY), Point(640f, shY)),
                    Arm(Point(1110f, shY), Point(1340f, shY)),
                    body.hipCenter, body.torsoHeight,
                )
                SafariAnimal.GIRAFFE -> body.copy(
                    left = body.left.copy(hand = Point(820f, shY - 120f)),
                    right = body.right.copy(hand = Point(1100f, shY - 120f)),
                )
                SafariAnimal.CRAB -> body.copy(
                    left = Arm(Point(860f, shY + 160f), Point(640f, shY + 80f)),
                    right = Arm(Point(1060f, shY + 160f), Point(1280f, shY + 80f)),
                    hipCenter = Point(960f, 850f),
                )
                else -> {
                    val hands = checkNotNull(safari.targetHands(0))
                    body.copy(
                        left = body.left.copy(hand = hands.left(body.shoulderCenter, body.torsoHeight)),
                        right = body.right.copy(hand = hands.right(body.shoulderCenter, body.torsoHeight)),
                    )
                }
            }
            safariScore += safari.advance(dt, mapOf(0 to pose))[0]
            listOf(safariScore) to 0
        }
    }

    @Test
    fun setupWaitDoesNotLoseButMidGameWaitHasAReturnDeadlineWhenAutoPauseIsOff() {
        val objective = ObjectiveLogic(GameKind.BUBBLE_POP.roundGoal(settings.copy(pauseWhenPlayerLeaves = false)))
        val waiting = GameSummary("Waiting for player", 24, listOf(0, 0))
        objective.advance(waiting, 30_000)
        assertNull(objective.result)
        objective.advance(waiting.copy(phase = "Playing"), 33)
        objective.advance(waiting, 7000)
        assertEquals(1L, objective.returnSecondsLeft)
        objective.advance(waiting.copy(phase = "Playing"), 33)
        assertNull(objective.returnSecondsLeft)
        objective.advance(waiting, 8000)
        assertEquals(RoundResult.PLAYER_LEFT, objective.result)
    }

    @Test
    fun allGamesDisableReturnDeadlineByDefaultSoLeavingPausesInsteadOfEndingRound() {
        val defaults = AppSettings()
        assertTrue(defaults.pauseWhenPlayerLeaves)
        for (kind in GameKind.entries) {
            val goal = kind.roundGoal(defaults)
            assertNull("${kind.title} should pause instead of ending on player absence by default", goal.returnMs)
            val objective = ObjectiveLogic(goal)
            val playing = GameSummary("Playing", 60, listOf(0))
            val waiting = GameSummary("Waiting for player", 60, listOf(0))
            objective.advance(playing, 33)
            objective.advance(waiting, 60_000)
            assertNull("${kind.title} ended with ${objective.result} while player was absent", objective.result)
        }
    }

    private fun runToGoal(
        kind: GameKind,
        config: AppSettings = settings,
        step: (time: Long, dt: Long) -> Pair<List<Int>, Int>,
    ) {
        val rules = kind.roundGoal(config)
        val objective = ObjectiveLogic(rules)
        val total = config.roundSeconds * 1000L
        var time = 0L
        var index = 0
        while (time < total && objective.result == null) {
            val dt = frames[index++ % frames.size].coerceAtMost(total - time)
            time += dt
            val (scores, mistakes) = step(time, dt)
            val seconds = ((total - time + 999) / 1000).toInt()
            objective.advance(GameSummary(if (seconds == 0) "Finished" else "Playing", seconds, scores, mistakes), dt)
        }
        assertEquals("${kind.title} at ${time}ms, score ${objective.points}/${rules.target}",
            RoundResult.WON, objective.result)
    }

    private fun ms(seconds: Float) = (seconds * 1000).toLong()
}
