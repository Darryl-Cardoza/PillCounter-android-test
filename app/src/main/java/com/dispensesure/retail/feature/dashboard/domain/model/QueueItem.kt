package com.dispensesure.retail.feature.dashboard.domain.model

import com.dispensesure.retail.core.room.models.dtos.BatchSummaryDto
import com.dispensesure.retail.core.room.models.dtos.DispenseTxnWithDrug

/**
 * A single row in the dashboard's "Today's Queue" list.
 *
 * The queue is a merge of two underlying sources:
 *  - Dispense partial transactions   → [Dispense]
 *  - Inventory in-progress batches → [Inventory]
 *
 * The variants intentionally keep the original DTOs as fields so the UI layer
 * has full access to drug metadata / batch metadata without re-querying.
 *
 * Sorting is performed in the ViewModel via [updatedAt].
 */
sealed class QueueItem {
    abstract val updatedAt: Long
    abstract val id: Long
    abstract val bucketId: String?

    /** Whether this row should be tagged "340B" in the UI. */
    val is340B: Boolean get() = !bucketId.isNullOrBlank()

    data class Dispense(
        val txn: DispenseTxnWithDrug,
        val isHazardous: Boolean,
        val isHighPriority: Boolean,
        val isControlled: Boolean,
        val patientFName: String? = null,
        val patientLName: String? = null,
    ) : QueueItem() {
        override val updatedAt: Long get() = txn.updatedAt
        override val id: Long get() = txn.txnId
        override val bucketId: String? get() = txn.bucketId
    }

    data class Inventory(
        val batch: BatchSummaryDto,
    ) : QueueItem() {
        override val updatedAt: Long get() = batch.updatedAt
        override val id: Long get() = batch.batchId
        override val bucketId: String? get() = batch.bucketId

        /**
         * True when this batch was created from a PMS inventory request
         * (INR^U04) — those carry a [BatchSummaryDto.requestIdFromPMS]. Manually
         * started batches have it null. Used to bucket the row under the
         * "Cycle Count" KPI (PMS-requested counts) vs "Pending Batch" (manual).
         */
        val isCycleCount: Boolean get() = !batch.requestIdFromPMS.isNullOrBlank()
    }
}
