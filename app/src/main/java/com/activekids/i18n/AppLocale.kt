package com.activekids.i18n

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class AppLanguage(val code: String, val nativeName: String) {
    ENGLISH("en", "English"),
    PERSIAN("fa", "فارسی");

    val isRtl: Boolean get() = this == PERSIAN

    val locale: Locale
        get() = if (this == PERSIAN) Locale.forLanguageTag("fa") else Locale.ENGLISH

    companion object {
        val DEFAULT = PERSIAN

        /**
         * The language to open the app in. Installs from before Persian became the default saved English without
         * anyone choosing it, so they switch once ([choiceIsCurrent] false). After that the saved choice stays.
         */
        fun atStartup(saved: AppLanguage?, choiceIsCurrent: Boolean): AppLanguage =
            if (saved == null || !choiceIsCurrent) DEFAULT else saved
    }
}

/**
 * Process-wide localization state shared between Compose UI, Android Canvas games, and JVM unit tests.
 * Starts in English so unit tests remain deterministic; [SettingsRepository] syncs it on startup and update.
 */
object AppLocale {
    private val _language = MutableStateFlow(AppLanguage.ENGLISH)
    val languageFlow: StateFlow<AppLanguage> = _language

    @Volatile
    var current: AppLanguage = AppLanguage.ENGLISH
        private set

    val isPersian: Boolean get() = current == AppLanguage.PERSIAN
    val isRtl: Boolean get() = current.isRtl

    fun set(language: AppLanguage) {
        current = language
        _language.value = language
    }

    /** Returns [fa] when Persian is active, otherwise [en]. */
    fun tr(en: String, fa: String): String = if (isPersian) fa else en

    /** Converts Western digits (0-9) to Persian digits (۰-۹) when Persian is active. */
    fun digits(text: String): String {
        if (!isPersian || text.isEmpty()) return text
        var changed = false
        val out = CharArray(text.length)
        for (i in text.indices) {
            val c = text[i]
            if (c in '0'..'9') {
                out[i] = ('۰'.code + (c.code - '0'.code)).toChar()
                changed = true
            } else {
                out[i] = c
            }
        }
        return if (changed) String(out) else text
    }

    fun num(value: Int): String = digits(value.toString())
    fun num(value: Long): String = digits(value.toString())

    /** Formats a float with [decimals] places using root locale, then localizes digits in Persian. */
    fun decimal(value: Float, decimals: Int = 1): String =
        digits(String.format(Locale.US, "%.${decimals}f", value))

    /** Short player badge ("P1" in English, "ب۱" in Persian). */
    fun playerTag(slot: Int): String =
        if (isPersian) "ب${num(slot + 1)}" else "P${slot + 1}"

    /** Full player label ("Player 1" in English, "بازیکن ۱" in Persian). */
    fun playerLabel(slot: Int): String =
        if (isPersian) "بازیکن ${num(slot + 1)}" else "Player ${slot + 1}"

    /** Formats mm:ss or Ns for countdowns/round timers. */
    fun timerText(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val raw = if (s >= 60) "${s / 60}:${"%02d".format(Locale.US, s % 60)}" else "${s}${tr("s", " ث")}"
        return digits(raw)
    }

    /** Translates canonical [com.activekids.game.GameSummary.phase] strings for display without breaking logic keys. */
    fun phaseLabel(phase: String): String {
        if (!isPersian) return phase
        return when (phase) {
            "Waiting for player" -> "در انتظار بازیکن"
            "Countdown" -> "شمارش معکوس"
            "Playing" -> "در حال بازی"
            "Finished" -> "پایان یافت"
            "Paused" -> "متوقف"
            "Warm-up" -> "گرم‌کردن"
            "Rest" -> "استراحت"
            "Demo" -> "نمایش حرکت"
            "Practice" -> "تمرین"
            "Hold" -> "نگه دار"
            "Running" -> "در حال اجرا"
            "No ROM" -> "بدون بازی"
            else -> digits(phase)
        }
    }
}

/** Concise top-level helper for inline English/Persian string selection. */
internal fun tr(en: String, fa: String): String = AppLocale.tr(en, fa)
