package sh.hnet.comfychair.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Order of the Editing mode's reference list: add, replace, remove, move, and how many a workflow takes. */
class ReferenceOrderTest {
    private val slots15 = (1..15).toList()
    private val slots2 = listOf(1, 2)

    @Test
    fun add_appendsWhileBelowTheMaximum() {
        assertEquals(listOf("a", "b"), ReferenceOrder.add(listOf("a"), "b", 16))
        assertEquals(listOf("a"), ReferenceOrder.add(listOf("a"), "b", 1))
    }

    @Test
    fun replace_putsTheNewOneInPlace() {
        assertEquals(listOf("a", "x", "c"), ReferenceOrder.replace(listOf("a", "b", "c"), 1, "x"))
        assertEquals(listOf("a", "b"), ReferenceOrder.replace(listOf("a", "b"), 5, "x"))
    }

    @Test
    fun remove_closesTheGap() {
        assertEquals(listOf("a", "c"), ReferenceOrder.remove(listOf("a", "b", "c"), 1))
        assertEquals(listOf("b", "c"), ReferenceOrder.remove(listOf("a", "b", "c"), 0))
        assertEquals(listOf("a", "b", "c"), ReferenceOrder.remove(listOf("a", "b", "c"), -1))
    }

    @Test
    fun move_swapsNeighboursWithinTheShownPartOnly() {
        assertEquals(listOf("b", "a", "c"), ReferenceOrder.move(listOf("a", "b", "c"), 0, 1))
        assertEquals(listOf("b", "a", "c"), ReferenceOrder.move(listOf("a", "b", "c"), 1, -1))
        // At either end nothing moves
        assertEquals(listOf("a", "b", "c"), ReferenceOrder.move(listOf("a", "b", "c"), 0, -1))
        assertEquals(listOf("a", "b", "c"), ReferenceOrder.move(listOf("a", "b", "c"), 2, 1))
    }

    @Test
    fun move_staysOutOfTheReferencesAWorkflowDoesNotTake() {
        // Five added for a workflow with fifteen slots, then one with two: the rest wait and are not moved into view
        val five = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("b", "a", "c", "d", "e"), ReferenceOrder.move(five, 0, 1, limit = 2))
        assertEquals(five, ReferenceOrder.move(five, 1, 1, limit = 2))
    }

    @Test
    fun used_takesAsManyAsTheWorkflowHasSlotsAndKeepsTheRest() {
        val refs = (1..5).map { "r$it" }
        assertEquals(listOf("r1", "r2"), ReferenceOrder.used(refs, slots2))
        assertEquals(refs, ReferenceOrder.used(refs, slots15))
        assertTrue(ReferenceOrder.used(refs, emptyList()).isEmpty())
    }

    @Test
    fun canAdd_followsTheSlotCount() {
        val refs = listOf("r1", "r2")
        assertFalse(ReferenceOrder.canAdd(refs, slots2))
        assertTrue(ReferenceOrder.canAdd(refs, slots15))
        assertFalse(ReferenceOrder.canAdd(refs, emptyList()))
    }
}
