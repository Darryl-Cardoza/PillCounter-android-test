package com.dispensesure.retail.feature.expiry.domain

import com.dispensesure.retail.core.analytics.AnalyticsService
import com.dispensesure.retail.core.events.DomainEvent
import com.dispensesure.retail.core.events.DomainEvent.ExpiryShownKind
import com.dispensesure.retail.core.events.DomainEventBus
import com.dispensesure.retail.core.utils.common.DateFormats
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one place scan screens ask "is this bottle OK to use?".
 * Reads today and the warning-days threshold, runs [ExpiryRules], and counts what it shows.
 */
@Singleton
class ExpiryGate @Inject constructor(
    private val preferenceHelper: PreferenceHelper,
    private val domainEventBus: DomainEventBus,
    private val clock: Clock,
) {

    // bottleExpiry is the stored MM-dd-yyyy string (DecodedScan.expiry / DispenseBottle.expirationDate).
    // Posts ExpiryWarningShown when it returns a warning (ExpiresToday and NearExpiry map to NEAR_EXPIRY).
    fun check(
        bottleExpiry: String?,
        dosageStartDate: String?,
        dosageEndDate: String?,
        flow: ExpiryFlow,
        card: ExpiryCard,
    ): ExpiryWarning? {
        val expiry = parseStoredExpiry(bottleExpiry) ?: return null
        val start = DosageWindowParser.toLocalDate(dosageStartDate)
        val end = DosageWindowParser.toLocalDate(dosageEndDate)
        val verdict = ExpiryRules.evaluate(
            expiry, start, end, preferenceHelper.getDrugExpiryWarningDays(), LocalDate.now(clock), flow,
        ) ?: return null

        // The Rx range is shown only when it is the reason for the warning.
        val showsWindow = verdict.reason is ExpiryReason.BeforeDosageEnd
        post(DomainEvent.ExpiryWarningShown(shownKind(verdict.reason)))
        return ExpiryWarning(
            reason = verdict.reason,
            isBlocking = verdict.isBlocking,
            flow = flow,
            bottleExpiry = expiry,
            dosageStart = start.takeIf { showsWindow },
            dosageEnd = end.takeIf { showsWindow },
            card = card,
        )
    }

    // Call on Cancel / Scan Another. Posts CountBlocked(EXPIRED) only for a blocking warning.
    fun onRejected(warning: ExpiryWarning) {
        if (warning.isBlocking) post(DomainEvent.CountBlocked(DomainEvent.BlockReason.EXPIRED))
    }

    private fun post(event: DomainEvent) {
        if (AnalyticsService.isEnabled) domainEventBus.tryPost(event)
    }

    private fun shownKind(reason: ExpiryReason): ExpiryShownKind = when (reason) {
        ExpiryReason.Expired -> ExpiryShownKind.EXPIRED
        is ExpiryReason.BeforeDosageEnd -> ExpiryShownKind.BEFORE_DOSAGE_END
        ExpiryReason.ExpiresToday, is ExpiryReason.NearExpiry -> ExpiryShownKind.NEAR_EXPIRY
    }

    private fun parseStoredExpiry(value: String?): LocalDate? {
        if (value.isNullOrBlank()) return null
        return try {
            LocalDate.parse(value, STORED_FORMAT)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private companion object {
        val STORED_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern(DateFormats.EXPIRY_STORED, Locale.ROOT)
    }
}
