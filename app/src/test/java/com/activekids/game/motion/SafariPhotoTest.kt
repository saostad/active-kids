package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SafariPhotoTest {
    private fun body(drop: Float = 0f, footLift: Float = 0f) = MotionPose(
        Arm(Point(870f, 450 + drop), Point(855f, 720 + drop)),
        Arm(Point(1050f, 450 + drop), Point(1065f, 720 + drop)),
        Point(960f, 690 + drop), 240f,
        Leg(Point(905f, 690 + drop), Point(870f, 870 + drop * .2f), Point(880f, 1020f)),
        Leg(Point(1015f, 690 + drop), Point(1050f, 870 + drop * .2f), Point(1040f, 1020f - footLift)),
    )

    private fun card(animal: SafariAnimal, players: Int = 1): AnimalSafariLogic {
        val safari = AnimalSafariLogic(players, random = Random(47))
        repeat(SafariAnimal.entries.size) {
            if (safari.currentAnimal == animal) return safari
            safari.advance(12_000, emptyMap())
        }
        error("Card not dealt")
    }

    private val wings = body().copy(
        left = Arm(Point(870f, 450f), Point(690f, 450f)),
        right = Arm(Point(1050f, 450f), Point(1230f, 450f)),
    )

    @Test
    fun fourMatchingPlayersReceiveTheSameRewardAndOneStamp() {
        val game = card(SafariAnimal.EAGLE, 4)
        val score = game.advance(950, (0..3).associateWith { wings })
        assertEquals(listOf(2, 2, 2, 2), score.toList())
        assertEquals(1, game.streak)
        assertEquals(1, game.masteredAnimals.size)
    }

    @Test
    fun aBriefPushOffCountsWithoutHoldingTheBodyInMidair() {
        val game = card(SafariAnimal.FROG)
        repeat(15) { game.advance(16, mapOf(0 to body())) }
        var points = 0
        repeat(7) { points += game.advance(16, mapOf(0 to body(-11f * (it + 1))))[0] }
        assertEquals(2, points)
    }

    @Test
    fun aMissingJointOrOneUnmovingHandCannotCompleteAnAnimal() {
        for (animal in listOf(SafariAnimal.ELEPHANT, SafariAnimal.GIRAFFE, SafariAnimal.FROG)) {
            val game = card(animal)
            val still = body()
            game.calibrate(0, still)
            val held = when (animal) {
                SafariAnimal.ELEPHANT -> still
                SafariAnimal.GIRAFFE -> still.copy(left = still.left.copy(hand = null),
                    right = still.right.copy(hand = Point(1050f, 220f)))
                else -> still.copy(hipCenter = Point(960f, 770f))
            }
            repeat(70) { game.advance(16, mapOf(0 to held)) }
            assertEquals(animal.name, 0, game.masteredTotal)
        }
    }

    @Test
    fun aNewPlayerCannotCollectAnAlreadyFinishedPhoto() {
        val game = card(SafariAnimal.EAGLE, 2)
        game.advance(950, mapOf(0 to wings))
        assertEquals(0, game.advance(960, mapOf(0 to wings, 1 to wings))[1])
        assertEquals(1, game.masteredTotal)
    }

    @Test
    fun theSamePersonMustCompleteBothStepsWithoutLeaving() {
        val game = card(SafariAnimal.SEAL, 2)
        val closed = body().copy(left = wings.left.copy(hand = Point(940f, 526f)),
            right = wings.right.copy(hand = Point(980f, 526f)))
        val open = wings.copy(left = wings.left.copy(hand = Point(690f, 526f)),
            right = wings.right.copy(hand = Point(1230f, 526f)))
        game.advance(200, mapOf(0 to open, 1 to body()))
        game.advance(1500, mapOf(1 to body()))
        game.advance(200, mapOf(0 to closed, 1 to body()))
        assertTrue(game.completedSlots.isEmpty())
    }

    @Test
    fun aLeaningFlamingoWithBothFeetVisibleMustActuallyLiftOne() {
        val game = card(SafariAnimal.FLAMINGO)
        val leaning = wings.copy(hipCenter = Point(920f, 690f))
        repeat(75) { game.advance(16, mapOf(0 to leaning)) }
        assertEquals(0, game.masteredTotal)
        val lifted = leaning.copy(rightLeg = body(footLift = 120f).rightLeg)
        repeat(65) { game.advance(16, mapOf(0 to lifted)) }
        assertEquals(1, game.masteredTotal)
    }

    @Test
    fun everyAlbumStampAndBonusIsFairForAllFourPlayers() {
        val game = AnimalSafariLogic(4, random = Random(50))
        val scores = IntArray(4)
        var snaps = 0
        repeat(2000) {
            val people = (0..3).associateWith { slot ->
                val normal = body()
                if (game.cardAgeMs < 500L + slot * 50L) normal else when (game.currentAnimal) {
                    SafariAnimal.EAGLE -> wings
                    SafariAnimal.FLAMINGO -> body(footLift = 100f)
                    SafariAnimal.FROG -> body(155f)
                    SafariAnimal.CRAB -> body(155f).copy(left = wings.left.copy(shoulder = Point(870f, 605f)),
                        right = wings.right.copy(shoulder = Point(1050f, 605f)))
                    SafariAnimal.GIRAFFE -> normal.copy(left = normal.left.copy(hand = Point(840f, 260f)),
                        right = normal.right.copy(hand = Point(1080f, 260f)))
                    else -> {
                        val target = checkNotNull(game.targetHands(slot))
                        normal.copy(
                            left = normal.left.copy(hand = target.left(normal.shoulderCenter, normal.torsoHeight)),
                            right = normal.right.copy(hand = target.right(normal.shoulderCenter, normal.torsoHeight)),
                        )
                    }
                }
            }
            val gained = game.advance(40, people)
            for (slot in scores.indices) scores[slot] += gained[slot]
            snaps += game.events.count { it.type == SafariEventType.ALBUM_COMPLETE }
            if (game.albumCompleteCount > 0 && game.completedSlots.size == 4) {
                assertEquals(SafariAnimal.entries.size * 4, game.masteredTotal)
                assertEquals(1, snaps)
                assertEquals(listOf(55, 55, 55, 55), scores.toList())
                assertEquals(18, game.streak)
                assertEquals(18, game.masteredAnimals.size)
                return
            }
        }
        error("Could not complete the album at ${game.currentAnimal} with ${game.masteredAnimals.size} stamps")
    }

    @Test
    fun oneFixedReachCannotCompleteMultipleCardsByAccident() {
        val game = AnimalSafariLogic(random = Random(31))
        val still = body().copy(left = wings.left.copy(hand = Point(846f, 350f)),
            right = wings.right.copy(hand = Point(1074f, 350f)))
        repeat(1800) { game.advance(100, mapOf(0 to still)) }
        assertTrue("One held pose earned ${game.masteredTotal} stamps", game.masteredTotal <= 1)
    }
}
