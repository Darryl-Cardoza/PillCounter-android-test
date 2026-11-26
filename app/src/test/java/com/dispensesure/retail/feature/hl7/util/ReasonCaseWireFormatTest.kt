package com.dispensesure.retail.feature.hl7.util

import com.dispensesure.retail.core.models.ReasonCaseEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class ReasonCaseWireFormatTest {

    @Test
    fun `wire format has eight parts and direction`() {
        val lines = ReasonCaseWireFormat.backCount("42", listOf(ReasonCaseEntry("BCS_BROKEN", 3)), "ev.jpg")

        assertEquals(listOf("BACK_COUNT^42^BCS_BROKEN^3^/images/ev.jpg^^^SHORTFALL"), lines)
        assertEquals(8, lines.single().split("^").size)
    }

    @Test
    fun `shortfall codes give SHORTFALL`() {
        val line = ReasonCaseWireFormat.backCount("1", listOf(ReasonCaseEntry("BCS_MISSING", 1)), null).single()
        assertEquals("SHORTFALL", line.split("^")[7])
    }

    @Test
    fun `surplus codes give SURPLUS`() {
        val line = ReasonCaseWireFormat.backCount("1", listOf(ReasonCaseEntry("BCP_RETURNED", 2)), null).single()
        assertEquals("SURPLUS", line.split("^")[7])
    }

    @Test
    fun `no entries gives nothing`() {
        assertEquals(emptyList<String>(), ReasonCaseWireFormat.backCount("1", emptyList(), "ev.jpg"))
    }

    @Test
    fun `no photo leaves component 5 empty`() {
        val line = ReasonCaseWireFormat.backCount("1", listOf(ReasonCaseEntry("BCS_MISSING", 1)), null).single()
        assertEquals("", line.split("^")[4])
    }

    // ---- inventory (open-bottle conditions) ----

    private val broken = listOf(ReasonCaseEntry("INV_BROKEN", 3))

    @Test
    fun `inventory has eight parts`() {
        val lines = ReasonCaseWireFormat.inventory("9", "00093-0058", "L1", broken, "ev.jpg")

        assertEquals(1, lines.size)
        assertEquals(8, lines.single().split("^").size)
        assertEquals(
            "${ReasonCaseWireFormat.INVENTORY_CONTEXT}^9^INV_BROKEN^3^/images/ev.jpg^00093-0058^L1^",
            lines.single(),
        )
    }

    @Test
    fun `inventory direction is empty`() {
        val line = ReasonCaseWireFormat.inventory("9", "N", "L", broken, null).single()
        assertEquals("", line.split("^")[7])
    }

    @Test
    fun `inventory ndc and lot are filled`() {
        val parts = ReasonCaseWireFormat.inventory("9", "00093-0058", "LOT7", broken, null).single().split("^")
        assertEquals("00093-0058", parts[5])
        assertEquals("LOT7", parts[6])
    }

    @Test
    fun `inventory without a photo leaves component 5 empty`() {
        val line = ReasonCaseWireFormat.inventory("9", "N", "L", broken, null).single()
        assertEquals("", line.split("^")[4])
    }

    @Test
    fun `inventory with no entries gives nothing`() {
        assertEquals(emptyList<String>(), ReasonCaseWireFormat.inventory("9", "N", "L", emptyList(), "ev.jpg"))
    }

    @Test
    fun `inventory writes one row per entry`() {
        val entries = listOf(ReasonCaseEntry("INV_MISSING", 2), ReasonCaseEntry("INV_BROKEN", 1))
        assertEquals(2, ReasonCaseWireFormat.inventory("9", "N", "L", entries, null).size)
    }
}
