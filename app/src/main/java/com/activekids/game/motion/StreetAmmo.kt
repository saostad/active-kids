package com.activekids.game.motion

import com.activekids.settings.AppSettings

internal class StreetAmmo(settings: AppSettings, private val emergency: Boolean) {
    private val manual = settings.zombieManualReload
    private val capacity = 2
    private val reloadMs = (settings.zombieReloadSeconds * 1000).toLong()
    private var remainingMs = 0L
    var loaded = capacity
        private set
    var spare = settings.zombieReserve
        private set
    val reloading get() = remainingMs > 0
    val reloadLeftMs get() = remainingMs
    val progress get() = if (reloading) 1f - remainingMs.toFloat() / reloadMs else 0f
    val needsReload get() = loaded < capacity && spare > 0
    val dry get() = loaded == 0 && spare == 0

    enum class Event { STARTED, READY, EMERGENCY }

    fun supply(shells: Int) {
        spare += shells
    }

    fun consume(): Boolean {
        if (loaded == 0 || reloading) return false
        loaded--
        return true
    }

    fun advance(dt: Long, jumped: Boolean): Event? {
        if (reloading) {
            remainingMs = (remainingMs - dt).coerceAtLeast(0)
            if (reloading) return null
            val shells = minOf(capacity - loaded, spare)
            loaded += shells
            spare -= shells
            return Event.READY
        }
        if (dry && emergency) {
            supply(capacity)
            return Event.EMERGENCY
        }
        if (needsReload && (if (manual) jumped else loaded == 0)) {
            remainingMs = reloadMs
            return Event.STARTED
        }
        return null
    }
}

/** A kick just before the chamber closes is valid only while the same alley stays selected. */
internal class StreetTrigger(private val bufferMs: Long) {
    private var pendingLane: Int? = null
    private var expires = 0L
    val pending get() = pendingLane != null

    fun clear() { pendingLane = null }

    fun fire(now: Long, lane: Int?, kicked: Boolean, hip: Boolean, reloadLeftMs: Long): Boolean {
        if (lane == null || lane != pendingLane || now > expires) clear()
        if (lane == null) return false
        if (reloadLeftMs > 0L) {
            if (kicked && reloadLeftMs <= bufferMs) {
                pendingLane = lane
                expires = now + bufferMs
            }
            return false
        }
        val shoot = kicked || hip || pending
        clear()
        return shoot
    }
}
