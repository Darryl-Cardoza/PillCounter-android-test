package com.dispensesure.retail.core.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object AppDatabaseMigrations {

    /** v6 → v7: drugs and stock batches get a region. Everything saved before this was US. */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `drug_master` ADD COLUMN `region` TEXT NOT NULL DEFAULT 'US'")
            db.execSQL("DROP INDEX IF EXISTS `index_drug_master_ndc`")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_drug_master_ndc_region` ON `drug_master` (`ndc`, `region`)"
            )
            db.execSQL("ALTER TABLE `stock_batch` ADD COLUMN `region` TEXT NOT NULL DEFAULT 'US'")
        }
    }

    /** v7 → v8: adds `dek_versions`. No existing table changes. */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dek_versions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`dek_key_id` TEXT NOT NULL, `version` INTEGER NOT NULL, `wrapped_dek` BLOB NOT NULL, " +
                    "`kek_key_id` TEXT NOT NULL, `kek_version` INTEGER NOT NULL, `kek_algorithm` TEXT NOT NULL, " +
                    "`is_active` INTEGER NOT NULL, `is_registered` INTEGER NOT NULL, `created_at` INTEGER NOT NULL)"
            )
        }
    }

    /** Adds ZDR-15 storage so a native inventory response can echo the PMS's own request id. */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `stock_batch` ADD COLUMN `orderReferenceFromPMS` TEXT")
        }
    }

    /**
     * v10 → v11: replaces the never-written `patientName` column with two separate PHI columns
     * (`patientFName`, `patientLName`). SQLite cannot DROP columns; the standard workaround is a
     * full table recreate: create new, copy rows, drop old, rename. All existing data is preserved
     * — `patientName` was always null in production, so the two new columns start null too.
     */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dispense_txn_new` (" +
                    "`txnId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`userLocalId` INTEGER, " +
                    "`drugId` INTEGER, " +
                    "`targetCount` INTEGER, " +
                    "`status` TEXT NOT NULL, " +
                    "`note` TEXT, " +
                    "`isSubstitute` INTEGER NOT NULL, " +
                    "`rxNo` TEXT, " +
                    "`refillNo` TEXT, " +
                    "`patientFName` TEXT, " +
                    "`patientLName` TEXT, " +
                    "`isDeleted` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "`isComingFromHL7` INTEGER, " +
                    "`isSynced` INTEGER, " +
                    "`isNdcVerified` INTEGER, " +
                    "`bucketId` TEXT, " +
                    "`substitutedDrugId` INTEGER, " +
                    "`workflowStep` TEXT, " +
                    "`priority` TEXT, " +
                    "`isGlovesPresent` INTEGER NOT NULL, " +
                    "`hazardousTrayDetected` INTEGER, " +
                    "`hl7MessageControlId` TEXT, " +
                    "`hl7SequenceNumber` TEXT, " +
                    "`transactionOrderId` TEXT, " +
                    "`bottlesJson` TEXT, " +
                    "`operatorFirstName` TEXT, " +
                    "`operatorLastName` TEXT, " +
                    "FOREIGN KEY(`userLocalId`) REFERENCES `users`(`localId`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                    "FOREIGN KEY(`drugId`) REFERENCES `drug_master`(`drugId`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                    "FOREIGN KEY(`substitutedDrugId`) REFERENCES `drug_master`(`drugId`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            db.execSQL(
                "INSERT INTO `dispense_txn_new` (" +
                    "txnId, userLocalId, drugId, targetCount, status, note, isSubstitute, " +
                    "rxNo, refillNo, patientFName, patientLName, isDeleted, createdAt, updatedAt, " +
                    "isComingFromHL7, isSynced, isNdcVerified, bucketId, substitutedDrugId, " +
                    "workflowStep, priority, isGlovesPresent, hazardousTrayDetected, " +
                    "hl7MessageControlId, hl7SequenceNumber, transactionOrderId, bottlesJson, " +
                    "operatorFirstName, operatorLastName" +
                    ") SELECT " +
                    "txnId, userLocalId, drugId, targetCount, status, note, isSubstitute, " +
                    "rxNo, refillNo, NULL, NULL, isDeleted, createdAt, updatedAt, " +
                    "isComingFromHL7, isSynced, isNdcVerified, bucketId, substitutedDrugId, " +
                    "workflowStep, priority, isGlovesPresent, hazardousTrayDetected, " +
                    "hl7MessageControlId, hl7SequenceNumber, transactionOrderId, bottlesJson, " +
                    "operatorFirstName, operatorLastName " +
                    "FROM `dispense_txn`"
            )
            db.execSQL("DROP TABLE `dispense_txn`")
            db.execSQL("ALTER TABLE `dispense_txn_new` RENAME TO `dispense_txn`")
            // Recreate the three indices that Room generates from the entity's @Index annotations.
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_userLocalId` ON `dispense_txn` (`userLocalId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_drugId` ON `dispense_txn` (`drugId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_substitutedDrugId` ON `dispense_txn` (`substitutedDrugId`)")
        }
    }

    /**
     * v11 → v12:
     * 1. Creates `dispense_txn_phi` to hold PHI (patient + prescriber) separately from the
     *    transaction record so the two concerns can be managed independently.
     * 2. Migrates existing `patientFName`/`patientLName` rows from `dispense_txn` into the new
     *    PHI table.
     * 3. Recreates `dispense_txn` without the two PHI columns and adds four new non-PHI columns:
     *    `sigDirections`, `frequencyCode`, `refillsRemaining`.
     */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Create the PHI table
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dispense_txn_phi` (" +
                    "`txnId` INTEGER NOT NULL, " +
                    "`patientFName` TEXT, " +
                    "`patientLName` TEXT, " +
                    "`patientDob` TEXT, " +
                    "`patientPhone` TEXT, " +
                    "`prescriberFName` TEXT, " +
                    "`prescriberLName` TEXT, " +
                    "`prescriberId` TEXT, " +
                    "`prescriberDea` TEXT, " +
                    "`facilityName` TEXT, " +
                    "PRIMARY KEY(`txnId`), " +
                    "FOREIGN KEY(`txnId`) REFERENCES `dispense_txn`(`txnId`) ON DELETE CASCADE" +
                ")"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_dispense_txn_phi_txnId` " +
                    "ON `dispense_txn_phi` (`txnId`)"
            )

            // 2. Migrate existing patient name data into the PHI table
            db.execSQL(
                "INSERT INTO `dispense_txn_phi` (`txnId`, `patientFName`, `patientLName`) " +
                    "SELECT `txnId`, `patientFName`, `patientLName` FROM `dispense_txn` " +
                    "WHERE `patientFName` IS NOT NULL OR `patientLName` IS NOT NULL"
            )

            // 3. Recreate dispense_txn: drop patientFName/patientLName, add non-PHI columns.
            //    SQLite cannot DROP columns so a full table recreate is required.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dispense_txn_new` (" +
                    "`txnId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`userLocalId` INTEGER, " +
                    "`drugId` INTEGER, " +
                    "`targetCount` INTEGER, " +
                    "`status` TEXT NOT NULL, " +
                    "`note` TEXT, " +
                    "`isSubstitute` INTEGER NOT NULL, " +
                    "`rxNo` TEXT, " +
                    "`refillNo` TEXT, " +
                    "`isDeleted` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "`isComingFromHL7` INTEGER, " +
                    "`isSynced` INTEGER, " +
                    "`isNdcVerified` INTEGER, " +
                    "`bucketId` TEXT, " +
                    "`substitutedDrugId` INTEGER, " +
                    "`workflowStep` TEXT, " +
                    "`priority` TEXT, " +
                    "`isGlovesPresent` INTEGER NOT NULL, " +
                    "`hazardousTrayDetected` INTEGER, " +
                    "`hl7MessageControlId` TEXT, " +
                    "`hl7SequenceNumber` TEXT, " +
                    "`transactionOrderId` TEXT, " +
                    "`bottlesJson` TEXT, " +
                    "`operatorFirstName` TEXT, " +
                    "`operatorLastName` TEXT, " +
                    "`sigDirections` TEXT, " +
                    "`frequencyCode` TEXT, " +
                    "`refillsRemaining` INTEGER, " +
                    "FOREIGN KEY(`userLocalId`) REFERENCES `users`(`localId`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                    "FOREIGN KEY(`drugId`) REFERENCES `drug_master`(`drugId`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                    "FOREIGN KEY(`substitutedDrugId`) REFERENCES `drug_master`(`drugId`) ON UPDATE NO ACTION ON DELETE SET NULL" +
                ")"
            )
            db.execSQL(
                "INSERT INTO `dispense_txn_new` (" +
                    "txnId, userLocalId, drugId, targetCount, status, note, isSubstitute, " +
                    "rxNo, refillNo, isDeleted, createdAt, updatedAt, " +
                    "isComingFromHL7, isSynced, isNdcVerified, bucketId, substitutedDrugId, " +
                    "workflowStep, priority, isGlovesPresent, hazardousTrayDetected, " +
                    "hl7MessageControlId, hl7SequenceNumber, transactionOrderId, bottlesJson, " +
                    "operatorFirstName, operatorLastName" +
                ") SELECT " +
                    "txnId, userLocalId, drugId, targetCount, status, note, isSubstitute, " +
                    "rxNo, refillNo, isDeleted, createdAt, updatedAt, " +
                    "isComingFromHL7, isSynced, isNdcVerified, bucketId, substitutedDrugId, " +
                    "workflowStep, priority, isGlovesPresent, hazardousTrayDetected, " +
                    "hl7MessageControlId, hl7SequenceNumber, transactionOrderId, bottlesJson, " +
                    "operatorFirstName, operatorLastName " +
                "FROM `dispense_txn`"
            )
            db.execSQL("DROP TABLE `dispense_txn`")
            db.execSQL("ALTER TABLE `dispense_txn_new` RENAME TO `dispense_txn`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_userLocalId` ON `dispense_txn` (`userLocalId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_drugId` ON `dispense_txn` (`drugId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_dispense_txn_substitutedDrugId` ON `dispense_txn` (`substitutedDrugId`)")
        }
    }

    /**
     * v12 → v13: batches get `updatedAt`. Existing rows take their end time, or their start time
     * if the batch is not finished, so they keep a sensible place in the queues.
     */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `stock_batch` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `stock_batch` SET `updatedAt` = COALESCE(`endDateTime`, `startDateTime`)")
        }
    }

    /**
     * v13 → v14: dispense txns get the Rx dosage window (empty on old rows), and daily analytics
     * get the local-only expired-blocked counter.
     */
    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `dispense_txn` ADD COLUMN `dosageStartDate` TEXT")
            db.execSQL("ALTER TABLE `dispense_txn` ADD COLUMN `dosageEndDate` TEXT")
            db.execSQL("ALTER TABLE `daily_analytics` ADD COLUMN `safetyExpiredBlocked` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** v14 → v15: dispense txns get the short-fill dispensed count and reason (empty on old rows). */
    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `dispense_txn` ADD COLUMN `dispensedCount` INTEGER")
            db.execSQL("ALTER TABLE `dispense_txn` ADD COLUMN `shortFillReason` TEXT")
        }
    }

    /** v15 → v16: adds the back-count reasons JSON column. */
    val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `dispense_txn` ADD COLUMN `reasonCasesJson` TEXT")
        }
    }

    /** v16 → v17: adds the open-bottle condition reasons JSON column. */
    val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `stock_bottle_info` ADD COLUMN `reasonCasesJson` TEXT")
        }
    }

    /** v9 → v10: adds `daily_analytics` and `analytics_counted`. No existing table changes. */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `daily_analytics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`pharmacyUserId` TEXT NOT NULL, `terminalName` TEXT NOT NULL, `operatorId` TEXT NOT NULL, " +
                    "`businessDate` TEXT NOT NULL, `region` TEXT NOT NULL, `appVersion` TEXT NOT NULL, " +
                    "`timezoneOffsetMin` INTEGER NOT NULL, `uploadAttempts` INTEGER NOT NULL, " +
                    "`nextAttemptAt` INTEGER NOT NULL, `dispenseNormalCount` INTEGER NOT NULL, " +
                    "`dispenseNormalDurationSamples` INTEGER NOT NULL, `dispenseNormalDurationSum` INTEGER NOT NULL, " +
                    "`dispenseNormalDurationMin` INTEGER NOT NULL, `dispenseNormalDurationMax` INTEGER NOT NULL, " +
                    "`dispenseControlledCount` INTEGER NOT NULL, `dispenseControlledDurationSamples` INTEGER NOT NULL, " +
                    "`dispenseControlledDurationSum` INTEGER NOT NULL, `dispenseControlledDurationMin` INTEGER NOT NULL, " +
                    "`dispenseControlledDurationMax` INTEGER NOT NULL, `dispenseHazardousCount` INTEGER NOT NULL, " +
                    "`dispenseHazardousDurationSamples` INTEGER NOT NULL, `dispenseHazardousDurationSum` INTEGER NOT NULL, " +
                    "`dispenseHazardousDurationMin` INTEGER NOT NULL, `dispenseHazardousDurationMax` INTEGER NOT NULL, " +
                    "`inventoryCycleCount` INTEGER NOT NULL, `inventoryCycleDurationSamples` INTEGER NOT NULL, " +
                    "`inventoryCycleDurationSum` INTEGER NOT NULL, `inventoryCycleDurationMin` INTEGER NOT NULL, " +
                    "`inventoryCycleDurationMax` INTEGER NOT NULL, `inventoryCycleSealedBottlesScanned` INTEGER NOT NULL, " +
                    "`inventoryCycleNdcs` TEXT, `inventoryStockCount` INTEGER NOT NULL, " +
                    "`inventoryStockDurationSamples` INTEGER NOT NULL, `inventoryStockDurationSum` INTEGER NOT NULL, " +
                    "`inventoryStockDurationMin` INTEGER NOT NULL, `inventoryStockDurationMax` INTEGER NOT NULL, " +
                    "`inventoryStockSealedBottlesScanned` INTEGER NOT NULL, `inventoryStockNdcs` TEXT, " +
                    "`originManualTransactions` INTEGER NOT NULL, `originRxLabelProceeded` INTEGER NOT NULL, " +
                    "`originOpenPill` INTEGER NOT NULL, `safetyDrugCodeVerified` INTEGER NOT NULL, " +
                    "`safetyWrongDrugBlocked` INTEGER NOT NULL, `safetySubstituteFlagged` INTEGER NOT NULL, " +
                    "`expiryExpiredShown` INTEGER NOT NULL, " +
                    "`expiryBeforeDosageEnd` INTEGER NOT NULL, `expiryNearShown` INTEGER NOT NULL, " +
                    "`complianceGlovesDetected` INTEGER NOT NULL, `complianceGlovesNotDetected` INTEGER NOT NULL, " +
                    "`complianceHazardousTrayDetected` INTEGER NOT NULL, `accuracyCountMismatch` INTEGER NOT NULL, " +
                    "`accuracyVarianceAbsSum` INTEGER NOT NULL, `accuracyBackcountPerformed` INTEGER NOT NULL, " +
                    "`accuracyBackcountMismatch` INTEGER NOT NULL, `accuracyRecountAttemptsSum` INTEGER NOT NULL, " +
                    "`accuracyManualEntry` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                    "`index_daily_analytics_pharmacyUserId_terminalName_operatorId_businessDate_region` " +
                    "ON `daily_analytics` (`pharmacyUserId`, `terminalName`, `operatorId`, `businessDate`, `region`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_daily_analytics_businessDate` " +
                    "ON `daily_analytics` (`businessDate`)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `analytics_counted` (`kind` TEXT NOT NULL, " +
                    "`entityId` INTEGER NOT NULL, `businessDate` TEXT NOT NULL, " +
                    "`countedSealedQty` INTEGER NOT NULL, `countedLooseLines` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`kind`, `entityId`))"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_analytics_counted_businessDate` " +
                    "ON `analytics_counted` (`businessDate`)"
            )
        }
    }
}
