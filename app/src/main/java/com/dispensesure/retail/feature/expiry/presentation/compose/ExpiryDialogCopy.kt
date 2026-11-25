package com.dispensesure.retail.feature.expiry.presentation.compose

import androidx.annotation.StringRes
import com.dispensesure.retail.R
import com.dispensesure.retail.feature.expiry.domain.ExpiryCard
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason
import com.dispensesure.retail.feature.expiry.domain.ExpiryWarning

/** The strings one expiry popup shows. [proceedLabel] is null for a hard block. */
data class ExpiryDialogCopy(
    @StringRes val title: Int,
    @StringRes val body: Int,
    val chip: ExpiryChip?,
    @StringRes val dismissLabel: Int,
    @StringRes val proceedLabel: Int?,
)

/** The red badge on the card, when the warning has a day count to show. */
sealed interface ExpiryChip {
    data class DaysEarly(val days: Int) : ExpiryChip
    data class DaysRemaining(val days: Int) : ExpiryChip
}

fun ExpiryWarning.dialogCopy(): ExpiryDialogCopy {
    val inventory = flow == ExpiryFlow.INVENTORY
    val (title, body) = when (reason) {
        ExpiryReason.Expired -> if (inventory) {
            R.string.expiry_warning_inventory_expired_title to R.string.expiry_warning_inventory_expired_body
        } else {
            R.string.expiry_warning_expired_title to R.string.expiry_warning_expired_body
        }
        ExpiryReason.ExpiresToday -> R.string.expiry_warning_today_title to R.string.expiry_warning_today_body
        is ExpiryReason.BeforeDosageEnd ->
            R.string.expiry_warning_before_dosage_title to R.string.expiry_warning_before_dosage_body
        is ExpiryReason.NearExpiry -> R.string.expiry_warning_near_title to R.string.expiry_warning_near_body
    }
    // A hard block has one way out: scan another bottle.
    val proceed = when {
        isBlocking -> null
        inventory -> R.string.expiry_warning_proceed
        else -> R.string.expiry_warning_proceed_anyway
    }
    return ExpiryDialogCopy(
        title = title,
        body = body,
        chip = chipFor(reason),
        dismissLabel = if (isBlocking) R.string.expiry_warning_scan_another else R.string.cancel,
        proceedLabel = proceed,
    )
}

private fun chipFor(reason: ExpiryReason): ExpiryChip? = when (reason) {
    is ExpiryReason.BeforeDosageEnd -> ExpiryChip.DaysEarly(reason.daysEarly)
    is ExpiryReason.NearExpiry -> ExpiryChip.DaysRemaining(reason.daysRemaining)
    ExpiryReason.Expired, ExpiryReason.ExpiresToday -> null
}

// "DIN 02244827 · Lot 4829K · Rx 123" — missing parts dropped, joined with " · ".
fun expiryCodeLine(card: ExpiryCard, codeLabel: String, lotLabel: String, rxLabel: String): String =
    listOf(codeLabel to card.drugCode, lotLabel to card.lotNumber, rxLabel to card.rxNo)
        .filter { (_, value) -> !value.isNullOrBlank() }
        .joinToString(" · ") { (label, value) -> "$label $value" }
