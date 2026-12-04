package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.PlayerTracker
import com.activekids.pose.TorsoAppearance
import com.activekids.pose.TrackedPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRosterTest {
    private val transform = FrameTransform(1920f, 1080f, 1280f, 960f, mirror = false)

    private fun person(
        trackId: Int,
        x: Float,
        raiseLeft: Boolean = false,
        raiseRight: Boolean = false,
        reachRightSide: Boolean = false,
    ): TrackedPlayer {
        val lms = MutableList(33) { Landmark(x, 0.50f, 0f) }
        lms[PoseLandmarks.NOSE] = Landmark(x, 0.28f, 1f)
        lms[PoseLandmarks.LEFT_SHOULDER] = Landmark(x - 0.06f, 0.38f, 1f)
        lms[PoseLandmarks.RIGHT_SHOULDER] = Landmark(x + 0.06f, 0.38f, 1f)
        lms[PoseLandmarks.LEFT_HIP] = Landmark(x - 0.05f, 0.60f, 1f)
        lms[PoseLandmarks.RIGHT_HIP] = Landmark(x + 0.05f, 0.60f, 1f)
        lms[PoseLandmarks.LEFT_WRIST] = if (raiseLeft) Landmark(x - 0.06f, 0.22f, 1f) else Landmark(x - 0.08f, 0.56f, 1f)
        lms[PoseLandmarks.RIGHT_WRIST] = when {
            raiseRight -> Landmark(x + 0.06f, 0.22f, 1f)
            reachRightSide -> Landmark(x + 0.45f, 0.38f, 1f)
            else -> Landmark(x + 0.08f, 0.56f, 1f)
        }
        return TrackedPlayer(trackId, lms)
    }

    @Test
    fun raiseHandDetectionRequiresOverheadReachWithHysteresis() {
        val base = MotionPose(
            left = Arm(Point(900f, 400f), Point(840f, 580f)),
            right = Arm(Point(1020f, 400f), Point(1080f, 580f)),
            hipCenter = Point(960f, 640f),
            torsoHeight = 240f,
        )
        assertFalse(isRaisingHandToJoin(base, currentlyHolding = false))

        // Sideways reach outside horizontal/vertical envelope is rejected.
        val sideReach = base.copy(right = base.right.copy(hand = Point(1360f, 400f)))
        assertFalse(isRaisingHandToJoin(sideReach, currentlyHolding = false))

        // Hand raised well above shoulders triggers join hold.
        val leftHigh = base.copy(left = base.left.copy(hand = Point(880f, 260f)))
        assertTrue(isRaisingHandToJoin(leftHigh, currentlyHolding = false))

        val rightHigh = base.copy(right = base.right.copy(hand = Point(1040f, 260f)))
        assertTrue(isRaisingHandToJoin(rightHigh, currentlyHolding = false))

        // Mid-zone (between 0.26 and 0.38 torso above shoulders) requires currentlyHolding hysteresis.
        val midHold = base.copy(right = base.right.copy(hand = Point(1040f, 325f)))
        assertFalse(isRaisingHandToJoin(midHold, currentlyHolding = false))
        assertTrue(isRaisingHandToJoin(midHold, currentlyHolding = true))
    }

    @Test
    fun menuStarterBecomesPlayerOneWhileBystandersAreNotEnrolled() {
        val p1 = person(trackId = 0, x = 0.28f)
        val bystander = person(trackId = 1, x = 0.72f)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = p1, timestampMs = 100L)

        assertFalse(roster.waitingForFirstPlayer)
        assertEquals(listOf(0), roster.activePlayers.map { it.slot })
        assertEquals(1, roster.nextOpenSlot)

        val update = roster.update(16L, 116L, listOf(p1, bystander), transform, 0.5f, emptySet())
        assertEquals(listOf(0), update.activePlayers.map { it.slot })
        assertEquals(0.28f, update.activePlayers.single().landmarks[PoseLandmarks.NOSE].x, 1e-4f)
        assertTrue(update.joinedSlots.isEmpty())
        assertTrue(roster.hasUnenrolledSpectator)
    }

    @Test
    fun touchStartWaitsForFirstRaisedHandThenAllowsSecondPlayerToJoin() {
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = null, timestampMs = 100L)
        assertTrue(roster.waitingForFirstPlayer)

        val couchBystander = person(trackId = 0, x = 0.15f)
        val playerOneNeutral = person(trackId = 1, x = 0.55f)
        val idle = roster.update(400L, 500L, listOf(couchBystander, playerOneNeutral), transform, 0.5f, emptySet())
        assertTrue(roster.waitingForFirstPlayer)
        assertTrue(idle.activePlayers.isEmpty())

        // Player 1 on trackId 1 raises their hand -> becomes gameSlot 0!
        val playerOneRaising = person(trackId = 1, x = 0.55f, raiseRight = true)
        val partial = roster.update(200L, 700L, listOf(couchBystander, playerOneRaising), transform, 0.5f, emptySet())
        assertTrue(roster.waitingForFirstPlayer)
        assertEquals(1, partial.joinCandidates.size)
        assertEquals(0, partial.joinCandidates.single().targetSlot)
        assertTrue(partial.joinCandidates.single().progress > 0f)

        val joined1 = roster.update(460L, 1160L, listOf(couchBystander, playerOneRaising), transform, 0.5f, emptySet())
        assertFalse(roster.waitingForFirstPlayer)
        assertEquals(listOf(0), joined1.joinedSlots)
        assertEquals(listOf(0), joined1.activePlayers.map { it.slot })
        assertEquals(0.55f, joined1.activePlayers.single().landmarks[PoseLandmarks.NOSE].x, 1e-4f)

        // Bystander stays unjoined while sitting calmly, then raises hand to join as Player 2 (gameSlot 1).
        val p1Lowered = person(trackId = 1, x = 0.55f)
        val bystanderRaising = person(trackId = 0, x = 0.25f, raiseLeft = true)
        val cand2 = roster.update(300L, 1460L, listOf(bystanderRaising, p1Lowered), transform, 0.5f, emptySet())
        assertEquals(1, cand2.joinCandidates.single().targetSlot)
        val joined2 = roster.update(360L, 1820L, listOf(bystanderRaising, p1Lowered), transform, 0.5f, emptySet())
        assertEquals(listOf(1), joined2.joinedSlots)
        assertEquals(listOf(0, 1), joined2.activePlayers.map { it.slot })
        assertNull(roster.nextOpenSlot)
    }

    @Test
    fun simultaneousHandsStartWithOnePlayerAndFrozenFramesCannotEnrollAnother() {
        val roster = GameRoster()
        val people = listOf(person(0, 0.35f, raiseLeft = true), person(1, 0.65f, raiseRight = true))
        roster.startRound(2, null, 100L)
        fun frame(time: Long, players: List<TrackedPlayer> = people) =
            roster.update(100L, time, players, transform, 0.5f, emptySet())
        for (time in 200L..700L step 100L) assertTrue(frame(time).activePlayers.isEmpty())
        assertEquals(listOf(0), frame(800L).activePlayers.map { it.slot })
        repeat(20) { assertEquals(1, frame(800L).activePlayers.size) }
        for (time in 900L..1800L step 100L) {
            assertEquals(1, frame(time, listOf(people[0], people[1].copy(isCoasting = true))).activePlayers.size)
        }
        for (time in 1900L..2400L step 100L) assertEquals(1, frame(time).activePlayers.size)
        assertEquals(listOf(0, 1), frame(2500L).activePlayers.map { it.slot })
    }

    @Test
    fun allGameCardsRespectConfiguredCapacityAndLiveRosterDropsExcessSeats() {
        for (kind in GameKind.entries) {
            for (setting in 1..4) {
                val cap = minOf(kind.supportedPlayers, setting)
                assertEquals(cap, kind.playerLimit(setting))
                assertEquals(if (cap == 1) "Solo" else "1–$cap Players", kind.playersLabel(setting))
            }
        }
        val players = (0..3).map { person(it, 0.2f + it * 0.17f, raiseLeft = true) }
        val roster = GameRoster()
        roster.startRound(4, players.first(), 100L)
        roster.update(700L, 800L, players, transform, 0.5f, emptySet())
        assertEquals(4, roster.activePlayers.size)
        val reduced = roster.update(16L, 816L, players, transform, 0.5f, emptySet(), configuredLimit = 2)
        assertEquals(listOf(0, 1), reduced.activePlayers.map { it.slot })
        assertNull(roster.nextOpenSlot)
    }

    @Test
    fun onlyOneStarterBecomesPlayerOneAndExtraPlayersRespectSettingsLimit() {
        for (configuredMax in 1..4) {
            val roster = GameRoster()
            val room = (0..3).map { person(it, 0.2f + it * 0.18f, raiseRight = true) }
            roster.startRound(maxGameSlots = configuredMax, starter = null, timestampMs = 100L)

            // Even if all 4 people raise hands simultaneously, ONLY ONE becomes Player 1 on start.
            var t = 100L
            var started = emptyList<TrackedPlayer>()
            repeat(8) {
                t += 100L
                val u = roster.update(100L, t, room, transform, 0.5f, emptySet(), configuredLimit = configuredMax)
                if (u.joinedSlots.isNotEmpty()) {
                    assertEquals("Exactly one starter should join as P1", listOf(0), u.joinedSlots)
                    started = u.activePlayers
                }
            }
            assertEquals(listOf(0), started.map { it.slot })

            // Additional players join only by raising a hand, strictly capped by configuredMax.
            repeat(12) {
                t += 100L
                roster.update(100L, t, room, transform, 0.5f, emptySet(), configuredLimit = configuredMax)
            }
            assertEquals((0 until configuredMax).toList(), roster.activePlayers.map { it.slot })
            assertNull(roster.nextOpenSlot)
        }
    }

    @Test
    fun aMissingPlayerKeepsTheirSeatWhileTheOtherPlayerContinuesAndCanReclaimAfterGrace() {
        val p1 = person(trackId = 0, x = 0.30f)
        val p2 = person(trackId = 1, x = 0.70f, raiseRight = true)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = p1, timestampMs = 100L)
        roster.update(700L, 800L, listOf(p1, p2), transform, 0.5f, emptySet())

        val coast = roster.update(100L, 900L, listOf(p1.copy(isCoasting = true), p2), transform, 0.5f, emptySet())
        assertEquals(listOf(1), coast.activePlayers.map { it.slot })
        assertEquals(listOf(0), roster.missingSlots)
        assertFalse(roster.pausedForMissingPlayers)

        // During brief absence (< missingReclaimGraceMs), even a raised hand on another track cannot steal P1's seat.
        val bystanderRaising = person(trackId = 2, x = 0.30f, raiseLeft = true).copy(slot = p1.slot)
        val brief = roster.update(700L, 1_600L, listOf(bystanderRaising, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(1), brief.activePlayers.map { it.slot })
        assertTrue(brief.joinedSlots.isEmpty())
        assertTrue(brief.resumedSlots.isEmpty())
        assertNull(roster.nextOpenSlot)

        // A passive bystander with arms down never takes P1's seat even after a long absence.
        val bystanderIdle = person(trackId = 2, x = 0.30f, raiseLeft = false)
        val longIdle = roster.update(2_000L, 3_600L, listOf(bystanderIdle, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(1), longIdle.activePlayers.map { it.slot })
        assertEquals(listOf(0), roster.missingSlots)

        // Original P1 returning on the same trackId reconnects automatically.
        val returned = roster.update(16L, 3_616L, listOf(p1, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(0, 1), returned.activePlayers.map { it.slot })
        assertTrue(returned.joinedSlots.isEmpty())

        // If P1 leaves again past missingReclaimGraceMs and returns with a new trackId, raising one hand reclaims P1.
        roster.update(1_600L, 5_216L, listOf(p2), transform, 0.5f, emptySet())
        assertEquals(listOf(0), roster.missingSlots)
        assertFalse(roster.pausedForMissingPlayers)

        val p1NewTrackRaising = person(trackId = 9, x = 0.32f, raiseRight = true)
        val reclaiming = roster.update(300L, 5_516L, listOf(p1NewTrackRaising, p2), transform, 0.5f, emptySet())
        assertEquals(1, reclaiming.joinCandidates.size)
        assertEquals(0, reclaiming.joinCandidates.single().targetSlot)
        assertTrue(reclaiming.joinCandidates.single().isReclaim)

        val reclaimed = roster.update(400L, 5_916L, listOf(p1NewTrackRaising, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(0), reclaimed.resumedSlots)
        assertEquals(listOf(0, 1), reclaimed.activePlayers.map { it.slot })
        assertEquals(9, reclaimed.activePlayers.first { it.slot == 0 }.trackId)
    }

    @Test
    fun fastJumpsAcrossTheFrameKeepPlayerOneAfterMissedCameraFrames() {
        val tracker = PlayerTracker()
        val roster = GameRoster()
        val starterPose = person(trackId = 0, x = 0.22f).landmarks
        val shirt = TorsoAppearance.sample(starterPose, 0.5f) { _, _ -> 0x315288 }
        val starter = tracker.assign(listOf(starterPose), 2, timestampMs = 100L, appearances = listOf(shirt)).single()
        roster.startRound(maxGameSlots = 2, starter = starter, timestampMs = 100L)

        var previousMs = 100L
        fun frame(timestampMs: Long, x: Float?, rise: Float = 0f): List<TrackedPlayer> {
            val poses = if (x == null) emptyList() else {
                listOf(person(trackId = 0, x = x).landmarks.map { it.copy(y = it.y - rise) })
            }
            val tracked = tracker.assign(
                poses, 2, timestampMs = timestampMs, reservedTrackIds = roster.reservedTrackIds,
                appearances = poses.map { shirt }, trackSpectators = true,
            )
            val result = roster.update(timestampMs - previousMs, timestampMs, tracked, transform, 0.5f, emptySet())
            previousMs = timestampMs
            assertFalse("Auto-paused at ${timestampMs}ms", roster.pausedForMissingPlayers)
            return result.activePlayers
        }

        assertEquals(listOf(starter.trackId), frame(150L, 0.32f).map { it.trackId })
        assertTrue(frame(200L, null).isEmpty())
        val landingRight = frame(280L, 0.58f, rise = 0.08f).single()
        assertEquals(starter.trackId, landingRight.trackId)
        assertEquals(0, landingRight.slot)
        frame(330L, 0.68f, rise = 0.04f)
        frame(380L, 0.78f)
        frame(430L, 0.83f)
        frame(480L, 0.76f)
        frame(530L, 0.66f)
        assertTrue(frame(580L, null).isEmpty())
        val landingLeft = frame(660L, 0.40f, rise = 0.08f).single()
        assertEquals(starter.trackId, landingLeft.trackId)
        assertEquals(0, landingLeft.slot)
        assertEquals(setOf(starter.trackId), roster.reservedTrackIds)
    }

    @Test
    fun soloPlayerLeavingAutoPausesAndResumesOnRaisedHandWithSameOrNewTrackId() {
        val p1 = person(trackId = 10, x = 0.50f)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 1, starter = p1, timestampMs = 100L)

        // Brief dropout withholds input without immediately pausing.
        val brief = roster.update(600L, 700L, emptyList(), transform, 0.5f, emptySet())
        assertFalse(roster.pausedForMissingPlayers)
        assertFalse(brief.pausedNow)
        assertTrue(brief.activePlayers.isEmpty())

        // The default two-second tolerance expires.
        val paused = roster.update(1_400L, 2_100L, emptyList(), transform, 0.5f, emptySet())
        assertTrue(roster.pausedForMissingPlayers)
        assertTrue(paused.pausedNow)
        assertEquals(listOf(0), roster.pausedSlots)
        assertTrue(paused.activePlayers.isEmpty())

        // Stepping back into frame with arms down (even on the SAME trackId) keeps the game paused.
        val standingIdle = roster.update(500L, 2_600L, listOf(p1), transform, 0.5f, emptySet())
        assertTrue(roster.pausedForMissingPlayers)
        assertTrue(standingIdle.activePlayers.isEmpty())

        // Raising one hand with the SAME trackId resumes P1.
        val p1Raising = person(trackId = 10, x = 0.50f, raiseRight = true)
        val holding = roster.update(300L, 2_900L, listOf(p1Raising), transform, 0.5f, emptySet())
        assertTrue(roster.pausedForMissingPlayers)
        assertEquals(1, holding.joinCandidates.size)
        assertTrue(holding.joinCandidates.single().isResume)
        assertEquals(0, holding.joinCandidates.single().targetSlot)

        val resumedSame = roster.update(400L, 3_300L, listOf(p1Raising), transform, 0.5f, emptySet())
        assertFalse(roster.pausedForMissingPlayers)
        assertEquals(listOf(0), resumedSame.resumedSlots)
        assertEquals(listOf(0), resumedSame.activePlayers.map { it.slot })
        assertEquals(10, resumedSame.activePlayers.single().trackId)

        // Stepping out again pauses, and returning with a BRAND-NEW trackId + raised hand reclaims P1 cleanly.
        roster.update(2_000L, 5_300L, emptyList(), transform, 0.5f, emptySet())
        assertTrue(roster.pausedForMissingPlayers)

        val returningNewTrack = person(trackId = 42, x = 0.48f, raiseLeft = true)
        roster.update(300L, 5_600L, listOf(returningNewTrack), transform, 0.5f, emptySet())
        val resumedNew = roster.update(400L, 6_000L, listOf(returningNewTrack), transform, 0.5f, emptySet())
        assertFalse(roster.pausedForMissingPlayers)
        assertEquals(listOf(0), resumedNew.resumedSlots)
        assertEquals(listOf(0), resumedNew.activePlayers.map { it.slot })
        assertEquals(42, resumedNew.activePlayers.single().trackId)
    }

    @Test
    fun multiplayerAllPlayersLeavePausesAndReturningPlayerKeepsOwnSeat() {
        val p1 = person(trackId = 1, x = 0.30f)
        val p2 = person(trackId = 2, x = 0.70f, raiseRight = true)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = p1, timestampMs = 100L)
        roster.update(700L, 800L, listOf(p1, p2), transform, 0.5f, emptySet())

        // Both players leave for the default two-second tolerance.
        val paused = roster.update(2_000L, 2_800L, emptyList(), transform, 0.5f, emptySet())
        assertTrue(roster.pausedForMissingPlayers)
        assertTrue(paused.pausedNow)
        assertEquals(listOf(0, 1), roster.pausedSlots)

        // P2 returns first on trackId 2 and raises a hand -> resumes into P2's OWN slot 1 (preserving P1's slot 0).
        val p2Returning = person(trackId = 2, x = 0.70f, raiseLeft = true)
        val hold = roster.update(300L, 3_100L, listOf(p2Returning), transform, 0.5f, emptySet())
        assertEquals(1, hold.joinCandidates.single().targetSlot)
        assertTrue(hold.joinCandidates.single().isResume)

        val resumed = roster.update(400L, 3_500L, listOf(p2Returning), transform, 0.5f, emptySet())
        assertFalse(roster.pausedForMissingPlayers)
        assertEquals(listOf(1), resumed.resumedSlots)
        assertEquals(listOf(1), resumed.activePlayers.map { it.slot })
        assertEquals(listOf(0), roster.missingSlots)
    }

    @Test
    fun eliminatedPlayerCannotRejoinByWavingHandInSameRound() {
        val p1 = person(trackId = 0, x = 0.30f)
        val p2 = person(trackId = 1, x = 0.70f, raiseRight = true)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = p1, timestampMs = 100L)
        roster.update(700L, 800L, listOf(p1, p2), transform, 0.5f, emptySet())

        // Player 2 loses all hearts -> eliminated; Player 1 continues.
        val p2Waving = person(trackId = 1, x = 0.70f, raiseRight = true)
        val elim = roster.update(800L, 1600L, listOf(p1, p2Waving), transform, 0.5f, eliminatedGameSlots = setOf(1))
        assertEquals(listOf(0), elim.activePlayers.map { it.slot })
        assertTrue(elim.joinedSlots.isEmpty())
        assertTrue(elim.joinCandidates.isEmpty())
        assertNull(roster.nextOpenSlot)
    }

    @Test
    fun aRecycledCameraSlotDoesNotInheritAJoinHold() {
        val roster = GameRoster()
        roster.startRound(1, null, 100L)
        val first = person(0, 0.5f, raiseRight = true)
        val passer = first.copy(trackId = 1)
        roster.update(400L, 500L, listOf(first), transform, 0.5f, emptySet())
        val next = roster.update(300L, 800L, listOf(passer), transform, 0.5f, emptySet())
        assertTrue(next.activePlayers.isEmpty())
        assertTrue(roster.waitingForFirstPlayer)
    }

    @Test
    fun lossToleranceCanChangeDuringPlayWithoutGivingAwayTheMissingSeat() {
        val roster = GameRoster()
        val starter = person(0, 0.5f)
        val bystander = person(1, 0.5f, raiseRight = true)
        roster.startRound(1, starter, 100L)
        var now = 100L
        fun update(dt: Long, tolerance: Long, vararg people: TrackedPlayer): RosterUpdate {
            now += dt
            return roster.update(dt, now, people.toList(), transform, 0.5f, emptySet(), absencePauseMs = tolerance)
        }

        repeat(30) {
            val waiting = update(100L, 4_000L, bystander, starter.copy(isCoasting = true))
            assertTrue(waiting.activePlayers.isEmpty())
            assertFalse(roster.pausedForMissingPlayers)
        }
        assertEquals(listOf(starter), update(50L, 4_000L, starter).activePlayers)
        assertFalse(update(499L, 500L).pausedNow)
        assertTrue(update(1L, 500L).pausedNow)
        assertTrue(update(100L, 5_000L, starter).activePlayers.isEmpty())
        assertTrue(roster.pausedForMissingPlayers)
    }

    @Test
    fun crouchingDuringCameraDropoutKeepsTheEnrolledSeat() {
        val tracker = PlayerTracker()
        val roster = GameRoster()
        val standing = person(0, 0.5f).landmarks
        // Knees bend and shoulders turn, reducing the apparent torso size by 40%.
        val crouching = standing.map { it.copy(x = 0.5f + (it.x - 0.5f) * 0.60f, y = 0.60f + (it.y - 0.60f) * 0.60f) }
        val shirt = TorsoAppearance.sample(standing, 0.5f) { _, _ -> 0x315288 }
        fun track(pose: List<Landmark>, time: Long) = tracker.assign(
            listOf(pose), maxSlots = 3, timestampMs = time, appearances = listOf(shirt),
            reservedTrackIds = roster.reservedTrackIds, trackSpectators = true,
        )
        val starter = track(standing, 100L).single()
        roster.startRound(1, starter, 100L)
        val missing = tracker.assign(emptyList(), maxSlots = 3, timestampMs = 500L, reservedTrackIds = roster.reservedTrackIds)
        assertTrue(roster.update(400L, 500L, missing, transform, 0.5f, emptySet()).activePlayers.isEmpty())

        for (time in 550L..2050L step 50L) {
            val update = roster.update(50L, time, track(crouching, time), transform, 0.5f, emptySet())
            assertEquals(listOf(starter.trackId), update.activePlayers.map { it.trackId })
            assertFalse(roster.pausedForMissingPlayers)
        }
    }

    @Test
    fun sharedTrackerAndRosterKeepTwoPlayersDuringCrossingsAndLongOcclusions() {
        val tracker = PlayerTracker()
        val roster = GameRoster()
        var time = 100L
        fun observation(x: Float, shirt: Int, handUp: Boolean = false): Pair<List<Landmark>, TorsoAppearance?> {
            val pose = person(0, x, raiseRight = handUp).landmarks
            return pose to TorsoAppearance.sample(pose, 0.5f) { _, _ -> shirt }
        }
        val red = 0xDA2639
        val blue = 0x2567CB
        val yellow = 0xF3BE2A
        fun track(vararg people: Pair<List<Landmark>, TorsoAppearance?>) = tracker.assign(
            people.map { it.first }, maxSlots = 2, timestampMs = time,
            appearances = people.map { it.second },
            reservedTrackIds = roster.reservedTrackIds + roster.pendingTrackIds,
            trackSpectators = true,
        )
        fun frame(vararg people: Pair<List<Landmark>, TorsoAppearance?>): List<TrackedPlayer> {
            time += 33L
            return roster.update(33L, time, track(*people), transform, 0.5f, emptySet()).activePlayers
        }
        fun x(player: TrackedPlayer) = player.landmarks[PoseLandmarks.NOSE].x

        val starter = track(observation(0.32f, red)).single()
        roster.startRound(2, starter, time)
        repeat(8) {
            val players = frame(observation(0.32f, red), observation(0.68f, blue))
            assertEquals(listOf(0), players.map { it.slot })
        }
        var joined = emptyList<TrackedPlayer>()
        repeat(24) { joined = frame(observation(0.68f, blue, true), observation(0.32f, red)) }
        assertEquals(listOf(0, 1), joined.map { it.slot })
        val identities = joined.map { it.trackId }

        for (left in listOf(0.38f, 0.44f, 0.50f, 0.56f, 0.62f)) {
            val crossed = frame(observation(1f - left, blue), observation(left, red))
            assertEquals(identities, crossed.map { it.trackId })
            assertEquals(left, x(crossed[0]), 0.0001f)
            assertEquals(1f - left, x(crossed[1]), 0.0001f)
        }

        // A passive bystander stands at P1's last spot for longer than tracker expiry without stealing the seat.
        repeat(150) {
            val players = frame(observation(0.62f, yellow, false), observation(0.38f, blue))
            assertEquals(identities.takeLast(1), players.map { it.trackId })
            assertEquals(listOf(0), roster.missingSlots)
            assertNull(roster.nextOpenSlot)
        }
        assertEquals(identities, frame(observation(0.67f, red), observation(0.38f, blue)).map { it.trackId })

        // Player 2 has the same protection, including while somebody stands directly behind P2.
        repeat(12) {
            val players = frame(observation(0.38f, yellow, true), observation(0.67f, red))
            assertEquals(identities.take(1), players.map { it.trackId })
            assertEquals(listOf(1), roster.missingSlots)
        }
        assertEquals(identities, frame(observation(0.35f, blue), observation(0.67f, red)).map { it.trackId })
    }
}
