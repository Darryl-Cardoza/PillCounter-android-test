package com.dispensesure.retail.feature.stockCount.batch.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.region.RegionProvider
import com.dispensesure.retail.core.room.dao.StockBatchDao
import com.dispensesure.retail.core.room.dao.StockBottleInfoDao
import com.dispensesure.retail.core.room.dao.StockTxnDao
import com.dispensesure.retail.core.room.models.StockBatchEntity
import com.dispensesure.retail.core.room.models.dtos.StockBottleInfoDto
import com.dispensesure.retail.core.room.models.enums.BatchStatus
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.stockCount.batch.domain.model.BatchDrugGroup
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StockBatchDetailViewModelTest {

    private val regionProvider: RegionProvider = mockk { every { current } returns Region.US }

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var stockTxnDao: StockTxnDao
    private lateinit var stockBottleInfoDao: StockBottleInfoDao
    private lateinit var stockBatchDao: StockBatchDao
    private lateinit var preferenceHelper: PreferenceHelper

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        stockTxnDao = mockk(relaxed = true)
        stockBottleInfoDao = mockk(relaxed = true)
        stockBatchDao = mockk(relaxed = true)
        preferenceHelper = mockk(relaxed = true)

        // Sensible defaults so the init block does not blow up.
        every { preferenceHelper.getLocalId() } returns 1L
        coEvery { stockBatchDao.getLatest(any()) } returns null
        coEvery { stockBatchDao.getById(any()) } returns null
        coEvery { stockTxnDao.getUniqueNdcCountForBatch(any()) } returns 0
        every { stockBottleInfoDao.observeByBatchId(any()) } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(batchId: Long? = null): StockBatchDetailViewModel {
        val savedStateHandle = SavedStateHandle(
            if (batchId == null) emptyMap() else mapOf("batch_id" to batchId)
        )
        return StockBatchDetailViewModel(
            savedStateHandle,
            stockTxnDao,
            stockBottleInfoDao,
            stockBatchDao,
            preferenceHelper,
            regionProvider,
            io.mockk.mockk(relaxed = true),
            com.dispensesure.retail.core.analytics.collect.CountDurationTracker { 0L },
        )
    }

    private fun txn(
        txnId: Long = 1L,
        drugId: Long? = 10L,
        drugName: String? = "Aspirin",
        ndc: String? = "1234",
        lotNo: String? = "LOT1",
        expiry: String? = "2030-01",
        bottleQty: Int? = 0,
        looseQty: Int? = 0,
        packageQty: Int? = 1,
        reasonCasesJson: String? = null
    ) = StockBottleInfoDto(
        txnId, drugId, drugName, ndc, lotNo, expiry, bottleQty, looseQty, packageQty,
        reasonCasesJson = reasonCasesJson,
    )

    // ────────────────────────────── init block ──────────────────────────────

    @Test
    fun `init with no batch_id arg and no latest batch resolves to 0`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = null)
        advanceUntilIdle()

        assertEquals(0L, vm.displayBatchId.value)
        assertNull(vm.batchEntity.value)
        assertEquals(0, vm.uniqueNdcCount.value)
        coVerify(exactly = 0) { stockBatchDao.getById(any()) }
    }

    // BATCH_VM_001
    @Test
    fun `init with zero batch_id arg falls back to latest batch`() = runTest(testDispatcher) {
        val entity = StockBatchEntity(batchId = 7L, status = BatchStatus.INPROGRESS)
        coEvery { stockBatchDao.getLatest(any()) } returns entity
        coEvery { stockBatchDao.getById(7L) } returns entity
        coEvery { stockTxnDao.getUniqueNdcCountForBatch(7L) } returns 3

        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        assertEquals(7L, vm.displayBatchId.value)
        assertEquals(entity, vm.batchEntity.value)
        assertEquals(3, vm.uniqueNdcCount.value)
    }

    // BATCH_VM_002
    @Test
    fun `init with explicit batch_id loads completed entity`() = runTest(testDispatcher) {
        val entity = StockBatchEntity(batchId = 9L, status = BatchStatus.COMPLETED)
        coEvery { stockBatchDao.getById(9L) } returns entity
        coEvery { stockTxnDao.getUniqueNdcCountForBatch(9L) } returns 5

        val vm = createViewModel(batchId = 9L)
        advanceUntilIdle()

        assertEquals(9L, vm.displayBatchId.value)
        assertEquals(entity, vm.batchEntity.value)
        assertEquals(5, vm.uniqueNdcCount.value)
        coVerify(exactly = 0) { stockBatchDao.getLatest(any()) }
    }

    @Test
    fun `init with explicit batch_id but missing entity leaves batchEntity null`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(9L) } returns null

        val vm = createViewModel(batchId = 9L)
        advanceUntilIdle()

        assertEquals(9L, vm.displayBatchId.value)
        assertNull(vm.batchEntity.value)
    }

    // ────────────────────────────── drugGroups ──────────────────────────────

    @Test
    fun `drugGroups emits empty list when resolved id is zero`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        vm.drugGroups.test {
            assertEquals(emptyList<Any>(), awaitItem())
        }
    }

    @Test
    fun `drugGroups groups and maps transactions for a valid batch`() = runTest(testDispatcher) {
        val txns = listOf(
            // Sealed lot: bottleQty 2 * packageQty 5 = 10
            txn(txnId = 1, drugId = 10L, bottleQty = 2, looseQty = 0, packageQty = 5),
            // Opened lot: looseQty 4
            txn(txnId = 2, drugId = 10L, lotNo = "LOT2", bottleQty = 0, looseQty = 4, packageQty = 1),
            // Different drug, nulls -> defaults exercised
            txn(
                txnId = 3, drugId = 20L, drugName = null, ndc = null,
                bottleQty = null, looseQty = null, packageQty = null
            )
        )
        every { stockBottleInfoDao.observeByBatchId(5L) } returns flowOf(txns)

        val vm = createViewModel(batchId = 5L)
        advanceUntilIdle()

        vm.drugGroups.test {
            // WhileSubscribed replays the initial empty value before the mapped list arrives.
            var groups = awaitItem()
            if (groups.isEmpty()) groups = awaitItem()
            assertEquals(2, groups.size)

            val first = groups.first { it.drugId == 10L }
            assertEquals("Aspirin", first.drugName)
            assertEquals("1234", first.ndc)
            assertEquals(10, first.sealedTotal)
            assertEquals(4, first.openedTotal)
            assertEquals(14, first.totalCount)
            assertEquals(2, first.sealedBottleQty)
            assertEquals(1, first.sealedLots.size)
            assertEquals(1, first.openedLots.size)

            val second = groups.first { it.drugId == 20L }
            assertEquals("", second.drugName)
            assertEquals("", second.ndc)
            assertEquals(0, second.sealedTotal)
            assertEquals(0, second.openedTotal)
            assertEquals(0, second.totalCount)
            assertTrue(second.sealedLots.isEmpty())
            assertTrue(second.openedLots.isEmpty())
        }
    }

    @Test
    fun `drugGroups runs groupAndMap via active collector`() = runTest(testDispatcher) {
        val txns = listOf(
            txn(txnId = 1, drugId = 10L, bottleQty = 3, looseQty = 0, packageQty = 2),
            txn(txnId = 2, drugId = 10L, bottleQty = 0, looseQty = 6, packageQty = 1)
        )
        every { stockBottleInfoDao.observeByBatchId(8L) } returns flowOf(txns)

        val vm = createViewModel(batchId = 8L)
        // Start a real collector so WhileSubscribed activates the upstream and groupAndMap runs.
        val job = launch { vm.drugGroups.collect {} }
        advanceUntilIdle()

        val groups = vm.drugGroups.value
        assertEquals(1, groups.size)
        val g = groups.first()
        assertEquals(6, g.sealedTotal)   // 3 bottles * packageQty 2
        assertEquals(6, g.openedTotal)   // 6 loose
        assertEquals(12, g.totalCount)
        assertEquals(3, g.sealedBottleQty)
        job.cancel()
    }

    @Suppress("UNCHECKED_CAST")
    private fun StockBatchDetailViewModel.invokeGroupAndMap(txns: List<StockBottleInfoDto>): List<BatchDrugGroup> {
        val method = StockBatchDetailViewModel::class.java
            .getDeclaredMethod("groupAndMap", List::class.java)
            .apply { isAccessible = true }
        return method.invoke(this, txns) as List<BatchDrugGroup>
    }

    @Test
    fun `groupAndMap groups by drug and computes sealed and opened totals`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        val txns = listOf(
            // Drug 10: one sealed (3 * 2 = 6) and one opened (looseQty 6) lot.
            txn(txnId = 1, drugId = 10L, lotNo = "L1", bottleQty = 3, looseQty = 0, packageQty = 2),
            txn(txnId = 2, drugId = 10L, lotNo = "L2", bottleQty = 0, looseQty = 6, packageQty = 1),
            // Drug 20: nulls exercise the default branches (packageQty -> 1, qtys -> 0,
            // drugName -> "", ndc -> "").
            txn(
                txnId = 3, drugId = 20L, drugName = null, ndc = null,
                bottleQty = null, looseQty = null, packageQty = null
            )
        )

        val groups = vm.invokeGroupAndMap(txns)

        assertEquals(2, groups.size)

        val drug10 = groups.first { it.drugId == 10L }
        assertEquals("Aspirin", drug10.drugName)
        assertEquals("1234", drug10.ndc)
        assertEquals(6, drug10.sealedTotal)
        assertEquals(6, drug10.openedTotal)
        assertEquals(12, drug10.totalCount)
        assertEquals(3, drug10.sealedBottleQty)
        assertEquals(1, drug10.sealedLots.size)
        assertEquals(1, drug10.openedLots.size)

        val drug20 = groups.first { it.drugId == 20L }
        assertEquals("", drug20.drugName)
        assertEquals("", drug20.ndc)
        assertEquals(0, drug20.sealedTotal)
        assertEquals(0, drug20.openedTotal)
        assertEquals(0, drug20.totalCount)
        assertEquals(0, drug20.sealedBottleQty)
        assertTrue(drug20.sealedLots.isEmpty())
        assertTrue(drug20.openedLots.isEmpty())
    }

    @Test
    fun `groupAndMap returns empty list for no transactions`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        assertTrue(vm.invokeGroupAndMap(emptyList()).isEmpty())
    }

    @Test
    fun `conditions sum quantities per code across lines`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()
        val first = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("INV_BROKEN", 2), ReasonCaseEntry("INV_MISSING", 1)))
        val second = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("INV_BROKEN", 3), ReasonCaseEntry("INV_CONTAMINATED", 4)))

        val group = vm.invokeGroupAndMap(
            listOf(
                txn(txnId = 1, lotNo = "L1", looseQty = 10, reasonCasesJson = first),
                txn(txnId = 2, lotNo = "L2", looseQty = 10, reasonCasesJson = second),
            )
        ).single()

        // Order is Missing, Broken, Contaminated whatever the lines held.
        assertEquals(
            listOf(
                ReasonCaseEntry("INV_MISSING", 1),
                ReasonCaseEntry("INV_BROKEN", 5),
                ReasonCaseEntry("INV_CONTAMINATED", 4),
            ),
            group.conditions,
        )
    }

    @Test
    fun `no reasons gives an empty conditions list`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        val group = vm.invokeGroupAndMap(listOf(txn(txnId = 1, looseQty = 10))).single()

        assertTrue(group.conditions.isEmpty())
    }

    @Test
    fun `bad json is ignored`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()
        val good = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("INV_BROKEN", 2)))

        val group = vm.invokeGroupAndMap(
            listOf(
                txn(txnId = 1, lotNo = "L1", looseQty = 10, reasonCasesJson = "not json"),
                txn(txnId = 2, lotNo = "L2", looseQty = 10, reasonCasesJson = good),
            )
        ).single()

        assertEquals(listOf(ReasonCaseEntry("INV_BROKEN", 2)), group.conditions)
    }

    // ────────────────────────────── deleteBatch ──────────────────────────────

    // BATCH_VM_004
    @Test
    fun `deleteBatch soft-deletes batch and txns then calls onDone`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 4L)
        advanceUntilIdle()

        var done = false
        vm.deleteBatch { done = true }
        advanceUntilIdle()

        assertTrue(done)
        coVerify(exactly = 1) { stockBatchDao.softDelete(4L, any()) }
        coVerify(exactly = 1) { stockTxnDao.deleteByBatchIds(listOf(4L)) }
    }

    @Test
    fun `deleteBatch with zero id skips dao calls but still calls onDone`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        var done = false
        vm.deleteBatch { done = true }
        advanceUntilIdle()

        assertTrue(done)
        coVerify(exactly = 0) { stockBatchDao.softDelete(any(), any()) }
        coVerify(exactly = 0) { stockTxnDao.deleteByBatchIds(any()) }
    }

    @Test
    fun `deleteBatch still calls onDone when dao throws`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.softDelete(4L, any()) } throws RuntimeException("db error")

        val vm = createViewModel(batchId = 4L)
        advanceUntilIdle()

        var done = false
        vm.deleteBatch { done = true }
        advanceUntilIdle()

        assertTrue(done)
    }

    // ────────────────────────────── getCurrentUser ──────────────────────────────

    // BATCH_VM_005
    @Test
    fun `getCurrentUser returns logged-in email when available`() = runTest(testDispatcher) {
        every { preferenceHelper.getLoggedInEmail() } returns "alice"

        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        assertEquals("alice", vm.getCurrentUser())
    }

    // BATCH_VM_006
    @Test
    fun `getCurrentUser falls back to userId when no logged-in email`() = runTest(testDispatcher) {
        every { preferenceHelper.getLoggedInEmail() } returns null
        every { preferenceHelper.getUserId() } returns "charlie"

        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        assertEquals("charlie", vm.getCurrentUser())
    }

    @Test
    fun `getCurrentUser returns dash when nothing available`() = runTest(testDispatcher) {
        every { preferenceHelper.getLoggedInEmail() } returns null
        every { preferenceHelper.getUserId() } returns null

        val vm = createViewModel(batchId = 1L)
        advanceUntilIdle()

        assertEquals("—", vm.getCurrentUser())
    }

}
