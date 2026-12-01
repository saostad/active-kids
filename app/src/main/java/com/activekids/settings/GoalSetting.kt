package com.activekids.settings

import kotlin.math.ceil
import kotlin.math.roundToInt

enum class GoalSetting(val title: String, private val defaultRate: Int) {
    BUBBLE_POP("Bubble Pop", 10),
    STAR_REACH("Star Reach", 8),
    POSE_MATCH("Pose Match", 5),
    TRAIL_DASH("Trail Dash", 11),
    HORSE_JUMP("Horse Jump", 5),
    SKY_GLIDER("Sky Glider", 8),
    ALPINE_SKI("Alpine Ski", 8),
    RIVER_KAYAK("River Kayak", 8),
    COASTER_RUSH("Coaster Rush", 7),
    REEF_DIVE("Reef Dive", 10),
    FRUIT_NINJA("Fruit Punch", 12),
    SOCCER_GOALIE("Soccer Goalie", 8),
    FLOOR_IS_LAVA("Floor Is Lava", 8),
    DINO_STOMP("Dino Stomp", 10),
    BALLOON_VOLLEY("Balloon Volley", 10),
    ANIMAL_SAFARI("Animal Safari", 6),
    FREEZE_DANCE("Freeze Dance", 4),
    PENGUIN_PARADE("Penguin Parade", 10),
    METEOR_SHIELD("Meteor Shield", 10),
    ZOMBIE_STREET("Zombie Street", 9),
    DUCK_POND("Duck Pond", 7),
    SHAPE_GATE("Shape Gate", 5),
    YOGA_TRAINER("Yoga Trainer", 6),
    YOGA_FLOW("Yoga Flow", 4),
    BEAT_STUDIO("Beat Studio", 8),
    MORNING_WORKOUT("Morning Workout", 10),
    TAEKWONDO_DOJO("Taekwondo Dojo", 8);

    fun target(settings: AppSettings): Int = ceil(rate(settings) * settings.roundSeconds / 60.0).toInt()

    internal val spec get() = NumberSpec(
        key = "goal_$name",
        label = title,
        help = "Goal points per minute. Shorter rounds need fewer points.",
        min = 1f, max = 60f, step = 1f,
        read = { rate(it).toFloat() },
        write = { settings, value -> settings.copy(goalRates = settings.goalRates + (name to value.roundToInt())) },
    )

    private fun rate(settings: AppSettings) = settings.goalRates[name] ?: defaultRate
}
