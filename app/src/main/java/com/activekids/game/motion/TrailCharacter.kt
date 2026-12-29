package com.activekids.game.motion

import com.activekids.i18n.tr

enum class TrailCharacter(private val enTitle: String, private val faTitle: String, val accent: Long,
    internal val cadence: Float, internal val bound: Float, internal val lean: Float,
    internal val tactic: Tactic,
) {
    DASH("Sonic", "سونیک", 0xFF38BDF8, 1f, .018f, .04f, Tactic.SPRINT),
    VOLT("Volt", "ولت", 0xFFFACC15, 1.19f, .048f, .06f, Tactic.COLLECT),
    NOVA("Nova", "نووا", 0xFFC4B5FD, 1.05f, .04f, .095f, Tactic.EXPLORE),
    BLAZE("Blaze", "بلیز", 0xFFFB923C, .93f, .024f, .085f, Tactic.DUEL),
    ORBIT("Orbit", "اوربیت", 0xFF1BFFCB, 1.24f, .012f, .012f, Tactic.COLLECT),
    PIP("Pip", "پیپ", 0xFFA5F34B, .73f, .31f, .025f, Tactic.EXPLORE),
    EMBER("Ember", "امبر", 0xFFFF5660, .86f, .038f, .093f, Tactic.DUEL),
    NORI("Nori", "نوری", 0xFF60D4FF, .94f, .052f, .16f, Tactic.EXPLORE),
    LUMI("Lumi", "لومی", 0xFFFF81C7, 1.12f, .21f, .03f, Tactic.SPRINT),
    ECHO("Echo", "اکو", 0xFFA277FF, .91f, .08f, .09f, Tactic.DUEL),
    PEBBLE("Pebble", "پبل", 0xFFFFE4B2, .76f, .062f, .118f, Tactic.COLLECT),
    KITE("Kite", "کایت", 0xFFFF9955, 1.16f, .045f, .07f, Tactic.SPRINT);

    enum class Tactic { SPRINT, DUEL, COLLECT, EXPLORE }

    val title: String get() = tr(enTitle, faTitle)

    internal fun offset(direction: Int) = entries[(ordinal + direction).mod(entries.size)]
    /** The first player runs as this one, the others as the ones that are left. */
    internal fun forRunner(slot: Int) = offset(slot)
}
