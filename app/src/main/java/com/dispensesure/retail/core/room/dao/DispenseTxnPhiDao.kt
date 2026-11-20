package com.dispensesure.retail.core.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dispensesure.retail.core.room.models.DispenseTxnPhiEntity

@Dao
interface DispenseTxnPhiDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(phi: DispenseTxnPhiEntity)

    @Query("SELECT * FROM dispense_txn_phi WHERE txnId = :txnId")
    suspend fun getByTxnId(txnId: Long): DispenseTxnPhiEntity?

    @Query("DELETE FROM dispense_txn_phi WHERE txnId = :txnId")
    suspend fun deleteByTxnId(txnId: Long)
}
