package com.activekids.audio

import com.activekids.i18n.AppLanguage

/** Stable asset numbers. The Persian tracks keep their original two performers. */
internal enum class RacerVoice(private val english: Int, private val persian: Int) {
    JETT(0, 0), EVERLY(1, 1), SAKURA(2, 1), MICAH(3, 0),
    ZOEY(4, 1), FENNICK(5, 0), MORGANA(6, 1), TOBY(7, 0),
    FAIRY(8, 1), ALFIE(9, 0), ELODIE(10, 0), LOTTIE(11, 1);

    fun track(language: AppLanguage) = when (language) {
        AppLanguage.ENGLISH -> english
        AppLanguage.PERSIAN -> persian
    }
}

internal enum class RacerLine {
    PASS_CATCH, PASS_SPEED, PASS_TURN, PASS_SEE, PASS_RACE, PASS_LEAD,
    PASS_MOVE, PASS_SLOW, PASS_POKE, PASS_ROCKET, PASS_SNAIL, PASS_MISSED, PASS_ROOKIE,
    HIT_GOT, HIT_BOOM, HIT_TAG, HIT_AIM, HIT_POINT, HIT_DODGE,
    JUMP_WOO, JUMP_YEAH, JUMP_HOORAY,
    HURT_OW, HURT_OUCH, HURT_OH, HURT_WRECKED, HURT_CAREFUL, HURT_STARS;

    fun assetPath(language: AppLanguage, voice: RacerVoice) =
        "voice/${language.code}/trail_${name.lowercase()}_${voice.track(language)}.ogg"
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
