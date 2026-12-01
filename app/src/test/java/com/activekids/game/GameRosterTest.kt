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
    fun aMissingPlayerKeepsTheirSeatWhileTheOtherPlayerContinues() {
        val p1 = person(trackId = 0, x = 0.30f)
        val p2 = person(trackId = 1, x = 0.70f, raiseRight = true)
        val roster = GameRoster()
        roster.startRound(maxGameSlots = 2, starter = p1, timestampMs = 100L)
        roster.update(700L, 800L, listOf(p1, p2), transform, 0.5f, emptySet())

        val coast = roster.update(100L, 900L, listOf(p1.copy(isCoasting = true), p2), transform, 0.5f, emptySet())
        assertEquals(listOf(1), coast.activePlayers.map { it.slot })
        assertEquals(listOf(0), roster.missingSlots)

        val replacement = person(trackId = 2, x = 0.30f, raiseLeft = true).copy(slot = p1.slot)
        val later = roster.update(700L, 10_000L, listOf(replacement, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(1), later.activePlayers.map { it.slot })
        assertTrue(later.joinedSlots.isEmpty())
        assertNull(roster.nextOpenSlot)

        val returned = roster.update(16L, 10_016L, listOf(p1, p2), transform, 0.5f, emptySet())
        assertEquals(listOf(0, 1), returned.activePlayers.map { it.slot })
        assertTrue(returned.joinedSlots.isEmpty())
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

        // Someone else becomes the only visible body at P1's last spot for longer than tracker expiry.
        repeat(150) {
            val players = frame(observation(0.62f, yellow, true), observation(0.38f, blue))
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
