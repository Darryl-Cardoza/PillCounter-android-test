package com.dispensesure.retail.core.room.models.dtos

data class StockBottleInfoDto(
    val bottleId: Long,
    val drugId: Long?,
    val drugName: String?,
    val ndc: String?,
    val lotNo: String?,
    val expiry: String?,
    val bottleQty: Int?,
    val looseQty: Int?,
    val packageQty: Int?,
    val imagePaths: List<String>? = null,
    val serialNo: String? = null,
    val reasonCasesJson: String? = null
)
