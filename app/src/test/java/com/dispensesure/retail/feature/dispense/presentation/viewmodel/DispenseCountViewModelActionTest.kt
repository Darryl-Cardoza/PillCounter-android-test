package com.dispensesure.retail.feature.dispense.presentation.viewmodel

import com.dispensesure.retail.R
import com.dispensesure.retail.core.audit.model.CountDeleted
import com.dispensesure.retail.core.models.StepState
import com.dispensesure.retail.core.room.models.dtos.DispenseTxnDetail
import com.dispensesure.retail.core.scanning.domain.model.TxnDetail
import com.dispensesure.retail.core.room.models.enums.CountStatus
import com.dispensesure.retail.core.scanning.domain.model.DetectedPill
import com.dispensesure.retail.core.scanning.engine.feedGloveFrameForTest
import com.dispensesure.retail.core.scanning.engine.feedTrayFrameForTest
import com.dispensesure.retail.core.scanning.engine.putFrameForTest
import com.dispensesure.retail.core.scanning.logic.TrayColor
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountAction
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountEffect
import com.dispensesure.retail.feature.dispense.domain.model.DispenseStage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [DispenseCountViewModel] actions: camera and engine plumbing, View All
 * delete, completion and leaving for the queue.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DispenseCountViewModelActionTest : DispenseCountViewModelTestBase() {

    // ─────────────────────────── engine state and events ───────────────────────────

    @Test
    fun `resetForRecount returns false when the DB reset fails`() = runTest {
        selectTxn(7L)
        coEvery { dispenseCountRepository.reset(7L) } throws IllegalStateException("boom")

        assertFalse(viewModel.resetForRecount())
    }

    @Test
    fun `resetForRecount returns true when the reset succeeds`() = runTest {
        selectTxn(7L)

        assertTrue(viewModel.resetForRecount())
    }

    // SCAN_VM_029 (view model side)
    @Test
    fun `drawn pills reach the engine state`() = runTest {
        val newPills = listOf(DetectedPill(x = 10f, y = 20f, confidence = 0.9f))

        viewModel.onAction(DispenseCountAction.FilteredPillsDrawn(newPills))
        runCurrent()

        assertEquals(newPills, viewModel.engineState.value.filteredPills)
    }

    @Test
    fun `addPops re-emits the engine's +N pop`() = runTest {
        val addPopCounts = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.addPops.toList(addPopCounts) }
        engineFactory.engine.putFrameForTest(mockk(relaxed = true))

        engineFactory.engine.captureCount(5)

        assertEquals(listOf(5), addPopCounts)
    }

    @Test
    fun `gloves confirmed by the engine are saved on the dispense txn`() = runTest {
        selectTxn(42L)
        runCurrent() // starts the view model's event collector

        repeat(3) { engineFactory.engine.feedGloveFrameForTest(confidence = 0.9f) }
        advanceUntilIdle()

        coVerify { dispenseCountRepository.saveGlovesPresent(42L) }
        assertTrue(viewModel.engineState.value.glovesDetected)
    }

    @Test
    fun `a tray classification is saved on the dispense txn`() = runTest {
        selectTxn(42L)
        runCurrent()

        viewModel.onAction(DispenseCountAction.TrayClassified(TrayColor.RED, isHazardous = true))
        advanceUntilIdle()

        coVerify { dispenseCountRepository.saveHazardousTrayDetected(42L, true) }
        assertNull(viewModel.engineState.value.pendingTrayColor)
    }

    @Test
    fun `a failed tray save does not crash`() = runTest {
        selectTxn(42L)
        coEvery {
            dispenseCountRepository.saveHazardousTrayDetected(
                any(),
                any(),
            )
        } throws RuntimeException("db down")
        runCurrent()

        viewModel.onAction(DispenseCountAction.TrayClassified(TrayColor.RED, isHazardous = true))
        advanceUntilIdle()

        coVerify { dispenseCountRepository.saveHazardousTrayDetected(42L, true) }
    }

    @Test
    fun `gloves confirmed after leaving for the queue are saved on no txn`() = runTest {
        selectTxn(42L)
        viewModel.onAction(DispenseCountAction.StageChanged(DispenseStage.QUEUE, txnId = 0L, isHazardousDrug = false))
        runCurrent() // starts the view model's event collector

        repeat(3) { engineFactory.engine.feedGloveFrameForTest(confidence = 0.9f) }
        advanceUntilIdle()

        // The gloves did lock in; they just have no txn to be saved on.
        assertTrue(viewModel.engineState.value.glovesDetected)
        coVerify(exactly = 0) { dispenseCountRepository.saveGlovesPresent(any()) }
    }

    @Test
    fun `a tray warning from the engine is shown as a toast`() = runTest {
        every { preferenceHelper.getHazardousTrayColor() } returns "RED"
        val effects = collectEffects()
        runCurrent() // starts the view model's event collector
        viewModel.onAction(DispenseCountAction.StageChanged(DispenseStage.COUNTING, txnId = 0L, isHazardousDrug = false))
        // runCurrent, not advanceUntilIdle: moving the clock would fire the 60 s idle pause,
        // which turns tray checks off.
        runCurrent()

        engineFactory.engine.feedTrayFrameForTest(TrayColor.RED)
        runCurrent()

        assertEquals(listOf(DispenseCountEffect.ShowToast(R.string.hazardous_tray_warning)), effects)
    }

    // SCAN_VM_038
    @Test
    fun `a flow overlay pauses detection and clears the pills and trays`() = runTest {
        viewModel.onAction(DispenseCountAction.FlowOverlayChanged(isShown = false))
        viewModel.onAction(DispenseCountAction.FlowOverlayChanged(isShown = true))

        assertTrue(viewModel.engineState.value.detectedPills.isEmpty())
        assertTrue(viewModel.engineState.value.trayDetections.isEmpty())
    }

    // ─────────────────────────── leaving for the queue ───────────────────────────

    // SCAN_VM_028
    @Test
    fun `leaving for the queue clears the steps`() = runTest {
        setState { it.copy(steps = listOf(StepState.SCAN, StepState.TARGET_VERIFICATION), currentStep = StepState.SCAN) }

        viewModel.onAction(DispenseCountAction.LeavingForQueue(resetGloves = false))

        assertTrue(viewModel.uiState.value.steps.isEmpty())
        assertEquals(StepState.TARGET_VERIFICATION, viewModel.uiState.value.currentStep)
    }

    @Test
    fun `leaving for the queue from the Rx scan also clears the gloves`() = runTest {
        runCurrent()
        repeat(3) { engineFactory.engine.feedGloveFrameForTest(confidence = 0.9f) }
        advanceUntilIdle()
        assertTrue(viewModel.engineState.value.glovesDetected)

        viewModel.onAction(DispenseCountAction.LeavingForQueue(resetGloves = true))

        assertFalse(viewModel.engineState.value.glovesDetected)
    }

    // ─────────────────────────── View All delete ───────────────────────────

    // SCAN_VM_031
    @Test
    fun `CountDeleted deletes the count through the repository`() = runTest {
        selectTxn(9L)

        viewModel.onAction(DispenseCountAction.CountDeleted(countId = 5L))
        advanceUntilIdle()

        coVerify(exactly = 1) { dispenseCountRepository.deleteCount(9L, 5L) }
    }

    @Test
    fun `CountDeleted is logged with its txn and count id`() = runTest {
        selectTxn(9L)

        viewModel.onAction(DispenseCountAction.CountDeleted(countId = 5L))
        advanceUntilIdle()

        verify { auditLogger.logOutsideTour(match { it is CountDeleted && it.txnId == 9L && it.countId == 5L }) }
    }

    // ─────────────────────────── Done on the pour-out ───────────────────────────

    // SCAN_VM_036
    @Test
    fun `Done with nothing poured out shows the zero toast`() = runTest {
        startCounting(dispenseTxn(targetCount = 10))
        setState { it.copy(currentStep = StepState.CONTAINER_INITIATE) }
        val effects = collectEffects()

        viewModel.onAction(DispenseCountAction.DoneTapped)

        assertEquals(
            listOf(DispenseCountEffect.ShowToast(R.string.zero_count_cannot_proceed)),
            effects
        )
        assertEquals(StepState.CONTAINER_INITIATE, viewModel.uiState.value.currentStep)
    }

    // ─────────────────────────── completion ───────────────────────────

    @Test
    fun `a completed dispense clears the still and tells the screen it is finished`() = runTest {
        coEvery { dispenseCountRepository.complete(any()) } returns CountStatus.COMPLETED
        setState { it.copy(capturedStill = mockk(relaxed = true)) }
        val effects = collectEffects()

        finishWithDone()

        assertEquals(listOf<DispenseCountEffect>(DispenseCountEffect.Finished), effects)
        assertNull(viewModel.uiState.value.capturedStill)
    }

    @Test
    fun `nothing is finished when there was nothing to complete`() = runTest {
        coEvery { dispenseCountRepository.complete(any()) } returns null
        val effects = collectEffects()

        finishWithDone()

        assertTrue(effects.isEmpty())
    }

    @Test
    fun `a dispense that found nothing to complete can complete again`() = runTest {
        coEvery { dispenseCountRepository.complete(any()) } returnsMany listOf(
            null,
            CountStatus.COMPLETED,
        )
        val effects = collectEffects()

        finishWithDone()
        finishWithDone()

        assertEquals(listOf<DispenseCountEffect>(DispenseCountEffect.Finished), effects)
    }

    @Test
    fun `a dispense that failed to complete can complete again`() = runTest {
        coEvery { dispenseCountRepository.complete(any()) } throws RuntimeException("db down") andThen CountStatus.COMPLETED
        val effects = collectEffects()

        finishWithDone()
        finishWithDone()

        assertEquals(
            listOf(
                DispenseCountEffect.ShowToast(R.string.error_generic),
                DispenseCountEffect.Finished,
            ),
            effects,
        )
    }

    @Test
    fun `the next count completes after the last one did`() = runTest {
        coEvery { dispenseCountRepository.complete(any()) } returns CountStatus.COMPLETED
        finishWithDone()

        finishWithDone(dispenseTxn(txnId = 43L))

        coVerify { dispenseCountRepository.complete(43L) }
    }

    // Done on the only step: the way a dispense now completes.
    private fun TestScope.finishWithDone(txn: DispenseTxnDetail = dispenseTxn(targetCount = 30)) {
        startCounting(txn)
        setState {
            it.copy(
                steps = listOf(StepState.TARGET_VERIFICATION),
                currentStep = StepState.TARGET_VERIFICATION,
                targetCount = 30,
                stepCounts = listOf(
                    TxnDetail(
                        txnDetailId = 1L,
                        count = 30,
                        createdAt = 0L,
                        image = null,
                        type = StepState.TARGET_VERIFICATION,
                    ),
                ),
            )
        }
        coEvery { dispenseCountRepository.totalPillCount(any()) } returns 30
        viewModel.onAction(DispenseCountAction.DoneTapped)
        advanceUntilIdle()
    }
}
