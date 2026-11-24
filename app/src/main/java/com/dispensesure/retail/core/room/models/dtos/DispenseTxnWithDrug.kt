package com.dispensesure.retail.core.room.models.dtos

import com.dispensesure.retail.core.room.models.enums.TxnPriority

data class DispenseTxnWithDrug(
    val txnId: Long,
    val drugName: String?,
    val ndc: String?,
    val drugType: String?,
    val bucketId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val targetCount: Int?,
    val bottlesJson: String?,
    val totalPillCount: Int,
    val isComingFromHL7 : Boolean,
    val isNdcVerified: Boolean,
    val priority: TxnPriority?,
    val isHazardous: Boolean = false,
    val strength: String? = null,
    val dosageForm: String? = null,
    /** Absolute local path to the downloaded drug image (.webp). Null if not yet downloaded. */
    val drugImagePath: String? = null,
    /** Prescription (Rx) number; null for dispenses started without one. */
    val rxNo: String? = null,
    /** Refill (fill) number of the Rx; null when the order has none. */
    val refillNo: String? = null,
    /** SIG / dispensing instructions from the PMS order. */
    val sigDirections: String? = null,
    /** Frequency code (e.g. "BID", "QD") — how many times per day. */
    val frequencyCode: String? = null,
    /** Refills the patient still has. */
    val refillsRemaining: Int? = null,
)
