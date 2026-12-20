package com.example.storage.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.CandleEntity
import com.example.storage.entity.TradeJournalEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CandleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(candles: List<CandleEntity>)

    @Transaction
    suspend fun insertBatchTransactional(candles: List<CandleEntity>) {
        insertAll(candles)
    }

    @Query(
        "SELECT * FROM candles WHERE symbol = :symbol AND timeframeMs = :timeframeMs " +
            "ORDER BY closeTimeMs DESC LIMIT :limit"
    )
    suspend fun getRecent(symbol: String, timeframeMs: Long, limit: Int = 200): List<CandleEntity>

    @Query("SELECT COUNT(*) FROM candles")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM candles")
    suspend fun clearAll()
}

@Dao
interface TradeJournalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TradeJournalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<TradeJournalEntity>)

    @Transaction
    suspend fun upsertBatchTransactional(entries: List<TradeJournalEntity>) {
        upsertAll(entries)
    }

    @Query("SELECT * FROM trade_journal ORDER BY createdAtWallMs DESC")
    suspend fun getAllDesc(): List<TradeJournalEntity>

    @Query("SELECT * FROM trade_journal ORDER BY createdAtWallMs ASC")
    suspend fun getAllAsc(): List<TradeJournalEntity>

    @Query("SELECT clientOrderId, status FROM trade_journal")
    suspend fun getIdempotencyKeys(): List<OrderIdempotencyRow>

    @Query("SELECT COUNT(*) FROM trade_journal")
    fun observeCount(): Flow<Int>
}

data class OrderIdempotencyRow(
    val clientOrderId: String,
    val status: String
)

@Dao
interface BotCheckpointDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(checkpoint: BotCheckpointEntity)

    @Query("SELECT * FROM bot_checkpoint WHERE id = 1 LIMIT 1")
    suspend fun getCheckpoint(): BotCheckpointEntity?

    @Query("SELECT * FROM bot_checkpoint WHERE id = 1 LIMIT 1")
    fun observeCheckpoint(): Flow<BotCheckpointEntity?>
}
