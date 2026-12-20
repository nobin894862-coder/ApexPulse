package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TradeResultDao {
    @Query("SELECT * FROM trade_results ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<TradeResultEntity>>

    @Query("SELECT * FROM trade_results ORDER BY timestampMs ASC")
    suspend fun getAllAsc(): List<TradeResultEntity>

    @Query("SELECT * FROM trade_results WHERE isOtc = :isOtc AND isHypotheticalWait = 0 ORDER BY timestampMs ASC")
    fun observeByMarketChronological(isOtc: Boolean): Flow<List<TradeResultEntity>>

    @Query("SELECT * FROM trade_results WHERE isOtc = :isOtc AND isHypotheticalWait = 1 ORDER BY timestampMs DESC")
    fun observeHypotheticalWaitByMarket(isOtc: Boolean): Flow<List<TradeResultEntity>>

    @Query("SELECT * FROM trade_results WHERE result = 'PENDING' ORDER BY timestampMs ASC")
    suspend fun getPendingTrades(): List<TradeResultEntity>

    @Query("SELECT * FROM trade_results WHERE isHypotheticalWait = 0 AND result IN ('WIN', 'LOSS') ORDER BY timestampMs DESC LIMIT 20")
    suspend fun getRecentDecidedTrades(): List<TradeResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trade: TradeResultEntity): Long

    @Update
    suspend fun update(trade: TradeResultEntity)

    @Query("DELETE FROM trade_results WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trade_results")
    suspend fun clearAll()
}

@Dao
interface RecordedTickDao {
    @Query("SELECT * FROM recorded_ticks ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<RecordedTickEntity>>

    @Query("SELECT * FROM recorded_ticks ORDER BY timestampMs ASC")
    suspend fun getAllAsc(): List<RecordedTickEntity>

    @Query("SELECT COUNT(*) FROM recorded_ticks")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tick: RecordedTickEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(ticks: List<RecordedTickEntity>)

    @Transaction
    suspend fun insertBatchTransactional(ticks: List<RecordedTickEntity>) {
        insertAll(ticks)
    }

    @Query("DELETE FROM recorded_ticks")
    suspend fun clearAll()
}

@Dao
interface OcrErrorLogDao {
    @Query("SELECT * FROM ocr_error_logs ORDER BY timestampMs DESC LIMIT 150")
    fun observeRecent(): Flow<List<OcrErrorLogEntity>>

    @Query("SELECT COUNT(*) FROM ocr_error_logs")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: OcrErrorLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<OcrErrorLogEntity>)

    @Transaction
    suspend fun insertBatchTransactional(logs: List<OcrErrorLogEntity>) {
        insertAll(logs)
    }

    @Query("DELETE FROM ocr_error_logs")
    suspend fun clearAll()
}

@Dao
interface FilterAuditLogDao {
    @Query("SELECT * FROM filter_audit_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<FilterAuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: FilterAuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<FilterAuditLogEntity>)

    @Transaction
    suspend fun insertBatchTransactional(logs: List<FilterAuditLogEntity>) {
        insertAll(logs)
    }

    @Query("DELETE FROM filter_audit_logs")
    suspend fun clearAll()
}
