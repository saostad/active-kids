package com.activekids.game.motion

import com.activekids.game.motion.TrailZone.*

/** One route in metres, shared by scenery, the map, opponents and obstacle placement.
 * Each itinerary visits nine ground districts. A longer Jetstream leg takes a quarter
 * of the course. The halfway checkpoint always sits at a district boundary. */
internal class WorldTour(act: Int, finish: Float) {
    val route = when (act) {
        1 -> listOf(EMERALD_COAST, LANTERN_HARBOR, COPPER_MINE, SNOW_METRO, GLACIER_PASS, SKY_SANCTUARY,
            JETSTREAM, TIDAL_ISLES, NEON_SPEEDWAY, STARLIGHT_CIRCUIT)
        2 -> listOf(SNOW_METRO, GLACIER_PASS, STARLIGHT_CIRCUIT, JETSTREAM, SKY_SANCTUARY, NEON_SPEEDWAY,
            COPPER_MINE, LANTERN_HARBOR, EMERALD_COAST, TIDAL_ISLES)
        else -> listOf(TIDAL_ISLES, EMERALD_COAST, NEON_SPEEDWAY, LANTERN_HARBOR, COPPER_MINE, SNOW_METRO,
            GLACIER_PASS, STARLIGHT_CIRCUIT, SKY_SANCTUARY, JETSTREAM)
    }
    val checkpoint = finish * .5f
    private val air = route.indexOf(JETSTREAM)
    // Three ground districts take the same distance as one flight.
    private val leg = finish / (route.size - 1 + 3)
    val takeoff = if (act == 1) checkpoint else leg * air
    val landing = when (act) { 2 -> checkpoint; 3 -> finish; else -> leg * (air + 3) }
    private val descent = air != route.lastIndex

    private val coastIndex = route.indexOf(EMERALD_COAST)
    val coastEnd = boundaryAfter(coastIndex)
    val coastStart = coastEnd - leg

    fun indexAt(s: Float): Int = when {
        s < takeoff -> (s / leg).toInt().coerceIn(0, air - 1)
        s < landing || !descent -> air
        else -> (air + 1 + ((s - landing) / leg).toInt()).coerceAtMost(route.lastIndex)
    }
    fun zoneAt(s: Float) = route[indexAt(s)]
    fun boundaryAfter(index: Int) = when {
        index == air - 1 -> takeoff
        index < air -> (index + 1) * leg
        else -> landing + (index - air) * leg
    }
    fun inAir(s: Float) = s >= takeoff && (s < landing || !descent)

    /** Four districts have transparent spans, with solid abutments at each change of terrain. */
    fun bridgeAt(s: Float): Float {
        val index = indexAt(s)
        when (route[index]) {
            EMERALD_COAST, TIDAL_ISLES, SKY_SANCTUARY, STARLIGHT_CIRCUIT -> Unit
            else -> return 0f
        }
        val edge = boundaryAfter(index)
        val margin = minOf(TrailDashLogic.ARCH_ROOM, leg / 6f)
        val inset = minOf(edge - s, s - (edge - leg))
        return TrailSection.smooth((inset - margin) / (TrailCourse.STEP * 2f))
    }

    /** Meet the jet during one jump. At a sky finish it stays with the pilot past the flag. */
    fun boarding(s: Float, span: Float): Float {
        if (!inAir(s)) return 0f
        val nearest = if (descent) minOf(s - takeoff, landing - s) else s - takeoff
        return TrailSection.smooth(nearest / span)
    }

    // Fly above the land. Fade out the runway only once the wings have cleared it.
    fun lift(s: Float): Float {
        if (!inAir(s)) return 0f
        val ramp = minOf(leg, TrailSection.SKY_HEIGHT * 8f)
        val climb = TrailSection.smooth((s - takeoff) / ramp)
        val approach = if (descent) TrailSection.smooth((landing - s) / ramp) else 1f
        return TrailSection.SKY_HEIGHT * climb * approach
    }
}
