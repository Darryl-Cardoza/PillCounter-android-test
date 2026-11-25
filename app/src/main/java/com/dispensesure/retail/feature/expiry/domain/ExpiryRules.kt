package com.dispensesure.retail.feature.expiry.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The bottle expiry rules, first match wins: expired → expires today → before Rx end → near expiry.
 * Pure: dates in, verdict out. Inventory checks only the first two and never blocks.
 */
object ExpiryRules {

    fun evaluate(
        bottleExpiry: LocalDate?,
        dosageStart: LocalDate?,
        dosageEnd: LocalDate?,
        warningDays: Int,
        today: LocalDate,
        flow: ExpiryFlow,
    ): ExpiryVerdict? {
        val expiry = bottleExpiry ?: return null
        if (expiry < today) return ExpiryVerdict(ExpiryReason.Expired, isBlocking = flow == ExpiryFlow.DISPENSE)
        if (expiry == today) return ExpiryVerdict(ExpiryReason.ExpiresToday, isBlocking = false)
        if (flow == ExpiryFlow.INVENTORY) return null

        // Rule 2 needs both Rx dates, in order. Only the end date drives it.
        val usableEnd = dosageEnd?.takeIf { dosageStart != null && it >= dosageStart }
        if (usableEnd != null && expiry < usableEnd) {
            return ExpiryVerdict(ExpiryReason.BeforeDosageEnd(daysBetween(expiry, usableEnd)), isBlocking = false)
        }

        val daysRemaining = daysBetween(today, expiry)
        if (warningDays > 0 && daysRemaining <= warningDays) {
            return ExpiryVerdict(ExpiryReason.NearExpiry(daysRemaining), isBlocking = false)
        }
        return null
    }

    private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()
}
