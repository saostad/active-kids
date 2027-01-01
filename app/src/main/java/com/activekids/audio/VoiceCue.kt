package com.activekids.audio

import com.activekids.i18n.AppLanguage

internal enum class RacerVoice { COMET, SPARK }

internal enum class RacerLine {
    PASS_CATCH, PASS_SPEED, PASS_TURN, PASS_SEE, PASS_RACE, PASS_LEAD,
    HIT_GOT, HIT_BOOM, HIT_TAG, HIT_AIM, HIT_POINT, HIT_DODGE;

    fun assetPath(language: AppLanguage, voice: RacerVoice) =
        "voice/${language.code}/trail_${name.lowercase()}_${voice.ordinal}.ogg"
}

/**
 * Bundled bilingual neural voice cues stored in `assets/voice/{en,fa}/<clipId>.ogg`.
 * Works 100% offline in both English and Persian without depending on Android TTS language packs.
 */
enum class VoiceCue(val clipId: String) {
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
    }
}
