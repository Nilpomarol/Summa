package com.gestorfinances.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowSelectionTest {
    private val order = listOf("a", "b", "c", "d", "e")

    @Test
    fun clicksPickAsInAnyWindowsList() {
        val one = RowSelection().click(order, "b")
        assertEquals(setOf("b"), one.ids)
        // Shift reaches from where the selection started, also backwards and more than once.
        val reached = one.click(order, "d", shift = true)
        assertEquals(setOf("b", "c", "d"), reached.ids)
        assertEquals(setOf("a", "b"), reached.click(order, "a", shift = true).ids)
        // Ctrl adds and drops.
        assertEquals(setOf("b", "e"), one.click(order, "e", ctrl = true).ids)
        assertEquals(emptySet<String>(), one.click(order, "b", ctrl = true).ids)
        // A menu keeps a selection it opens on, and moves one it does not.
        assertEquals(reached, reached.forMenu("c"))
        assertEquals(setOf("e"), reached.forMenu("e").ids)
    }

    @Test
    fun arrowsMoveAndStopAtTheEnds() {
        assertEquals("a", RowSelection().move(order, 1).single)
        val c = RowSelection().click(order, "c")
        assertEquals("d", c.move(order, 1).single)
        assertEquals("e", c.move(order, 12).single)
        assertEquals("a", c.move(order, -order.size).single)
        assertEquals(setOf("b", "c"), c.move(order, -1, shift = true).ids)
        assertEquals(RowSelection(), RowSelection().move(emptyList(), 1))
    }

    @Test
    fun whatLeavesTheTableLeavesTheSelection() {
        val picked = RowSelection().click(order, "c").click(order, "d", shift = true)
        assertEquals("e", picked.neighbour(order))
        assertEquals("b", picked.click(order, "e", shift = true).neighbour(order))
        assertNull(RowSelection(order.toSet(), "a").neighbour(order))
        assertEquals(setOf("c"), picked.within(listOf("a", "c")).ids)
        assertEquals(RowSelection(), picked.within(listOf("a")))
    }
}
