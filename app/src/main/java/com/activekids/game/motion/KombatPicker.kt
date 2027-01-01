package com.activekids.game.motion

import com.activekids.settings.AppSettings
import java.nio.ByteBuffer
import kotlin.math.abs

/** One horizontal pad tap per deliberate lean on the fighter grid. Combat keeps normal ground steering. */
internal class KombatPicker {
    private var lastAt: Long? = null
    private var pending = 0
    private var latched = false
    private var direction = 0
    private var remaining = 0

    fun reset() {
        lastAt = null
        pending = 0
        latched = false
        direction = 0
        remaining = 0
    }

    fun update(lean: Float, stance: Float, at: Long, settings: AppSettings): Int {
        if (at != lastAt) {
            lastAt = at
            val tilt = lean * 100f / settings.mechanics.segaSelectLeanPercent
            val step = stance * 100f / settings.segaCenterPercent
            val move = if (abs(step) > abs(tilt)) step else tilt
            val next = when {
                move >= 1f -> GenesisButtons.RIGHT
                move <= -1f -> GenesisButtons.LEFT
                else -> 0
            }
            if (abs(move) <= settings.segaCenterReturnPercent / 100f) latched = false
            if (next != 0 && !latched && next == pending) {
                direction = next
                remaining = settings.mechanics.segaStrikeFrames
                latched = true
            }
            pending = next
        }
        return if (remaining > 0) direction else 0
    }

    fun consume(mask: Int): Int {
        if (remaining > 0) {
            remaining--
            return mask
        }
        return mask and (GenesisButtons.LEFT or GenesisButtons.RIGHT).inv()
    }

    companion object {
        /** Three game-mode panels, before fighter selection. Match the letters, not the moving red cursor. */
        fun modes(frame: ByteBuffer, width: Int, height: Int): Boolean {
            if (width != 256 || height != 224) return false
            fun pixel(x: Int, y: Int) = frame.getShort((y * width + x) * Short.SIZE_BYTES)
            val title = pixel(17, 59)
            val panel = pixel(14, 45)
            val shadow = pixel(180, 45)
            return title != panel && title != shadow && title != 0.toShort() &&
                pixel(22, 59) == title && pixel(22, 65) == title && pixel(130, 88) == title &&
                pixel(208, 65) == title && pixel(220, 88) == title && pixel(23, 62) == title &&
                pixel(41, 45) == panel && pixel(73, 45) == panel
        }

        /** Fixed RGB565 tile positions in the USA cartridge's SELECT YOUR FIGHTER header.
         * Compare background, ink and shadow relationships because the palette pulses. Absolute
         * reads leave the bitmap's buffer position intact. No ROM memory or artwork is needed.
         */
        fun visible(frame: ByteBuffer, width: Int, height: Int): Boolean {
            if (width != 320 || height != 224) return false
            fun pixel(x: Int, y: Int) = frame.getShort((y * width + x) * Short.SIZE_BYTES)
            val bg = pixel(0, 8)
            val ink = pixel(94, 8)
            val shadow = pixel(157, 8)
            return bg != ink && ink != shadow && bg != shadow &&
                pixel(112, 8) == bg && pixel(140, 8) == ink && pixel(185, 8) == ink &&
                pixel(206, 8) == ink && pixel(93, 10) == ink && pixel(101, 10) == shadow &&
                pixel(170, 10) == bg && pixel(210, 10) == bg && pixel(220, 13) == ink
        }
    }
}
