package com.dispensesure.retail.core.models

import org.junit.Assert.assertEquals
import org.junit.Test

class BackCountReasonTest {

    @Test
    fun `equal counts give none`() {
        assertEquals(BackCountDiscrepancy.None, backCountDiscrepancy(70, 70))
    }

    @Test
    fun `fewer counted is a shortfall of the difference`() {
        assertEquals(BackCountDiscrepancy.Shortfall(4), backCountDiscrepancy(70, 66))
    }

    @Test
    fun `more counted is a surplus`() {
        assertEquals(BackCountDiscrepancy.Surplus(3), backCountDiscrepancy(70, 73))
    }

    @Test
    fun `zero counted is a full shortfall`() {
        assertEquals(BackCountDiscrepancy.Shortfall(70), backCountDiscrepancy(70, 0))
    }

    @Test
    fun `audit labels`() {
        assertEquals("NONE", BackCountDiscrepancy.None.auditLabel)
        assertEquals("SHORTFALL", BackCountDiscrepancy.Shortfall(2).auditLabel)
        assertEquals("SURPLUS", BackCountDiscrepancy.Surplus(2).auditLabel)
        assertEquals(0, BackCountDiscrepancy.None.magnitude)
        assertEquals(2, BackCountDiscrepancy.Surplus(2).magnitude)
    }

    @Test
    fun `codes match the wire values`() {
        assertEquals(
            listOf("BCS_MISSING", "BCS_CONTAMINATED", "BCS_BROKEN"),
            BackCountShortfallReason.entries.map { it.code },
        )
        assertEquals(
            listOf("BCP_MISCOUNT", "BCP_OVERFILL", "BCP_RETURNED", "BCP_OTHER"),
            BackCountSurplusReason.entries.map { it.code },
        )
    }
}
