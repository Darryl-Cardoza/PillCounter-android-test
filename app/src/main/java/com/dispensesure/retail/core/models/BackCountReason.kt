package com.dispensesure.retail.core.models

import androidx.annotation.StringRes
import com.dispensesure.retail.R

/** Why the back count came up short. [code] is stored and sent over HL7. */
enum class BackCountShortfallReason(val code: String, val requiresEvidence: Boolean) {
    MISSING("BCS_MISSING", false),
    CONTAMINATED("BCS_CONTAMINATED", true),
    BROKEN("BCS_BROKEN", true),
}

/** Why the back count came up over. [code] is stored and sent over HL7. */
enum class BackCountSurplusReason(val code: String, val requiresEvidence: Boolean) {
    MISCOUNT("BCP_MISCOUNT", false),
    OVERFILL("BCP_OVERFILL", true),
    RETURNED("BCP_RETURNED", false),
    OTHER("BCP_OTHER", false),
}

/** The string shown for this reason. */
@StringRes
fun BackCountShortfallReason.labelRes(): Int = when (this) {
    BackCountShortfallReason.MISSING -> R.string.reason_bc_missing
    BackCountShortfallReason.CONTAMINATED -> R.string.reason_bc_contaminated
    BackCountShortfallReason.BROKEN -> R.string.reason_bc_broken
}

/** The string shown for this reason. */
@StringRes
fun BackCountSurplusReason.labelRes(): Int = when (this) {
    BackCountSurplusReason.MISCOUNT -> R.string.reason_surplus_miscount
    BackCountSurplusReason.OVERFILL -> R.string.reason_surplus_overfill
    BackCountSurplusReason.RETURNED -> R.string.reason_surplus_returned
    BackCountSurplusReason.OTHER -> R.string.reason_surplus_other
}

/** One row in the reason popup. */
data class ReasonOption(val code: String, @StringRes val labelRes: Int, val requiresEvidence: Boolean)

fun shortfallOptions(): List<ReasonOption> =
    BackCountShortfallReason.entries.map { ReasonOption(it.code, it.labelRes(), it.requiresEvidence) }

fun surplusOptions(): List<ReasonOption> =
    BackCountSurplusReason.entries.map { ReasonOption(it.code, it.labelRes(), it.requiresEvidence) }

/** How the back count differs from the expected count. */
sealed interface BackCountDiscrepancy {
    val magnitude: Int
    val auditLabel: String

    data object None : BackCountDiscrepancy {
        override val magnitude = 0
        override val auditLabel = "NONE"
    }

    data class Shortfall(val pills: Int) : BackCountDiscrepancy {
        override val magnitude get() = pills
        override val auditLabel get() = "SHORTFALL"
    }

    data class Surplus(val pills: Int) : BackCountDiscrepancy {
        override val magnitude get() = pills
        override val auditLabel get() = "SURPLUS"
    }
}

fun backCountDiscrepancy(expected: Int, counted: Int): BackCountDiscrepancy = when {
    counted < expected -> BackCountDiscrepancy.Shortfall(expected - counted)
    counted > expected -> BackCountDiscrepancy.Surplus(counted - expected)
    else -> BackCountDiscrepancy.None
}
