package com.example.data.repository

import com.example.data.local.ApexDatabase
import com.example.data.local.FilterAuditLogEntity
import com.example.data.local.OcrErrorLogEntity
import com.example.data.local.RecordedTickEntity
import com.example.data.local.TradeResultEntity
import com.example.storage.dao.BotCheckpointDao
import com.example.storage.dao.CandleDao
import com.example.storage.dao.TradeJournalDao
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.CandleEntity
import com.example.storage.entity.TradeJournalEntity
import kotlinx.coroutines.flow.Flow

class ApexDataRepository(private val db: ApexDatabase) {
    val candleDao: CandleDao = db.candleDao()
    val tradeJournalDao: TradeJournalDao = db.tradeJournalDao()
    val botCheckpointDao: BotCheckpointDao = db.botCheckpointDao()

    val allTrades: Flow<List<TradeResultEntity>> = db.tradeResultDao().observeAll()
    val recentTicks: Flow<List<RecordedTickEntity>> = db.recordedTickDao().observeRecent()
    val tickCount: Flow<Int> = db.recordedTickDao().observeCount()
    val ocrErrorLogs: Flow<List<OcrErrorLogEntity>> = db.ocrErrorLogDao().observeRecent()
    val ocrErrorCount: Flow<Int> = db.ocrErrorLogDao().observeCount()
    val filterAuditLogs: Flow<List<FilterAuditLogEntity>> = db.filterAuditLogDao().observeRecent()
    val candleCount: Flow<Int> = db.candleDao().observeCount()
    val journalCount: Flow<Int> = db.tradeJournalDao().observeCount()
    val checkpointFlow: Flow<BotCheckpointEntity?> = db.botCheckpointDao().observeCheckpoint()

    fun observeMarketChronological(isOtc: Boolean): Flow<List<TradeResultEntity>> =
        db.tradeResultDao().observeByMarketChronological(isOtc)

    fun observeHypotheticalWait(isOtc: Boolean): Flow<List<TradeResultEntity>> =
        db.tradeResultDao().observeHypotheticalWaitByMarket(isOtc)

    suspend fun insertTrade(trade: TradeResultEntity): Long =
        db.tradeResultDao().insert(trade)

    suspend fun updateTrade(trade: TradeResultEntity) =
        db.tradeResultDao().update(trade)

    suspend fun deleteTrade(id: Long) =
        db.tradeResultDao().deleteById(id)

    suspend fun getPendingTrades(): List<TradeResultEntity> =
        db.tradeResultDao().getPendingTrades()

    suspend fun computeConsecutiveLosses(): Int {
        val recent = db.tradeResultDao().getRecentDecidedTrades()
        var streak = 0
        for (item in recent) {
            if (item.result == "LOSS") {
                streak++
            } else {
                break
            }
        }
        return streak
    }

    suspend fun insertTick(tick: RecordedTickEntity) =
        db.recordedTickDao().insert(tick)

    suspend fun insertTicksBatch(ticks: List<RecordedTickEntity>) =
        db.recordedTickDao().insertBatchTransactional(ticks)

    suspend fun getAllTicksAsc(): List<RecordedTickEntity> =
        db.recordedTickDao().getAllAsc()

    suspend fun insertOcrError(log: OcrErrorLogEntity) =
        db.ocrErrorLogDao().insert(log)

    suspend fun insertOcrErrorsBatch(logs: List<OcrErrorLogEntity>) =
        db.ocrErrorLogDao().insertBatchTransactional(logs)

    suspend fun insertFilterAudit(log: FilterAuditLogEntity) =
        db.filterAuditLogDao().insert(log)

    suspend fun insertFilterAuditsBatch(logs: List<FilterAuditLogEntity>) =
        db.filterAuditLogDao().insertBatchTransactional(logs)

    suspend fun insertCandlesBatch(candles: List<CandleEntity>) =
        db.candleDao().insertBatchTransactional(candles)

    suspend fun getAllJournalAsc(): List<TradeJournalEntity> =
        db.tradeJournalDao().getAllAsc()

    suspend fun upsertJournal(entry: TradeJournalEntity) =
        db.tradeJournalDao().upsert(entry)

    suspend fun getCheckpoint(): BotCheckpointEntity? =
        db.botCheckpointDao().getCheckpoint()

    suspend fun saveCheckpoint(checkpoint: BotCheckpointEntity) =
        db.botCheckpointDao().save(checkpoint)

    suspend fun clearTrades() = db.tradeResultDao().clearAll()
    suspend fun clearTicks() = db.recordedTickDao().clearAll()
    suspend fun clearOcrLogs() = db.ocrErrorLogDao().clearAll()
    suspend fun clearFilterAuditLogs() = db.filterAuditLogDao().clearAll()
}
