package com.dispensesure.retail.core.room.models

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.dispensesure.retail.core.room.di.CountStatusConverters
import com.dispensesure.retail.core.room.models.enums.CountStatus
import com.dispensesure.retail.core.room.models.enums.TxnPriority

/**
 * Entity representing a dispense transaction (header/master).
 *
 * Each transaction can belong to a user and a drug. Both FKs are nullable
 * because `onDelete = SET_NULL` is used on the foreign keys.
 *
 * @property txnId        Auto-generated primary key.
 * @property userLocalId  FK to [UserEntity.localId]. Null if the user is deleted.
 * @property drugId       FK to [DrugMasterEntity.drugId]. Null if the drug is deleted (type must match parent: Long?).
 * @property targetCount  Expected/target count for reconciliation.
 * @property status       Transaction status (requires a TypeConverter).
 * @property note              Only present on old records; no longer entered.
 * @property isSubstitute      Whether a substitute drug was used.
 * @property rxNo              Prescription number.
 * @property refillNo          Refill number or code.
 * @property sigDirections     SIG / dispensing instructions from the PMS order.
 * @property frequencyCode     Frequency code (e.g. "BID", "QD") — how many times per day.
 * @property refillsRemaining  Refills the patient still has (RXE-14/16 / ZDR refillsAllowed).
 * @property dosageStartDate   Rx dosage start, `yyyyMMdd` (ZDR, TQ1-7 or ORC-7.4). Null when absent.
 * @property dosageEndDate     Rx dosage end, `yyyyMMdd`. Set together with the start, or neither.
 * @property isDeleted         Soft-delete flag.
 * @property createdAt    Creation timestamp (epoch millis).
 * @property updatedAt    Last update timestamp (epoch millis).
 */
@Entity(
    tableName = "dispense_txn",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["localId"],
            childColumns = ["userLocalId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = DrugMasterEntity::class,
            parentColumns = ["drugId"],
            childColumns = ["drugId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = DrugMasterEntity::class,
            parentColumns = ["drugId"],
            childColumns = ["substitutedDrugId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["userLocalId"], name = "idx_dispense_txn_userLocalId"),
        Index(value = ["drugId"], name = "idx_dispense_txn_drugId"),
        Index(value = ["substitutedDrugId"], name = "idx_dispense_txn_substitutedDrugId"),
    ]
)

@TypeConverters(CountStatusConverters::class)
data class DispenseTxnEntity(
    @PrimaryKey(autoGenerate = true)
    val txnId: Long = 0L,

    val userLocalId: Long? = null,
    val drugId: Long? = null,

    val targetCount: Int? = null,
    val status: CountStatus,

    val note: String? = null,
    val isSubstitute: Boolean = false,
    val rxNo: String? = null,
    val refillNo: String? = null,
    val sigDirections: String? = null,
    val frequencyCode: String? = null,
    val refillsRemaining: Int? = null,
    val isDeleted: Boolean = false,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),

    /** Require for HL7 flow **/
    val isComingFromHL7: Boolean? = null,
    val isSynced: Boolean? = null,
    val isNdcVerified: Boolean? = null,

    val bucketId: String? = null,
    val substitutedDrugId: Long? = null,

    val workflowStep: String? = null,

    val priority: TxnPriority? = null,

    val isGlovesPresent: Boolean = false,

    /**
     * Whether a hazardous tray was confirmed during this transaction.
     * Null = tray color classification was never run (non-hazardous drug or setting off before
     * any tray was detected). True/false = set by tray classification logic.
     */
    val hazardousTrayDetected: Boolean? = null,

    /**
     * HL7 identifiers captured from the inbound order message, used as lookup keys
     * by the on-device image server (see ImageNanoServer's getby* endpoints).
     */
    val hl7MessageControlId: String? = null,
    val hl7SequenceNumber: String? = null,
    val transactionOrderId: String? = null,

    /**
     * JSON-encoded `List<DispenseBottle>` — one entry per physical bottle scanned
     * against this transaction, with its own lot/exp/serial and pill count.
     * See [com.dispensesure.retail.core.scanning.domain.model.DispenseBottleJson].
     */
    val bottlesJson: String? = null,

    /**
     * Operator name stamped when the count completes — the registered face user,
     * else the logged-in account. Read back at send time so a resend still reports
     * whoever actually ran this count.
     */
    val operatorFirstName: String? = null,
    val operatorLastName: String? = null,

    val dosageStartDate: String? = null,
    val dosageEndDate: String? = null,

    /** Pills actually dispensed on a short fill; null unless [shortFillReason] is set. */
    val dispensedCount: Int? = null,
    /** DispenseShortFillReason code (DSF_PARTIAL / DSF_IOU); null on a full fill. */
    val shortFillReason: String? = null,
    /** Back-count reasons and evidence photo path as JSON (ReasonCaseCodec); null when none. */
    val reasonCasesJson: String? = null,
)
