package com.example.engine

import kotlin.math.abs

sealed class ConsensusResult {
    data class Accepted(
        val price: Double,
        val formatted: String,
        val votes: Int,
        val bufferSize: Int,
        val decimalCount: Int,
        val lockedDecimals: Int?
    ) : ConsensusResult()

    data class Pending(
        val votes: Int,
        val bufferSize: Int,
        val lockedDecimals: Int?
    ) : ConsensusResult()

    data class OutlierDropped(
        val reason: String,
        val candidate: Double,
        val bufferMean: Double,
        val consecutiveOutliers: Int
    ) : ConsensusResult()

    data class BufferReset(
        val reason: String,
        val newSeedPrice: Double,
        val newSeedFormatted: String
    ) : ConsensusResult()
}

/**
 * Stage 3: Temporal Consensus (3-frame sliding buffer, >= 2 agreement) with:
 * - Strict 0.5% outlier rejection against the buffer mean (with bufferMean <= 0.0 guard)
 * - Automatic buffer reset after 5 consecutive outlier drops (prevents permanent stall from 1 bad seed)
 * - Dynamic per-pair decimal lock learned from the first 3 consensus ticks (resets on pair switch)
 */
class TemporalConsensusVoter(
    private val maxBufferSize: Int = 3,
    private val requiredVotes: Int = 2,
    private val outlierJumpFraction: Double = 0.005, // 0.5%
    private val maxConsecutiveOutliers: Int = 5,
    private val decimalLockTicksRequired: Int = 3
) {
    private data class Entry(
        val price: Double,
        val formatted: String,
        val decimalCount: Int
    )

    private val buffer = ArrayDeque<Entry>(maxBufferSize)
    private var activePair: String? = null
    private var consecutiveOutliers: Int = 0
    private var lockedDecimals: Int? = null
    private val consensusDecimalsHistory = mutableListOf<Int>()

    @Volatile
    private var fastTwoFrameMode: Boolean = false

    fun setFastMode(enabled: Boolean) {
        fastTwoFrameMode = enabled
    }

    fun isFastMode(): Boolean = fastTwoFrameMode

    fun currentLockedDecimals(): Int? = lockedDecimals
    fun currentBufferSize(): Int = buffer.size
    fun currentConsecutiveOutliers(): Int = consecutiveOutliers

    /**
     * Clears transient voting buffer (and optionally pair decimal lock when pair changes).
     */
    fun reset(clearPairLock: Boolean = false) {
        buffer.clear()
        consecutiveOutliers = 0
        if (clearPairLock) {
            activePair = null
            lockedDecimals = null
            consensusDecimalsHistory.clear()
        }
    }

    /**
     * Switches active pair if needed, resetting both buffer and dynamic decimal lock on change.
     */
    fun syncPair(pair: String?) {
        val normalized = pair?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "--" }
        if (normalized != null && activePair != null && !activePair.equals(normalized, ignoreCase = true)) {
            reset(clearPairLock = true)
        }
        if (normalized != null) {
            activePair = normalized
        }
    }

    /**
     * Submits a regex-validated single-frame reading into the consensus pipeline.
     * Single-frame reads are never emitted immediately (always Pending until >= 2 frames agree).
     */
    fun submit(
        pair: String?,
        price: Double,
        formatted: String,
        decimalCount: Int
    ): ConsensusResult {
        if (!price.isFinite() || price <= 0.0) {
            return ConsensusResult.OutlierDropped("INVALID_PRICE", price, 0.0, consecutiveOutliers)
        }

        syncPair(pair)

        // Outlier rejection relative to current buffer mean (with safe zero-mean guard)
        if (buffer.isNotEmpty()) {
            val mean = buffer.map { it.price }.average()
            if (mean.isFinite() && mean > 0.0) {
                val relJump = abs(price - mean) / mean
                if (relJump > outlierJumpFraction) {
                    consecutiveOutliers++
                    if (consecutiveOutliers >= maxConsecutiveOutliers) {
                        // Auto-recovery: discard poisoned initial buffer and re-seed fresh
                        reset(clearPairLock = false)
                        buffer.addLast(Entry(price, formatted, decimalCount))
                        return ConsensusResult.BufferReset(
                            reason = "OUTLIER_BUFFER_RESET",
                            newSeedPrice = price,
                            newSeedFormatted = formatted
                        )
                    }
                    return ConsensusResult.OutlierDropped(
                        reason = "OUTLIER_OVER_0_5_PCT",
                        candidate = price,
                        bufferMean = mean,
                        consecutiveOutliers = consecutiveOutliers
                    )
                }
            }
        }

        // Valid in-band reading resets outlier recovery counter
        consecutiveOutliers = 0

        if (buffer.size >= maxBufferSize) {
            buffer.removeFirst()
        }
        buffer.addLast(Entry(price, formatted, decimalCount))

        // Majority voting: count exact formatted matches across the last 3 frames
        val counts = LinkedHashMap<String, MutableList<Entry>>()
        for (item in buffer) {
            counts.getOrPut(item.formatted) { mutableListOf() }.add(item)
        }
        val winner = counts.maxByOrNull { it.value.size }
        val voteCount = winner?.value?.size ?: 0

        if (winner != null && voteCount >= requiredVotes) {
            val acceptedEntry = winner.value.last()
            recordDecimalPrecision(acceptedEntry.decimalCount)

            return ConsensusResult.Accepted(
                price = acceptedEntry.price,
                formatted = acceptedEntry.formatted,
                votes = voteCount,
                bufferSize = buffer.size,
                decimalCount = acceptedEntry.decimalCount,
                lockedDecimals = lockedDecimals
            )
        }

        // Serial 13: Fast 2-Frame In-Band OCR Consensus (locks when 2 consecutive frames
        // have matching decimal precision and <= 0.15% price delta on an active ticking chart).
        if (fastTwoFrameMode && buffer.size >= 2) {
            val list = buffer.toList()
            val prev = list[list.size - 2]
            val curr = list[list.size - 1]
            val relDelta = if (prev.price > 0.0) abs(curr.price - prev.price) / prev.price else 1.0
            if (prev.decimalCount == curr.decimalCount && relDelta <= 0.0015) {
                recordDecimalPrecision(curr.decimalCount)
                return ConsensusResult.Accepted(
                    price = curr.price,
                    formatted = curr.formatted,
                    votes = maxOf(voteCount, 2),
                    bufferSize = buffer.size,
                    decimalCount = curr.decimalCount,
                    lockedDecimals = lockedDecimals
                )
            }
        }

        return ConsensusResult.Pending(
            votes = voteCount.coerceAtLeast(1),
            bufferSize = buffer.size,
            lockedDecimals = lockedDecimals
        )
    }

    private fun recordDecimalPrecision(decimalCount: Int) {
        if (lockedDecimals == null && decimalCount in 2..5) {
            consensusDecimalsHistory.add(decimalCount)
            if (consensusDecimalsHistory.size >= decimalLockTicksRequired) {
                val modeDecimals = consensusDecimalsHistory
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                if (modeDecimals != null) {
                    lockedDecimals = modeDecimals
                }
            }
        }
    }
}
