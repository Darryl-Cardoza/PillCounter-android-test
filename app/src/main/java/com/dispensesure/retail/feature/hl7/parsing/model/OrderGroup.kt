package com.dispensesure.retail.feature.hl7.parsing.model

import com.dispensesure.retail.core.room.models.enums.TxnPriority

data class OrderGroup(
    // MSH
    val messageControlId: String,
    val sendingApplication: String,
    val sendingFacility: String,
    val receivingApplication: String,
    val receivingFacility: String,
    val messageDateTime: String,
    // ORC
    val orderControl: String,           // ORC-1: NW/RF/CA/HD/RL/DC/XO/RP
    val placerOrderNumber: String,      // ORC-2.1 = transaction order number
    val fillerOrderNumber: String,      // ORC-3.1 = Rx number
    val orderStatus: String?,           // ORC-5
    val priority: TxnPriority,          // mapped from ORC-7.6 (S/A→High, R→Medium, T→Low)
    // RXE (null for CA/HD/RL/DC)
    val giveCode: String?,              // RXE-2 NDC
    val giveName: String?,              // RXE-2 text
    val dispenseAmount: Int?,            // RXE-10 dispense amount
    val giveUnits: String?,             // RXE-5
    val substitutionStatus: String?,    // RXE-9: N/G/T
    val numberOfRefills: Int?,          // RXE-12 — total authorized
    val prescriptionNumber: String?,    // RXE-15
    val pendingRefills: Int?,           // RXE-16 — remaining (raw field access)
    // Computed
    val refillNumber: Int,              // RXE-12 − RXE-16 (0 for NW, ≥1 for RF)
    // Non-PHI prescription context fields (always stored)
    val sigDirections: String? = null,     // RXE-7 provider admin instructions
    val frequencyCode: String? = null,     // TQ1-3 repeat pattern (preferred) / RXE-1 component 2
    val refillsRemaining: Int? = null,     // RXE-14 or RXE-16 pending refills
    val dosageStartDate: String? = null,   // TQ1-7, else ORC-7.4 (yyyyMMdd); both or neither
    val dosageEndDate: String? = null,     // TQ1-8, else ORC-7.5 (yyyyMMdd)
    // PHI fields — stored only when isPhiEnabled = true
    val patientFamilyName: String? = null, // PID-5.1
    val patientGivenName: String? = null,  // PID-5.2
    val patientDob: String? = null,        // PID-7
    val patientPhone: String? = null,      // PID-13
    val prescriberFamilyName: String? = null, // ORC-12 ordering provider family name
    val prescriberGivenName: String? = null,  // ORC-12 ordering provider given name
    val prescriberId: String? = null,         // ORC-12.1 provider ID
    val prescriberDea: String? = null,        // RXE DEA number
    val facilityName: String? = null,         // ORC-21 ordering facility name
)
