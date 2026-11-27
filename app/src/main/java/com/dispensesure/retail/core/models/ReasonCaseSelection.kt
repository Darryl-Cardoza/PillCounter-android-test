package com.dispensesure.retail.core.models

import kotlinx.serialization.Serializable

/** A ticked reason and how many pills it covers. */
@Serializable
data class ReasonCaseEntry(val code: String, val quantity: Int)

/** What the pharmacist has ticked in the reason popup, measured against the [gap]. */
data class ReasonCaseSelection(
    val options: List<ReasonOption>,
    val gap: Int,
    val entries: List<ReasonCaseEntry> = emptyList(),
) {
    fun isSelected(code: String): Boolean = entries.any { it.code == code }

    fun quantity(code: String): Int = entries.firstOrNull { it.code == code }?.quantity ?: 0

    val total: Int get() = entries.sumOf { it.quantity }

    val canProceed: Boolean get() = entries.isNotEmpty() && total == gap

    val needsEvidence: Boolean
        get() = entries.any { e -> options.firstOrNull { it.code == e.code }?.requiresEvidence == true }

    /** Most pills this row can take: the gap minus what the other rows hold. */
    fun maxQuantity(code: String): Int =
        maxOf(1, gap - entries.filter { it.code != code }.sumOf { it.quantity })

    fun toggle(code: String): ReasonCaseSelection =
        if (isSelected(code)) copy(entries = entries.filter { it.code != code })
        else copy(entries = entries + ReasonCaseEntry(code, 1))

    fun setQuantity(code: String, quantity: Int): ReasonCaseSelection {
        if (!isSelected(code)) return this
        val clamped = quantity.coerceIn(1, maxQuantity(code))
        return copy(entries = entries.map { if (it.code == code) it.copy(quantity = clamped) else it })
    }
}
