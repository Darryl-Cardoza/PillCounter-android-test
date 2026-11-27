package com.dispensesure.retail.core.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryReasonTest {

    @Test
    fun `codes match the wire values`() {
        assertEquals(
            listOf("INV_MISSING", "INV_BROKEN", "INV_CONTAMINATED"),
            InventoryOpenPillReason.entries.map { it.code },
        )
    }

    @Test
    fun `missing needs no photo`() {
        assertFalse(InventoryOpenPillReason.MISSING.requiresEvidence)
    }

    @Test
    fun `broken and contaminated need a photo`() {
        assertTrue(InventoryOpenPillReason.BROKEN.requiresEvidence)
        assertTrue(InventoryOpenPillReason.CONTAMINATED.requiresEvidence)
    }

    @Test
    fun `options keep the order Missing Broken Contaminated`() {
        assertEquals(
            listOf("INV_MISSING", "INV_BROKEN", "INV_CONTAMINATED"),
            inventoryOptions().map { it.code },
        )
    }
}
