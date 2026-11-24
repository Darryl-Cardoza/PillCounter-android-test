package com.dispensesure.retail.feature.expiry.domain

import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.DISPENSE
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.INVENTORY
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason.BeforeDosageEnd
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason.Expired
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason.ExpiresToday
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason.NearExpiry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ExpiryRulesTest {

    private val today = LocalDate.of(2026, 2, 10)
    private val start = LocalDate.of(2026, 2, 1)
    private val end = LocalDate.of(2026, 2, 21)

    private fun eval(
        expiry: LocalDate?,
        start: LocalDate? = this.start,
        end: LocalDate? = this.end,
        days: Int = 90,
        flow: ExpiryFlow = DISPENSE,
    ) = ExpiryRules.evaluate(expiry, start, end, days, today, flow)

    private fun date(month: Int, day: Int) = LocalDate.of(2026, month, day)

    @Test
    fun `expired yesterday blocks in dispense`() {
        assertEquals(ExpiryVerdict(Expired, isBlocking = true), eval(date(2, 9)))
    }

    @Test
    fun `expired is advisory in inventory`() {
        assertEquals(ExpiryVerdict(Expired, isBlocking = false), eval(date(2, 9), flow = INVENTORY))
    }

    @Test
    fun `expires today is a soft warning in dispense`() {
        assertEquals(ExpiryVerdict(ExpiresToday, isBlocking = false), eval(date(2, 10)))
    }

    @Test
    fun `expires today is advisory in inventory`() {
        assertEquals(ExpiryVerdict(ExpiresToday, isBlocking = false), eval(date(2, 10), flow = INVENTORY))
    }

    @Test
    fun `one day before Rx end gives 1 day early`() {
        assertEquals(ExpiryVerdict(BeforeDosageEnd(1), isBlocking = false), eval(date(2, 20)))
    }

    @Test
    fun `mockup case gives 7 days early`() {
        assertEquals(ExpiryVerdict(BeforeDosageEnd(7), isBlocking = false), eval(date(2, 14)))
    }

    @Test
    fun `expiry on Rx end is not flagged by rule 2`() {
        assertNull(eval(date(2, 21), days = 0))
    }

    @Test
    fun `expiry before Rx start is still rule 2`() {
        assertEquals(
            ExpiryVerdict(BeforeDosageEnd(48), isBlocking = false),
            eval(date(2, 11), start = date(3, 1), end = date(3, 31)),
        )
    }

    @Test
    fun `only end date present skips rule 2`() {
        assertEquals(ExpiryVerdict(NearExpiry(4), isBlocking = false), eval(date(2, 14), start = null))
    }

    @Test
    fun `end before start skips rule 2`() {
        assertEquals(
            ExpiryVerdict(NearExpiry(4), isBlocking = false),
            eval(date(2, 14), start = date(2, 25), end = date(2, 21)),
        )
    }

    @Test
    fun `bottle outlasting Rx still gets near expiry`() {
        assertEquals(ExpiryVerdict(NearExpiry(33), isBlocking = false), eval(date(3, 15)))
    }

    @Test
    fun `threshold boundary is inclusive`() {
        assertEquals(ExpiryVerdict(NearExpiry(90), isBlocking = false), eval(today.plusDays(90)))
    }

    @Test
    fun `one day past threshold is silent`() {
        assertNull(eval(today.plusDays(91), start = null, end = null))
    }

    @Test
    fun `threshold zero turns rule 3 off`() {
        assertNull(eval(date(3, 15), days = 0))
    }

    @Test
    fun `no expiry gives no warning`() {
        assertNull(eval(null))
    }

    @Test
    fun `inventory never returns rule 2 or 3`() {
        assertNull(eval(date(2, 14), flow = INVENTORY))
    }

    @Test
    fun `rules 2 and 3 never both fire`() {
        // 02-14 is both before the Rx end and within 90 days: rule 2 wins.
        assertEquals(BeforeDosageEnd(7), eval(date(2, 14))?.reason)
    }
}
