package com.activekids.game

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HintBudgetTest {
    @Test
    fun labelsShowForTheFirstFewObjectsOfAKindThenStop() {
        val hints = HintBudget(3)

        assertTrue(hints.show("jump", 1))
        assertTrue(hints.show("jump", 2))
        assertTrue(hints.show("jump", 3))
        assertFalse(hints.show("jump", 4))
        assertFalse(hints.show("jump", 5))
        assertTrue(hints.exhausted("jump"))
    }

    @Test
    fun anAdmittedObjectKeepsItsLabelForEveryFrameOfItsApproach() {
        val hints = HintBudget(2)
        hints.show("duck", "a")
        hints.show("duck", "b")
        hints.show("duck", "c")

        repeat(30) {
            assertTrue(hints.show("duck", "a"))
            assertTrue(hints.show("duck", "b"))
        }
        assertFalse(hints.show("duck", "c"))
    }

    @Test
    fun eachObjectKindHasItsOwnBudget() {
        val hints = HintBudget(1)
        assertTrue(hints.show("jump", 1))
        assertFalse(hints.show("jump", 2))

        assertFalse(hints.exhausted("duck"))
        assertTrue(hints.show("duck", 2))
        assertTrue(hints.exhausted("duck"))
    }

    @Test
    fun zeroHidesHelperLabelsFromTheStart() {
        val hints = HintBudget(0)
        assertFalse(hints.show("jump", 1))
        assertTrue(hints.exhausted("jump"))
    }
}
