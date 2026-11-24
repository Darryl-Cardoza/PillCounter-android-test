package com.dispensesure.retail.feature.expiry.domain

import com.dispensesure.retail.core.analytics.AnalyticsService
import com.dispensesure.retail.core.events.DomainEvent
import com.dispensesure.retail.core.events.DomainEvent.ExpiryShownKind
import com.dispensesure.retail.core.events.DomainEventBus
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.DISPENSE
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.INVENTORY
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ExpiryGateTest {

    private val clock = Clock.fixed(Instant.parse("2026-02-10T12:00:00Z"), ZoneOffset.UTC)
    private val prefs = mockk<PreferenceHelper> { every { getDrugExpiryWarningDays() } returns 90 }
    private val bus = mockk<DomainEventBus>(relaxed = true)
    private val gate = ExpiryGate(prefs, bus, clock)
    private val card = ExpiryCard("Metformin 500mg", "02244827", "4829K", "123")

    @Before
    fun setUp() {
        AnalyticsService.isEnabled = true
    }

    @After
    fun tearDown() {
        AnalyticsService.isEnabled = true
    }

    private fun check(
        expiry: String?,
        start: String? = null,
        end: String? = null,
        flow: ExpiryFlow = DISPENSE,
    ) = gate.check(expiry, start, end, flow, card)

    @Test
    fun `expired stored date returns a blocking warning with card`() {
        val warning = check("02-09-2026")!!

        assertEquals(ExpiryReason.Expired, warning.reason)
        assertTrue(warning.isBlocking)
        assertEquals(card, warning.card)
        assertEquals(DISPENSE, warning.flow)
        assertEquals(LocalDate.of(2026, 2, 9), warning.bottleExpiry)
    }

    @Test
    fun `Rx window is attached only for BeforeDosageEnd`() {
        val before = check("02-14-2026", "20260201", "20260221")!!
        assertEquals(ExpiryReason.BeforeDosageEnd(7), before.reason)
        assertEquals(LocalDate.of(2026, 2, 1), before.dosageStart)
        assertEquals(LocalDate.of(2026, 2, 21), before.dosageEnd)

        val near = check("03-15-2026", "20260201", "20260221")!!
        assertEquals(ExpiryReason.NearExpiry(33), near.reason)
        assertNull(near.dosageStart)
        assertNull(near.dosageEnd)
    }

    @Test
    fun `unparseable expiry returns null`() {
        assertNull(check("2026-02-14"))
        assertNull(check(""))
        assertNull(check(null))
    }

    @Test
    fun `warning days come from preferences`() {
        every { prefs.getDrugExpiryWarningDays() } returns 0

        assertNull(check("03-15-2026"))
    }

    @Test
    fun `a warning posts ExpiryWarningShown once`() {
        check("02-09-2026")

        verify(exactly = 1) { bus.tryPost(DomainEvent.ExpiryWarningShown(ExpiryShownKind.EXPIRED)) }
        verify(exactly = 1) { bus.tryPost(any()) }
    }

    @Test
    fun `before Rx end posts BEFORE_DOSAGE_END`() {
        check("02-14-2026", "20260201", "20260221")

        verify(exactly = 1) { bus.tryPost(DomainEvent.ExpiryWarningShown(ExpiryShownKind.BEFORE_DOSAGE_END)) }
    }

    @Test
    fun `expires today posts NEAR_EXPIRY`() {
        check("02-10-2026", flow = INVENTORY)

        verify(exactly = 1) { bus.tryPost(DomainEvent.ExpiryWarningShown(ExpiryShownKind.NEAR_EXPIRY)) }
    }

    @Test
    fun `no warning posts nothing`() {
        assertNull(check("12-31-2027"))

        verify(exactly = 0) { bus.tryPost(any()) }
    }

    @Test
    fun `onRejected posts CountBlocked EXPIRED only when blocking`() {
        gate.onRejected(check("02-09-2026", flow = INVENTORY)!!)
        verify(exactly = 0) { bus.tryPost(DomainEvent.CountBlocked(DomainEvent.BlockReason.EXPIRED)) }

        gate.onRejected(check("02-09-2026")!!)
        verify(exactly = 1) { bus.tryPost(DomainEvent.CountBlocked(DomainEvent.BlockReason.EXPIRED)) }
    }

    @Test
    fun `analytics disabled posts nothing`() {
        AnalyticsService.isEnabled = false

        val warning = check("02-09-2026")!!
        gate.onRejected(warning)

        verify(exactly = 0) { bus.tryPost(any()) }
    }
}
