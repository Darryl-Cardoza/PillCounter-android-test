package com.dispensesure.retail.core.room.models.dtos

data class BatchSummaryDto(
    val batchId: Long,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val uniqueNdcCount: Int,
    val status: String,
    val bucketId: String?,
    val requestIdFromPMS: String?
)
