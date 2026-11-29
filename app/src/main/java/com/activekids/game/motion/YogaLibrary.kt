package com.activekids.game.motion

import com.activekids.settings.YogaDuration

internal enum class YogaPhase(val title: String, val accentColor: Int) {
    WARM_UP("Warm-Up", 0xFF38BDF8.toInt()),
    STRENGTH("Standing Strength", 0xFF34D399.toInt()),
    BALANCE("Balance & Focus", 0xFFA78BFA.toInt()),
    COOLDOWN("Deep Stretch", 0xFF2DD4BF.toInt()),
}

private object YogaGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val wideLeg = GuideLimb(hip, Point(-0.62f, 0.72f), Point(-0.96f, 1.44f))

    val MOUNTAIN = PoseGuide(
        GuideLimb(shoulder, Point(-0.49f, -0.52f), Point(-0.54f, -0.05f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.49f, -0.52f), Point(0.54f, -0.05f)),
        stand,
        stand.mirrored(),
    )

    val UPWARD_SALUTE = PoseGuide.HIGH

    val STAR_STRETCH = PoseGuide.VICTORY_STAR

    val SIDE_BEND_LEFT = PoseGuide(
        GuideLimb(Point(-0.46f, -0.94f), Point(-0.58f, -0.50f), Point(-0.62f, -0.08f)),
        GuideLimb(Point(0.28f, -1.04f), Point(0.06f, -1.48f), Point(-0.28f, -1.84f)),
        stand,
        stand.mirrored(),
    )

    val CHAIR = PoseGuide.CHAIR

    val WARRIOR_ONE_LEFT = PoseGuide.CRESCENT

    val WARRIOR_TWO_LEFT = PoseGuide.WARRIOR

    val PEACEFUL_WARRIOR_LEFT = PoseGuide(
        GuideLimb(Point(-0.34f, -1.04f), Point(-0.24f, -1.52f), Point(-0.10f, -1.94f)),
        GuideLimb(Point(0.40f, -0.92f), Point(0.66f, -0.54f), Point(0.92f, -0.16f)),
        GuideLimb(hip, Point(-1.02f, 0.40f), Point(-1.05f, 1.22f)),
        GuideLimb(hip.copy(x = -hip.x), Point(0.74f, 0.62f), Point(1.26f, 1.22f)),
    )

    val GODDESS = PoseGuide.GODDESS

    val TRIANGLE_LEFT = PoseGuide.TRIANGLE

    val TREE_LEFT = PoseGuide.TREE

    val STORK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.82f, -1.02f), Point(-1.20f, -1.04f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.82f, -1.02f), Point(1.20f, -1.04f)),
        GuideLimb(hip, Point(-0.26f, -0.18f), Point(-0.26f, 0.56f)),
        stand.mirrored(),
    )

    val PRAYER_MOUNTAIN = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.66f), Point(-0.08f, -0.74f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.54f, -0.66f), Point(0.08f, -0.74f)),
        stand,
        stand.mirrored(),
    )

    // Keep wideLeg referenced cleanly if needed in future expansions
    @Suppress("unused")
    val WIDE_STANCE_PREVIEW = wideLeg
}

internal enum class YogaPose(
    val title: String,
    val sanskrit: String,
    val phase: YogaPhase,
    val guide: PoseGuide,
    val cue: String,
    val breatheCue: String,
) {
    MOUNTAIN(
        "Mountain", "Tadasana", YogaPhase.WARM_UP, YogaGuides.MOUNTAIN,
        "Stand tall with feet together & relax arms by your sides", "Deep inhale through your nose",
    ),
    UPWARD_SALUTE(
        "Upward Salute", "Urdhva Hastasana", YogaPhase.WARM_UP, YogaGuides.UPWARD_SALUTE,
        "Reach both arms straight up toward the sky", "Lift tall as you breathe in",
    ),
    STAR_STRETCH(
        "Star Stretch", "Utthita Tadasana", YogaPhase.WARM_UP, YogaGuides.STAR_STRETCH,
        "Step feet wide and open arms high into a big star", "Expand your chest & shoulders",
    ),
    SIDE_BEND_LEFT(
        "Crescent Moon · Left", "Ardha Chandrasana", YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT,
        "Reach your right arm overhead and lean gently left", "Breathe into your right ribs",
    ),
    SIDE_BEND_RIGHT(
        "Crescent Moon · Right", "Ardha Chandrasana", YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT.mirrored(),
        "Reach your left arm overhead and lean gently right", "Breathe into your left ribs",
    ),
    CHAIR(
        "Chair Pose", "Utkatasana", YogaPhase.STRENGTH, YogaGuides.CHAIR,
        "Bend both knees like sitting back & raise arms high", "Strong legs, steady breath",
    ),
    WARRIOR_ONE_LEFT(
        "Warrior I · Left", "Virabhadrasana I", YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT,
        "Wide stance, bend your left knee & lift both arms", "Keep your chest proud",
    ),
    WARRIOR_ONE_RIGHT(
        "Warrior I · Right", "Virabhadrasana I", YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT.mirrored(),
        "Wide stance, bend your right knee & lift both arms", "Square shoulders forward",
    ),
    WARRIOR_TWO_LEFT(
        "Warrior II · Left", "Virabhadrasana II", YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT,
        "Bend your left knee & stretch arms wide horizontally", "Gaze steadily forward",
    ),
    WARRIOR_TWO_RIGHT(
        "Warrior II · Right", "Virabhadrasana II", YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT.mirrored(),
        "Bend your right knee & stretch arms wide horizontally", "Hold strong & calm",
    ),
    PEACEFUL_WARRIOR_LEFT(
        "Peaceful Warrior · Left", "Viparita Virabhadrasana", YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT,
        "Bend left knee, lift left arm high & reach right hand down", "Open your front side",
    ),
    PEACEFUL_WARRIOR_RIGHT(
        "Peaceful Warrior · Right", "Viparita Virabhadrasana", YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT.mirrored(),
        "Bend right knee, lift right arm high & reach left hand down", "Lengthen & breathe",
    ),
    GODDESS(
        "Goddess Squat", "Utkata Konasana", YogaPhase.STRENGTH, YogaGuides.GODDESS,
        "Wide knees bent & bend elbows up into cactus arms", "Root through both heels",
    ),
    TRIANGLE_LEFT(
        "Triangle · Left", "Trikonasana", YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT,
        "Wide straight legs, reach left arm down & right arm high", "Stack your shoulders open",
    ),
    TRIANGLE_RIGHT(
        "Triangle · Right", "Trikonasana", YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT.mirrored(),
        "Wide straight legs, reach right arm down & left arm high", "Long spine, calm breath",
    ),
    TREE_LEFT(
        "Tree · Left", "Vrksasana", YogaPhase.BALANCE, YogaGuides.TREE_LEFT,
        "Balance on your right leg, lift left foot & bring palms together", "Find a steady focal point",
    ),
    TREE_RIGHT(
        "Tree · Right", "Vrksasana", YogaPhase.BALANCE, YogaGuides.TREE_LEFT.mirrored(),
        "Balance on your left leg, lift right foot & bring palms together", "Stand rooted like a tree",
    ),
    STORK_LEFT(
        "Crane Balance · Left", "Eka Pada Pranamasana", YogaPhase.BALANCE, YogaGuides.STORK_LEFT,
        "Lift your left knee high with arms stretched out for balance", "Soft shoulders, steady core",
    ),
    STORK_RIGHT(
        "Crane Balance · Right", "Eka Pada Pranamasana", YogaPhase.BALANCE, YogaGuides.STORK_LEFT.mirrored(),
        "Lift your right knee high with arms stretched out for balance", "Breathe smoothly & balance",
    ),
    VICTORY_STAR(
        "Sun Star", "Utthita Tadasana", YogaPhase.COOLDOWN, YogaGuides.STAR_STRETCH,
        "Open wide and shine your arms up into a calm Sun Star", "Slow, relaxed exhale",
    ),
    PRAYER_MOUNTAIN(
        "Heart Center", "Anjali Mudra", YogaPhase.COOLDOWN, YogaGuides.PRAYER_MOUNTAIN,
        "Feet together, bring hands calmly to heart center", "Rest & celebrate your flow",
    ),
}

internal data class YogaFormFeedback(
    val status: LimbMatchStatus?,
    val alignment: Float,
    val aligned: Boolean,
    val coachingCue: String,
)

internal object YogaFormCoach {
    fun coach(pose: YogaPose, motion: MotionPose?, tolerance: Float): YogaFormFeedback {
        if (motion == null) {
            return YogaFormFeedback(null, 0f, false, "Step into full view with head, hands, and feet visible")
        }
        val status = pose.guide.evaluateLimbs(motion, tolerance)
        val aligned = status.allMatched
        val cue = when {
            aligned -> "Great alignment! ${pose.breatheCue}"
            !status.leftArm && !status.rightArm -> "Adjust both arms to match the guide"
            !status.leftArm -> "Match your left elbow & hand to the guide"
            !status.rightArm -> "Match your right elbow & hand to the guide"
            !status.leftLeg && !status.rightLeg -> "Adjust your stance & bend/lift knees to match"
            !status.leftLeg -> "Check your left knee & foot placement"
            !status.rightLeg -> "Check your right knee & foot placement"
            else -> "Center your torso upright over your hips"
        }
        return YogaFormFeedback(status, status.ratio, aligned, cue)
    }
}

internal data class ScheduledYogaStep(
    val index: Int,
    val pose: YogaPose,
    val holdMs: Long,
    val restMs: Long,
    val phase: YogaPhase = pose.phase,
) {
    val totalMs: Long get() = holdMs + restMs
}

internal object YogaSessionPlanner {
    private val trainingOrder = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.GODDESS,
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.PRAYER_MOUNTAIN,
    )

    private val warmUpPool = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.STAR_STRETCH,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
    )

    private val strengthPool = listOf(
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.PEACEFUL_WARRIOR_LEFT,
        YogaPose.PEACEFUL_WARRIOR_RIGHT,
        YogaPose.GODDESS,
    )

    private val balancePool = listOf(
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.STORK_LEFT,
        YogaPose.STORK_RIGHT,
    )

    private val cooldownPool = listOf(
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.VICTORY_STAR,
        YogaPose.UPWARD_SALUTE,
        YogaPose.PRAYER_MOUNTAIN,
    )

    fun buildTrainingCurriculum(): List<YogaPose> = trainingOrder

    fun buildFlowSchedule(duration: YogaDuration, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> =
        buildFlowSchedule(duration.minutes * 60, holdSeconds, restSeconds)

    fun buildFlowSchedule(totalSeconds: Int, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> {
        val safeHold = holdSeconds.coerceIn(10, 60)
        val safeRest = restSeconds.coerceIn(2, 15)
        val totalMs = totalSeconds.coerceAtLeast(safeHold + safeRest) * 1000L
        val stepMs = (safeHold + safeRest) * 1000L
        val count = (totalMs / stepMs).toInt().coerceAtLeast(4)

        val warmCount = (count * 0.16f).toInt().coerceAtLeast(1)
        val coolCount = (count * 0.20f).toInt().coerceAtLeast(2)
        val midCount = (count - warmCount - coolCount).coerceAtLeast(1)
        val strengthCount = ((midCount * 0.60f).toInt()).coerceAtLeast(1)
        val balanceCount = (midCount - strengthCount).coerceAtLeast(0)

        val sequence = buildList {
            repeat(warmCount) { add(warmUpPool[it % warmUpPool.size] to YogaPhase.WARM_UP) }
            repeat(strengthCount) { add(strengthPool[it % strengthPool.size] to YogaPhase.STRENGTH) }
            repeat(balanceCount) { add(balancePool[it % balancePool.size] to YogaPhase.BALANCE) }
            repeat(coolCount) { index ->
                val pose = if (index == coolCount - 1) YogaPose.PRAYER_MOUNTAIN
                    else cooldownPool[index % (cooldownPool.size - 1)]
                add(pose to YogaPhase.COOLDOWN)
            }
        }
        val steps = sequence.mapIndexed { index, (pose, phase) ->
            ScheduledYogaStep(index, pose, safeHold * 1000L, safeRest * 1000L, phase)
        }.toMutableList()

        // Adjust final step holdMs slightly so total scheduled duration matches totalMs cleanly
        val usedMs = steps.sumOf { it.totalMs }
        val deltaMs = totalMs - usedMs
        if (deltaMs != 0L && steps.isNotEmpty()) {
            val last = steps.last()
            steps[steps.lastIndex] = last.copy(holdMs = (last.holdMs + deltaMs).coerceAtLeast(5000L))
        }
        return steps
    }
}
