package com.dispensesure.retail.core.room

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dispensesure.retail.core.room.models.DispenseCountEntity
import com.dispensesure.retail.core.room.models.DispenseTxnEntity
import com.dispensesure.retail.core.room.models.StockBatchEntity
import com.dispensesure.retail.core.room.models.StockBottleInfoEntity
import com.dispensesure.retail.core.room.models.StockTxnEntity
import com.dispensesure.retail.core.room.models.enums.CountStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdatedAtTriggersTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).addCallback(UpdatedAtTriggers.callback).allowMainThreadQueries().build()

        db.dispenseTxnDao().insertIgnore(DispenseTxnEntity(txnId = 1L, status = CountStatus.COMPLETED))
        db.stockBatchDao().insert(StockBatchEntity(batchId = 1L))
        db.stockTxnDao().insertIgnore(StockTxnEntity(txnId = 1L, batchId = 1L))
        db.stockBottleInfoDao().insert(StockBottleInfoEntity(bottleId = 1L, stockTxnId = 1L, batchId = 1L))
        db.dispenseCountDao().insert(DispenseCountEntity(countId = 1L, txnId = 1L, pillCount = 5))
        resetParents()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // Updates on dispense_txn / stock_batch fire no triggers, so this is a clean baseline.
    private fun resetParents() {
        exec("UPDATE dispense_txn SET updatedAt = 1")
        exec("UPDATE stock_batch SET updatedAt = 1")
    }

    private fun exec(sql: String) = db.openHelper.writableDatabase.execSQL(sql)

    private fun scalar(sql: String): Long =
        db.openHelper.writableDatabase.query(sql).use { it.moveToFirst(); it.getLong(0) }

    private fun txnUpdatedAt() = scalar("SELECT updatedAt FROM dispense_txn WHERE txnId = 1")
    private fun batchUpdatedAt() = scalar("SELECT updatedAt FROM stock_batch WHERE batchId = 1")

    // ───────────── dispense_count -> dispense_txn ─────────────

    @Test
    fun `dispense_count insert bumps parent txn`() = runTest {
        db.dispenseCountDao().insert(DispenseCountEntity(txnId = 1L, pillCount = 1))
        assertTrue(txnUpdatedAt() > 1L)
    }

    @Test
    fun `dispense_count update bumps parent txn`() {
        exec("UPDATE dispense_count SET pillCount = 9 WHERE countId = 1")
        assertTrue(txnUpdatedAt() > 1L)
    }

    @Test
    fun `dispense_count delete bumps parent txn`() = runTest {
        db.dispenseCountDao().hardDelete(1L)
        assertTrue(txnUpdatedAt() > 1L)
    }

    // ───────────── stock_txn -> stock_batch ─────────────

    @Test
    fun `stock_txn insert bumps batch`() = runTest {
        db.stockTxnDao().insertIgnore(StockTxnEntity(txnId = 2L, batchId = 1L))
        assertTrue(batchUpdatedAt() > 1L)
    }

    @Test
    fun `stock_txn update bumps batch`() = runTest {
        db.stockTxnDao().softDelete(1L)
        assertTrue(batchUpdatedAt() > 1L)
    }

    @Test
    fun `stock_txn delete bumps batch`() {
        exec("DELETE FROM stock_bottle_info")
        resetParents()
        exec("DELETE FROM stock_txn WHERE txnId = 1")
        assertTrue(batchUpdatedAt() > 1L)
    }

    @Test
    fun `stock_txn with null batchId does not throw or bump`() = runTest {
        db.stockTxnDao().insertIgnore(StockTxnEntity(txnId = 3L, batchId = null))
        assertEquals(1L, batchUpdatedAt())
    }

    // ───────────── stock_bottle_info -> stock_batch (via stock_txn) ─────────────

    @Test
    fun `bottle insert bumps batch`() = runTest {
        db.stockBottleInfoDao().insert(StockBottleInfoEntity(stockTxnId = 1L, batchId = 1L))
        assertTrue(batchUpdatedAt() > 1L)
    }

    @Test
    fun `bottle update bumps batch`() {
        exec("UPDATE stock_bottle_info SET bottleQty = 3 WHERE bottleId = 1")
        assertTrue(batchUpdatedAt() > 1L)
    }

    @Test
    fun `bottle delete bumps batch`() = runTest {
        db.stockBottleInfoDao().delete(1L)
        assertTrue(batchUpdatedAt() > 1L)
    }

    // ───────────── sync bookkeeping never bumps ─────────────

    @Test
    fun `sync and progress writes leave batch updatedAt unchanged`() = runTest {
        val dao = db.stockBatchDao()
        dao.markBatchSynced(1L)
        dao.setTotalChunks(1L, 4)
        dao.markChunkAcked(1L, 2)
        db.stockTxnDao().updateBatchUserName(1L, "Op")
        assertEquals(1L, batchUpdatedAt())
    }

    @Test
    fun `markTxnSynced leaves txn updatedAt unchanged`() = runTest {
        db.dispenseTxnDao().markTxnSynced(1L)
        assertEquals(1L, txnUpdatedAt())
    }

    // ───────────── installation ─────────────

    @Test
    fun `nine triggers exist and install is idempotent`() {
        val sql = "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'trg_%'"
        assertEquals(9L, scalar(sql))
        UpdatedAtTriggers.install(db.openHelper.writableDatabase)
        assertEquals(9L, scalar(sql))
    }

    @Test
    fun `bulk deletes still work with triggers present`() = runTest {
        db.stockBottleInfoDao().deleteAll()
        db.stockTxnDao().deleteAll()
        db.stockBatchDao().deleteAll()
        assertEquals(0L, scalar("SELECT COUNT(*) FROM stock_txn"))
    }
}
