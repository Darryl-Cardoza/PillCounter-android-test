package com.dispensesure.retail.feature.dispense.presentation.viewmodel

import com.dispensesure.retail.R
import com.dispensesure.retail.core.models.DispenseShortFillReason
import com.dispensesure.retail.core.models.StepState
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.room.models.DrugMasterEntity
import com.dispensesure.retail.core.scanning.domain.model.TxnDetail
import com.dispensesure.retail.core.scanning.engine.isPausedForTest
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountAction
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountEffect
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Short count (Partial Fill / IOU) wiring of [DispenseCountViewModel]. */
@OptIn(ExperimentalCoroutinesApi::class)
class DispenseCountViewModelShortFillTest : DispenseCountViewModelTestBase() {

    private val countSteps = listOf(StepState.SCAN, StepState.CONTAINER_INITIATE, StepState.TARGET_VERIFICATION, StepState.VIAL)

    private fun counted(count: Int, step: StepState) = listOf(
        TxnDetail(txnDetailId = 1L, count = count, createdAt = 0L, image = null, type = step),
    )

    private fun controlled() {
        every { preferenceHelper.getControlDrugTypes(Region.US) } returns setOf("CII")
    }

    // The steps and the popup rule read the stocked drug; the order's own type can differ on a substitute.
    private fun TestScope.startCountingDrug(drugType: String, orderType: String = drugType) {
        coEvery { dispenseCountRepository.loadDrug(any()) } returns DrugMasterEntity(
            drugId = 1L, ndc = "NDC1", drugName = "Drug", drugType = drugType
        )
        startCounting(dispenseTxn(targetCount = 30).copy(drugType = orderType))
    }

    @Test
    fun `a substitute that is controlled is asked for a reason even when the order is not`() = runTest {
        controlled()
        startCountingDrug(drugType = "CII", orderType = "REGULAR")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showShortFillDialog)
    }

    @Test
    fun `a substitute that is not controlled goes straight on even when the order is controlled`() = runTest {
        controlled()
        startCountingDrug(drugType = "REGULAR", orderType = "CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `a controlled drug poured below the target is asked for a reason on Proceed`() = runTest {
        controlled()
        startCountingDrug("CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `a drug that is not controlled poured below the target goes straight on`() = runTest {
        startCounting(dispenseTxn(targetCount = 30).copy(drugType = "REGULAR"))
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `a short prescribed count is asked for a reason on Proceed`() = runTest {
        startCounting(dispenseTxn(targetCount = 30).copy(drugType = "REGULAR"))
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.TARGET_VERIFICATION,
                targetCount = 30,
                stepCounts = counted(20, StepState.TARGET_VERIFICATION),
            )
        }

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `confirming a reason saves it, lowers the target and moves on`() = runTest {
        controlled()
        startCountingDrug("CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
                showShortFillDialog = true,
            )
        }

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        advanceUntilIdle()

        coVerify { dispenseCountRepository.saveShortFill(42L, 20, DispenseShortFillReason.IOU) }
        assertFalse(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
        assertEquals(20, viewModel.uiState.value.targetCount)
    }

    @Test
    fun `tapping OK twice saves once and moves one step`() = runTest {
        openPopupAtContainerInitiate()

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        advanceUntilIdle()

        coVerify(exactly = 1) { dispenseCountRepository.saveShortFill(any(), any(), any()) }
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `Proceed while the reason is still being saved does not reopen the popup`() = runTest {
        openPopupAtContainerInitiate()
        val saveGate = CompletableDeferred<Unit>()
        coEvery { dispenseCountRepository.saveShortFill(any(), any(), any()) } coAnswers { saveGate.await() }

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        viewModel.onAction(DispenseCountAction.DoneTapped)

        assertFalse(viewModel.uiState.value.showShortFillDialog)

        saveGate.complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
        coVerify(exactly = 1) { dispenseCountRepository.saveShortFill(any(), any(), any()) }
    }

    @Test
    fun `Proceed works again after a failed save`() = runTest {
        openPopupAtContainerInitiate()
        coEvery { dispenseCountRepository.saveShortFill(any(), any(), any()) } throws RuntimeException("disk full")

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        advanceUntilIdle()
        viewModel.onAction(DispenseCountAction.DoneTapped)

        assertTrue(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `an OK that arrives with no popup open does nothing`() = runTest {
        startCountingDrug("CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        advanceUntilIdle()

        coVerify(exactly = 0) { dispenseCountRepository.saveShortFill(any(), any(), any()) }
        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `cancelling the popup saves nothing and stays on the step`() = runTest {
        controlled()
        startCountingDrug("CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
                showShortFillDialog = true,
            )
        }

        viewModel.onAction(DispenseCountAction.ShortFillDismissed)
        advanceUntilIdle()

        coVerify(exactly = 0) { dispenseCountRepository.saveShortFill(any(), any(), any()) }
        assertFalse(viewModel.uiState.value.showShortFillDialog)
        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
    }

    private fun TestScope.openPopupAtContainerInitiate() {
        controlled()
        // Counting starts with detection running, as the screen does.
        startCountingDrug("CII")
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.CONTAINER_INITIATE,
                stepCounts = counted(20, StepState.CONTAINER_INITIATE),
            )
        }
        viewModel.onAction(DispenseCountAction.DoneTapped)
    }

    @Test
    fun `detection is paused while the popup is open`() = runTest {
        openPopupAtContainerInitiate()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showShortFillDialog)
        assertTrue(engineFactory.engine.isPausedForTest())
    }

    @Test
    fun `detection runs again on the next step after a reason is confirmed`() = runTest {
        openPopupAtContainerInitiate()

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.IOU))
        advanceUntilIdle()

        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
        assertFalse(engineFactory.engine.isPausedForTest())
    }

    @Test
    fun `detection runs again after the popup is cancelled`() = runTest {
        openPopupAtContainerInitiate()

        viewModel.onAction(DispenseCountAction.ShortFillDismissed)
        advanceUntilIdle()

        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
        assertFalse(engineFactory.engine.isPausedForTest())
    }

    @Test
    fun `a reason confirmed on the last count step still pauses detection for the vial photo`() = runTest {
        startCounting(dispenseTxn(targetCount = 30).copy(drugType = "REGULAR"))
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.TARGET_VERIFICATION,
                targetCount = 30,
                stepCounts = counted(20, StepState.TARGET_VERIFICATION),
            )
        }
        viewModel.onAction(DispenseCountAction.DoneTapped)

        viewModel.onAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.PARTIAL_FILL))
        advanceUntilIdle()

        assertEquals(StepState.VIAL, viewModel.uiState.value.currentStep)
        assertTrue(engineFactory.engine.isPausedForTest())
    }

    @Test
    fun `a txn with a saved reason opens on its dispensed count as the target`() = runTest {
        startCounting(
            dispenseTxn(targetCount = 30).copy(drugType = "REGULAR", dispensedCount = 20, shortFillReason = "DSF_IOU"),
        )

        assertEquals(20, viewModel.uiState.value.targetCount)
    }

    @Test
    fun `with a reason saved a different count is turned down`() = runTest {
        startCounting(
            dispenseTxn(targetCount = 30).copy(drugType = "REGULAR", dispensedCount = 20, shortFillReason = "DSF_IOU"),
        )
        setState {
            it.copy(
                steps = countSteps,
                currentStep = StepState.TARGET_VERIFICATION,
                stepCounts = counted(18, StepState.TARGET_VERIFICATION),
            )
        }
        val effects = collectEffects()

        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()

        assertEquals(
            listOf(DispenseCountEffect.ShowToast(R.string.pills_count_should_match_target_count)),
            effects,
        )
        assertFalse(viewModel.uiState.value.showShortFillDialog)
    }
}
