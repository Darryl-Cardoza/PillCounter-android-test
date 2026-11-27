package com.dispensesure.retail.feature.stockCount.sealed.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.dispensesure.retail.R
import com.dispensesure.retail.core.analytics.collect.CountDurationTracker
import com.dispensesure.retail.core.audit.AuditLogger
import com.dispensesure.retail.core.audit.model.BatchCompleted
import com.dispensesure.retail.core.audit.model.BottleCountAdjusted
import com.dispensesure.retail.core.audit.model.BottleCounted
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.region.RegionProvider
import com.dispensesure.retail.core.faceAuth.data.OperatorNameProvider
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.room.dao.DrugMasterDao
import com.dispensesure.retail.core.room.dao.StockBatchDao
import com.dispensesure.retail.core.room.dao.StockBottleInfoDao
import com.dispensesure.retail.core.room.dao.StockTxnDao
import com.dispensesure.retail.core.room.models.DrugMasterEntity
import com.dispensesure.retail.core.room.models.StockBatchEntity
import com.dispensesure.retail.core.room.models.StockBottleInfoEntity
import com.dispensesure.retail.core.room.models.StockTxnEntity
import com.dispensesure.retail.core.room.models.dtos.RequestedDrugDto
import com.dispensesure.retail.core.room.models.dtos.StockBottleInfoDto
import com.dispensesure.retail.core.room.models.enums.CountStatus
import com.dispensesure.retail.core.scanning.data.DrugResolver
import com.dispensesure.retail.core.scanning.domain.data.IDrugRepository
import com.dispensesure.retail.core.scanning.domain.model.BarcodeData
import com.dispensesure.retail.core.scanning.domain.model.DrugInfo
import com.dispensesure.retail.core.scanning.logic.ScanDecoder
import com.dispensesure.retail.core.utils.common.BarcodeDecoder
import com.dispensesure.retail.core.faceAuth.data.OperatorName
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow
import com.dispensesure.retail.feature.expiry.domain.ExpiryGate
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason
import com.dispensesure.retail.feature.hl7.core.Hl7EventHandler
import com.dispensesure.retail.feature.hl7.data.repository.StockHl7Repository
import com.dispensesure.retail.feature.stockCount.sealed.domain.model.EditBatchRow
import com.dispensesure.retail.feature.stockCount.sealed.domain.model.RecentBatchRow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class StockCountViewModelTest {

    private val regionProvider: RegionProvider = mockk { every { current } returns Region.US }

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var stockBatchDao: StockBatchDao
    private lateinit var stockTxnDao: StockTxnDao
    private lateinit var stockBottleInfoDao: StockBottleInfoDao
    private lateinit var drugMasterDao: DrugMasterDao
    private lateinit var preferenceHelper: PreferenceHelper
    private lateinit var operatorNameProvider: OperatorNameProvider
    private lateinit var barcodeDecoder: BarcodeDecoder
    private lateinit var drugRepository: IDrugRepository
    private lateinit var stockHl7Repository: StockHl7Repository
    private lateinit var hl7EventHandler: Hl7EventHandler
    private lateinit var drugImageDownloader: com.dispensesure.retail.core.scanning.data.DrugImageDownloader
    private lateinit var connectionState: MutableStateFlow<Boolean>

    @Before
    fun setup() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.d(any(), any(), any()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.w(any(), any<String>(), any()) } returns 0
        every { android.util.Log.e(any(), any()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0

        Dispatchers.setMain(testDispatcher)

        stockBatchDao = mockk(relaxed = true)
        stockTxnDao = mockk(relaxed = true)
        stockBottleInfoDao = mockk(relaxed = true)
        drugMasterDao = mockk(relaxed = true)
        preferenceHelper = mockk(relaxed = true)
        operatorNameProvider = mockk(relaxed = true)
        barcodeDecoder = mockk(relaxed = true)
        drugRepository = mockk(relaxed = true)
        stockHl7Repository = mockk(relaxed = true)
        hl7EventHandler = mockk(relaxed = true)
        drugImageDownloader = mockk(relaxed = true)
        connectionState = MutableStateFlow(false)

        every { hl7EventHandler.connectionState } returns connectionState
        every { preferenceHelper.getLocalId() } returns 1L
        every { stockBottleInfoDao.observeByBatchId(any()) } returns flowOf(emptyList())
        every { stockTxnDao.observeRequestedDrugs(any()) } returns flowOf(emptyList())
        coEvery { stockBatchDao.getById(any()) } returns null
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(
        batchId: Long? = null,
        bucketId: String? = null,
        durationTracker: CountDurationTracker = CountDurationTracker { 0L },
    ): StockCountViewModel {
        val map = mutableMapOf<String, Any?>()
        if (batchId != null) map["batch_id"] = batchId
        if (bucketId != null) map["bucket_id"] = bucketId
        val savedStateHandle = SavedStateHandle(map)
        return StockCountViewModel(
            savedStateHandle,
            stockBatchDao,
            stockTxnDao,
            stockBottleInfoDao,
            drugMasterDao,
            preferenceHelper,
            operatorNameProvider,
            ScanDecoder(barcodeDecoder),
            DrugResolver(drugMasterDao, drugRepository, drugImageDownloader, regionProvider),
            stockHl7Repository,
            hl7EventHandler,
            regionProvider,
            auditLogger,
            mockk(relaxed = true),
            durationTracker,
            // Today is 2026-02-10 for the expiry check.
            ExpiryGate(preferenceHelper, mockk(relaxed = true), Clock.fixed(Instant.parse("2026-02-10T12:00:00Z"), ZoneOffset.UTC)),
        )
    }

    private val auditLogger = mockk<AuditLogger>(relaxed = true)

    // ── Count duration ────────────────────────────────────────────────────────

    /**
     * Opening the screen on an existing batch is when counting begins. PMS batches are created by
     * StockHl7Repository when the HL7 message arrives, so without this their duration is empty.
     */
    @Test
    fun `opening an existing batch starts its count timer`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(42L) } returns null
        val tracker = CountDurationTracker { 0L }

        createViewModel(batchId = 42L, durationTracker = tracker)
        advanceUntilIdle()

        assertEquals(1, tracker.pendingCount)
    }

    /** The loose count can create the batch, and the sealed screen then takes it on. */
    @Test
    fun `adopting a batch starts its count timer`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(43L) } returns null
        val tracker = CountDurationTracker { 0L }

        val viewModel = createViewModel(durationTracker = tracker)
        viewModel.adoptBatchId(43L)
        advanceUntilIdle()

        assertEquals(1, tracker.pendingCount)
    }

    /** Re-entering a part-counted batch must not restart its timer. */
    @Test
    fun `reopening a batch does not restart its timer`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(44L) } returns null
        var now = 0L
        val tracker = CountDurationTracker { now }
        tracker.start(CountDurationTracker.batchKey(44L))
        now += 60_000L

        createViewModel(batchId = 44L, durationTracker = tracker)
        advanceUntilIdle()

        assertEquals(60L, tracker.finish(CountDurationTracker.batchKey(44L)))
    }

    @Test
    fun `a first scan logs BOTTLE_COUNTED with no old count`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        verify { auditLogger.logOutsideTour(match { it is BottleCounted && it.batchId == 7L && it.oldBottleQty == null && it.newBottleQty == 1 }) }
    }

    @Test
    fun `a counter change logs BOTTLE_COUNT_ADJUSTED and a no-change flush logs nothing`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returnsMany listOf(null, stockTxn(), stockTxn())
        // Scan inserts; the +1 then updates a 1-bottle line; ADD flushes the 2-bottle line unchanged.
        coEvery { stockBottleInfoDao.findSealedLine(any(), any(), any()) } returnsMany
            listOf(null, bottleLine(bottleQty = 1), bottleLine(bottleQty = 2))

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.increment()
        advanceUntilIdle()
        vm.onAdd()
        advanceUntilIdle()

        verify(exactly = 1) { auditLogger.logOutsideTour(match { it is BottleCountAdjusted && it.batchId == 7L && it.oldBottleQty == 1 && it.newBottleQty == 2 }) }
        verify(exactly = 1) { auditLogger.logOutsideTour(match { it is BottleCounted }) }
        job.cancel()
    }

    private fun drug(
        drugId: Long = 10L,
        ndc: String = "00093-0058",
        drugName: String? = "Aspirin",
        packageQty: Int? = 100,
        isHazardous: Boolean = false,
    ) = DrugMasterEntity(
        drugId = drugId,
        drugName = drugName,
        ndc = ndc,
        packageQty = packageQty,
        isHazardous = isHazardous,
    )

    private fun barcodeData(
        gtin: String? = "00300930058018",
        lot: String? = "LOT1",
        expiry: LocalDate? = LocalDate.of(2030, 1, 15),
    ) = BarcodeData(gtin = gtin, lotNumber = lot, expirationDate = expiry)

    /** A persisted bottle line (sealed-bottle count) for the normalized stock model. */
    private fun bottleLine(
        bottleId: Long = 1L,
        stockTxnId: Long = 100L,
        bottleQty: Int? = 5,
        lotNo: String? = "LOT1",
        expNo: String? = "01-15-2030",
    ) = StockBottleInfoEntity(
        bottleId = bottleId,
        stockTxnId = stockTxnId,
        bottleQty = bottleQty,
        lotNo = lotNo,
        expNo = expNo,
    )

    /** The stock header row a [bottleLine] hangs off. */
    private fun stockTxn(
        txnId: Long = 100L,
        drugId: Long = 10L,
    ) = StockTxnEntity(
        txnId = txnId,
        drugId = drugId,
        status = CountStatus.COMPLETED,
    )

    // ─────────────────────────  init  ─────────────────────────

    @Test
    fun `init with PMS batch loads expectedNdcs`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(5L) } returns StockBatchEntity(
            batchId = 5L, bucketId = "B1", requestIdFromPMS = "REQ-1"
        )
        coEvery { stockTxnDao.getNdcsForBatch(5L) } returns listOf("NDC-A", "NDC-B")
        val vm = createViewModel(batchId = 5L)
        advanceUntilIdle()

        coVerify { stockTxnDao.getNdcsForBatch(5L) }
        assertNotNull(vm)
    }

    @Test
    fun `init with manual batch does not load expectedNdcs`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(6L) } returns StockBatchEntity(
            batchId = 6L, bucketId = "B2", requestIdFromPMS = null
        )
        val vm = createViewModel(batchId = 6L)
        advanceUntilIdle()

        coVerify(exactly = 0) { stockTxnDao.getNdcsForBatch(6L) }
        assertNotNull(vm)
    }

    @Test
    fun `init with zero batchId uses bucket from arg`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L, bucketId = "BUCKET-X")
        advanceUntilIdle()

        coVerify(exactly = 0) { stockBatchDao.getById(any()) }
        assertNotNull(vm)
    }

    @Test
    fun `init with blank bucket arg coerces to null`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L, bucketId = "  ")
        advanceUntilIdle()
        assertNotNull(vm)
    }

    // ─────────────────────────  recentRows / uiState (toRecentRows)  ─────────────────────────

    @Test
    fun `uiState empty when batchId zero`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        vm.uiState.test {
            assertEquals(0, awaitItem().totalNdcs)
        }
    }

    @Test
    fun `uiState groups txns and sums pills via toRecentRows`() = runTest(testDispatcher) {
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(
            listOf(
                // drug 10: 2 bottles * 5 pkg + 3 loose = 13
                StockBottleInfoDto(1, 10L, "Aspirin", "NDC-A", "L1", "E1", 2, 0, 5),
                StockBottleInfoDto(2, 10L, "Aspirin", "NDC-A", "L2", "E2", 0, 3, 1),
                // drug 20: nulls -> defaults
                StockBottleInfoDto(3, 20L, null, null, null, null, null, null, null),
            )
        )
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.totalNdcs)
        val aspirin = state.recentCounts.first { it.ndc == "NDC-A" }
        assertEquals(13, aspirin.pills)
        // 2 sealed bottles + 1 opened bottle (the loose line) = 3 physical bottles.
        assertEquals(3, aspirin.bottles)
        val unknown = state.recentCounts.first { it.ndc == "" }
        assertEquals(0, unknown.pills)
        job.cancel()
    }

    @Test
    fun `uiState shows PMS requested drugs as zero placeholders by default`() = runTest(testDispatcher) {
        // A freshly received PMS batch has stock-txn headers but no bottle lines yet.
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(emptyList())
        every { stockTxnDao.observeRequestedDrugs(7L) } returns flowOf(
            listOf(
                RequestedDrugDto(10L, "NDC-A", "Aspirin"),
                RequestedDrugDto(20L, "NDC-B", "Tylenol"),
            )
        )
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.totalNdcs)
        assertEquals(0, state.totalPills)
        assertEquals(setOf("NDC-A", "NDC-B"), state.recentCounts.map { it.ndc }.toSet())
        assertTrue(state.recentCounts.all { it.pills == 0 && it.bottles == 0 })
        job.cancel()
    }

    @Test
    fun `uiState counted drug supersedes its requested placeholder`() = runTest(testDispatcher) {
        // NDC-A has been counted (has a bottle line); NDC-B is still just requested.
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(
            listOf(StockBottleInfoDto(1, 10L, "Aspirin", "NDC-A", "L1", "E1", 2, 0, 5))
        )
        every { stockTxnDao.observeRequestedDrugs(7L) } returns flowOf(
            listOf(
                RequestedDrugDto(10L, "NDC-A", "Aspirin"),
                RequestedDrugDto(20L, "NDC-B", "Tylenol"),
            )
        )
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.totalNdcs)
        // NDC-A appears once, with its counted total (not a zero placeholder).
        assertEquals(1, state.recentCounts.count { it.ndc == "NDC-A" })
        assertEquals(10, state.recentCounts.first { it.ndc == "NDC-A" }.pills)
        assertEquals(0, state.recentCounts.first { it.ndc == "NDC-B" }.pills)
        job.cancel()
    }

    // ─────────────────────────  onBarcodeDetected — happy paths  ─────────────────────────

    private fun stubGs1Decode(
        decoded: BarcodeData = barcodeData(),
        gtin14: String = "00300930058018",
    ) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns true
        every { barcodeDecoder.decode(any()) } returns decoded
        every { barcodeDecoder.toGtin14(decoded.gtin) } returns gtin14
        every { barcodeDecoder.toGtin14(gtin14) } returns gtin14
    }

    @Test
    fun `onBarcodeDetected gtin14 valid path local drug found persists insert`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin("00300930058018", Region.US) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("rawbarcode")
        advanceUntilIdle()

        assertEquals("00093-0058", vm.uiState.value.activeNdc?.ndc)
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        // New stock model: a first scan inserts a bottle line under a (new) stock header.
        coVerify { stockBottleInfoDao.insert(any()) }
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected raw-digit fallback when gtin invalid`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns false
        every { barcodeDecoder.toGtin14("1234567890") } returns null
        coEvery { drugMasterDao.getDrugByGtin("1234567890", Region.US) } returns null
        coEvery { drugMasterDao.getDrugByNdc("1234567890", Region.US) } returns drug(ndc = "1234567890")
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("1234567890")
        advanceUntilIdle()

        assertEquals("1234567890", vm.uiState.value.activeNdc?.ndc)
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected invalid label emits error`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns false
        every { barcodeDecoder.toGtin14(any()) } returns null

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("AB")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_invalid_label, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected server lookup success upserts and re-reads`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin("00300930058018", Region.US) } returns null
        coEvery { drugMasterDao.getDrugByNdc("00300930058018", Region.US) } returns null
        coEvery {
            drugRepository.getDrugInfoByNdc(any())
        } returns DrugInfo(
            brandName = null, genericName = "Server Drug", ndc = "SRV-NDC",
            drugType = "tablet", qty = 50, isHazardous = true,
        )
        coEvery { drugMasterDao.getDrugByNdc("SRV-NDC", Region.US) } returns drug(ndc = "SRV-NDC", drugName = "Server Drug")
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        coVerify { drugMasterDao.upsertPreservingId(any<DrugMasterEntity>()) }
        assertEquals("SRV-NDC", vm.uiState.value.activeNdc?.ndc)
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected server returns blank genericName saves the drug with no name`() =
        runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns null
        coEvery { drugMasterDao.getDrugByNdc(any(), any()) } returns null
        coEvery { drugRepository.getDrugInfoByNdc(any()) } returns DrugInfo(
            brandName = null, genericName = "", ndc = "SRV", drugType = "t", qty = null, isHazardous = null,
        )

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        val slot = slot<DrugMasterEntity>()
        coVerify { drugMasterDao.upsertPreservingId(capture(slot)) }
            assertNull(slot.captured.drugName)
        assertEquals("SRV", vm.uiState.value.activeNdc?.ndc)
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected server returns null emits drug_not_found`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns null
        coEvery { drugMasterDao.getDrugByNdc(any(), any()) } returns null
        coEvery { drugRepository.getDrugInfoByNdc(any()) } returns null

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_drug_not_found, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected server lookup throws is caught and emits drug_not_found`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns null
        coEvery { drugMasterDao.getDrugByNdc(any(), any()) } returns null
        coEvery { drugRepository.getDrugInfoByNdc(any()) } throws RuntimeException("network")

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_drug_not_found, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected rejects ndc not in PMS expected set`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(5L) } returns StockBatchEntity(
            batchId = 5L, bucketId = "B", requestIdFromPMS = "REQ"
        )
        coEvery { stockTxnDao.getNdcsForBatch(5L) } returns listOf("ALLOWED-NDC")
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug(ndc = "OTHER-NDC")

        val vm = createViewModel(batchId = 5L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_ndc_not_in_request, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected lazy batch creation inserts when batchId zero`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockBatchDao.insert(any()) } returns 99L

        val vm = createViewModel(batchId = 0L, bucketId = "BK")
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        coVerify { stockBatchDao.insert(any()) }
        assertEquals("00093-0058", vm.uiState.value.activeNdc?.ndc)
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected insert returns zero emits no_active_batch`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { stockBatchDao.insert(any()) } returns 0L

        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_no_active_batch, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected insert throws causes ensureBatchCreated zero and no_active_batch`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { stockBatchDao.insert(any()) } throws RuntimeException("db")

        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_no_active_batch, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onBarcodeDetected auto-commits previous active when different ndc`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns true
        every { barcodeDecoder.decode("first") } returns barcodeData(gtin = "G1")
        every { barcodeDecoder.decode("second") } returns barcodeData(gtin = "G2")
        every { barcodeDecoder.toGtin14("G1") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("00000000000001") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("G2") } returns "00000000000002"
        every { barcodeDecoder.toGtin14("00000000000002") } returns "00000000000002"
        coEvery { drugMasterDao.getDrugByGtin("00000000000001", Region.US) } returns drug(drugId = 10L, ndc = "NDC-1")
        coEvery { drugMasterDao.getDrugByGtin("00000000000002", Region.US) } returns drug(drugId = 20L, ndc = "NDC-2")
        coEvery { drugMasterDao.getDrugIdByNdc("NDC-1", Region.US) } returns 10L
        coEvery { drugMasterDao.getDrugIdByNdc("NDC-2", Region.US) } returns 20L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("first")
        advanceUntilIdle()
        vm.onBarcodeDetected("second")
        advanceUntilIdle()

        assertEquals("NDC-2", vm.uiState.value.activeNdc?.ndc)
        // both NDC-1 (auto-commit) and NDC-2 persisted as bottle lines
        coVerify(atLeast = 2) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected same-ndc cooldown ignored`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        // second rapid same-ndc camera scan within cooldown -> ignored, bottles stay 1
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    @Test
    fun `onBtBarcodeDetected bypasses cooldown and increments same ndc`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBtBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onBtBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    // ─────────────────────────  onBarcodeDetected — expiry advisory (today 2026-02-10)  ─────────────────────────

    private val expiredOn = LocalDate.of(2026, 2, 9)

    /** A GS1 scan of drug 10 / NDC 00093-0058 whose expiry is [expiry]. */
    private fun stubScanExpiring(expiry: LocalDate) {
        stubGs1Decode(barcodeData(expiry = expiry))
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null
    }

    @Test
    fun `expired bottle shows a warning and writes nothing`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        val warning = vm.expiryWarning.value!!
        assertEquals(ExpiryReason.Expired, warning.reason)
        assertEquals(ExpiryFlow.INVENTORY, warning.flow)
        assertFalse(warning.isBlocking)
        assertEquals("LOT1", warning.card.lotNumber)
        assertNull(vm.uiState.value.activeNdc)
        coVerify(exactly = 0) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
        coVerify(exactly = 0) { stockTxnDao.insertIgnore(any()) }
        job.cancel()
    }

    @Test
    fun `cancel on the first scan of a session creates no batch`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        val vm = createViewModel(batchId = 0L, bucketId = "BK")
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onExpiryReject()
        advanceUntilIdle()

        assertNull(vm.expiryWarning.value)
        coVerify(exactly = 0) { stockBatchDao.insert(any()) }
        coVerify(exactly = 0) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
    }

    @Test
    fun `proceed persists exactly like a normal scan`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        coEvery { stockBatchDao.insert(any()) } returns 99L
        val vm = createViewModel(batchId = 0L, bucketId = "BK")
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onExpiryProceed()
        advanceUntilIdle()

        assertNull(vm.expiryWarning.value)
        assertEquals("00093-0058", vm.uiState.value.activeNdc?.ndc)
        assertEquals("02-09-2026", vm.uiState.value.activeNdc?.expiry)
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        coVerify(exactly = 1) { stockBatchDao.insert(any()) }
        coVerify(exactly = 1) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
        job.cancel()
    }

    @Test
    fun `cancel keeps the previous active NDC`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns true
        every { barcodeDecoder.decode("first") } returns barcodeData(gtin = "G1")
        every { barcodeDecoder.decode("second") } returns barcodeData(gtin = "G2", expiry = expiredOn)
        every { barcodeDecoder.toGtin14("G1") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("00000000000001") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("G2") } returns "00000000000002"
        every { barcodeDecoder.toGtin14("00000000000002") } returns "00000000000002"
        coEvery { drugMasterDao.getDrugByGtin("00000000000001", Region.US) } returns drug(drugId = 10L, ndc = "NDC-1")
        coEvery { drugMasterDao.getDrugByGtin("00000000000002", Region.US) } returns drug(drugId = 20L, ndc = "NDC-2")
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("first")
        advanceUntilIdle()
        vm.onBarcodeDetected("second")
        advanceUntilIdle()
        vm.onExpiryReject()
        advanceUntilIdle()

        assertEquals("NDC-1", vm.uiState.value.activeNdc?.ndc)
        // Only the first scan's line: NDC-1 was not auto-committed again and NDC-2 never written.
        coVerify(exactly = 1) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
        job.cancel()
    }

    @Test
    fun `proceed with another NDC active auto-commits it and activates the new one`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns true
        every { barcodeDecoder.decode("first") } returns barcodeData(gtin = "G1")
        every { barcodeDecoder.decode("second") } returns barcodeData(gtin = "G2", expiry = expiredOn)
        every { barcodeDecoder.toGtin14("G1") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("00000000000001") } returns "00000000000001"
        every { barcodeDecoder.toGtin14("G2") } returns "00000000000002"
        every { barcodeDecoder.toGtin14("00000000000002") } returns "00000000000002"
        coEvery { drugMasterDao.getDrugByGtin("00000000000001", Region.US) } returns drug(drugId = 10L, ndc = "NDC-1")
        coEvery { drugMasterDao.getDrugByGtin("00000000000002", Region.US) } returns drug(drugId = 20L, ndc = "NDC-2")
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("first")
        advanceUntilIdle()
        vm.onBarcodeDetected("second")
        advanceUntilIdle()
        vm.onExpiryProceed()
        advanceUntilIdle()

        assertEquals("NDC-2", vm.uiState.value.activeNdc?.ndc)
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        // The DAO mock finds no existing line, so NDC-1's auto-commit shows up as a second insert of its line.
        coVerify(exactly = 2) { stockBottleInfoDao.insert(match<StockBottleInfoEntity> { it.expNo == "01-15-2030" }) }
        coVerify(exactly = 1) { stockBottleInfoDao.insert(match<StockBottleInfoEntity> { it.expNo == "02-09-2026" }) }
        job.cancel()
    }

    @Test
    fun `same NDC re-scan is checked every time`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.onBtBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onExpiryProceed()
        advanceUntilIdle()

        vm.onBtBarcodeDetected("raw")
        advanceUntilIdle()

        assertNotNull(vm.expiryWarning.value)
        vm.onExpiryProceed()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    @Test
    fun `a read dropped by the cooldown never shows the warning`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onExpiryProceed()
        advanceUntilIdle()

        // Same camera read inside the same-NDC cooldown.
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertNull(vm.expiryWarning.value)
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    @Test
    fun `scans are ignored while an expiry warning is pending`() = runTest(testDispatcher) {
        stubScanExpiring(expiredOn)
        every { barcodeDecoder.decode("other") } returns barcodeData(gtin = "G9")
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        val pending = vm.expiryWarning.value

        vm.onBarcodeDetected("other")
        vm.onBtBarcodeDetected("other")
        advanceUntilIdle()

        assertEquals(pending, vm.expiryWarning.value)
        verify(exactly = 0) { barcodeDecoder.decode("other") }
    }

    @Test
    fun `good bottle is persisted as before`() = runTest(testDispatcher) {
        stubScanExpiring(LocalDate.of(2030, 1, 15))
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertNull(vm.expiryWarning.value)
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        coVerify(exactly = 1) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected existing sealed txn seeds bottles from prev count`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns stockTxn()
        coEvery {
            stockBottleInfoDao.findSealedLine(any(), any(), any())
        } returns bottleLine(bottleQty = 4)

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(5, vm.uiState.value.activeNdc?.bottles) // 4 + 1
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected saves expiry as MM-dd-yyyy`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns stockTxn()
        coEvery { stockBottleInfoDao.findSealedLine(any(), any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals("01-15-2030", vm.uiState.value.activeNdc?.expiry)
        coVerify { stockBottleInfoDao.findSealedLine(100L, "LOT1", "01-15-2030") }
        job.cancel()
    }

    @Test
    fun `onBarcodeDetected scan failed when decoder throws`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } throws RuntimeException("boom")

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_scan_failed, vm.errorMessage.value?.messageResId)
    }

    // ─────────────────────────  persistActive branches  ─────────────────────────

    @Test
    fun `persistActive update path when existing txn found via onAdd`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        // No bottle line on scan (insert), then an existing line on onAdd flush (update).
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returnsMany listOf(null, stockTxn())
        coEvery {
            stockBottleInfoDao.findSealedLine(any(), any(), any())
        } returnsMany listOf(null, bottleLine())

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onAdd()
        advanceUntilIdle()

        coVerify { stockBottleInfoDao.update(any()) }
        assertNull(vm.uiState.value.activeNdc)
        job.cancel()
    }

    @Test
    fun `persistActive drug_not_found when drugId null`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        // drugId lookup returns null in persistActive
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_drug_not_found, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `persistActive save_failed when dao throws`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null
        coEvery { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) } throws RuntimeException("db")

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_save_failed, vm.errorMessage.value?.messageResId)
    }

    // ─────────────────────────  clearErrorMessage  ─────────────────────────

    @Test
    fun `clearErrorMessage resets error`() = runTest(testDispatcher) {
        every { barcodeDecoder.isGs1Barcode(any()) } returns false
        every { barcodeDecoder.toGtin14(any()) } returns null
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onBarcodeDetected("AB")
        advanceUntilIdle()
        assertNotNull(vm.errorMessage.value)

        vm.clearErrorMessage()
        assertNull(vm.errorMessage.value)
    }

    // ─────────────────────────  increment / decrement / schedulePersist  ─────────────────────────

    @Test
    fun `increment with null active returns no-op`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.increment()
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeNdc)
    }

    @Test
    fun `decrement with null active returns no-op`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.decrement()
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeNdc)
    }

    @Test
    fun `increment then decrement debounced persist fires after delay`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        vm.increment() // bottles 1 -> 2
        vm.increment() // 2 -> 3
        // uiState is a combined flow — advance so it reflects the latest _activeNdc.
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.activeNdc?.bottles)

        // decrement floors at 1
        vm.decrement() // 3 -> 2
        vm.decrement() // 2 -> 1
        vm.decrement() // stays 1 (coerceAtLeast 1)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    // Scan inserts a 1-bottle sealed line; the NDC has 40 open pills, so decrement may reach 0.
    private fun stubSealedLineWithOpenPills(sealedLine: StockBottleInfoEntity) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns stockTxn()
        coEvery { stockBottleInfoDao.getByBatchId(7L) } returns listOf(
            StockBottleInfoDto(2, 10L, "Aspirin", "00093-0058", null, null, 0, 40, 100)
        )
        // Scan lookup and scan persist find nothing; the decrement persist finds the new line.
        coEvery { stockBottleInfoDao.findSealedLine(any(), any(), any()) } returnsMany listOf(null, null, sealedLine)
    }

    @Test
    fun `decrement to 0 bottles deletes the sealed line when it has no loose pills`() = runTest(testDispatcher) {
        stubSealedLineWithOpenPills(bottleLine(bottleId = 1L, bottleQty = 1))

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.decrement() // 1 -> 0 (open pills allow 0)
        advanceUntilIdle()

        coVerify { stockBottleInfoDao.delete(1L) }
        coVerify(exactly = 0) { stockBottleInfoDao.update(any()) }
        job.cancel()
    }

    @get:Rule
    val photoFolder = TemporaryFolder()

    @Test
    fun `deleting an empty sealed line also removes its reason and controlled photos`() = runTest(testDispatcher) {
        val reasonPhoto = photoFolder.newFile("reason_evidence_1.jpg")
        val controlledPhoto = photoFolder.newFile("controlled_1.jpg")
        stubSealedLineWithOpenPills(
            bottleLine(bottleId = 1L, bottleQty = 1).copy(
                reasonCasesJson = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("INV_BROKEN", 2)), reasonPhoto.absolutePath),
                controlledImagePaths = listOf(controlledPhoto.absolutePath),
            )
        )

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.decrement()
        advanceUntilIdle()

        assertFalse(reasonPhoto.exists())
        assertFalse(controlledPhoto.exists())
        job.cancel()
    }

    private fun TestScope.activeNdcWithPhotoLine(reasonPhoto: java.io.File, controlledPhoto: java.io.File): StockCountViewModel {
        stubSealedLineWithOpenPills(bottleLine(bottleId = 1L, bottleQty = 1))
        coEvery { stockBottleInfoDao.getByBatchId(7L) } returns listOf(
            StockBottleInfoDto(
                bottleId = 5L, drugId = 10L, drugName = "Aspirin", ndc = "00093-0058", lotNo = "LOT1", expiry = null,
                bottleQty = 1, looseQty = 0, packageQty = 100,
                imagePaths = listOf(controlledPhoto.absolutePath),
                reasonCasesJson = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("INV_BROKEN", 2)), reasonPhoto.absolutePath),
            )
        )
        coEvery { stockBottleInfoDao.getById(5L) } returns bottleLine(bottleId = 5L, bottleQty = 1)
        val vm = createViewModel(batchId = 7L)
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `batch edit removing a line also removes its reason and controlled photos`() = runTest(testDispatcher) {
        val reasonPhoto = photoFolder.newFile("reason_evidence_2.jpg")
        val controlledPhoto = photoFolder.newFile("controlled_2.jpg")
        val vm = activeNdcWithPhotoLine(reasonPhoto, controlledPhoto)

        vm.saveEditDetails(emptyList(), emptyList())
        advanceUntilIdle()

        assertFalse(reasonPhoto.exists())
        assertFalse(controlledPhoto.exists())
    }

    @Test
    fun `batch edit setting a line to zero also removes its reason and controlled photos`() = runTest(testDispatcher) {
        val reasonPhoto = photoFolder.newFile("reason_evidence_3.jpg")
        val controlledPhoto = photoFolder.newFile("controlled_3.jpg")
        val vm = activeNdcWithPhotoLine(reasonPhoto, controlledPhoto)

        vm.saveEditDetails(listOf(EditBatchRow(5L, "LOT1", "01-15-2030", 0)), emptyList())
        advanceUntilIdle()

        assertFalse(reasonPhoto.exists())
        assertFalse(controlledPhoto.exists())
    }

    @Test
    fun `decrement to 0 bottles keeps a line that still has loose pills`() = runTest(testDispatcher) {
        stubSealedLineWithOpenPills(bottleLine(bottleId = 1L, bottleQty = 1).copy(looseQty = 10))

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.decrement()
        advanceUntilIdle()

        coVerify { stockBottleInfoDao.update(match { it.bottleId == 1L && it.bottleQty == 0 }) }
        coVerify(exactly = 0) { stockBottleInfoDao.delete(any()) }
        job.cancel()
    }

    // ─────────────────────────  onRecentRowTapped  ─────────────────────────

    @Test
    fun `onRecentRowTapped batchId zero returns`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()
        vm.onRecentRowTapped(RecentBatchRow("NDC", "name", 5, 1))
        advanceUntilIdle()
        coVerify(exactly = 0) { stockBottleInfoDao.getByBatchId(any()) }
    }

    @Test
    fun `onRecentRowTapped txn null returns without activating`() = runTest(testDispatcher) {
        // No bottle lines for this ndc → buildActiveTotals returns null → nothing activates.
        coEvery { stockBottleInfoDao.getByBatchId(7L) } returns emptyList()
        coEvery { drugMasterDao.getDrugByNdc("NDC", Region.US) } returns drug(ndc = "NDC")

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onRecentRowTapped(RecentBatchRow("NDC", "name", 5, 1))
        advanceUntilIdle()

        assertNull(vm.uiState.value.activeNdc)
        job.cancel()
    }

    @Test
    fun `onRecentRowTapped drug null returns`() = runTest(testDispatcher) {
        coEvery { drugMasterDao.getDrugByNdc("NDC", Region.US) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onRecentRowTapped(RecentBatchRow("NDC", "name", 5, 1))
        advanceUntilIdle()

        assertNull(vm.uiState.value.activeNdc)
        job.cancel()
    }

    @Test
    fun `onRecentRowTapped success activates and commits current different active`() = runTest(testDispatcher) {
        // First scan to set an active NDC (different from tapped row)
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug(ndc = "ACTIVE-NDC")
        coEvery { drugMasterDao.getDrugIdByNdc("ACTIVE-NDC", Region.US) } returns 10L
        // buildActiveTotals sums this NDC's bottle lines from getByBatchId.
        coEvery { stockBottleInfoDao.getByBatchId(7L) } returns listOf(
            StockBottleInfoDto(1, 30L, "Row Drug", "ROW-NDC", "RL", "RE", 7, 0, 1)
        )
        coEvery { drugMasterDao.getDrugByNdc("ROW-NDC", Region.US) } returns drug(drugId = 30L, ndc = "ROW-NDC", drugName = "Row Drug")

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        assertEquals("ACTIVE-NDC", vm.uiState.value.activeNdc?.ndc)

        vm.onRecentRowTapped(RecentBatchRow("ROW-NDC", "Row Drug", 7, 7))
        advanceUntilIdle()

        assertEquals("ROW-NDC", vm.uiState.value.activeNdc?.ndc)
        assertEquals(7, vm.uiState.value.activeNdc?.bottles)
        job.cancel()
    }

    @Test
    fun `onRecentRowTapped catches exception`() = runTest(testDispatcher) {
        coEvery { drugMasterDao.getDrugByNdc(any(), any()) } returns drug(ndc = "NDC")
        coEvery { stockBottleInfoDao.getByBatchId(any()) } throws RuntimeException("db")

        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.onRecentRowTapped(RecentBatchRow("NDC", "name", 5, 1))
        advanceUntilIdle()
        assertNull(vm.errorMessage.value)
    }

    // ─────────────────────────  onClear  ─────────────────────────

    @Test
    fun `onClear clears active ndc`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.activeNdc)

        vm.onClear()
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeNdc)
        job.cancel()
    }

    // ─────────────────────────  onAdd  ─────────────────────────

    @Test
    fun `onAdd with null active is no-op`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.onAdd()
        advanceUntilIdle()
        coVerify(exactly = 0) { stockBottleInfoDao.insert(any<StockBottleInfoEntity>()) }
    }

    @Test
    fun `onAdd persists and clears active`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        vm.onAdd()
        advanceUntilIdle()

        assertNull(vm.uiState.value.activeNdc)
        job.cancel()
    }

    // ─────────────────────────  onScanPillsForActive  ─────────────────────────

    @Test
    fun `onScanPillsForActive with active manual batch uses empty allowlist`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        assertEquals("00093-0058", vm.uiState.value.activeNdc?.ndc)

        var readyBatch = -1L
        var readyNdcs: Set<String> = setOf("sentinel")
        vm.onScanPillsForActive { b, _, n -> readyBatch = b; readyNdcs = n }
        advanceUntilIdle()

        // A manual batch has no PMS restriction, so the pill-count flow must accept
        // any valid NDC — not just the one on the active card.
        assertEquals(7L, readyBatch)
        assertTrue(readyNdcs.isEmpty())
        job.cancel()
    }

    @Test
    fun `onScanPillsForActive with active PMS batch uses full expectedNdcs`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(5L) } returns StockBatchEntity(
            batchId = 5L, bucketId = "B", requestIdFromPMS = "REQ"
        )
        coEvery { stockTxnDao.getNdcsForBatch(5L) } returns listOf("00093-0058", "PMS-2")
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L

        val vm = createViewModel(batchId = 5L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()
        assertEquals("00093-0058", vm.uiState.value.activeNdc?.ndc)

        var readyNdcs: Set<String> = emptySet()
        vm.onScanPillsForActive { _, _, n -> readyNdcs = n }
        advanceUntilIdle()

        // An active NDC must not narrow a PMS batch down to itself — the flow still
        // accepts every NDC the request asked for.
        assertEquals(setOf("00093-0058", "PMS-2"), readyNdcs)
        job.cancel()
    }

    @Test
    fun `onScanPillsForActive no active manual batch uses empty allowlist`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        var readyNdcs: Set<String> = setOf("x")
        vm.onScanPillsForActive { _, _, n -> readyNdcs = n }
        advanceUntilIdle()

        assertTrue(readyNdcs.isEmpty())
    }

    @Test
    fun `onScanPillsForActive no active PMS batch uses expectedNdcs`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(5L) } returns StockBatchEntity(
            batchId = 5L, bucketId = "B", requestIdFromPMS = "REQ"
        )
        coEvery { stockTxnDao.getNdcsForBatch(5L) } returns listOf("PMS-1", "PMS-2")
        val vm = createViewModel(batchId = 5L)
        advanceUntilIdle()

        var readyNdcs: Set<String> = emptySet()
        vm.onScanPillsForActive { _, _, n -> readyNdcs = n }
        advanceUntilIdle()

        assertEquals(setOf("PMS-1", "PMS-2"), readyNdcs)
    }

    @Test
    fun `onScanPillsForActive batchId zero passes through zero without error`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        var readyBatch = -1L
        var called = false
        vm.onScanPillsForActive { b, _, _ -> readyBatch = b; called = true }
        advanceUntilIdle()

        // No batch exists yet — SCAN PILLS must not create one merely by being
        // tapped. batchId=0L is passed through as-is (the same sentinel
        // onBarcodeDetected treats as "not yet created"); the loose count
        // creates the real batch when it is saved.
        assertTrue(called)
        assertEquals(0L, readyBatch)
        assertNull(vm.errorMessage.value)
        coVerify(exactly = 0) { stockBatchDao.insert(any()) }
    }

    @Test
    fun `onScanPillsForActive does not create a batch merely from being called`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        vm.onScanPillsForActive { _, _, _ -> }
        advanceUntilIdle()

        coVerify(exactly = 0) { stockBatchDao.insert(any()) }
    }

    @Test
    fun `onScanPillsForActive catches exception emits scan_failed`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()

        vm.onScanPillsForActive { _, _, _ -> throw RuntimeException("navigation") }
        advanceUntilIdle()

        assertEquals(R.string.batch_stock_count_scan_failed, vm.errorMessage.value?.messageResId)
    }

    @Test
    fun `onScanPillsForActive passes the bucket picked for a new batch`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L, bucketId = "B2")
        advanceUntilIdle()

        var readyBucket: String? = null
        vm.onScanPillsForActive { _, bucket, _ -> readyBucket = bucket }
        advanceUntilIdle()

        // The loose count creates the batch, so it needs the bucket the user picked.
        assertEquals("B2", readyBucket)
    }

    @Test
    fun `onScanPillsForActive passes the resumed batch's bucket`() = runTest(testDispatcher) {
        coEvery { stockBatchDao.getById(5L) } returns StockBatchEntity(batchId = 5L, bucketId = "B5")
        val vm = createViewModel(batchId = 5L)
        advanceUntilIdle()

        var readyBucket: String? = null
        vm.onScanPillsForActive { _, bucket, _ -> readyBucket = bucket }
        advanceUntilIdle()

        assertEquals("B5", readyBucket)
    }

    // ─────────────────────────  adoptBatchId  ─────────────────────────

    @Test
    fun `adoptBatchId binds Recent Counts to the batch the loose count saved`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 0L, bucketId = "B2")
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.adoptBatchId(9L)
        advanceUntilIdle()

        verify { stockBottleInfoDao.observeByBatchId(9L) }
        job.cancel()
    }

    @Test
    fun `adoptBatchId keeps a batch that is already bound`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.adoptBatchId(9L)
        advanceUntilIdle()

        verify(exactly = 0) { stockBottleInfoDao.observeByBatchId(9L) }
        job.cancel()
    }

    // ─────────────────────────  end count  ─────────────────────────

    @Test
    fun `requestEndCount shows dialog`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.requestEndCount()
        assertTrue(vm.showEndCountDialog.value)
    }

    @Test
    fun `dismissEndCount hides dialog`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        advanceUntilIdle()
        vm.requestEndCount()
        vm.dismissEndCount()
        assertFalse(vm.showEndCountDialog.value)
    }

    @Test
    fun `confirmEndCount no committed ndc does nothing but ends batch`() = runTest(testDispatcher) {
        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.confirmEndCount()
        advanceUntilIdle()

        coVerify(exactly = 0) { stockBatchDao.markAsCompleted(any(), any()) }
        assertTrue(vm.batchEnded.value)
        assertFalse(vm.showEndCountDialog.value)
        job.cancel()
    }

    @Test
    fun `confirmEndCount committed ndc marks completed updates note and resends when connected`() = runTest(testDispatcher) {
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(
            listOf(StockBottleInfoDto(1, 10L, "Aspirin", "NDC-A", "L", "E", 1, 0, 5))
        )
        connectionState.value = true

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.confirmEndCount("a note")
        advanceUntilIdle()

        coVerify { stockBatchDao.markAsCompleted(7L, any()) }
        coVerify { stockBatchDao.updateNote(7L, "a note", any()) }
        coVerify { stockHl7Repository.sendPendingBatches(firstSendBatchId = 7L) }
        assertTrue(vm.batchEnded.value)
        // Note text never reaches the audit log, only whether there was one and its length.
        verify { auditLogger.logOutsideTour(BatchCompleted(batchId = 7L, ndcCount = 1, totalPills = vm.uiState.value.totalPills, noteLength = 6)) }
        job.cancel()
    }

    @Test
    fun `confirmEndCount blank note skips updateNote and disconnected skips resend`() = runTest(testDispatcher) {
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(
            listOf(StockBottleInfoDto(1, 10L, "Aspirin", "NDC-A", "L", "E", 1, 0, 5))
        )
        connectionState.value = false

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.confirmEndCount("   ")
        advanceUntilIdle()

        coVerify { stockBatchDao.markAsCompleted(7L, any()) }
        coVerify(exactly = 0) { stockBatchDao.updateNote(any(), any(), any()) }
        coVerify(exactly = 0) { stockHl7Repository.sendPendingBatches(any()) }
        job.cancel()
    }

    @Test
    fun `confirmEndCount catches exception but still ends batch`() = runTest(testDispatcher) {
        every { stockBottleInfoDao.observeByBatchId(7L) } returns flowOf(
            listOf(StockBottleInfoDto(1, 10L, "Aspirin", "NDC-A", "L", "E", 1, 0, 5))
        )
        coEvery { stockBatchDao.markAsCompleted(7L, any()) } throws RuntimeException("db")

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.confirmEndCount()
        advanceUntilIdle()

        assertTrue(vm.batchEnded.value)
        assertFalse(vm.showEndCountDialog.value)
        job.cancel()
    }

    @Test
    fun `confirmEndCount with batchId zero sets batchEnded but skips markAsCompleted`() = runTest(testDispatcher) {
        // batchId=0 → hasCommittedNdc=false → skips markAsCompleted
        // finally block always sets batchEnded=true regardless
        val vm = createViewModel(batchId = 0L)
        advanceUntilIdle()

        vm.confirmEndCount()
        advanceUntilIdle()

        assertTrue(vm.batchEnded.value)
        coVerify(exactly = 0) { stockBatchDao.markAsCompleted(any(), any()) }
    }

    // ─────────────────────────  batch operator name  ─────────────────────────

    @Test
    fun `a scanned line writes the operator name onto the batch`() = runTest(testDispatcher) {
        stubGs1Decode()
        coEvery { drugMasterDao.getDrugByGtin(any(), any()) } returns drug()
        coEvery { drugMasterDao.getDrugIdByNdc(any(), any()) } returns 10L
        coEvery { stockTxnDao.findByDrugInBatch(any(), any()) } returns null
        coEvery { stockBottleInfoDao.findSealedLine(any(), any(), any()) } returns null
        coEvery { operatorNameProvider() } returns OperatorName("Bruce", "Wayne")

        val vm = createViewModel(batchId = 7L)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onBarcodeDetected("raw")
        advanceUntilIdle()

        coVerify { stockTxnDao.updateBatchUserName(any(), "Wayne, Bruce") } // Region.US → "Family, Given"
        job.cancel()
    }

    // ─────────────────────────── grayscale for the barcode analyzer ───────────────────────────

    @Test
    fun `isGrayscaleImage is true when PreferenceHelper says grayscale`() = runTest {
        every { preferenceHelper.isGrayscaleImage() } returns true

        assertTrue(createViewModel().isGrayscaleImage())
    }

    @Test
    fun `isGrayscaleImage is false when PreferenceHelper says colour`() = runTest {
        every { preferenceHelper.isGrayscaleImage() } returns false

        assertFalse(createViewModel().isGrayscaleImage())
    }
}
