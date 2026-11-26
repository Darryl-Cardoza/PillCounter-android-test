package com.dispensesure.retail.feature.dispense.presentation.viewmodel

import android.graphics.Bitmap
import com.dispensesure.retail.R
import com.dispensesure.retail.core.audit.model.BackCountCaseRecorded
import com.dispensesure.retail.core.models.BackCountDiscrepancy
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.models.StepState
import com.dispensesure.retail.core.scanning.domain.model.TxnDetail
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountAction
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountEffect
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The back-count reason popup and photo step in [DispenseCountViewModel]. */
@OptIn(ExperimentalCoroutinesApi::class)
class DispenseCountViewModelReasonTest : DispenseCountViewModelTestBase() {

    private fun counted(count: Int) = if (count == 0) emptyList() else listOf(
        TxnDetail(txnDetailId = 1L, count = count, createdAt = 0L, image = null, type = StepState.CONTAINER_PENDING)
    )

    /** On the back count with [target] expected and [countedPills] counted. */
    private fun TestScope.onBackCount(target: Int, countedPills: Int) {
        startCounting(dispenseTxn(targetCount = 10))
        setState {
            it.copy(
                steps = listOf(StepState.VIAL, StepState.CONTAINER_PENDING),
                currentStep = StepState.CONTAINER_PENDING,
                targetCount = target,
                stepCounts = counted(countedPills),
            )
        }
    }

    private fun tick(code: String, quantity: Int) {
        viewModel.onAction(DispenseCountAction.ReasonToggled(code))
        viewModel.onAction(DispenseCountAction.ReasonQuantityChanged(code, quantity))
    }

    @Test
    fun `done on a short back count opens the popup with the gap`() = runTest {
        onBackCount(target = 70, countedPills = 0)

        viewModel.onAction(DispenseCountAction.DoneTapped)

        val state = viewModel.uiState.value
        assertEquals(70, state.reasonSelection?.gap)
        assertEquals(BackCountDiscrepancy.Shortfall(70), state.reasonDiscrepancy)
        assertTrue(state.reasonSelection!!.options.any { it.code == "BCS_BROKEN" })
    }

    @Test
    fun `done on a surplus opens the surplus list`() = runTest {
        onBackCount(target = 5, countedPills = 8)

        viewModel.onAction(DispenseCountAction.DoneTapped)

        val state = viewModel.uiState.value
        assertEquals(3, state.reasonSelection?.gap)
        assertTrue(state.reasonSelection!!.options.any { it.code == "BCP_RETURNED" })
    }

    @Test
    fun `done on an equal back count finishes without a popup`() = runTest {
        onBackCount(target = 5, countedPills = 5)
        every { preferenceHelper.getShowNotesDialogSetting() } returns false
        coEvery { dispenseCountRepository.totalPillCount(any()) } returns 5

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.reasonSelection)
        coVerify(exactly = 1) { dispenseCountRepository.complete(42L) }
    }

    @Test
    fun `cancel closes the popup and saves nothing`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_MISSING", 2)

        viewModel.onAction(DispenseCountAction.ReasonDialogCancelled)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.reasonSelection)
        coVerify(exactly = 0) { dispenseCountRepository.saveBackCountReasons(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `OK is ignored until the total matches the gap`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_MISSING", 1)

        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.reasonSelection)
        assertFalse(viewModel.uiState.value.isCapturingEvidence)
        coVerify(exactly = 0) { dispenseCountRepository.saveBackCountReasons(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `confirm with Missing only saves without a photo and finishes`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        every { preferenceHelper.getShowNotesDialogSetting() } returns false
        coEvery { dispenseCountRepository.totalPillCount(any()) } returns 3
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_MISSING", 2)

        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            dispenseCountRepository.saveBackCountReasons(42L, listOf(ReasonCaseEntry("BCS_MISSING", 2)), null, any(), any())
        }
        verify { auditLogger.logOutsideTour(BackCountCaseRecorded(42L, "SHORTFALL", "BCS_MISSING", 2)) }
        assertNull(viewModel.uiState.value.reasonSelection)
        coVerify(exactly = 1) { dispenseCountRepository.complete(42L) }
    }

    @Test
    fun `confirm with Broken opens the photo step`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_BROKEN", 2)

        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isCapturingEvidence)
        assertNotNull(viewModel.uiState.value.reasonSelection)
        coVerify(exactly = 0) { dispenseCountRepository.saveBackCountReasons(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `photo done saves once even when tapped twice`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        every { preferenceHelper.getShowNotesDialogSetting() } returns false
        coEvery { dispenseCountRepository.totalPillCount(any()) } returns 3
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_BROKEN", 2)
        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        val still: Bitmap = mockk(relaxed = true)
        setState { it.copy(capturedStill = still) }

        viewModel.onAction(DispenseCountAction.EvidenceDoneTapped)
        viewModel.onAction(DispenseCountAction.EvidenceDoneTapped)
        advanceUntilIdle()

        coVerify(exactly = 1) { dispenseCountRepository.saveBackCountReasons(42L, any(), still, any(), any()) }
    }

    @Test
    fun `redo clears the still and writes no file`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_BROKEN", 2)
        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        setState { it.copy(capturedStill = mockk(relaxed = true)) }

        viewModel.onAction(DispenseCountAction.EvidenceRedoTapped)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.capturedStill)
        assertTrue(viewModel.uiState.value.isCapturingEvidence)
        coVerify(exactly = 0) { dispenseCountRepository.saveBackCountReasons(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `evidence cancelled returns to the popup with the selection cleared`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_BROKEN", 2)
        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)

        viewModel.onAction(DispenseCountAction.EvidenceCancelled)

        val state = viewModel.uiState.value
        assertFalse(state.isCapturingEvidence)
        assertNull(state.capturedStill)
        assertTrue(state.reasonSelection!!.entries.isEmpty())
        assertEquals(2, state.reasonSelection!!.gap)
    }

    @Test
    fun `save failure keeps the popup open and shows the error`() = runTest {
        onBackCount(target = 5, countedPills = 3)
        coEvery { dispenseCountRepository.saveBackCountReasons(any(), any(), any(), any(), any()) } throws RuntimeException("disk")
        val effects = collectEffects()
        viewModel.onAction(DispenseCountAction.DoneTapped)
        tick("BCS_MISSING", 2)

        viewModel.onAction(DispenseCountAction.ReasonDialogConfirmed)
        advanceUntilIdle()

        assertEquals(listOf(DispenseCountEffect.ShowToast(R.string.error_generic)), effects)
        assertEquals(2, viewModel.uiState.value.reasonSelection?.total)
        assertFalse(viewModel.uiState.value.isCapturingEvidence)
        coVerify(exactly = 0) { dispenseCountRepository.complete(any()) }
    }
}
