package com.dispensesure.retail.feature.expiry.domain

import org.rite.hl7.model.segment.ORCSegment
import org.rite.hl7.model.segment.TQ1Segment
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** The Rx dosage window as stored on the transaction: two `yyyyMMdd` dates, end on or after start. */
data class DosageWindow(val start: String, val end: String)

/** Reads the Rx dosage window from an order. Any missing or bad date drops the whole window. */
object DosageWindowParser {

    private const val DATE_LENGTH = 8

    /** Native ZDR fields, or any pair of raw HL7 dates. Timestamps keep their date part. */
    fun fromRaw(start: String?, end: String?): DosageWindow? {
        val startDate = start?.trim()?.take(DATE_LENGTH)?.takeIf { toLocalDate(it) != null } ?: return null
        val endDate = end?.trim()?.take(DATE_LENGTH)?.takeIf { toLocalDate(it) != null } ?: return null
        if (endDate < startDate) return null
        return DosageWindow(startDate, endDate)
    }

    /**
     * Standard HL7: TQ1-7/TQ1-8 first. If TQ1 has neither date, ORC-7 components 4/5,
     * then 5/6 for senders that put an extra empty component in front.
     */
    fun fromStandard(tq1: TQ1Segment?, orc: ORCSegment): DosageWindow? {
        if (tq1 != null && (tq1.startDateTime.isNotBlank() || tq1.endDateTime.isNotBlank())) {
            return fromRaw(tq1.startDateTime, tq1.endDateTime)
        }
        return fromRaw(orc.raw.componentValue(ORC_TIMING, 4), orc.raw.componentValue(ORC_TIMING, 5))
            ?: fromRaw(orc.raw.componentValue(ORC_TIMING, 5), orc.raw.componentValue(ORC_TIMING, 6))
    }

    /** `"20260214"` → 2026-02-14. Anything that isn't a real 8-digit date → null. */
    fun toLocalDate(yyyyMMdd: String?): LocalDate? {
        if (yyyyMMdd == null || yyyyMMdd.length != DATE_LENGTH) return null
        return try {
            LocalDate.parse(yyyyMMdd, DateTimeFormatter.BASIC_ISO_DATE)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private const val ORC_TIMING = 7
}
