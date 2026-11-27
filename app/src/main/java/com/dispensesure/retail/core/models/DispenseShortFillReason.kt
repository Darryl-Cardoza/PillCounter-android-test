package com.dispensesure.retail.core.models

import androidx.annotation.StringRes
import com.dispensesure.retail.R
import org.rite.hl7.builder.ZdsShortFillReason

/** Why a dispense came up short of the ordered quantity. [code] is stored and sent over HL7. */
enum class DispenseShortFillReason(val code: String) {
    PARTIAL_FILL(ZdsShortFillReason.DSF_PARTIAL),
    IOU(ZdsShortFillReason.DSF_IOU),
}

/** The reason a stored [code] stands for, or null for an unknown or empty code. */
fun shortFillReasonOf(code: String?): DispenseShortFillReason? =
    DispenseShortFillReason.entries.firstOrNull { it.code == code }

/** The string shown for this reason. */
@StringRes
fun DispenseShortFillReason.labelRes(): Int = when (this) {
    DispenseShortFillReason.PARTIAL_FILL -> R.string.short_fill_partial
    DispenseShortFillReason.IOU -> R.string.short_fill_iou
}

/**
 * The quantity later steps measure against: the dispensed count once a short-fill reason
 * is saved, otherwise the ordered target.
 */
fun effectiveTargetCount(targetCount: Int?, dispensedCount: Int?, shortFillReason: String?): Int? =
    if (shortFillReason.isNullOrBlank()) targetCount else dispensedCount
