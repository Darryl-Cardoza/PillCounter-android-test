package com.dispensesure.retail.feature.stockCount.batch.domain.model

import com.dispensesure.retail.core.models.ReasonCaseEntry

data class BatchLotEntry(
    val lotNo: String?,
    val expiry: String?,
    val count: Int
)

data class BatchDrugGroup(
    val drugId: Long?,
    val drugName: String,
    val ndc: String,
    val sealedTotal: Int,
    val openedTotal: Int,
    val totalCount: Int,
    val sealedBottleQty: Int,
    val sealedLots: List<BatchLotEntry>,
    val openedLots: List<BatchLotEntry>,
    // Open-bottle conditions found on this drug's lines, summed per code.
    val conditions: List<ReasonCaseEntry> = emptyList()
)
