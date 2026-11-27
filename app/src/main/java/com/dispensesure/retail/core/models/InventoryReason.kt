package com.dispensesure.retail.core.models

import androidx.annotation.StringRes
import com.dispensesure.retail.R

/** What can be wrong with loose pills in stock count. [code] is stored and sent over HL7. */
enum class InventoryOpenPillReason(val code: String, val requiresEvidence: Boolean) {
    MISSING("INV_MISSING", false),
    BROKEN("INV_BROKEN", true),
    CONTAMINATED("INV_CONTAMINATED", true),
}

/** The string shown for this reason. */
@StringRes
fun InventoryOpenPillReason.labelRes(): Int = when (this) {
    InventoryOpenPillReason.MISSING -> R.string.reason_inv_missing
    InventoryOpenPillReason.BROKEN -> R.string.reason_inv_broken
    InventoryOpenPillReason.CONTAMINATED -> R.string.reason_inv_contaminated
}

fun inventoryOptions(): List<ReasonOption> =
    InventoryOpenPillReason.entries.map { ReasonOption(it.code, it.labelRes(), it.requiresEvidence) }
