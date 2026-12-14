package com.activekids.game

import android.content.Context
import android.graphics.Typeface
import com.activekids.ActiveKidsApp
import com.activekids.R
import com.activekids.i18n.AppLocale

/**
 * Shared cartoon display & UI faces for titles, scores, HUD cards, and menus:
 * - English: Luckiest Guy (from Fruit Punch's kit) + system bold.
 * - Persian: Lalezar (cartoon display) + Vazirmatn (crisp UI & body text).
 * Loads once per process; falls back to system faces if unavailable (including JVM unit tests).
 */
internal object DisplayFont {
    private const val ASSET = "fruit_punch/LuckiestGuy-Regular.ttf"

    @Volatile private var englishDisplay: Typeface? = null
    @Volatile private var persianDisplay: Typeface? = null
    @Volatile private var persianUiRegular: Typeface? = null
    @Volatile private var persianUiBold: Typeface? = null
    @Volatile private var failed = false

    /** The active cartoon display face for the current language, or null before [load] has run (unit tests). */
    val loaded: Typeface?
        get() = if (AppLocale.isPersian) persianDisplay ?: persianUiBold else englishDisplay

    /** Bold UI face for Canvas text (Vazirmatn Bold in Persian, system bold in English). */
    val uiBold: Typeface
        get() = if (AppLocale.isPersian) persianUiBold ?: Typeface.DEFAULT_BOLD else Typeface.DEFAULT_BOLD

    /** Regular UI face for Canvas descriptions/body text (Vazirmatn Regular in Persian, system default in English). */
    val uiRegular: Typeface
        get() = if (AppLocale.isPersian) persianUiRegular ?: Typeface.DEFAULT else Typeface.DEFAULT

    /** Resolves [preferred] for Canvas drawing so Persian always uses a Persian-capable face. */
    fun resolve(preferred: Typeface? = null, display: Boolean = false): Typeface {
        if (AppLocale.isPersian) {
            return if (display || (preferred != null && (preferred === persianDisplay || preferred === englishDisplay))) {
                persianDisplay ?: persianUiBold ?: Typeface.DEFAULT_BOLD
            } else {
                persianUiBold ?: Typeface.DEFAULT_BOLD
            }
        }
        return preferred ?: (if (display) englishDisplay else null) ?: Typeface.DEFAULT_BOLD
    }

    fun load(context: Context?): Typeface? {
        val app = context?.applicationContext ?: return loaded
        synchronized(this) {
            if (persianDisplay == null) {
                persianDisplay = runCatching { app.resources.getFont(R.font.lalezar_regular) }.getOrNull()
            }
            if (persianUiRegular == null) {
                persianUiRegular = runCatching { app.resources.getFont(R.font.vazirmatn_regular) }.getOrNull()
            }
            if (persianUiBold == null) {
                persianUiBold = runCatching { app.resources.getFont(R.font.vazirmatn_bold) }.getOrNull()
            }
            if (englishDisplay == null && !failed) {
                try {
                    englishDisplay = Typeface.createFromAsset(app.assets, ASSET)
                } catch (e: RuntimeException) {
                    failed = true
                    (app as? ActiveKidsApp)?.notices?.error(
                        "display-font",
                        com.activekids.i18n.tr(
                            "Games are using the standard font. Reinstall Active Kids to restore their lettering.",
                            "بازی‌ها از فونت استاندارد استفاده می‌کنند. برای بازگردانی فونت اصلی، برنامه را دوباره نصب کنید.",
                        ),
                        "games",
                        "Could not load the shared display font",
                        e,
                        mapOf("asset" to ASSET),
                    )
                }
            }
            return loaded
        }
    }
}
