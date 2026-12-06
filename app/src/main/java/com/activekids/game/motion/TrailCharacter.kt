package com.activekids.game.motion

enum class TrailCharacter(val title: String, val accent: Long) {
    DASH("Sonic", 0xFF38BDF8),
    VOLT("Volt", 0xFFFACC15),
    NOVA("Nova", 0xFFC4B5FD),
    BLAZE("Blaze", 0xFFFB923C);

    internal fun offset(direction: Int) = entries[(ordinal + direction).mod(entries.size)]
    internal fun forRunner(slot: Int) = if (slot == 0) this else if (this == VOLT) NOVA else VOLT
}
