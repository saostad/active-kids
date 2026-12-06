package com.activekids.game

/**
 * Helper labels ("JUMP", "DODGE", "STEP LEFT") teach what to do with an object, then get in the way.
 * Each kind of hint is shown on the first [limit] distinct objects of a round and then stops, so the
 * label stays on those objects for as long as they are on screen but never appears on later ones.
 */
internal class HintBudget(private val limit: Int) {
    private val shown = HashMap<String, MutableSet<Any>>()

    /** Whether the [key] hint may be drawn on the object identified by [objectId]. */
    fun show(key: String, objectId: Any): Boolean {
        if (limit <= 0) return false
        val ids = shown.getOrPut(key) { LinkedHashSet() }
        if (objectId in ids) return true
        if (ids.size >= limit) return false
        ids += objectId
        return true
    }

    /** Whether the [key] hint has used up its objects (handy for HUD captions tied to no single object). */
    fun exhausted(key: String) = limit <= 0 || (shown[key]?.size ?: 0) >= limit
}
