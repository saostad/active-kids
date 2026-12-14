package com.activekids.audio

import com.activekids.i18n.AppLanguage

/**
 * Bundled bilingual neural voice cues stored in `assets/voice/{en,fa}/<clipId>.ogg`.
 * Works 100% offline in both English and Persian without depending on Android TTS language packs.
 */
enum class VoiceCue(val clipId: String) {
    // Yoga breathing & coaching
    BREATHE_IN("breathe_in"),
    BREATHE_OUT("breathe_out"),
    HOLD_BREATHE("hold_breathe"),
    NICE_FORM("nice_form"),
    POSE_MASTERED("pose_mastered"),
    NEXT_POSE("next_pose"),
    REST_BREATHE("rest_breathe"),
    YOGA_COMPLETE("yoga_complete"),

    // All 21 Yoga poses
    YOGA_MOUNTAIN("yoga_mountain"),
    YOGA_UPWARD_SALUTE("yoga_upward_salute"),
    YOGA_SIDE_BEND_LEFT("yoga_side_bend_left"),
    YOGA_SIDE_BEND_RIGHT("yoga_side_bend_right"),
    YOGA_STAR_STRETCH("yoga_star_stretch"),
    YOGA_CHAIR("yoga_chair"),
    YOGA_WARRIOR_ONE_LEFT("yoga_warrior_one_left"),
    YOGA_WARRIOR_ONE_RIGHT("yoga_warrior_one_right"),
    YOGA_WARRIOR_TWO_LEFT("yoga_warrior_two_left"),
    YOGA_WARRIOR_TWO_RIGHT("yoga_warrior_two_right"),
    YOGA_GODDESS("yoga_goddess"),
    YOGA_TRIANGLE_LEFT("yoga_triangle_left"),
    YOGA_TRIANGLE_RIGHT("yoga_triangle_right"),
    YOGA_TREE_LEFT("yoga_tree_left"),
    YOGA_TREE_RIGHT("yoga_tree_right"),
    YOGA_PEACEFUL_WARRIOR_LEFT("yoga_peaceful_warrior_left"),
    YOGA_PEACEFUL_WARRIOR_RIGHT("yoga_peaceful_warrior_right"),
    YOGA_STORK_LEFT("yoga_stork_left"),
    YOGA_STORK_RIGHT("yoga_stork_right"),
    YOGA_VICTORY_STAR("yoga_victory_star"),
    YOGA_PRAYER_MOUNTAIN("yoga_prayer_mountain"),

    // Morning Workout
    WORKOUT_GO("workout_go"),
    WORKOUT_REST("workout_rest"),
    WORKOUT_HALFWAY("workout_halfway"),
    WORKOUT_ALMOST("workout_almost"),
    WORKOUT_COMPLETE("workout_complete"),

    // Taekwondo Dojo
    TKD_WATCH("tkd_watch"),
    TKD_YOUR_TURN("tkd_your_turn"),
    TKD_BOARD("tkd_board"),
    TKD_AWESOME("tkd_awesome"),
    TKD_COMPLETE("tkd_complete"),

    // Freeze Dance
    FREEZE_DANCE("freeze_dance"),
    FREEZE_STOP("freeze_stop"),
    FREEZE_GREAT("freeze_great"),

    // Universal countdown, safety & round feedback
    COUNT_3("count_3"),
    COUNT_2("count_2"),
    COUNT_1("count_1"),
    COUNT_GO("count_go"),
    STEP_BACK("step_back"),
    SAFE_DISTANCE("safe_distance"),
    PAUSED_RAISE_HAND("paused_raise_hand"),
    GOAL_REACHED("goal_reached"),
    VICTORY("victory"),
    TIMES_UP("times_up");

    fun assetPath(language: AppLanguage): String = "voice/${language.code}/$clipId.ogg"

    companion object {
        fun forCountdown(seconds: Int): VoiceCue? = when (seconds) {
            3 -> COUNT_3
            2 -> COUNT_2
            1 -> COUNT_1
            else -> null
        }

        fun forYogaPoseName(enumName: String): VoiceCue? =
            entries.firstOrNull { it.name == "YOGA_$enumName" }
    }
}
