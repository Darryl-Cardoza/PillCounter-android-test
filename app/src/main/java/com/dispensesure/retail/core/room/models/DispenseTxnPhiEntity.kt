package com.dispensesure.retail.core.room.models

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * PHI (Protected Health Information) for a dispense transaction.
 *
 * Written only when `isPhiEnabled` is true at parse time. Toggling the flag off later keeps
 * existing rows but hides them in the UI — it is a write gate + display gate, not a purge trigger.
 *
 * `onDelete = CASCADE` ensures this row is deleted automatically when the parent txn is deleted.
 */
@Entity(
    tableName = "dispense_txn_phi",
    foreignKeys = [
        ForeignKey(
            entity = DispenseTxnEntity::class,
            parentColumns = ["txnId"],
            childColumns = ["txnId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["txnId"], unique = true)]
)
data class DispenseTxnPhiEntity(
    @PrimaryKey
    val txnId: Long,

    // Patient
    val patientFName: String? = null,
    val patientLName: String? = null,
    val patientDob: String? = null,         // yyyyMMdd
    val patientPhone: String? = null,       // native ZDR only; null on standard path

    // Prescriber
    val prescriberFName: String? = null,
    val prescriberLName: String? = null,
    val prescriberId: String? = null,       // NPI / provider ID
    val prescriberDea: String? = null,      // US: DEA number
    val facilityName: String? = null,
)
