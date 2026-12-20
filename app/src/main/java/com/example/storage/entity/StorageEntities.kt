package com.example.storage.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Module 4 CandleEntity:
 * Stores all price and volume values as exact decimal String (never SQLite REAL)
 * to eliminate IEEE-754 floating-point drift.
 * Composite index supports fast range scans per (symbol, timeframeMs, closeTimeMs).
 */
@Entity(
    tableName = "candles",
    primaryKeys = ["symbol", "timeframeMs", "openTimeMs"],
    indices = [Index(value = ["symbol", "timeframeMs", "closeTimeMs"])]
)
data class CandleEntity(
    val symbol: String,
    val timeframeMs: Long,
    val openTimeMs: Long,
    val closeTimeMs: Long,
    val open: String,
    val high: String,
    val low: String,
    val close: String,
    val volume: String
)

/**
 * Module 4 TradeJournalEntity:
 * Exact BigDecimal values serialized as String columns.
 * Keyed by idempotent clientOrderId for crash recovery deduplication.
 */
@Entity(
    tableName = "trade_journal",
    indices = [
        Index(value = ["symbol", "createdAtWallMs"]),
        Index(value = ["signalId"])
    ]
)
data class TradeJournalEntity(
    @PrimaryKey val clientOrderId: String,
    val signalId: String,
    val symbol: String,
    val side: String,
    val status: String,
    val requestedQty: String,
    val filledQty: String,
    val avgFillPrice: String?,
    val feePaid: String,
    val realizedPnl: String,
    val createdAtWallMs: Long,
    val updatedAtWallMs: Long
)

/**
 * Module 4 BotCheckpointEntity:
 * Single-row hot-state checkpoint persisted for instant crash recovery.
 */
@Entity(tableName = "bot_checkpoint")
data class BotCheckpointEntity(
    @PrimaryKey val id: Int = 1,
    val mode: String,
    val isKillSwitchActive: Boolean,
    val dailyRealizedPnl: String,
    val utcDayEpoch: Long,
    val lastSequenceId: Long,
    val updatedAtWallMs: Long
)

/**
 * Module 4 versioned atomic backup wrapper with SHA-256 integrity checksum.
 */
data class BackupEnvelope(
    val schemaVersion: Int,
    val exportedAtUtcMs: Long,
    val sha256Checksum: String,
    val tradeCount: Int,
    val payloadJson: String
)
