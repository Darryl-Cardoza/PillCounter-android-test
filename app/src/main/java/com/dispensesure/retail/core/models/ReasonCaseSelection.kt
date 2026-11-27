package com.dispensesure.retail.core.models

import kotlinx.serialization.Serializable

/** A ticked reason and how many pills it covers. */
@Serializable
data class ReasonCaseEntry(val code: String, val quantity: Int)

/** Largest quantity a row can take when there is no gap to match (open mode). */
const val MAX_OPEN_QUANTITY = 9_999

/**
 * What the pharmacist has ticked in the reason popup, measured against the [gap].
 * A null [gap] is open mode: any ticked reason can proceed, or the All OK row when [hasAllOk].
 */
data class ReasonCaseSelection(
    val options: List<ReasonOption>,
    val gap: Int?,
    val entries: List<ReasonCaseEntry> = emptyList(),
    val hasAllOk: Boolean = false,
    val allOkSelected: Boolean = false,
) {
    fun isSelected(code: String): Boolean = entries.any { it.code == code }

    fun quantity(code: String): Int = entries.firstOrNull { it.code == code }?.quantity ?: 0

    val total: Int get() = entries.sumOf { it.quantity }

    val canProceed: Boolean
        get() = allOkSelected || (entries.isNotEmpty() && (gap == null || total == gap))

    val needsEvidence: Boolean
        get() = entries.any { e -> options.firstOrNull { it.code == e.code }?.requiresEvidence == true }

    /** Most pills this row can take: the gap minus what the other rows hold. */
    fun maxQuantity(code: String): Int =
        if (gap == null) MAX_OPEN_QUANTITY
        else maxOf(1, gap - entries.filter { it.code != code }.sumOf { it.quantity })

    fun toggle(code: String): ReasonCaseSelection =
        if (isSelected(code)) copy(entries = entries.filter { it.code != code })
        else copy(entries = entries + ReasonCaseEntry(code, 1), allOkSelected = false)

    /** Ticking All OK drops every reason; unticking leaves nothing selected. */
    fun toggleAllOk(): ReasonCaseSelection =
        if (allOkSelected) copy(allOkSelected = false)
        else copy(entries = emptyList(), allOkSelected = true)

    fun setQuantity(code: String, quantity: Int): ReasonCaseSelection {
        if (!isSelected(code)) return this
        val clamped = quantity.coerceIn(1, maxQuantity(code))
        return copy(entries = entries.map { if (it.code == code) it.copy(quantity = clamped) else it })
    }
}
