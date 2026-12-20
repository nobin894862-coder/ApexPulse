package com.example.engine

import kotlin.math.abs

sealed class PriceParseResult {
    data class Valid(val price: Double) : PriceParseResult()
    data class Rejected(val reason: String, val rawText: String) : PriceParseResult()
}

object PriceSanityParser {

    // Maximum permitted single-tick jump relative to previous valid price (2.0%)
    const val MAX_JUMP_FRACTION = 0.02

    private val PERCENT_TOKEN_REGEX = Regex("""\d{1,3}(?:\.\d+)?\s*%""")
    private val PAYOUT_EXACT_REGEX = Regex("""(?:^|\s)(\d{2,3})\s*%(?:\s|$)""")
    private val PRICE_NUMBER_REGEX = Regex("""\b\d{1,6}\.\d{1,6}\b""")
    private val TIMER_REGEX = Regex("""(?:(\d{1,2}):)?(\d{2})""")
    private val PAIR_REGEX = Regex("""[A-Z]{3}\s*/\s*[A-Z]{3}(?:\s*\(?OTC\)?)?""")

    /**
     * Parses a chart price strictly isolated from payout '%' tokens.
     * Prevents cross-contamination such as "1792.84 - 92% = 1700.84" and rejects
     * jumps > 2% from [previousValidPrice].
     */
    fun parsePrice(
        rawText: String,
        previousValidPrice: Double?,
        lastKnownPayout: Int? = null
    ): PriceParseResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return PriceParseResult.Rejected("EMPTY_READ", trimmed)
        }

        // Reject outright arithmetic contamination or percentage tokens attached directly
        val hasPercent = trimmed.contains('%')
        val sanitizedLines = trimmed.lines().mapNotNull { line ->
            val clean = line.trim()
            if (clean.isEmpty()) return@mapNotNull null
            if (clean.contains('%') || clean.contains("payout", ignoreCase = true)) {
                null // isolate and drop payout lines completely
            } else {
                // Also remove any accidental inline percentage fragment
                PERCENT_TOKEN_REGEX.replace(clean, "").trim().takeIf { it.isNotEmpty() }
            }
        }

        if (sanitizedLines.isEmpty()) {
            return PriceParseResult.Rejected(
                if (hasPercent) "PERCENT_CONTAMINATION" else "PARSE_FAILED",
                trimmed
            )
        }

        val candidates = mutableListOf<Double>()
        for (line in sanitizedLines) {
            val normalizedLine = line
                .replace(",", "")
                .replace(" ", "")
                .replace('O', '0')
                .replace('o', '0')

            // Reject arithmetic expressions like "1792.84-92"
            if (normalizedLine.contains('-') || normalizedLine.contains('+')) {
                return PriceParseResult.Rejected("PERCENT_CONTAMINATION", trimmed)
            }

            PRICE_NUMBER_REGEX.findAll(normalizedLine).forEach { match ->
                val value = match.value.toDoubleOrNull()
                if (value != null && value > 0.0 && value.isFinite()) {
                    candidates.add(value)
                }
            }
        }

        if (candidates.isEmpty()) {
            return PriceParseResult.Rejected("PARSE_FAILED", trimmed)
        }

        // Choose candidate closest to previous valid price if multiple axis labels exist
        val chosen = if (previousValidPrice != null && previousValidPrice > 0.0) {
            candidates.minByOrNull { abs(it - previousValidPrice) } ?: candidates.first()
        } else {
            candidates.first()
        }

        // Guard against subtle subtraction artifact (e.g. price - payout == chosen)
        if (previousValidPrice != null && lastKnownPayout != null && previousValidPrice > lastKnownPayout) {
            val suspectedSubtraction = previousValidPrice - lastKnownPayout.toDouble()
            if (abs(chosen - suspectedSubtraction) < 0.05) {
                return PriceParseResult.Rejected("PERCENT_CONTAMINATION", trimmed)
            }
        }

        // Reject jumps > 2% from last valid price
        if (previousValidPrice != null && previousValidPrice > 0.0) {
            val relativeJump = abs(chosen - previousValidPrice) / previousValidPrice
            if (relativeJump > MAX_JUMP_FRACTION) {
                return PriceParseResult.Rejected("JUMP_OVER_2_PCT", trimmed)
            }
        }

        return PriceParseResult.Valid(chosen)
    }

    /**
     * Parses payout % strictly from the isolated Payout crop zone.
     */
    fun parsePayoutPercent(rawText: String): Int? {
        val cleaned = rawText.trim().replace(" ", "")
        val match = PAYOUT_EXACT_REGEX.find(cleaned)
            ?: Regex("""(\d{2,3})%""").find(cleaned)
            ?: return null
        val pct = match.groupValues.lastOrNull { it.isNotEmpty() }?.toIntOrNull() ?: return null
        return pct.takeIf { it in 50..100 }
    }

    /**
     * Parses candle countdown seconds (e.g., "00:42" -> 42).
     */
    fun parseTimerSeconds(rawText: String): Int? {
        val cleaned = rawText.trim()
        val match = TIMER_REGEX.find(cleaned) ?: return null
        val minutes = match.groupValues[1].toIntOrNull() ?: 0
        val seconds = match.groupValues[2].toIntOrNull() ?: return null
        if (seconds !in 0..59) return null
        val total = minutes * 60 + seconds
        return total.takeIf { it in 0..3600 }
    }

    /**
     * Parses Quotex pair label and OTC flag (e.g., "EUR/USD (OTC)" -> Pair("EUR/USD", true)).
     */
    fun parsePair(rawText: String): Pair<String, Boolean>? {
        val upper = rawText.uppercase().replace("\n", " ").trim()
        if (upper.isEmpty()) return null
        val isOtc = upper.contains("OTC")
        val pairMatch = PAIR_REGEX.find(upper)
        if (pairMatch != null) {
            val core = pairMatch.value
                .replace("(OTC)", "")
                .replace("OTC", "")
                .replace(" ", "")
                .trim()
            return core to isOtc
        }
        return null
    }
}
