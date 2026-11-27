package com.dispensesure.retail.core.tourguide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FtueStepsTest {

    private val stockIds get() = tourStepsFor(TourSection.STOCK_COUNT).map { it.id }

    @Test
    fun `stock tour has s_reason between s_scan_pills and s_end_count`() {
        val ids = stockIds

        assertEquals(ids.indexOf("s_scan_pills") + 1, ids.indexOf(INV_REASON_STEP_ID))
        assertEquals(ids.indexOf(INV_REASON_STEP_ID) + 1, ids.indexOf("s_end_count"))
    }

    @Test
    fun `s_reason points at the demo popup buttons`() {
        val step = tourStepsFor(TourSection.STOCK_COUNT).first { it.id == INV_REASON_STEP_ID }

        assertTrue(step.targetIds.contains("reason_dialog_actions"))
    }

    @Test
    fun `dispense steps end with d_reason`() {
        assertEquals(REASON_STEP_ID, tourStepsFor(TourSection.DISPENSE).last().id)
    }

    @Test
    fun `stock steps end with s_end_count`() {
        assertEquals("s_end_count", stockIds.last())
    }
}
