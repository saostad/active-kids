package com.activekids.game.motion

import com.activekids.i18n.tr

enum class TrailCharacter(private val enTitle: String, private val faTitle: String, val accent: Long) {
    DASH("Sonic", "سونیک", 0xFF38BDF8),
    VOLT("Volt", "ولت", 0xFFFACC15),
    NOVA("Nova", "نووا", 0xFFC4B5FD),
    BLAZE("Blaze", "بلیز", 0xFFFB923C);

    val title: String get() = tr(enTitle, faTitle)

    internal fun offset(direction: Int) = entries[(ordinal + direction).mod(entries.size)]
    /** The first player runs as this one, the others as the ones that are left. */
    internal fun forRunner(slot: Int) = if (slot == 0) this else listOf(VOLT, NOVA, BLAZE, DASH).filter { it != this }[(slot - 1) % (entries.size - 1)]
}
