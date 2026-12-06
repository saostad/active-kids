package com.activekids.game

import android.content.Context
import android.graphics.Typeface
import com.activekids.ActiveKidsApp

/**
 * The cartoon display face every game shares for titles, scores and HUD cards: Luckiest Guy, from Fruit Punch's kit.
 * It loads once per process. If it can't load, games fall back to the bold system face and the user sees a notice.
 */
internal object DisplayFont {
    private const val ASSET = "fruit_punch/LuckiestGuy-Regular.ttf"

    @Volatile private var typeface: Typeface? = null
    @Volatile private var failed = false

    /** The loaded face, or null before [load] has run (unit tests) or after it failed. */
    val loaded: Typeface? get() = typeface

    fun load(context: Context?): Typeface? {
        typeface?.let { return it }
        if (failed) return null
        val app = context?.applicationContext ?: return null
        synchronized(this) {
            typeface?.let { return it }
            if (failed) return null
            return try {
                Typeface.createFromAsset(app.assets, ASSET).also { typeface = it }
            } catch (e: RuntimeException) {
                failed = true
                (app as? ActiveKidsApp)?.notices?.error("display-font", "Games are using the standard font. Reinstall Active Kids to restore their lettering.",
                    "games", "Could not load the shared display font", e, mapOf("asset" to ASSET))
                null
            }
        }
    }
}
