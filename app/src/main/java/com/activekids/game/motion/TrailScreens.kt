package com.activekids.game.motion

/** Divides the screen among the players, and slides the parts to their new places when somebody comes or goes. */
internal class TrailScreens {
    private class Part(var from: FloatArray, var to: FloatArray, var leaving: Boolean = false)

    private val parts = LinkedHashMap<Int, Part>()
    private var order = emptyList<Int>()
    private var ageMs = SLIDE_MS

    /** Players with a part of the screen, those who are leaving first: the others slide over them. */
    val shown: List<Int> get() = parts.entries.sortedBy { !it.value.leaving }.map { it.key }
    val count get() = order.size
    /** 0 when the last change began, 1 once everything is in place. */
    val settled get() = ageMs / SLIDE_MS.toFloat()

    fun leaving(slot: Int) = parts[slot]?.leaving == true

    /** Gives the screen to [slots], in this order from the left to the right and from the top to the bottom. */
    fun divide(slots: List<Int>) {
        if (slots == order) return
        val first = parts.isEmpty()
        val now = parts.mapValues { place(it.key) }
        for ((slot, part) in parts) {
            part.from = now.getValue(slot)
            part.leaving = slot !in slots
        }
        slots.forEachIndexed { i, slot ->
            val to = places(slots.size)[i]
            val part = parts.getOrPut(slot) { Part(if (first) to else atTheEdge(to), to) }
            part.to = to
        }
        order = slots
        ageMs = if (first) SLIDE_MS else 0L
    }

    fun advance(dtMs: Long) {
        ageMs = (ageMs + dtMs).coerceAtMost(SLIDE_MS)
        if (ageMs == SLIDE_MS) parts.values.removeAll { it.leaving }
    }

    /** Left, top, width and height as shares of the screen. */
    fun place(slot: Int): FloatArray {
        val part = parts.getValue(slot)
        if (part.leaving) return part.from
        val t = settled.let { it * it * (3f - 2f * it) }
        return FloatArray(4) { part.from[it] + (part.to[it] - part.from[it]) * t }
    }

    companion object {
        const val SLIDE_MS = 500L
        const val SHARED_HALF_WIDTH = 172f

        /** The distance card straddles the top seam for two and the centre seam for four. */
        fun rankInset(count: Int, view: FloatArray): Float {
            val left = view[0] + view[2] / 2f < .5f
            val bottom = view[1] + view[3] / 2f > .5f
            return if (left && (count == 2 || count == 4 && bottom)) SHARED_HALF_WIDTH else 0f
        }

        /** One has the whole screen, two have a half each, three or four a quarter each. */
        fun places(count: Int): List<FloatArray> = when (count) {
            0 -> emptyList()
            1 -> listOf(floatArrayOf(0f, 0f, 1f, 1f))
            2 -> listOf(floatArrayOf(0f, 0f, 0.5f, 1f), floatArrayOf(0.5f, 0f, 0.5f, 1f))
            else -> (0 until count).map { floatArrayOf(it % 2 * 0.5f, it / 2 * 0.5f, 0.5f, 0.5f) }
        }

        /** Where a new part slides in from. */
        private fun atTheEdge(to: FloatArray) = if (to[3] == 1f) floatArrayOf(if (to[0] == 0f) 0f else 1f, 0f, 0f, 1f)
        else floatArrayOf(to[0], if (to[1] == 0f) 0f else 1f, to[2], 0f)
    }
}
