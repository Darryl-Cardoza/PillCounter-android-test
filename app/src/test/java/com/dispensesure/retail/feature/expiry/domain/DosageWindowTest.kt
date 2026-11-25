package com.dispensesure.retail.feature.expiry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.rite.hl7.model.HL7Message
import org.rite.hl7.model.segment.ORCSegment
import org.rite.hl7.model.segment.TQ1Segment
import org.rite.hl7.parser.HL7ParseResult
import org.rite.hl7.parser.HL7Parser
import java.time.LocalDate

class DosageWindowTest {

    private val window = DosageWindow("20260201", "20260221")

    // ── fromRaw ──

    @Test
    fun `both valid dates make a window`() {
        assertEquals(window, DosageWindowParser.fromRaw("20260201", "20260221"))
    }

    @Test
    fun `a timestamp is cut to its date and trimmed`() {
        assertEquals(window, DosageWindowParser.fromRaw(" 20260201120000 ", "20260221"))
    }

    @Test
    fun `a missing date gives no window`() {
        assertNull(DosageWindowParser.fromRaw("20260201", null))
        assertNull(DosageWindowParser.fromRaw("", "20260221"))
    }

    @Test
    fun `end before start gives no window`() {
        assertNull(DosageWindowParser.fromRaw("20260221", "20260201"))
    }

    @Test
    fun `an invalid month gives no window`() {
        assertNull(DosageWindowParser.fromRaw("20261301", "20261401"))
    }

    // ── fromStandard ──

    private fun message(vararg segments: String): HL7Message {
        val raw = "MSH|^~\\&|PMS|FAC|APP|STORE|20240101120000||RDE^O11|CTRL-1|P|2.5\r" + segments.joinToString("\r")
        return when (val result = HL7Parser.Builder().build().parse(raw)) {
            is HL7ParseResult.Success -> result.message
            is HL7ParseResult.Failure -> result.partialMessage ?: error("parse failed: ${result.errors}")
        }
    }

    private fun fromStandard(vararg segments: String): DosageWindow? {
        val msg = message(*segments)
        return DosageWindowParser.fromStandard(
            tq1 = msg.segment<TQ1Segment>(TQ1Segment.NAME),
            orc = msg.segment<ORCSegment>(ORCSegment.NAME)!!,
        )
    }

    @Test
    fun `TQ1-7 and TQ1-8 make the window`() {
        assertEquals(window, fromStandard("ORC|NW|P1|F1", "TQ1|1||||||20260201|20260221"))
    }

    @Test
    fun `without TQ1 the window comes from ORC-7 components 4 and 5`() {
        assertEquals(window, fromStandard("ORC|NW|P1|F1||||^^^20260201^20260221"))
    }

    @Test
    fun `ORC-7 components 5 and 6 are accepted when a sender shifts them`() {
        assertEquals(window, fromStandard("ORC|NW|P1|F1||||^^^^20260201^20260221"))
    }

    @Test
    fun `ORC-7 with only a priority gives no window`() {
        assertNull(fromStandard("ORC|NW|P1|F1||||^^^^^S"))
    }

    // ── toLocalDate ──

    @Test
    fun `toLocalDate reads yyyyMMdd and rejects anything else`() {
        assertEquals(LocalDate.of(2026, 2, 14), DosageWindowParser.toLocalDate("20260214"))
        assertNull(DosageWindowParser.toLocalDate("2026021"))
        assertNull(DosageWindowParser.toLocalDate(null))
    }
}
