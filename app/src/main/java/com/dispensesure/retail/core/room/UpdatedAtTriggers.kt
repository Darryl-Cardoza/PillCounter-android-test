package com.dispensesure.retail.core.room

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * SQLite triggers that bump a parent's `updatedAt` when its child rows change:
 * `dispense_count` -> `dispense_txn`, and `stock_txn` / `stock_bottle_info` -> `stock_batch`.
 * Created with IF NOT EXISTS on every open, so fresh installs and wiped DBs both get them.
 */
object UpdatedAtTriggers {

    // Epoch millis from SQLite's clock; both 'now' calls in one statement give the same instant.
    private const val NOW_MILLIS =
        "CAST(strftime('%s','now') AS INTEGER) * 1000 + CAST(substr(strftime('%f','now'), 4) AS INTEGER)"

    private const val BATCH_OF_NEW_STOCK_TXN = "(SELECT batchId FROM stock_txn WHERE txnId = NEW.stockTxnId)"
    private const val BATCH_OF_OLD_STOCK_TXN = "(SELECT batchId FROM stock_txn WHERE txnId = OLD.stockTxnId)"

    private fun trigger(name: String, event: String, table: String, bump: String) =
        "CREATE TRIGGER IF NOT EXISTS $name AFTER $event ON $table BEGIN $bump; END"

    private fun bumpTxn(ref: String) =
        "UPDATE dispense_txn SET updatedAt = $NOW_MILLIS WHERE txnId = $ref.txnId"

    private fun bumpBatch(batchId: String) =
        "UPDATE stock_batch SET updatedAt = $NOW_MILLIS WHERE batchId = $batchId"

    val statements: List<String> = listOf(
        trigger("trg_dispense_count_ai", "INSERT", "dispense_count", bumpTxn("NEW")),
        trigger("trg_dispense_count_au", "UPDATE", "dispense_count", bumpTxn("NEW")),
        trigger("trg_dispense_count_ad", "DELETE", "dispense_count", bumpTxn("OLD")),
        trigger("trg_stock_txn_ai", "INSERT", "stock_txn", bumpBatch("NEW.batchId")),
        trigger("trg_stock_txn_au", "UPDATE", "stock_txn", bumpBatch("NEW.batchId")),
        trigger("trg_stock_txn_ad", "DELETE", "stock_txn", bumpBatch("OLD.batchId")),
        trigger("trg_stock_bottle_info_ai", "INSERT", "stock_bottle_info", bumpBatch(BATCH_OF_NEW_STOCK_TXN)),
        trigger("trg_stock_bottle_info_au", "UPDATE", "stock_bottle_info", bumpBatch(BATCH_OF_NEW_STOCK_TXN)),
        trigger("trg_stock_bottle_info_ad", "DELETE", "stock_bottle_info", bumpBatch(BATCH_OF_OLD_STOCK_TXN)),
    )

    fun install(db: SupportSQLiteDatabase) {
        statements.forEach { db.execSQL(it) }
    }

    val callback = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            install(db)
        }
    }
}
