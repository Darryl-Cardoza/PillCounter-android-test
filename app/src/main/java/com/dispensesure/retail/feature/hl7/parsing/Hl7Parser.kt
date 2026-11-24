package com.dispensesure.retail.feature.hl7.parsing

import com.dispensesure.retail.core.room.models.enums.TxnPriority
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.feature.expiry.domain.DosageWindowParser
import com.dispensesure.retail.feature.hl7.parsing.model.OrderGroup
import org.rite.hl7.model.HL7Message
import org.rite.hl7.model.segment.MSHSegment
import org.rite.hl7.model.segment.ORCSegment
import org.rite.hl7.model.segment.PIDSegment
import org.rite.hl7.model.segment.RXESegment
import org.rite.hl7.model.segment.TQ1Segment
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Hl7Parser @Inject constructor() {

    private val logger = AppLogger("Hl7Parser")

    fun map(message: HL7Message): Result<List<OrderGroup>> {
        val msh: MSHSegment? = message.header
        val msgControlId = msh?.messageControlId.orEmpty()
        val allSegments = message.typedSegments
        if (allSegments.none { it.segmentName == ORCSegment.NAME }) {
            return Result.failure(IllegalArgumentException("No ORC segment in message $msgControlId"))
        }

        // Pair each ORC with the RXE (and optional TQ1) immediately following it in wire order.
        val orders = buildList {
            var pendingOrc: ORCSegment? = null
            var pendingRxe: RXESegment? = null
            var pendingTq1: TQ1Segment? = null

            fun flush() {
                val orc = pendingOrc ?: return
                val control = orc.orderControl.trim().uppercase()
                if (pendingRxe != null) {
                    add(mapOrderGroup(msh, orc, pendingRxe, pendingTq1))
                } else if (control !in setOf("NW", "RF")) {
                    add(mapOrderGroup(msh, orc, null, null))
                } else {
                    logger.w("ORC control=$control has no paired RXE in msgId=$msgControlId — skipping")
                }
                pendingOrc = null
                pendingRxe = null
                pendingTq1 = null
            }

            for (seg in allSegments) {
                when (seg.segmentName) {
                    ORCSegment.NAME -> {
                        flush()
                        @Suppress("UNCHECKED_CAST")
                        pendingOrc = seg as ORCSegment
                    }
                    RXESegment.NAME -> {
                        if (pendingOrc != null) {
                            @Suppress("UNCHECKED_CAST")
                            pendingRxe = seg as RXESegment
                        }
                    }
                    TQ1Segment.NAME -> {
                        if (pendingRxe != null) {
                            @Suppress("UNCHECKED_CAST")
                            pendingTq1 = seg as TQ1Segment
                        }
                    }
                }
            }
            flush()
        }

        if (orders.isEmpty()) return Result.failure(IllegalArgumentException("No processable ORC/RXE pairs in message $msgControlId"))

        // PHI and patient context — only stamp when message has exactly one order group, so we never
        // associate the wrong patient with a drug in a multi-order batch (§6.1 decision).
        val enriched = if (orders.size == 1) {
            val pid = message.typedSegments.firstOrNull { it.segmentName == PIDSegment.NAME } as? PIDSegment
            val familyName = pid?.familyName?.trim()?.takeIf { it.isNotEmpty() }
            val givenName = pid?.givenName?.trim()?.takeIf { it.isNotEmpty() }
            val dob = pid?.dateOfBirth?.trim()?.takeIf { it.isNotEmpty() }
            // PID-13 home phone number
            val phone = pid?.homePhoneNumber?.trim()?.takeIf { it.isNotEmpty() }
            if (familyName != null || givenName != null || dob != null || phone != null) {
                listOf(orders.first().copy(
                    patientFamilyName = familyName,
                    patientGivenName = givenName,
                    patientDob = dob,
                    patientPhone = phone,
                ))
            } else orders
        } else orders

        return Result.success(enriched)
    }

    private fun mapOrderGroup(
        msh: MSHSegment?,
        orc: ORCSegment,
        rxe: RXESegment?,
        tq1: TQ1Segment?,
        resolvedPriorityCode: String? = null,
    ): OrderGroup {
        val placerOrderNumber = orc.placerOrderNumber.trim()
        val fillerOrderNumber = orc.fillerOrderNumber.trim()

        val priorityCode = resolvedPriorityCode?.trim()
            ?: orc.quantityTiming.priority?.trim()

        val priority = mapPriority(priorityCode)

        val numberOfRefills = rxe?.numberOfRefills?.trim()?.toIntOrNull()
        // RXE-16 = number of refills remaining (HL7 2.3.1 / 2.5 spec).
        // RXE-14 is pharmacist dispensing instructions (free-text) — never a refill count.
        val pendingRefills = rxe?.raw?.fieldValue(16)?.trim()?.toIntOrNull()

        val refillNumber = when {
            numberOfRefills != null && pendingRefills != null -> numberOfRefills - pendingRefills
            else -> 0
        }

        // SIG: RXE-7 provider administration instructions
        val sigDirections = rxe?.providerAdministrationInstructions?.trim()?.takeIf { it.isNotBlank() }
        // Frequency: TQ1-3 preferred; fall back to RXE-1 component 2 (qty/timing field)
        val frequencyCode = tq1?.repeatPattern?.trim()?.takeIf { it.isNotBlank() }
            ?: rxe?.raw?.componentValue(1, 2)?.trim()?.takeIf { it.isNotBlank() }

        // PHI: prescriber from ORC-12
        val prescriberFamilyName = orc.orderingProviderFamilyName?.trim()?.takeIf { it.isNotBlank() }
        val prescriberGivenName = orc.orderingProviderGivenName?.trim()?.takeIf { it.isNotBlank() }
        val prescriberId = orc.orderingProviderId?.trim()?.takeIf { it.isNotBlank() }
        val prescriberDea = rxe?.orderingProviderDeaNumber?.trim()?.takeIf { it.isNotBlank() }
        val facilityName = orc.orderingFacility?.trim()?.takeIf { it.isNotBlank() }
        val dosageWindow = DosageWindowParser.fromStandard(tq1, orc)

        return OrderGroup(
            messageControlId = msh?.messageControlId.orEmpty(),
            sendingApplication = msh?.sendingApplication.orEmpty(),
            sendingFacility = msh?.sendingFacility.orEmpty(),
            receivingApplication = msh?.receivingApplication.orEmpty(),
            receivingFacility = msh?.receivingFacility.orEmpty(),
            messageDateTime = msh?.dateTimeOfMessage.orEmpty(),
            orderControl = orc.orderControl.trim(),
            placerOrderNumber = placerOrderNumber,
            fillerOrderNumber = fillerOrderNumber,
            orderStatus = orc.orderStatus.trim().takeIf { it.isNotBlank() },
            priority = priority,
            giveCode = rxe?.giveCode?.trim()?.takeIf { it.isNotBlank() },
            giveName = rxe?.giveName?.trim()?.takeIf { it.isNotBlank() },
            dispenseAmount = rxe?.dispenseAmount?.trim()?.toDoubleOrNull()?.toInt()
                ?: rxe?.giveAmountMinimum?.trim()?.toDoubleOrNull()?.toInt(),
            giveUnits = rxe?.giveUnitsCode?.trim()?.takeIf { it.isNotBlank() }
                ?: rxe?.giveUnitsText?.trim()?.takeIf { it.isNotBlank() },
            substitutionStatus = rxe?.raw?.fieldValue(9)?.trim()?.takeIf { it.isNotBlank() },
            numberOfRefills = numberOfRefills,
            prescriptionNumber = rxe?.prescriptionNumber?.trim()?.takeIf { it.isNotBlank() }
                ?: fillerOrderNumber.takeIf { it.isNotBlank() },
            pendingRefills = pendingRefills,
            refillNumber = refillNumber,
            sigDirections = sigDirections,
            frequencyCode = frequencyCode,
            refillsRemaining = pendingRefills,
            dosageStartDate = dosageWindow?.start,
            dosageEndDate = dosageWindow?.end,
            prescriberFamilyName = prescriberFamilyName,
            prescriberGivenName = prescriberGivenName,
            prescriberId = prescriberId,
            prescriberDea = prescriberDea,
            facilityName = facilityName,
        )
    }

    companion object {
        private val priorityLogger = AppLogger("Hl7Parser")

        /** ORC-7.6 / ZDR-18 priority: S/A=High, T=Low, R/blank/unknown=Medium. Shared by the standard and native flows. */
        fun mapPriority(code: String?): TxnPriority {
            return when (code?.trim()?.uppercase()) {
                "S", "A" -> TxnPriority.High
                "R"       -> TxnPriority.Medium
                "T"       -> TxnPriority.Low
                null, ""  -> TxnPriority.Medium
                else      -> {
                    priorityLogger.w("Unknown ORC-7.6 priority code '$code' — treating as Medium")
                    TxnPriority.Medium
                }
            }
        }
    }
}
