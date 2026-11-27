package com.dispensesure.retail.core.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReasonCaseSelectionTest {

    private fun shortfall(gap: Int) = ReasonCaseSelection(shortfallOptions(), gap)
    private fun surplus(gap: Int) = ReasonCaseSelection(surplusOptions(), gap)

    @Test
    fun `toggle adds with quantity 1`() {
        val s = shortfall(4).toggle("BCS_BROKEN")
        assertTrue(s.isSelected("BCS_BROKEN"))
        assertEquals(1, s.quantity("BCS_BROKEN"))
    }

    @Test
    fun `toggle twice removes`() {
        val s = shortfall(4).toggle("BCS_BROKEN").toggle("BCS_BROKEN")
        assertFalse(s.isSelected("BCS_BROKEN"))
        assertEquals(0, s.quantity("BCS_BROKEN"))
    }

    @Test
    fun `max quantity is the gap minus the others`() {
        val s = shortfall(4).toggle("BCS_BROKEN").setQuantity("BCS_BROKEN", 3).toggle("BCS_MISSING")
        assertEquals(1, s.maxQuantity("BCS_MISSING"))
        assertEquals(3, s.maxQuantity("BCS_BROKEN"))
    }

    @Test
    fun `unticking frees capacity`() {
        val s = shortfall(4).toggle("BCS_BROKEN").setQuantity("BCS_BROKEN", 3).toggle("BCS_MISSING")
        assertEquals(4, s.toggle("BCS_BROKEN").maxQuantity("BCS_MISSING"))
    }

    @Test
    fun `setQuantity clamps to the max and to 1`() {
        val s = shortfall(4).toggle("BCS_MISSING")
        assertEquals(4, s.setQuantity("BCS_MISSING", 99).quantity("BCS_MISSING"))
        assertEquals(1, s.setQuantity("BCS_MISSING", 0).quantity("BCS_MISSING"))
    }

    @Test
    fun `canProceed only when total equals gap`() {
        val s = shortfall(4).toggle("BCS_MISSING")
        assertFalse(s.canProceed)
        assertTrue(s.setQuantity("BCS_MISSING", 4).canProceed)
        assertEquals(4, s.setQuantity("BCS_MISSING", 4).total)
    }

    @Test
    fun `canProceed false with no entries`() {
        assertFalse(shortfall(4).canProceed)
    }

    @Test
    fun `needsEvidence false for Missing only`() {
        assertFalse(shortfall(1).toggle("BCS_MISSING").needsEvidence)
    }

    @Test
    fun `needsEvidence true with Broken`() {
        assertTrue(shortfall(2).toggle("BCS_MISSING").toggle("BCS_BROKEN").needsEvidence)
    }

    @Test
    fun `surplus Returned only needs no evidence`() {
        assertFalse(surplus(2).toggle("BCP_RETURNED").needsEvidence)
    }

    @Test
    fun `Overfill needs evidence`() {
        assertTrue(surplus(2).toggle("BCP_OVERFILL").needsEvidence)
    }

    private fun open() = ReasonCaseSelection(inventoryOptions(), gap = null, hasAllOk = true)

    @Test
    fun `open mode proceeds with any ticked reason`() {
        assertTrue(open().toggle("INV_MISSING").canProceed)
    }

    @Test
    fun `open mode max quantity is 9999`() {
        assertEquals(9_999, open().toggle("INV_BROKEN").maxQuantity("INV_BROKEN"))
        val s = open().toggle("INV_BROKEN").setQuantity("INV_BROKEN", 50_000)
        assertEquals(9_999, s.quantity("INV_BROKEN"))
    }

    @Test
    fun `all ok proceeds with no entries`() {
        val s = open().toggleAllOk()
        assertTrue(s.allOkSelected)
        assertTrue(s.canProceed)
        assertTrue(s.entries.isEmpty())
    }

    @Test
    fun `ticking a reason clears all ok`() {
        val s = open().toggleAllOk().toggle("INV_MISSING")
        assertFalse(s.allOkSelected)
        assertTrue(s.isSelected("INV_MISSING"))
    }

    @Test
    fun `ticking all ok clears the reasons`() {
        val s = open().toggle("INV_MISSING").toggle("INV_BROKEN").toggleAllOk()
        assertTrue(s.entries.isEmpty())
        assertTrue(s.allOkSelected)
    }

    @Test
    fun `unticking all ok leaves nothing selected and cannot proceed`() {
        val s = open().toggleAllOk().toggleAllOk()
        assertFalse(s.allOkSelected)
        assertFalse(s.canProceed)
    }

    @Test
    fun `open mode with nothing ticked cannot proceed`() {
        assertFalse(open().canProceed)
    }

    @Test
    fun `needsEvidence is false for all ok`() {
        assertFalse(open().toggleAllOk().needsEvidence)
    }
}
