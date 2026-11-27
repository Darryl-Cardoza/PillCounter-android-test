package com.dispensesure.retail.feature.stockCount.data

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dispensesure.retail.core.analytics.collect.CountDurationTracker
import com.dispensesure.retail.core.events.DomainEvent
import com.dispensesure.retail.core.events.DomainEventBus
import com.dispensesure.retail.core.faceAuth.data.OperatorName
import com.dispensesure.retail.core.faceAuth.data.OperatorNameProvider
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.region.RegionProvider
import com.dispensesure.retail.core.room.AppDatabase
import com.dispensesure.retail.core.room.models.DrugMasterEntity
import com.dispensesure.retail.core.room.models.StockBatchEntity
import com.dispensesure.retail.core.room.models.StockBottleInfoEntity
import com.dispensesure.retail.core.room.models.StockTxnEntity
import com.dispensesure.retail.core.room.models.enums.BatchStatus
import com.dispensesure.retail.core.room.models.enums.CountStatus
import com.dispensesure.retail.core.utils.common.HelperFunctions
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StockCountRepositoryTest {

    private val regionProvider: RegionProvider = mockk { every { current } returns Region.US }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var repository: StockCountRepository
    private val operatorNameProvider: OperatorNameProvider = mockk()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        coEvery { operatorNameProvider() } returns OperatorName("Jane", "Doe")
        repository = StockCountRepository(
            appDatabase = db,
            stockBatchDao = db.stockBatchDao(),
            stockTxnDao = db.stockTxnDao(),
            stockBottleInfoDao = db.stockBottleInfoDao(),
            operatorNameProvider = operatorNameProvider,
            regionProvider = regionProvider,
            domainEventBus = mockk(relaxed = true),
            durationTracker = CountDurationTracker { 0L },
            context = ApplicationProvider.getApplicationContext(),
        )
    }

    @After
    fun tearDown() {
        unmockkObject(HelperFunctions)
        db.close()
    }

    /**
     * A consumer reads the announced rows back from another thread, so the event must not be
     * posted while the writing transaction is still open — it would find nothing and drop the
     * event, or count a line a rollback then discarded.
     */
    @Test
    fun `StockBottleRecorded is posted only after the transaction commits`() = runBlocking {
        seedDrugs()
        val bus = DomainEventBus()
        val seen = CompletableDeferred<StockBottleInfoEntity?>()

        val scope = CoroutineScope(Dispatchers.Default)
        val observer = scope.launch {
            bus.events.collect { event ->
                if (event is DomainEvent.StockBottleRecorded) {
                    seen.complete(db.stockBottleInfoDao().getById(event.bottleId))
                }
            }
        }
        // The bus replays nothing, so wait until the collector is actually attached.
        while (!observer.isActive) { delay(1) }
        delay(50)

        val repo = StockCountRepository(
            appDatabase = db,
            stockBatchDao = db.stockBatchDao(),
            stockTxnDao = db.stockTxnDao(),
            stockBottleInfoDao = db.stockBottleInfoDao(),
            operatorNameProvider = operatorNameProvider,
            regionProvider = regionProvider,
            domainEventBus = bus,
            durationTracker = CountDurationTracker { 0L },
            context = ApplicationProvider.getApplicationContext(),
        )

        repo.commitLooseCount(
            batchId = 0L,
            bucketId = null,
            drugId = 100L,
            lotNumber = null,
            expirationDate = null,
            serialNumber = null,
            loosePills = 7,
            controlledImagePaths = null,
        )

        val row = withTimeout(5_000) { seen.await() }
        observer.cancel()

        assertNotNull("the committed bottle row must be readable when the event fires", row)
        assertEquals(7, row?.looseQty)
    }

    private suspend fun seedDrugs() {
        db.drugMasterDao().insertIgnore(DrugMasterEntity(drugId = 100L, drugName = "Aspirin", ndc = "111", packageQty = 30))
        db.drugMasterDao().insertIgnore(DrugMasterEntity(drugId = 200L, drugName = "Ibuprofen", ndc = "222", packageQty = 60))
    }

    private suspend fun commit(
        batchId: Long = 0L,
        bucketId: String? = "B2",
        drugId: Long = 100L,
        loosePills: Int = 12,
        controlledImagePaths: List<String>? = null,
    ) = commitResult(batchId, bucketId, drugId, loosePills, controlledImagePaths).batchId

    private suspend fun commitResult(
        batchId: Long = 0L,
        bucketId: String? = "B2",
        drugId: Long = 100L,
        loosePills: Int = 12,
        controlledImagePaths: List<String>? = null,
        reasonCases: List<ReasonCaseEntry> = emptyList(),
        evidencePath: String? = null,
    ) = repository.commitLooseCount(
        batchId = batchId,
        bucketId = bucketId,
        drugId = drugId,
        lotNumber = "L1",
        expirationDate = "12-31-2027",
        serialNumber = "S1",
        loosePills = loosePills,
        controlledImagePaths = controlledImagePaths,
        reasonCases = reasonCases,
        evidencePath = evidencePath,
    )

    // ───────────────────────── commitLooseCount ─────────────────────────

    @Test
    fun `a count with no batch creates one in the picked bucket`() = runTest {
        seedDrugs()

        val savedBatchId = commit(batchId = 0L, bucketId = "B2")

        val batch = db.stockBatchDao().getById(savedBatchId)!!
        assertEquals("B2", batch.bucketId)
        assertEquals(BatchStatus.INPROGRESS, batch.status)
        assertEquals(1, batch.totalNdcs)
        assertEquals("Doe, Jane", batch.userName) // Region.US → "Family, Given"
        val header = db.stockTxnDao().findByDrugInBatch(savedBatchId, 100L)!!
        assertEquals("B2", header.bucketId)
        assertEquals(CountStatus.COMPLETED, header.status)
    }

    @Test
    fun `the saved line holds only loose pills and the scanned bottle`() = runTest {
        seedDrugs()

        val savedBatchId = commit(loosePills = 12)

        val header = db.stockTxnDao().findByDrugInBatch(savedBatchId, 100L)!!
        val savedLine = db.stockBottleInfoDao().getByBatchId(savedBatchId).single()
        val lineEntity = db.stockBottleInfoDao().getById(savedLine.bottleId)!!
        assertEquals(header.txnId, lineEntity.stockTxnId)
        assertEquals(0, lineEntity.bottleQty)
        assertEquals(12, lineEntity.looseQty)
        assertEquals("L1", lineEntity.lotNo)
        assertEquals("12-31-2027", lineEntity.expNo)
        assertEquals("S1", lineEntity.serialNo)
        assertNull(lineEntity.controlledImagePaths)
    }

    @Test
    fun `a count for a known batch is saved into it`() = runTest {
        seedDrugs()
        db.stockBatchDao().insert(StockBatchEntity(batchId = 5L, bucketId = "B5"))

        val savedBatchId = commit(batchId = 5L)

        assertEquals(5L, savedBatchId)
        assertEquals(1L, db.stockBatchDao().getActiveCount())
    }

    @Test
    fun `a drug already in the batch gets a new line on its header`() = runTest {
        seedDrugs()
        db.stockBatchDao().insert(StockBatchEntity(batchId = 5L))
        db.stockTxnDao().insertIgnore(StockTxnEntity(txnId = 3L, drugId = 100L, batchId = 5L, status = CountStatus.PARTIAL))
        db.stockBottleInfoDao().insert(StockBottleInfoEntity(stockTxnId = 3L, batchId = 5L, bottleQty = 2))

        commit(batchId = 5L, drugId = 100L)

        assertEquals(1, db.stockTxnDao().getByBatchId(5L).size)
        val savedLines = db.stockBottleInfoDao().getByBatchId(5L)
        assertEquals(2, savedLines.size)
        val looseLine = db.stockBottleInfoDao().getById(savedLines.first { line -> line.looseQty == 12 }.bottleId)!!
        assertEquals(3L, looseLine.stockTxnId)
        assertEquals(CountStatus.COMPLETED, db.stockTxnDao().getById(3L)?.status)
    }

    @Test
    fun `a drug new to the batch gets its own header`() = runTest {
        seedDrugs()
        db.stockBatchDao().insert(StockBatchEntity(batchId = 5L))
        db.stockTxnDao().insertIgnore(StockTxnEntity(txnId = 3L, drugId = 200L, batchId = 5L))

        commit(batchId = 5L, drugId = 100L, bucketId = "B2")

        assertEquals(2, db.stockTxnDao().getByBatchId(5L).size)
        val newHeader = db.stockTxnDao().findByDrugInBatch(5L, 100L)!!
        assertEquals("B2", newHeader.bucketId)
        assertEquals(CountStatus.COMPLETED, newHeader.status)
        assertEquals(2, db.stockBatchDao().getById(5L)?.totalNdcs)
    }

    @Test
    fun `controlled photo paths are saved on the line`() = runTest {
        seedDrugs()

        val savedBatchId = commit(controlledImagePaths = listOf("/photos/1.jpg", "/photos/2.jpg"))

        val savedLine = db.stockBottleInfoDao().getByBatchId(savedBatchId).single()
        assertEquals(
            listOf("/photos/1.jpg", "/photos/2.jpg"),
            db.stockBottleInfoDao().getById(savedLine.bottleId)?.controlledImagePaths,
        )
    }

    @Test
    fun `nothing is kept when a write fails`() = runTest {
        seedDrugs()

        // Drug 999 is not in drug_master, so the header insert breaks its foreign key.
        val failure = runCatching { commit(batchId = 0L, drugId = 999L) }.exceptionOrNull()

        assertNotNull(failure)
        assertEquals(0L, db.stockBatchDao().getActiveCount())
    }

    // ───────────────────────── observeCanReset ─────────────────────────

    @Test
    fun `reset is open for a count with no batch`() = runTest {
        assertTrue(repository.observeCanReset(0L).first())
    }

    @Test
    fun `reset is open while the batch is unsynced`() = runTest {
        db.stockBatchDao().insert(StockBatchEntity(batchId = 9L, isSynced = false, lastAckedChunkIndex = 0))

        assertTrue(repository.observeCanReset(9L).first())
    }

    @Test
    fun `reset closes once the batch has synced`() = runTest {
        db.stockBatchDao().insert(StockBatchEntity(batchId = 9L, isSynced = true))

        assertFalse(repository.observeCanReset(9L).first())
    }

    @Test
    fun `reset closes once the batch has acked a chunk`() = runTest {
        db.stockBatchDao().insert(StockBatchEntity(batchId = 9L, isSynced = false, lastAckedChunkIndex = 2))

        assertFalse(repository.observeCanReset(9L).first())
    }

    // ───────────────────────── deletePhotos ─────────────────────────

    @Test
    fun `deletePhotos removes the files and skips missing ones`() {
        val countPhoto = temporaryFolder.newFile("count.jpg")

        repository.deletePhotos(listOf("${temporaryFolder.root.absolutePath}/missing.jpg", countPhoto.absolutePath))

        assertFalse(countPhoto.exists())
    }

    @Test
    fun `a count with reasons stores the json with the photo path on the new line`() = runTest {
        seedDrugs()
        val cases = listOf(ReasonCaseEntry("INV_MISSING", 2), ReasonCaseEntry("INV_BROKEN", 1))

        val result = commitResult(reasonCases = cases, evidencePath = "/photos/e.jpg")

        val line = db.stockBottleInfoDao().getById(result.bottleId)!!
        assertEquals(cases, ReasonCaseCodec.decode(line.reasonCasesJson))
        assertEquals("/photos/e.jpg", ReasonCaseCodec.decodeEvidencePath(line.reasonCasesJson))
        assertEquals(12, line.looseQty)
    }

    @Test
    fun `a count with no reasons stores null`() = runTest {
        seedDrugs()

        val result = commitResult()

        assertNull(db.stockBottleInfoDao().getById(result.bottleId)!!.reasonCasesJson)
    }

    @Test
    fun `the result carries the batch and the new bottle id`() = runTest {
        seedDrugs()

        val result = commitResult()

        val line = db.stockBottleInfoDao().getById(result.bottleId)!!
        assertEquals(result.batchId, line.batchId)
    }

    @Test
    fun `saveEvidencePhoto returns a path whose file exists`() = runTest {
        val photo = temporaryFolder.newFile("evidence.jpg")
        mockkObject(HelperFunctions)
        every { HelperFunctions.saveBitmapToFile(any(), any(), any(), any(), any()) } returns photo.absolutePath
        val still: Bitmap = mockk(relaxed = true)

        val path = repository.saveEvidencePhoto(still, grayscale = true)

        assertEquals(photo.absolutePath, path)
        assertTrue(java.io.File(path).exists())
        verify { HelperFunctions.saveBitmapToFile(any(), still, any(), "transaction_details", true) }
    }

    @Test
    fun `a failed photo write throws`() = runTest {
        mockkObject(HelperFunctions)
        every { HelperFunctions.saveBitmapToFile(any(), any(), any(), any(), any()) } throws java.io.IOException("disk full")

        val failure = runCatching { repository.saveEvidencePhoto(mockk(relaxed = true), grayscale = false) }.exceptionOrNull()

        assertTrue(failure is java.io.IOException)
    }
}
