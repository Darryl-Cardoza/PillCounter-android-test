package com.dispensesure.retail.feature.expiry.domain

import java.time.LocalDate

/** Which scan is asking. Dispense can block; inventory only advises. */
enum class ExpiryFlow { DISPENSE, INVENTORY }

/** Why a bottle was flagged. Rules run in this order; the first match wins. */
sealed interface ExpiryReason {
    data object Expired : ExpiryReason
    data object ExpiresToday : ExpiryReason
    data class BeforeDosageEnd(val daysEarly: Int) : ExpiryReason
    data class NearExpiry(val daysRemaining: Int) : ExpiryReason
}

/** What the rules decided, before any card details are added. */
data class ExpiryVerdict(val reason: ExpiryReason, val isBlocking: Boolean)

/** Drug and bottle details for the dialog card. Every field is optional. */
data class ExpiryCard(
    val drugName: String?,
    val drugCode: String?,
    val lotNumber: String?,
    val rxNo: String?,
)

/**
 * A warning ready to show. [dosageStart] and [dosageEnd] are set only for
 * [ExpiryReason.BeforeDosageEnd], the one case where the Rx range is shown.
 */
data class ExpiryWarning(
    val reason: ExpiryReason,
    val isBlocking: Boolean,
    val flow: ExpiryFlow,
    val bottleExpiry: LocalDate,
    val dosageStart: LocalDate?,
    val dosageEnd: LocalDate?,
    val card: ExpiryCard,
)
