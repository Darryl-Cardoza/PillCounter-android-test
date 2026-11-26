package com.dispensesure.retail.core.room

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigrationsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `existing drugs become US after the migration`() {
        val v6Database = openV6DrugMasterDatabase()
        v6Database.insertDrug(ndc = "00093005801")

        AppDatabaseMigrations.MIGRATION_6_7.migrate(v6Database)

        v6Database.query("SELECT region FROM drug_master WHERE ndc = '00093005801'").use { cursor ->
            cursor.moveToFirst()
            assertEquals("US", cursor.getString(0))
        }
    }

    @Test
    fun `the same code can be saved once per region after the migration`() {
        val v6Database = openV6DrugMasterDatabase()
        v6Database.insertDrug(ndc = "00013285")
        AppDatabaseMigrations.MIGRATION_6_7.migrate(v6Database)

        v6Database.insertDrug(ndc = "00013285", region = "CA")

        val duplicateUsInsert = runCatching { v6Database.insertDrug(ndc = "00013285", region = "US") }
        assertEquals(SQLiteConstraintException::class, duplicateUsInsert.exceptionOrNull()?.let { it::class })
    }

    @Test
    fun `migrated drug_master matches a freshly created v7 drug_master`() {
        val v6Database = openV6DrugMasterDatabase()
        AppDatabaseMigrations.MIGRATION_6_7.migrate(v6Database)
        // The "fresh" database is built at the CURRENT schema version, so the migrated one must
        // be brought all the way up too for tables that were touched by later migrations —
        // otherwise the column comparison fails whenever a later migration alters these tables.
        // Migrations that only touch unrelated tables (e.g. 11→12 creates dispense_txn_phi) are
        // skipped here because the v6 test database does not have those tables.
        AppDatabaseMigrations.MIGRATION_8_9.migrate(v6Database)
        AppDatabaseMigrations.MIGRATION_12_13.migrate(v6Database)

        val freshV7Database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val freshV7Sqlite = freshV7Database.openHelper.writableDatabase

        assertEquals(freshV7Sqlite.columnsOf("drug_master"), v6Database.columnsOf("drug_master"))
        assertEquals(freshV7Sqlite.drugMasterIndexes(), v6Database.drugMasterIndexes())
        assertEquals(freshV7Sqlite.columnsOf("stock_batch"), v6Database.columnsOf("stock_batch"))
        freshV7Database.close()
    }

    @Test
    fun `existing batches become US after the migration`() {
        val v6Database = openV6DrugMasterDatabase()
        val batchRow = ContentValues().apply {
            put("batchId", 1L)
            put("startDateTime", 1L)
            put("status", "COMPLETED")
            put("isDeleted", 0)
            put("isSynced", 0)
            put("lastAckedChunkIndex", 0)
        }
        v6Database.insert("stock_batch", SQLiteDatabase.CONFLICT_ABORT, batchRow)

        AppDatabaseMigrations.MIGRATION_6_7.migrate(v6Database)

        v6Database.query("SELECT region FROM stock_batch WHERE batchId = 1").use { cursor ->
            cursor.moveToFirst()
            assertEquals("US", cursor.getString(0))
        }
    }

    @Test
    fun `migrated dek_versions matches a freshly created v8 dek_versions`() {
        val v7Database = openEmptyDatabase(version = 7)
        AppDatabaseMigrations.MIGRATION_7_8.migrate(v7Database)

        val freshV8Database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val freshV8Sqlite = freshV8Database.openHelper.writableDatabase

        assertEquals(freshV8Sqlite.columnsOf("dek_versions"), v7Database.columnsOf("dek_versions"))
        freshV8Database.close()
    }

    @Test
    fun `migration 8 to 9 adds the PMS order reference to stock_batch`() {
        val v8Database = openEmptyDatabase(version = 8)
        v8Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `stock_batch` (`batchId` INTEGER PRIMARY KEY NOT NULL, " +
                "`requestIdFromPMS` TEXT)"
        )

        AppDatabaseMigrations.MIGRATION_8_9.migrate(v8Database)

        val columnNames = v8Database.query("PRAGMA table_info(`stock_batch`)").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(1)) }
        }
        assertEquals(
            "migration must add orderReferenceFromPMS: $columnNames",
            true,
            "orderReferenceFromPMS" in columnNames,
        )
    }

    @Test
    fun `migrated daily_analytics matches a freshly created v10 daily_analytics`() {
        val v9Database = openEmptyDatabase(version = 9)
        AppDatabaseMigrations.MIGRATION_9_10.migrate(v9Database)

        val freshV10Database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val freshV10Sqlite = freshV10Database.openHelper.writableDatabase

        // safetyExpiredBlocked came later, in v13 → v14.
        val v10Columns = freshV10Sqlite.columnsOf("daily_analytics").filterNot { it[0] == "safetyExpiredBlocked" }.toSet()
        assertEquals(v10Columns, v9Database.columnsOf("daily_analytics"))
        assertEquals(freshV10Sqlite.columnsOf("analytics_counted"), v9Database.columnsOf("analytics_counted"))
        freshV10Database.close()
    }

    @Test
    fun `migration 12 to 13 fills stock_batch updatedAt from end time, else start time`() {
        val v12Database = openV12StockBatchDatabase()
        v12Database.insertBatch(batchId = 1L, startDateTime = 100L, endDateTime = 500L)
        v12Database.insertBatch(batchId = 2L, startDateTime = 200L, endDateTime = null)

        AppDatabaseMigrations.MIGRATION_12_13.migrate(v12Database)

        v12Database.query("SELECT batchId, updatedAt FROM stock_batch ORDER BY batchId").use { cursor ->
            val updatedAtById = buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getLong(1)) }
            assertEquals(mapOf(1L to 500L, 2L to 200L), updatedAtById)
        }
    }

    @Test
    fun `migrated stock_batch matches a freshly created v13 stock_batch`() {
        val v12Database = openV12StockBatchDatabase()
        AppDatabaseMigrations.MIGRATION_12_13.migrate(v12Database)

        val freshV13Database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val freshV13Sqlite = freshV13Database.openHelper.writableDatabase

        assertEquals(freshV13Sqlite.columnsOf("stock_batch"), v12Database.columnsOf("stock_batch"))
        freshV13Database.close()
    }

    @Test
    fun `migration 13 to 14 adds empty dosage columns and keeps existing rows`() {
        val v13Database = openV13Database()
        v13Database.execSQL(
            "INSERT INTO dispense_txn (txnId, status, isSubstitute, rxNo, isDeleted, createdAt, updatedAt, isGlovesPresent) " +
                "VALUES (7, 'PARTIAL', 0, 'RX-7', 0, 1, 1, 0)"
        )

        AppDatabaseMigrations.MIGRATION_13_14.migrate(v13Database)

        v13Database.query("SELECT rxNo, dosageStartDate, dosageEndDate FROM dispense_txn WHERE txnId = 7").use { cursor ->
            cursor.moveToFirst()
            assertEquals("RX-7", cursor.getString(0))
            assertEquals(true, cursor.isNull(1))
            assertEquals(true, cursor.isNull(2))
        }
    }

    @Test
    fun `migration 14 to 15 adds empty short fill columns and keeps existing rows`() {
        val v14Database = openV13Database()
        AppDatabaseMigrations.MIGRATION_13_14.migrate(v14Database)
        v14Database.execSQL(
            "INSERT INTO dispense_txn (txnId, status, isSubstitute, rxNo, isDeleted, createdAt, updatedAt, isGlovesPresent) " +
                "VALUES (7, 'PARTIAL', 0, 'RX-7', 0, 1, 1, 0)"
        )

        AppDatabaseMigrations.MIGRATION_14_15.migrate(v14Database)

        v14Database.query("SELECT rxNo, dispensedCount, shortFillReason FROM dispense_txn WHERE txnId = 7").use { cursor ->
            cursor.moveToFirst()
            assertEquals("RX-7", cursor.getString(0))
            assertEquals(true, cursor.isNull(1))
            assertEquals(true, cursor.isNull(2))
        }
    }

    @Test
    fun `migration 15 to 16 adds an empty reason cases column and keeps existing rows`() {
        val v15Database = openV13Database()
        AppDatabaseMigrations.MIGRATION_13_14.migrate(v15Database)
        AppDatabaseMigrations.MIGRATION_14_15.migrate(v15Database)
        v15Database.execSQL(
            "INSERT INTO dispense_txn (txnId, status, isSubstitute, rxNo, isDeleted, createdAt, updatedAt, isGlovesPresent) " +
                "VALUES (7, 'PARTIAL', 0, 'RX-7', 0, 1, 1, 0)"
        )

        AppDatabaseMigrations.MIGRATION_15_16.migrate(v15Database)

        v15Database.query("SELECT rxNo, reasonCasesJson FROM dispense_txn WHERE txnId = 7").use { cursor ->
            cursor.moveToFirst()
            assertEquals("RX-7", cursor.getString(0))
            assertEquals(true, cursor.isNull(1))
        }
    }

    @Test
    fun `migration 16 to 17 adds an empty reason cases column and keeps existing bottle rows`() {
        val v16Database = openEmptyDatabase(version = 16)
        v16Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `stock_bottle_info` (`bottleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`stockTxnId` INTEGER NOT NULL, `lotNo` TEXT, `looseQty` INTEGER)"
        )
        v16Database.execSQL("INSERT INTO stock_bottle_info (bottleId, stockTxnId, lotNo, looseQty) VALUES (5, 1, 'L5', 40)")

        AppDatabaseMigrations.MIGRATION_16_17.migrate(v16Database)

        v16Database.query("SELECT lotNo, looseQty, reasonCasesJson FROM stock_bottle_info WHERE bottleId = 5").use { cursor ->
            cursor.moveToFirst()
            assertEquals("L5", cursor.getString(0))
            assertEquals(40, cursor.getInt(1))
            assertEquals(true, cursor.isNull(2))
        }
    }

    @Test
    fun `migrated dispense_txn and daily_analytics match a freshly created v16`() {
        val v13Database = openV13Database()
        AppDatabaseMigrations.MIGRATION_13_14.migrate(v13Database)
        AppDatabaseMigrations.MIGRATION_14_15.migrate(v13Database)
        AppDatabaseMigrations.MIGRATION_15_16.migrate(v13Database)

        val freshV16Database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val freshV16Sqlite = freshV16Database.openHelper.writableDatabase

        assertEquals(freshV16Sqlite.columnsOf("dispense_txn"), v13Database.columnsOf("dispense_txn"))
        assertEquals(freshV16Sqlite.columnsOf("daily_analytics"), v13Database.columnsOf("daily_analytics"))
        freshV16Database.close()
    }

    // dispense_txn and daily_analytics exactly as schema v13 created them.
    private fun openV13Database(): SupportSQLiteDatabase {
        val v13Database = openEmptyDatabase(version = 13)
        v13Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `dispense_txn` (`txnId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`userLocalId` INTEGER, `drugId` INTEGER, `targetCount` INTEGER, `status` TEXT NOT NULL, `note` TEXT, " +
                "`isSubstitute` INTEGER NOT NULL, `rxNo` TEXT, `refillNo` TEXT, `sigDirections` TEXT, " +
                "`frequencyCode` TEXT, `refillsRemaining` INTEGER, `isDeleted` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `isComingFromHL7` INTEGER, " +
                "`isSynced` INTEGER, `isNdcVerified` INTEGER, `bucketId` TEXT, `substitutedDrugId` INTEGER, " +
                "`workflowStep` TEXT, `priority` TEXT, `isGlovesPresent` INTEGER NOT NULL, " +
                "`hazardousTrayDetected` INTEGER, `hl7MessageControlId` TEXT, `hl7SequenceNumber` TEXT, " +
                "`transactionOrderId` TEXT, `bottlesJson` TEXT, `operatorFirstName` TEXT, `operatorLastName` TEXT)"
        )
        v13Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `daily_analytics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`pharmacyUserId` TEXT NOT NULL, `terminalName` TEXT NOT NULL, `operatorId` TEXT NOT NULL, " +
                "`businessDate` TEXT NOT NULL, `region` TEXT NOT NULL, `appVersion` TEXT NOT NULL, " +
                "`timezoneOffsetMin` INTEGER NOT NULL, `uploadAttempts` INTEGER NOT NULL, `nextAttemptAt` INTEGER NOT NULL, " +
                "`dispenseNormalCount` INTEGER NOT NULL, `dispenseNormalDurationSamples` INTEGER NOT NULL, " +
                "`dispenseNormalDurationSum` INTEGER NOT NULL, `dispenseNormalDurationMin` INTEGER NOT NULL, " +
                "`dispenseNormalDurationMax` INTEGER NOT NULL, `dispenseControlledCount` INTEGER NOT NULL, " +
                "`dispenseControlledDurationSamples` INTEGER NOT NULL, `dispenseControlledDurationSum` INTEGER NOT NULL, " +
                "`dispenseControlledDurationMin` INTEGER NOT NULL, `dispenseControlledDurationMax` INTEGER NOT NULL, " +
                "`dispenseHazardousCount` INTEGER NOT NULL, `dispenseHazardousDurationSamples` INTEGER NOT NULL, " +
                "`dispenseHazardousDurationSum` INTEGER NOT NULL, `dispenseHazardousDurationMin` INTEGER NOT NULL, " +
                "`dispenseHazardousDurationMax` INTEGER NOT NULL, `inventoryCycleCount` INTEGER NOT NULL, " +
                "`inventoryCycleDurationSamples` INTEGER NOT NULL, `inventoryCycleDurationSum` INTEGER NOT NULL, " +
                "`inventoryCycleDurationMin` INTEGER NOT NULL, `inventoryCycleDurationMax` INTEGER NOT NULL, " +
                "`inventoryCycleSealedBottlesScanned` INTEGER NOT NULL, `inventoryCycleNdcs` TEXT, " +
                "`inventoryStockCount` INTEGER NOT NULL, `inventoryStockDurationSamples` INTEGER NOT NULL, " +
                "`inventoryStockDurationSum` INTEGER NOT NULL, `inventoryStockDurationMin` INTEGER NOT NULL, " +
                "`inventoryStockDurationMax` INTEGER NOT NULL, `inventoryStockSealedBottlesScanned` INTEGER NOT NULL, " +
                "`inventoryStockNdcs` TEXT, `originManualTransactions` INTEGER NOT NULL, " +
                "`originRxLabelProceeded` INTEGER NOT NULL, `originOpenPill` INTEGER NOT NULL, " +
                "`safetyDrugCodeVerified` INTEGER NOT NULL, `safetyWrongDrugBlocked` INTEGER NOT NULL, " +
                "`safetySubstituteFlagged` INTEGER NOT NULL, `expiryExpiredShown` INTEGER NOT NULL, " +
                "`expiryBeforeDosageEnd` INTEGER NOT NULL, `expiryNearShown` INTEGER NOT NULL, " +
                "`complianceGlovesDetected` INTEGER NOT NULL, `complianceGlovesNotDetected` INTEGER NOT NULL, " +
                "`complianceHazardousTrayDetected` INTEGER NOT NULL, `accuracyCountMismatch` INTEGER NOT NULL, " +
                "`accuracyVarianceAbsSum` INTEGER NOT NULL, `accuracyBackcountPerformed` INTEGER NOT NULL, " +
                "`accuracyBackcountMismatch` INTEGER NOT NULL, `accuracyRecountAttemptsSum` INTEGER NOT NULL, " +
                "`accuracyManualEntry` INTEGER NOT NULL)"
        )
        return v13Database
    }

    // stock_batch exactly as schema v11 created it (no `updatedAt`).
    private fun openV11StockBatchDatabase(): SupportSQLiteDatabase {
        val v11Database = openEmptyDatabase(version = 11)
        v11Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `stock_batch` (`batchId` INTEGER NOT NULL, `startDateTime` INTEGER NOT NULL, " +
                "`endDateTime` INTEGER, `status` TEXT NOT NULL, `isDeleted` INTEGER NOT NULL, `note` TEXT, " +
                "`bucketId` TEXT, `requestIdFromPMS` TEXT, `isSynced` INTEGER NOT NULL, " +
                "`lastAckedChunkIndex` INTEGER NOT NULL, `totalChunks` INTEGER, `totalNdcs` INTEGER, " +
                "`userName` TEXT, `region` TEXT NOT NULL, `orderReferenceFromPMS` TEXT, PRIMARY KEY(`batchId`))"
        )
        return v11Database
    }

    // stock_batch as schema v12 creates it — same structure as v11 (no `updatedAt`; that is added in 12→13).
    private fun openV12StockBatchDatabase(): SupportSQLiteDatabase {
        val v12Database = openEmptyDatabase(version = 12)
        v12Database.execSQL(
            "CREATE TABLE IF NOT EXISTS `stock_batch` (`batchId` INTEGER NOT NULL, `startDateTime` INTEGER NOT NULL, " +
                "`endDateTime` INTEGER, `status` TEXT NOT NULL, `isDeleted` INTEGER NOT NULL, `note` TEXT, " +
                "`bucketId` TEXT, `requestIdFromPMS` TEXT, `isSynced` INTEGER NOT NULL, " +
                "`lastAckedChunkIndex` INTEGER NOT NULL, `totalChunks` INTEGER, `totalNdcs` INTEGER, " +
                "`userName` TEXT, `region` TEXT NOT NULL, `orderReferenceFromPMS` TEXT, PRIMARY KEY(`batchId`))"
        )
        return v12Database
    }

    private fun SupportSQLiteDatabase.insertBatch(batchId: Long, startDateTime: Long, endDateTime: Long?) {
        val batchRow = ContentValues().apply {
            put("batchId", batchId)
            put("startDateTime", startDateTime)
            put("endDateTime", endDateTime)
            put("status", "COMPLETED")
            put("isDeleted", 0)
            put("isSynced", 0)
            put("lastAckedChunkIndex", 0)
            put("region", "US")
        }
        insert("stock_batch", SQLiteDatabase.CONFLICT_ABORT, batchRow)
    }

    private fun openEmptyDatabase(version: Int): SupportSQLiteDatabase {
        val emptyCallback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) = Unit
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val openHelperConfiguration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(emptyCallback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(openHelperConfiguration).writableDatabase
    }

    // drug_master and stock_batch exactly as schema v6 created them.
    private fun openV6DrugMasterDatabase(): SupportSQLiteDatabase {
        val v6Callback = object : SupportSQLiteOpenHelper.Callback(6) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `drug_master` (`drugId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`drugName` TEXT, `ndc` TEXT NOT NULL, `drugType` TEXT, `createdAt` INTEGER NOT NULL, " +
                        "`gtin` TEXT, `packageQty` INTEGER, `isHazardous` INTEGER NOT NULL, `strength` TEXT, " +
                        "`dosageForm` TEXT, `drugImagePath` TEXT)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_drug_master_ndc` ON `drug_master` (`ndc`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stock_batch` (`batchId` INTEGER NOT NULL, `startDateTime` INTEGER NOT NULL, " +
                        "`endDateTime` INTEGER, `status` TEXT NOT NULL, `isDeleted` INTEGER NOT NULL, `note` TEXT, " +
                        "`bucketId` TEXT, `requestIdFromPMS` TEXT, `isSynced` INTEGER NOT NULL, " +
                        "`lastAckedChunkIndex` INTEGER NOT NULL, `totalChunks` INTEGER, `totalNdcs` INTEGER, " +
                        "`userName` TEXT, PRIMARY KEY(`batchId`))"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val openHelperConfiguration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(v6Callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(openHelperConfiguration).writableDatabase
    }

    private fun SupportSQLiteDatabase.insertDrug(ndc: String, region: String? = null) {
        val drugRow = ContentValues().apply {
            put("ndc", ndc)
            put("createdAt", 1L)
            put("isHazardous", 0)
            if (region != null) put("region", region)
        }
        insert("drug_master", SQLiteDatabase.CONFLICT_ABORT, drugRow)
    }

    // name, type, not-null and primary-key flag of each column; the default is left out on purpose.
    private fun SupportSQLiteDatabase.columnsOf(tableName: String): Set<List<Any>> =
        query("PRAGMA table_info($tableName)").use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    add(listOf(cursor.getString(1), cursor.getString(2), cursor.getInt(3), cursor.getInt(5)))
                }
            }
        }

    // Index name, unique flag and its columns in order. Skips SQLite's own autoindexes.
    private fun SupportSQLiteDatabase.drugMasterIndexes(): Set<List<Any>> {
        val indexNameAndUnique = query("PRAGMA index_list(drug_master)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(1) to cursor.getInt(2))
            }
        }.filterNot { (indexName, _) -> indexName.startsWith("sqlite_autoindex") }
        return indexNameAndUnique.map { (indexName, isUnique) ->
            val indexColumns = query("PRAGMA index_info(`$indexName`)").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(2)) }
            }
            listOf(indexName, isUnique, indexColumns)
        }.toSet()
    }
}
