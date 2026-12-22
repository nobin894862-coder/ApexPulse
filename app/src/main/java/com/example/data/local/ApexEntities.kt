package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trade_results")
data class TradeResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val pair: String,
    val isOtc: Boolean,
    val mode: String, // DEMO, PAPER, LIVE
    val expirySeconds: Int,
    val timeframeStage: String,
    val direction: String, // UP, DOWN, WAIT
    val entryPrice: Double,
    val expiryPrice: Double? = null,
    val payoutPercent: Int,
    val result: String, // PENDING, WIN, LOSS, DRAW, VOID
    val isHypotheticalWait: Boolean = false,
    val latencyMs: Long = 0L,
    val notes: String = "",
    val obsMode: String = "OFF"
)

@Entity(tableName = "recorded_ticks")
data class RecordedTickEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val pair: String,
    val isOtc: Boolean,
    val price: Double,
    val payoutPercent: Int?,
    val candleColor: String, // BULL, BEAR, DOJI
    val bodyRatio: Float,
    val upperWickRatio: Float,
    val lowerWickRatio: Float,
    val latencyMs: Long
)

@Entity(tableName = "ocr_error_logs")
data class OcrErrorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val zoneName: String,
    val rawText: String,
    val reason: String, // JUMP_OVER_2_PCT, PERCENT_CONTAMINATION, PARSE_FAILED, EMPTY_READ
    val previousValidPrice: Double?
)

@Entity(tableName = "filter_audit_logs")
data class FilterAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val symbol: String,
    val code: String, // NEWS_BLACKOUT, OUTSIDE_SESSION, SPREAD_TOO_WIDE, ATR_OUT_OF_RANGE, etc.
    val reason: String,
    val timeframe: String,
    val inferenceMs: Double = 0.0
)
