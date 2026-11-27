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
}
