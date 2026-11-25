package com.dispensesure.retail.feature.expiry.presentation.compose

import com.dispensesure.retail.R
import com.dispensesure.retail.feature.expiry.domain.ExpiryCard
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.DISPENSE
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow.INVENTORY
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason
import com.dispensesure.retail.feature.expiry.domain.ExpiryWarning
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ExpiryDialogCopyTest {

    private val card = ExpiryCard("Levothyroxine 50mg", "02244827", "4829K", "1235547666756rx")

    private fun warning(reason: ExpiryReason, flow: ExpiryFlow = DISPENSE, isBlocking: Boolean = false) =
        ExpiryWarning(reason, isBlocking, flow, LocalDate.of(2026, 2, 14), null, null, card)

    @Test
    fun `dispense expired offers only scan another`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_expired_title,
                body = R.string.expiry_warning_expired_body,
                chip = null,
                dismissLabel = R.string.expiry_warning_scan_another,
                proceedLabel = null,
            ),
            warning(ExpiryReason.Expired, isBlocking = true).dialogCopy(),
        )
    }

    @Test
    fun `expires today in dispense is cancel or proceed anyway`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_today_title,
                body = R.string.expiry_warning_today_body,
                chip = null,
                dismissLabel = R.string.cancel,
                proceedLabel = R.string.expiry_warning_proceed_anyway,
            ),
            warning(ExpiryReason.ExpiresToday).dialogCopy(),
        )
    }

    @Test
    fun `expires today in inventory is cancel or proceed`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_today_title,
                body = R.string.expiry_warning_today_body,
                chip = null,
                dismissLabel = R.string.cancel,
                proceedLabel = R.string.expiry_warning_proceed,
            ),
            warning(ExpiryReason.ExpiresToday, flow = INVENTORY).dialogCopy(),
        )
    }

    @Test
    fun `Rx window shows days early chip`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_before_dosage_title,
                body = R.string.expiry_warning_before_dosage_body,
                chip = ExpiryChip.DaysEarly(7),
                dismissLabel = R.string.cancel,
                proceedLabel = R.string.expiry_warning_proceed_anyway,
            ),
            warning(ExpiryReason.BeforeDosageEnd(7)).dialogCopy(),
        )
    }

    @Test
    fun `near expiry shows days remaining chip`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_near_title,
                body = R.string.expiry_warning_near_body,
                chip = ExpiryChip.DaysRemaining(33),
                dismissLabel = R.string.cancel,
                proceedLabel = R.string.expiry_warning_proceed_anyway,
            ),
            warning(ExpiryReason.NearExpiry(33)).dialogCopy(),
        )
    }

    @Test
    fun `inventory expired uses inventory copy and proceed`() {
        assertEquals(
            ExpiryDialogCopy(
                title = R.string.expiry_warning_inventory_expired_title,
                body = R.string.expiry_warning_inventory_expired_body,
                chip = null,
                dismissLabel = R.string.cancel,
                proceedLabel = R.string.expiry_warning_proceed,
            ),
            warning(ExpiryReason.Expired, flow = INVENTORY).dialogCopy(),
        )
    }

    @Test
    fun `code line joins every part`() {
        assertEquals("DIN 02244827 · Lot 4829K · Rx 1235547666756rx", expiryCodeLine(card, "DIN", "Lot", "Rx"))
    }

    @Test
    fun `code line drops a missing lot`() {
        assertEquals(
            "DIN 02244827 · Rx 1235547666756rx",
            expiryCodeLine(card.copy(lotNumber = null), "DIN", "Lot", "Rx"),
        )
    }

    @Test
    fun `code line is empty when every part is missing`() {
        assertEquals("", expiryCodeLine(ExpiryCard(null, null, null, null), "DIN", "Lot", "Rx"))
    }
}
