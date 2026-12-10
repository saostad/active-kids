package com.activekids.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTrackerTest {
    /** A minimal pose whose torso centre is at (x, y). */
    private fun pose(x: Float, y: Float = 0.5f): List<Landmark> =
        List(33) { Landmark(x, y, 1f) }

    /** Builds a pose with realistic shoulder & hip geometry spanning [torsoHeight] vertically. */
    private fun poseWithTorso(x: Float, y: Float, torsoHeight: Float): List<Landmark> =
        MutableList(33) { Landmark(x, y, 0f) }.apply {
            val halfW = (torsoHeight * 0.30f) / (16f / 9f)
            val halfH = torsoHeight * 0.5f
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(x - halfW, y - halfH, 1f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(x + halfW, y - halfH, 1f))
            set(PoseLandmarks.LEFT_HIP, Landmark(x - halfW, y + halfH, 1f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(x + halfW, y + halfH, 1f))
        }

    private fun slotsByX(players: List<TrackedPlayer>) = players.associate { it.landmarks[0].x to it.slot }

    @Test
    fun newPlayersGetSlotsLeftToRight() {
        val tracker = PlayerTracker()
        val result = tracker.assign(listOf(pose(0.8f), pose(0.2f)), maxSlots = 3)
        assertEquals(mapOf(0.2f to 0, 0.8f to 1), slotsByX(result))
    }

    @Test
    fun slotsStayStableWhenDetectionOrderSwaps() {
        val tracker = PlayerTracker()
        tracker.assign(listOf(pose(0.2f), pose(0.8f)), 3)
        val result = tracker.assign(listOf(pose(0.78f), pose(0.22f)), 3)
        assertEquals(mapOf(0.22f to 0, 0.78f to 1), slotsByX(result))
    }

    @Test
    fun returningPlayerGetsTheirSlotBack() {
        val tracker = PlayerTracker()
        tracker.assign(listOf(pose(0.2f), pose(0.8f)), 3)
        tracker.assign(listOf(pose(0.8f)), 3) // left player steps out
        val result = tracker.assign(listOf(pose(0.25f), pose(0.8f)), 3)
        assertEquals(mapOf(0.25f to 0, 0.8f to 1), slotsByX(result))
    }

    @Test
    fun extraPeopleBeyondMaxSlotsAreDropped() {
        val tracker = PlayerTracker()
        val result = tracker.assign(listOf(pose(0.1f), pose(0.5f), pose(0.9f)), maxSlots = 2)
        assertEquals(listOf(0, 1), result.map { it.slot })
    }

    @Test
    fun farBackgroundPeopleOutsideDepthRangeAreIgnored() {
        val tracker = PlayerTracker()
        val closePlayer = poseWithTorso(0.35f, 0.55f, torsoHeight = 0.22f)
        val kitchenPerson = poseWithTorso(0.80f, 0.40f, torsoHeight = 0.07f)

        val filtered = tracker.assign(listOf(closePlayer, kitchenPerson), maxSlots = 3, minTorsoHeight = 0.12f)
        assertEquals(1, filtered.size)
        assertEquals(0, filtered[0].slot)
        assertEquals(0.35f, filtered[0].landmarks[PoseLandmarks.LEFT_SHOULDER].x, 0.05f)

        // Setting unlimited depth (minTorsoHeight = 0f, i.e. 100%) detects the far person too.
        val unlimited = tracker.assign(listOf(closePlayer, kitchenPerson), maxSlots = 3, minTorsoHeight = 0f)
        assertEquals(2, unlimited.size)
    }

    @Test
    fun smallerBodiesInsideRangeWinSlotsWhenPreferringKids() {
        val tracker = PlayerTracker()
        val olderKid = poseWithTorso(0.2f, 0.5f, torsoHeight = 0.18f)
        val youngerKid = poseWithTorso(0.5f, 0.45f, torsoHeight = 0.13f)
        val adult = poseWithTorso(0.8f, 0.55f, torsoHeight = 0.28f)
        val kitchenPerson = poseWithTorso(0.9f, 0.35f, torsoHeight = 0.07f)

        val result = tracker.assign(
            poses = listOf(adult, kitchenPerson, olderKid, youngerKid),
            maxSlots = 2,
            minTorsoHeight = 0.12f,
            preferSmallerBodies = true,
        )
        assertEquals(2, result.size)
        val xs = result.map { it.landmarks[0].x }
        assertTrue("Expected both kids in range, got $xs", 0.5f in xs && 0.2f in xs)
        assertTrue("Adult should wait when kids fill limited slots", 0.8f !in xs)
        assertTrue("Kitchen person should remain ignored", 0.9f !in xs)
        assertEquals(0, result.first { it.landmarks[0].x == 0.5f }.slot)
        assertEquals(1, result.first { it.landmarks[0].x == 0.2f }.slot)
    }

    @Test
    fun largerBodiesWinSlotsWhenKidPriorityIsOff() {
        val tracker = PlayerTracker()
        val mediumClose = poseWithTorso(0.2f, 0.5f, torsoHeight = 0.18f)
        val farInBack = poseWithTorso(0.5f, 0.45f, torsoHeight = 0.13f)
        val veryClose = poseWithTorso(0.8f, 0.55f, torsoHeight = 0.28f)

        val result = tracker.assign(
            poses = listOf(farInBack, veryClose, mediumClose),
            maxSlots = 2,
            minTorsoHeight = 0.12f,
            preferSmallerBodies = false,
        )
        assertEquals(2, result.size)
        val xs = result.map { it.landmarks[0].x }
        assertTrue(0.2f in xs && 0.8f in xs)
        assertTrue(0.5f !in xs)
        assertEquals(listOf(0, 1), result.map { it.slot })
    }

    @Test
    fun kidGetsSlotZeroEvenWhenAdultStandsOnLeft() {
        val tracker = PlayerTracker()
        val adultOnLeft = poseWithTorso(0.2f, 0.5f, torsoHeight = 0.32f)
        val kidOnRight = poseWithTorso(0.8f, 0.55f, torsoHeight = 0.16f)

        val result = tracker.assign(listOf(adultOnLeft, kidOnRight), maxSlots = 2, minTorsoHeight = 0.12f)
        assertEquals(2, result.size)
        assertEquals(0.8f, result[0].landmarks[0].x, 1e-4f)
        assertEquals(0, result[0].slot)
        assertEquals(0.2f, result[1].landmarks[0].x, 1e-4f)
        assertEquals(1, result[1].slot)
    }

    @Test
    fun twoSimilarSizedKidsStillGetLeftToRightSlots() {
        val tracker = PlayerTracker()
        val rightKid = poseWithTorso(0.75f, 0.55f, torsoHeight = 0.17f)
        val leftKid = poseWithTorso(0.25f, 0.55f, torsoHeight = 0.185f)

        val result = tracker.assign(listOf(rightKid, leftKid), maxSlots = 2, minTorsoHeight = 0.12f)
        assertEquals(2, result.size)
        assertEquals(0.25f, result[0].landmarks[0].x, 1e-4f)
        assertEquals(0, result[0].slot)
        assertEquals(0.75f, result[1].landmarks[0].x, 1e-4f)
        assertEquals(1, result[1].slot)
    }

    @Test
    fun boundedMatchingPreventsCrossScreenSlotTheftOnDrop() {
        val tracker = PlayerTracker()
        val kid0 = poseWithTorso(0.20f, 0.55f, torsoHeight = 0.17f)
        val kid1 = poseWithTorso(0.80f, 0.55f, torsoHeight = 0.18f)
        val adult = poseWithTorso(0.65f, 0.50f, torsoHeight = 0.33f)

        val frame1 = tracker.assign(listOf(kid0, kid1), maxSlots = 3, minTorsoHeight = 0.12f, timestampMs = 100L)
        assertEquals(listOf(0, 1), frame1.map { it.slot })

        // Kid 0 drops for 1 frame while an adult stands across the room (0.45 away, ~2x torso size).
        val frame2 = tracker.assign(listOf(kid1, adult), maxSlots = 3, minTorsoHeight = 0.12f, timestampMs = 200L)
        // Kid 0 coasts on slot 0; adult does NOT steal slot 0 and hasn't confirmed 2 frames yet.
        assertEquals(listOf(0, 1), frame2.map { it.slot })
        assertEquals(0.20f, frame2[0].landmarks[0].x, 1e-4f)

        // Kid 0 returns next frame and keeps slot 0 while adult takes slot 2 on confirmation.
        val frame3 = tracker.assign(listOf(kid0, kid1, adult), maxSlots = 3, minTorsoHeight = 0.12f, timestampMs = 300L)
        assertEquals(listOf(0, 1, 2), frame3.map { it.slot })
        assertEquals(0.20f, frame3[0].landmarks[0].x, 1e-4f)
        assertEquals(0.80f, frame3[1].landmarks[0].x, 1e-4f)
        assertEquals(0.65f, frame3[2].landmarks[0].x, 1e-4f)
    }

    @Test
    fun shortDropoutCoastsAndRealDepartureExpires() {
        val tracker = PlayerTracker()
        val kid0 = poseWithTorso(0.25f, 0.55f, torsoHeight = 0.18f)
        val kid1 = poseWithTorso(0.75f, 0.55f, torsoHeight = 0.18f)

        tracker.assign(listOf(kid0, kid1), maxSlots = 2, timestampMs = 100L)

        // 200 ms dropout stays coasted on slot 0
        val coasting = tracker.assign(listOf(kid1), maxSlots = 2, timestampMs = 300L)
        assertEquals(listOf(0, 1), coasting.map { it.slot })
        assertEquals(listOf(true, false), coasting.map { it.isCoasting })

        // 1300 ms gone: no longer coasted, and newcomer elsewhere in room can reclaim slot 0 after 2-frame confirm
        val newKid = poseWithTorso(0.58f, 0.55f, torsoHeight = 0.17f)
        val gone = tracker.assign(listOf(kid1, newKid), maxSlots = 2, timestampMs = 1400L)
        assertEquals(listOf(1), gone.map { it.slot })

        val reclaimed = tracker.assign(listOf(kid1, newKid), maxSlots = 2, timestampMs = 1500L)
        assertEquals(listOf(0, 1), reclaimed.map { it.slot })
        assertEquals(0.58f, reclaimed[0].landmarks[0].x, 1e-4f)

        // Departed player returning after full expiry (>4000ms) does not revive stale slot when empty
        tracker.reset()
        tracker.assign(listOf(kid0), maxSlots = 2, timestampMs = 100L)
        assertEquals(0, tracker.assign(emptyList(), maxSlots = 2, timestampMs = 4600L).size)
        val afterExpiry = tracker.assign(listOf(kid1), maxSlots = 2, timestampMs = 4700L)
        assertEquals(listOf(0), afterExpiry.map { it.slot })
    }

    @Test
    fun waitingKidPreemptsMuchLargerAdultWhenSlotsAreFull() {
        val tracker = PlayerTracker()
        val adult = poseWithTorso(0.25f, 0.50f, torsoHeight = 0.33f)
        val kid1 = poseWithTorso(0.55f, 0.55f, torsoHeight = 0.17f)
        val kid2 = poseWithTorso(0.80f, 0.55f, torsoHeight = 0.16f)

        val initial = tracker.assign(listOf(adult, kid1), maxSlots = 2, timestampMs = 100L)
        assertEquals(0, initial.first { it.landmarks[0].x == 0.55f }.slot)
        assertEquals(1, initial.first { it.landmarks[0].x == 0.25f }.slot)

        // Kid 2 enters and remains consistently for >=450ms across 3+ frames -> preempts adult's slot 1
        tracker.assign(listOf(adult, kid1, kid2), maxSlots = 2, timestampMs = 200L)
        tracker.assign(listOf(adult, kid1, kid2), maxSlots = 2, timestampMs = 400L)
        val preempted = tracker.assign(listOf(adult, kid1, kid2), maxSlots = 2, timestampMs = 700L)

        assertEquals(listOf(0, 1), preempted.map { it.slot })
        assertEquals(0.55f, preempted[0].landmarks[0].x, 1e-4f)
        assertEquals(0.80f, preempted[1].landmarks[0].x, 1e-4f)
    }

    @Test
    fun duplicateOverlappingDetectionsOnSamePersonAreCollapsed() {
        val tracker = PlayerTracker()
        val mainPose = poseWithTorso(0.45f, 0.50f, torsoHeight = 0.20f)
        val dupPose = poseWithTorso(0.47f, 0.51f, torsoHeight = 0.21f)
        val collapsed = tracker.assign(listOf(mainPose, dupPose), maxSlots = 3)
        assertEquals(1, collapsed.size)

        // A small kid standing directly in front of a taller adult is NOT collapsed into a duplicate.
        tracker.reset()
        val kidFront = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.16f)
        val adultBehind = poseWithTorso(0.51f, 0.50f, torsoHeight = 0.33f)
        val both = tracker.assign(listOf(kidFront, adultBehind), maxSlots = 3)
        assertEquals(2, both.size)
        assertEquals(0.50f, both[0].landmarks[0].x, 1e-4f)
        assertEquals(0.51f, both[1].landmarks[0].x, 1e-4f)
    }

    @Test
    fun centerPlayersBeatCornerSofaSpectatorsEvenIfCornerLooksSmaller() {
        val tracker = PlayerTracker()
        val cornerSofaLeft = poseWithTorso(0.08f, 0.55f, torsoHeight = 0.14f)
        val cornerSofaRight = poseWithTorso(0.92f, 0.55f, torsoHeight = 0.15f)
        val centerKid1 = poseWithTorso(0.42f, 0.52f, torsoHeight = 0.19f)
        val centerKid2 = poseWithTorso(0.58f, 0.52f, torsoHeight = 0.20f)

        val result = tracker.assign(
            poses = listOf(cornerSofaLeft, centerKid2, cornerSofaRight, centerKid1),
            maxSlots = 2,
            minTorsoHeight = 0.12f,
        )
        assertEquals(2, result.size)
        assertEquals(listOf(0, 1), result.map { it.slot })
        assertEquals(0.42f, result[0].landmarks[0].x, 1e-4f)
        assertEquals(0.58f, result[1].landmarks[0].x, 1e-4f)
    }

    @Test
    fun centerPlayerGetsSlotZeroAheadOfCornerPerson() {
        val tracker = PlayerTracker()
        val cornerPerson = poseWithTorso(0.08f, 0.52f, torsoHeight = 0.17f)
        val centerPerson = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.19f)

        val result = tracker.assign(listOf(cornerPerson, centerPerson), maxSlots = 2, minTorsoHeight = 0.12f)
        assertEquals(2, result.size)
        assertEquals(0, result.first { it.landmarks[0].x == 0.50f }.slot)
        assertEquals(1, result.first { it.landmarks[0].x == 0.08f }.slot)
    }

    @Test
    fun similarSizedPeopleChooseClosestToCenterWhenSlotsAreLimited() {
        val tracker = PlayerTracker()
        val farLeftCenter = poseWithTorso(0.20f, 0.52f, torsoHeight = 0.18f)
        val middle = poseWithTorso(0.48f, 0.52f, torsoHeight = 0.18f)
        val rightMid = poseWithTorso(0.65f, 0.52f, torsoHeight = 0.18f)

        val result = tracker.assign(listOf(farLeftCenter, rightMid, middle), maxSlots = 2, minTorsoHeight = 0.12f)
        assertEquals(2, result.size)
        assertEquals(listOf(0, 1), result.map { it.slot })
        assertEquals(0.48f, result[0].landmarks[0].x, 1e-4f)
        assertEquals(0.65f, result[1].landmarks[0].x, 1e-4f)
    }

    @Test
    fun centerPlayerPreemptsCornerSofaOccupantsWhenSlotsAreFull() {
        val tracker = PlayerTracker()
        val sofaLeft = poseWithTorso(0.08f, 0.55f, torsoHeight = 0.18f)
        val sofaRight = poseWithTorso(0.92f, 0.55f, torsoHeight = 0.18f)
        val centerKid = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.20f)

        tracker.assign(listOf(sofaLeft, sofaRight), maxSlots = 2, timestampMs = 100L)
        tracker.assign(listOf(sofaLeft, sofaRight, centerKid), maxSlots = 2, timestampMs = 200L)
        tracker.assign(listOf(sofaLeft, sofaRight, centerKid), maxSlots = 2, timestampMs = 400L)
        val preempted = tracker.assign(listOf(sofaLeft, sofaRight, centerKid), maxSlots = 2, timestampMs = 700L)

        assertEquals(2, preempted.size)
        assertEquals(0.50f, preempted.first { it.slot == 0 }.landmarks[0].x, 1e-4f)

        // A small hunched sofa spectator must NEVER preempt an adult standing in the center.
        tracker.reset()
        val centerAdult = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.30f)
        val hunchedCorner = poseWithTorso(0.08f, 0.55f, torsoHeight = 0.14f)
        tracker.assign(listOf(centerAdult), maxSlots = 1, timestampMs = 100L)
        tracker.assign(listOf(centerAdult, hunchedCorner), maxSlots = 1, timestampMs = 250L)
        tracker.assign(listOf(centerAdult, hunchedCorner), maxSlots = 1, timestampMs = 500L)
        val keptAdult = tracker.assign(listOf(centerAdult, hunchedCorner), maxSlots = 1, timestampMs = 800L)
        assertEquals(1, keptAdult.size)
        assertEquals(0.50f, keptAdult.single().landmarks[0].x, 1e-4f)
    }

    @Test
    fun activePlayerHysteresisPreventsEdgeFlicker() {
        val tracker = PlayerTracker()
        val p0 = poseWithTorso(0.4f, 0.5f, torsoHeight = 0.20f)
        assertEquals(1, tracker.assign(listOf(p0), maxSlots = 2, minTorsoHeight = 0.12f).size)

        // Slight frame-to-frame dip (0.106f = 0.88 * 0.12f) near the same spot stays tracked via 85% hysteresis.
        val slightDip = poseWithTorso(0.41f, 0.5f, torsoHeight = 0.106f)
        assertEquals(1, tracker.assign(listOf(slightDip), maxSlots = 2, minTorsoHeight = 0.12f).size)

        // Stepping genuinely far away (0.06f) is dropped even from an active slot.
        val walkedFar = poseWithTorso(0.42f, 0.5f, torsoHeight = 0.06f)
        assertEquals(0, tracker.assign(listOf(walkedFar), maxSlots = 2, minTorsoHeight = 0.12f).size)
    }

    @Test
    fun idealInBandPlayersBeatTooClosePassersbyWhenSlotsAreLimited() {
        val tracker = PlayerTracker()
        val tooCloseAdult = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.42f)
        val kid1 = poseWithTorso(0.35f, 0.52f, torsoHeight = 0.18f)
        val kid2 = poseWithTorso(0.65f, 0.52f, torsoHeight = 0.19f)

        val result = tracker.assign(
            poses = listOf(tooCloseAdult, kid2, kid1),
            maxSlots = 2,
            minTorsoHeight = 0.12f,
            maxTorsoHeight = 0.34f,
            preferSmallerBodies = true,
        )
        assertEquals(2, result.size)
        val xs = result.map { it.landmarks[0].x }
        assertTrue("Both in-band kids should get slots, got $xs", 0.35f in xs && 0.65f in xs)
        assertTrue("Too-close passerby should not displace in-band players", 0.50f !in xs)
    }

    @Test
    fun inBandPlayerPreemptsTooCloseHolderAndSoloTooCloseRemainsTracked() {
        val tracker = PlayerTracker()
        val tooClosePerson = poseWithTorso(0.50f, 0.52f, torsoHeight = 0.42f)

        // Solo player stepping too close remains tracked so gameplay does not freeze.
        val solo = tracker.assign(
            poses = listOf(tooClosePerson),
            maxSlots = 1,
            minTorsoHeight = 0.12f,
            maxTorsoHeight = 0.34f,
            timestampMs = 100L,
        )
        assertEquals(1, solo.size)
        assertEquals(0.50f, solo.single().landmarks[0].x, 1e-4f)

        // A steady in-band player entering the center zone preempts the too-close holder.
        val inBandPlayer = poseWithTorso(0.36f, 0.52f, torsoHeight = 0.24f)
        tracker.assign(listOf(tooClosePerson, inBandPlayer), maxSlots = 1, minTorsoHeight = 0.12f, maxTorsoHeight = 0.34f, timestampMs = 250L)
        tracker.assign(listOf(tooClosePerson, inBandPlayer), maxSlots = 1, minTorsoHeight = 0.12f, maxTorsoHeight = 0.34f, timestampMs = 500L)
        val preempted = tracker.assign(listOf(tooClosePerson, inBandPlayer), maxSlots = 1, minTorsoHeight = 0.12f, maxTorsoHeight = 0.34f, timestampMs = 800L)

        assertEquals(1, preempted.size)
        assertEquals(0.36f, preempted.single().landmarks[0].x, 1e-4f)

        // Conversely, a too-close person must NEVER preempt an existing in-band player.
        val blocked = tracker.assign(listOf(inBandPlayer, tooClosePerson), maxSlots = 1, minTorsoHeight = 0.12f, maxTorsoHeight = 0.34f, timestampMs = 1400L)
        assertEquals(1, blocked.size)
        assertEquals(0.36f, blocked.single().landmarks[0].x, 1e-4f)
    }

    @Test
    fun soloPlayerQuickCrossScreenDashKeepsSlotZero() {
        val tracker = PlayerTracker()
        val start = poseWithTorso(0.20f, 0.52f, torsoHeight = 0.22f)
        val first = tracker.assign(listOf(start), maxSlots = 2, timestampMs = 100L)
        assertEquals(listOf(0), first.map { it.slot })

        // Distance = 0.48 (> ACTIVE_MATCH_DIST 0.26f) within 100ms for a solo player stays on slot 0.
        val dashed = poseWithTorso(0.68f, 0.52f, torsoHeight = 0.22f)
        val next = tracker.assign(listOf(dashed), maxSlots = 2, timestampMs = 200L)
        assertEquals(listOf(0), next.map { it.slot })
        assertEquals(0.68f, next.single().landmarks[PoseLandmarks.LEFT_SHOULDER].x, 0.05f)
    }

    /** Only lower-body points are confident, like feet poking into the frame while someone sits. */
    private fun feetOnlyPose(x: Float): List<Landmark> = MutableList(33) { Landmark(x, 0.9f, 0.05f) }.apply {
        set(PoseLandmarks.LEFT_KNEE, Landmark(x - 0.03f, 0.75f, 0.9f))
        set(PoseLandmarks.RIGHT_KNEE, Landmark(x + 0.03f, 0.75f, 0.9f))
        set(PoseLandmarks.LEFT_ANKLE, Landmark(x - 0.04f, 0.95f, 0.9f))
        set(PoseLandmarks.RIGHT_ANKLE, Landmark(x + 0.04f, 0.95f, 0.9f))
    }

    @Test
    fun feetWithoutAnUpperBodyNeverBecomeAPlayer() {
        val tracker = PlayerTracker()
        val result = tracker.assign(
            listOf(feetOnlyPose(0.5f)), maxSlots = 2, timestampMs = 100L,
            joinZoneHalfWidth = 0.5f, joinMinVisibility = 0.5f,
        )
        assertEquals(emptyList<TrackedPlayer>(), result)
    }

    @Test
    fun peopleAtTheSidesCannotJoinButCenterPlayersCan() {
        val tracker = PlayerTracker()
        val cornerSitter = poseWithTorso(0.9f, 0.6f, torsoHeight = 0.2f)
        val centerKid = poseWithTorso(0.5f, 0.55f, torsoHeight = 0.18f)
        val result = tracker.assign(
            listOf(cornerSitter, centerKid), maxSlots = 2, timestampMs = 100L,
            joinZoneHalfWidth = 0.3f, joinMinVisibility = 0.5f,
        )
        assertEquals(1, result.size)
        assertEquals(0.5f, result[0].landmarks[PoseLandmarks.LEFT_HIP].x, 0.05f)
    }

    @Test
    fun anEnrolledPlayerKeepsTrackingAfterMovingToTheSide() {
        val tracker = PlayerTracker()
        tracker.assign(listOf(poseWithTorso(0.5f, 0.55f, 0.18f)), 2, timestampMs = 100L, joinZoneHalfWidth = 0.3f, joinMinVisibility = 0.5f)
        var x = 0.5f
        var t = 100L
        while (x < 0.9f) {
            x += 0.05f
            t += 33L
            val result = tracker.assign(listOf(poseWithTorso(x, 0.55f, 0.18f)), 2, timestampMs = t, joinZoneHalfWidth = 0.3f, joinMinVisibility = 0.5f)
            assertEquals("lost the player at x=$x", listOf(0), result.map { it.slot })
        }
    }

    @Test
    fun aKnownLookalikeCannotTakeOverWhenThePlayerIsObscured() {
        val tracker = PlayerTracker()
        val shirt = TorsoAppearance.sample(poseWithTorso(0.5f, 0.5f, 0.22f), 0.5f) { _, _ -> 0x261936 }
        fun frame(time: Long, vararg positions: Float, reserved: Set<Int> = emptySet()) = tracker.assign(
            positions.map { poseWithTorso(it, 0.5f, 0.22f) }, maxSlots = 2,
            timestampMs = time, reservedTrackIds = reserved, appearances = positions.map { shirt },
            trackSpectators = true,
        ).filterNot { it.isCoasting }
        val tracked = frame(100L, 0.40f, 0.60f)
        val player = tracked[0].trackId
        val spectator = tracked[1].trackId
        val reserved = setOf(player)

        frame(133L, 0.40f, 0.55f, reserved = reserved)
        frame(166L, 0.40f, 0.50f, reserved = reserved)
        val occluded = frame(200L, 0.46f, reserved = reserved)
        assertEquals(listOf(spectator), occluded.map { it.trackId })
        assertEquals(listOf(spectator), frame(233L, 0.42f, reserved = reserved).map { it.trackId })

        frame(266L, 0.53f, reserved = reserved)
        val returned = frame(300L, 0.58f, 0.40f, reserved = reserved)
        assertEquals(listOf(player, spectator), returned.map { it.trackId })
    }

    @Test
    fun aCameraGapDoesNotEraseAKnownBystandersClaim() {
        val tracker = PlayerTracker()
        val player = poseWithTorso(0.42f, 0.5f, 0.22f)
        val bystander = poseWithTorso(0.58f, 0.5f, 0.22f)
        val shirt = TorsoAppearance.sample(player, 0.5f) { _, _ -> 0x315288 }
        val initial = tracker.assign(listOf(player, bystander), 2, timestampMs = 100L, appearances = listOf(shirt, shirt))
        val ownerId = initial.first { it.landmarks == player }.trackId
        val spectatorId = initial.first { it.landmarks == bystander }.trackId

        val afterGap = tracker.assign(
            listOf(poseWithTorso(0.55f, 0.5f, 0.22f)), 2, timestampMs = 600L,
            reservedTrackIds = setOf(ownerId), appearances = listOf(shirt), trackSpectators = true,
        )
        assertEquals(listOf(spectatorId), afterGap.filterNot { it.isCoasting }.map { it.trackId })
    }

    @Test
    fun lockedPlayerCanReturnAcrossTheRoomAfterAStableMatch() {
        val tracker = PlayerTracker()
        val reference = poseWithTorso(0.22f, 0.50f, 0.20f)
        val shirt = TorsoAppearance.sample(reference, 0.5f) { _, _ -> 0x315288 }
        val otherShirt = TorsoAppearance.sample(reference, 0.5f) { _, _ -> 0xD4AF17 }
        val id = tracker.assign(listOf(reference), 3, timestampMs = 100L, appearances = listOf(shirt)).single().trackId
        val returning = poseWithTorso(0.77f, 0.51f, 0.20f)
        val passer = poseWithTorso(0.22f, 0.50f, 0.20f)

        fun frame(time: Long, poses: List<List<Landmark>>, appearances: List<TorsoAppearance?>) =
            tracker.assign(poses, 3, timestampMs = time, reservedTrackIds = setOf(id),
                appearances = appearances, signalGraceMs = 450L, trackSpectators = true).filterNot { it.isCoasting }

        assertTrue(frame(600L, listOf(passer), listOf(otherShirt)).none { it.trackId == id })
        assertTrue(frame(700L, listOf(returning, passer), listOf(shirt, otherShirt)).none { it.trackId == id })
        frame(800L, listOf(passer), listOf(otherShirt))
        for (time in 900L..1300L step 100L) {
            assertTrue(frame(time, listOf(passer, returning), listOf(otherShirt, shirt)).none { it.trackId == id })
        }
        val recovered = frame(1400L, listOf(returning, passer), listOf(shirt, otherShirt)).single { it.trackId == id }
        assertEquals(returning, recovered.landmarks)
    }

    @Test
    fun aLookalikeInThePredictedJumpPathKeepsTheirOwnTrack() {
        val tracker = PlayerTracker()
        val starter = poseWithTorso(0.22f, 0.50f, 0.20f)
        val bystander = poseWithTorso(0.58f, 0.50f, 0.20f)
        val shirt = TorsoAppearance.sample(starter, 0.5f) { _, _ -> 0x315288 }
        val initial = tracker.assign(listOf(starter, bystander), 2, timestampMs = 100L, appearances = listOf(shirt, shirt))
        val enrolledId = initial.first { it.landmarks == starter }.trackId
        val bystanderId = initial.first { it.landmarks == bystander }.trackId

        tracker.assign(listOf(poseWithTorso(0.31f, 0.50f, 0.20f), bystander), 2, timestampMs = 150L,
            reservedTrackIds = setOf(enrolledId), appearances = listOf(shirt, shirt), trackSpectators = true)
        val next = tracker.assign(listOf(bystander), 2, timestampMs = 300L,
            reservedTrackIds = setOf(enrolledId), appearances = listOf(shirt), trackSpectators = true)
        assertEquals(listOf(bystanderId), next.filterNot { it.isCoasting }.map { it.trackId })
    }

    @Test
    fun distantRecoveryDoesNotTakeOverAKnownLookalike() {
        val tracker = PlayerTracker()
        val starter = poseWithTorso(0.22f, 0.50f, 0.20f)
        val spectator = poseWithTorso(0.77f, 0.50f, 0.20f)
        val shirt = TorsoAppearance.sample(starter, 0.5f) { _, _ -> 0x315288 }
        val initial = tracker.assign(listOf(starter, spectator), 3, timestampMs = 100L, appearances = listOf(shirt, shirt))
        val owner = initial.first { it.landmarks == starter }.trackId
        val bystander = initial.first { it.landmarks == spectator }.trackId
        for (time in 200L..2000L step 100L) {
            val players = tracker.assign(listOf(spectator), 3, timestampMs = time, reservedTrackIds = setOf(owner),
                appearances = listOf(shirt), trackSpectators = true).filterNot { it.isCoasting }
            assertEquals(listOf(bystander), players.map { it.trackId })
        }
    }

    @Test
    fun aShirtSampleCanSurviveOneOccludedHip() {
        val pose = poseWithTorso(0.5f, 0.5f, 0.2f)
        val partiallyVisible = pose.toMutableList()
        val hip = PoseLandmarks.LEFT_HIP
        partiallyVisible[hip] = pose[hip].copy(visibility = 0.1f)
        fun sample(landmarks: List<Landmark>) = TorsoAppearance.sample(landmarks, 0.5f) { x, y ->
            assertTrue(x in 0.45f..0.55f && y in 0.40f..0.60f)
            0x315288
        }
        assertEquals(0f, checkNotNull(sample(pose)).difference(checkNotNull(sample(partiallyVisible))), 0.001f)
    }

    @Test
    fun reclaimingAnUnreservedCameraSlotCreatesANewIdentity() {
        val tracker = PlayerTracker()
        val initial = tracker.assign(listOf(pose(0.2f)), maxSlots = 1, timestampMs = 100L).single()
        val next = tracker.assign(listOf(pose(0.8f)), maxSlots = 1, timestampMs = 4200L).single()
        assertEquals(initial.slot, next.slot)
        assertTrue(initial.trackId != next.trackId)
    }

    @Test
    fun activeLockedPlayerSurvivesBriefNullAppearanceAndSquatScaleChange() {
        val tracker = PlayerTracker()
        val standing = poseWithTorso(0.50f, 0.50f, 0.22f)
        val blueShirt = TorsoAppearance.sample(standing, 0.5f) { _, _ -> 0x2567CB }
        val starter = tracker.assign(
            listOf(standing), maxSlots = 3, timestampMs = 100L, appearances = listOf(blueShirt),
        ).single()
        val reserved = setOf(starter.trackId)

        // Frame where torso appearance could not be sampled (e.g. arm across chest / sideways twist).
        val nullColor = tracker.assign(
            listOf(poseWithTorso(0.51f, 0.50f, 0.22f)), maxSlots = 3, timestampMs = 133L,
            reservedTrackIds = reserved, appearances = listOf(null), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), nullColor.map { it.trackId })

        // Squat/jump shifts apparent torso height by ~38% in active play -> stays locked!
        val squatted = poseWithTorso(0.51f, 0.54f, 0.14f)
        val kept = tracker.assign(
            listOf(squatted), maxSlots = 3, timestampMs = 166L,
            reservedTrackIds = reserved, appearances = listOf(blueShirt), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), kept.map { it.trackId })
    }

    @Test
    fun hiddenHipsStillAllowUpperBodyShirtSamplingAndEnrollment() {
        val pose = poseWithTorso(0.50f, 0.45f, 0.22f).toMutableList()
        pose[PoseLandmarks.LEFT_HIP] = pose[PoseLandmarks.LEFT_HIP].copy(visibility = 0.1f)
        pose[PoseLandmarks.RIGHT_HIP] = pose[PoseLandmarks.RIGHT_HIP].copy(visibility = 0.1f)

        val appearance = TorsoAppearance.sample(pose, 0.5f) { _, _ -> 0x2567CB }
        assertTrue("Expected inferred upper-shirt sample when both hips are hidden", appearance != null)

        val tracker = PlayerTracker()
        val tracked = tracker.assign(
            listOf(pose), maxSlots = 2, timestampMs = 100L,
            joinZoneHalfWidth = 0.3f, joinMinVisibility = 0.5f, appearances = listOf(appearance),
        )
        assertEquals(1, tracked.size)
        assertTrue(tracked.single().canEnroll)
    }

    @Test
    fun tvBrightnessFlashDoesNotDropStationaryPlayerWhileDifferentShirtStillRejected() {
        val tracker = PlayerTracker()
        val p1 = poseWithTorso(0.50f, 0.50f, 0.22f)
        val normalBlue = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0x315288 }!!
        val flashedBlue = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0x6D8EC4 }!! // +60 uniform brightness flash
        val yellowShirt = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0xD4AF17 }!!

        val starter = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 100L, appearances = listOf(normalBlue),
        ).single()
        val reserved = setOf(starter.trackId)

        // Bright TV flash on same blue shirt stays locked
        val duringFlash = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 150L,
            reservedTrackIds = reserved, appearances = listOf(flashedBlue), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), duringFlash.map { it.trackId })

        // Completely different shirt (yellow bystander) is still rejected
        val differentPerson = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 200L,
            reservedTrackIds = reserved, appearances = listOf(yellowShirt), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertTrue(differentPerson.none { it.trackId == starter.trackId })
    }

    @Test
    fun briefOcclusionDoesNotSpawnPhantomSpectatorThatDeadlocksPlayerOne() {
        val tracker = PlayerTracker()
        val p1 = poseWithTorso(0.50f, 0.50f, 0.22f)
        val blueShirt = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0x2567CB }!!
        val armCrossingSkin = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0xE8B49A }!!

        val starter = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 100L, appearances = listOf(blueShirt),
        ).single()
        val reserved = setOf(starter.trackId)

        // Arms cross chest for 600ms (even past signalGraceMs) creating a completely different shirt sample
        for (t in 150L..700L step 50L) {
            tracker.assign(
                listOf(p1), maxSlots = 3, timestampMs = t,
                reservedTrackIds = reserved, appearances = listOf(armCrossingSkin), trackSpectators = true,
            )
        }

        // Arms drop back down -> original blue shirt returns in the same spot -> Player 1 MUST reclaim immediately!
        val recovered = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 750L,
            reservedTrackIds = reserved, appearances = listOf(blueShirt), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), recovered.map { it.trackId })
    }

    @Test
    fun duplicateYoloDetectionOfSamePlayerDoesNotCancelActiveLock() {
        val tracker = PlayerTracker()
        val p1 = poseWithTorso(0.50f, 0.50f, 0.22f)
        val dup = poseWithTorso(0.51f, 0.505f, 0.225f)
        val blueShirt = TorsoAppearance.sample(p1, 0.5f) { _, _ -> 0x2567CB }!!

        val starter = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 100L, appearances = listOf(blueShirt),
        ).single()
        val reserved = setOf(starter.trackId)

        val tracked = tracker.assign(
            listOf(p1, dup), maxSlots = 3, timestampMs = 133L,
            reservedTrackIds = reserved, appearances = listOf(blueShirt, blueShirt), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), tracked.map { it.trackId })
    }

    @Test
    fun playerEnrolledWithoutShirtSampleRecoversLocallyAfterShortGap() {
        val tracker = PlayerTracker()
        val p1 = poseWithTorso(0.50f, 0.50f, 0.22f)
        val starter = tracker.assign(
            listOf(p1), maxSlots = 3, timestampMs = 100L, appearances = listOf(null),
        ).single()
        val reserved = setOf(starter.trackId)

        // 500ms gap (> 350ms signalGraceMs) while player stays in the same spot
        val recovered = tracker.assign(
            listOf(poseWithTorso(0.51f, 0.50f, 0.22f)), maxSlots = 3, timestampMs = 600L,
            reservedTrackIds = reserved, appearances = listOf(null), trackSpectators = true,
        ).filterNot { it.isCoasting }
        assertEquals(listOf(starter.trackId), recovered.map { it.trackId })
    }
}
