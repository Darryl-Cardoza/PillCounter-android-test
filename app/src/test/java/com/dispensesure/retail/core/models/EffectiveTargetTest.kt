package com.dispensesure.retail.core.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Unit tests for [effectiveTargetCount]. */
class EffectiveTargetTest {

    @Test
    fun `no reason returns target`() {
        assertEquals(30, effectiveTargetCount(targetCount = 30, dispensedCount = 20, shortFillReason = null))
    }

    @Test
    fun `blank reason returns target`() {
        assertEquals(30, effectiveTargetCount(targetCount = 30, dispensedCount = 20, shortFillReason = ""))
    }

    @Test
    fun `reason returns dispensed count`() {
        assertEquals(20, effectiveTargetCount(targetCount = 30, dispensedCount = 20, shortFillReason = "DSF_IOU"))
    }

    @Test
    fun `null target with no reason returns null`() {
        assertNull(effectiveTargetCount(targetCount = null, dispensedCount = null, shortFillReason = null))
    }

    @Test
    fun `a stored code maps back to its reason`() {
        assertEquals(DispenseShortFillReason.PARTIAL_FILL, shortFillReasonOf("DSF_PARTIAL"))
        assertEquals(DispenseShortFillReason.IOU, shortFillReasonOf("DSF_IOU"))
    }

    @Test
    fun `an empty or unknown code maps to no reason`() {
        assertNull(shortFillReasonOf(null))
        assertNull(shortFillReasonOf(""))
        assertNull(shortFillReasonOf("OTHER"))
    }
}
