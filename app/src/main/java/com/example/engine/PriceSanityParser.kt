package com.example.engine

import kotlin.math.abs

sealed class PriceParseResult {
    data class Valid(
        val price: Double,
        val rawFormatted: String = price.toString(),
        val decimalCount: Int = countDecimals(rawFormatted)
    ) : PriceParseResult()

    data class Rejected(val reason: String, val rawText: String) : PriceParseResult()
}

private fun countDecimals(s: String): Int {
    val idx = s.indexOf('.')
    return if (idx < 0) 0 else (s.length - idx - 1).coerceAtLeast(0)
}

/**
 * Stage 2: Strict Regex & Grammar Locking.
 * Rejects ALL unvalidated strings, multi-line noise, arithmetic expressions, and stray characters.
 * Dynamic per-pair decimal locking is driven by TemporalConsensusVoter (never hardcoded FX=5,
 * because Quotex pairs like USD/PHP use 3 decimals such as 64.163 and XAU/USD uses 2).
 */
object PriceSanityParser {

    // Fallback sanity jump guard (TemporalConsensusVoter enforces stricter 0.5% outlier rejection)
    const val MAX_JUMP_FRACTION = 0.02

    val STRICT_PRICE_REGEX = Regex("""^\d{1,6}\.\d{2,5}$""")
    val STRICT_PAYOUT_REGEX = Regex("""^([5-9]\d|100)%$""")
    private val FLEXIBLE_PAYOUT_REGEX = Regex("""(100|[1-9]?\d)\s*%""")
    val STRICT_TIMER_REGEX = Regex("""^[0-5]?\d:[0-5]\d$""")
    private val PAIR_REGEX = Regex("""^[A-Z]{3}\s*/\s*[A-Z]{3}(?:\s*\(?OTC\)?)?$""")

    /**
     * Strictly validates a single-line price string against `^\d{1,6}\.\d{2,5}$`.
     * If [lockedDecimals] is provided (learned dynamically from the first 3 consensus ticks
     * for the active pair), rejects any reading whose decimal count does not match.
     */
    fun parsePrice(
        rawText: String,
        previousValidPrice: Double? = null,
        lastKnownPayout: Int? = null,
        lockedDecimals: Int? = null
    ): PriceParseResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return PriceParseResult.Rejected("EMPTY_READ", trimmed)
        }

        // Reject multi-line noise immediately
        if (trimmed.contains('\n') || trimmed.contains('\r')) {
            return PriceParseResult.Rejected("REGEX_PRICE_FORMAT", trimmed)
        }

        // Reject percent/arithmetic contamination immediately
        if (trimmed.contains('%') || trimmed.contains('-') || trimmed.contains('+')) {
            return PriceParseResult.Rejected("PERCENT_CONTAMINATION", trimmed)
        }

        // Strict full-string regex lock: no partial scraping, no character guessing
        if (!STRICT_PRICE_REGEX.matches(trimmed)) {
            return PriceParseResult.Rejected("REGEX_PRICE_FORMAT", trimmed)
        }

        val decimals = countDecimals(trimmed)
        if (lockedDecimals != null && decimals != lockedDecimals) {
            return PriceParseResult.Rejected("REGEX_DECIMAL_MISMATCH", trimmed)
        }

        val value = trimmed.toDoubleOrNull()
        if (value == null || value <= 0.0 || !value.isFinite()) {
            return PriceParseResult.Rejected("REGEX_PRICE_FORMAT", trimmed)
        }

        // Guard against subtle subtraction artifact (e.g. price - payout == value)
        if (previousValidPrice != null && lastKnownPayout != null && previousValidPrice > lastKnownPayout) {
            val suspectedSubtraction = previousValidPrice - lastKnownPayout.toDouble()
            if (abs(value - suspectedSubtraction) < 0.05) {
                return PriceParseResult.Rejected("PERCENT_CONTAMINATION", trimmed)
            }
        }

        // Fallback hard jump guard (>2% relative to last valid price)
        if (previousValidPrice != null && previousValidPrice > 0.0) {
            val relativeJump = abs(value - previousValidPrice) / previousValidPrice
            if (relativeJump > MAX_JUMP_FRACTION) {
                return PriceParseResult.Rejected("JUMP_OVER_2_PCT", trimmed)
            }
        }

        return PriceParseResult.Valid(
            price = value,
            rawFormatted = trimmed,
            decimalCount = decimals
        )
    }

    /**
     * Strictly validates payout percentage against `^([5-9]\d|100)%$`.
     */
    fun parsePayoutPercent(rawText: String): Int? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || trimmed.contains('\n') || trimmed.contains('\r')) return null
        val match = STRICT_PAYOUT_REGEX.matchEntire(trimmed) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 50..100 }
    }

    /**
     * Flexible payout parser for live Quotex OCR crops (1..100%, tolerates spaces like "92 %" or labels).
     */
    fun parsePayoutFlexible(rawText: String): Int? {
        val strict = parsePayoutPercent(rawText)
        if (strict != null) return strict
        val normalized = rawText.replace('\n', ' ').replace('\r', ' ').trim()
        if (normalized.isEmpty()) return null
        val matches = FLEXIBLE_PAYOUT_REGEX.findAll(normalized).toList()
        for (match in matches.asReversed()) {
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 1..100) {
                return value
            }
        }
        return null
    }

    /**
     * Strictly validates candle countdown timer against `^[0-5]?\d:[0-5]\d$`.
     */
    fun parseTimerSeconds(rawText: String): Int? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || trimmed.contains('\n') || trimmed.contains('\r')) return null
        if (!STRICT_TIMER_REGEX.matches(trimmed)) return null
        val parts = trimmed.split(':')
        if (parts.size != 2) return null
        val minutes = parts[0].toIntOrNull() ?: return null
        val seconds = parts[1].toIntOrNull() ?: return null
        if (minutes !in 0..59 || seconds !in 0..59) return null
        return minutes * 60 + seconds
    }

    /**
     * Parses Quotex pair label and OTC flag strictly from a single clean line.
     */
    fun parsePair(rawText: String): Pair<String, Boolean>? {
        val trimmed = rawText.trim().uppercase()
        if (trimmed.isEmpty() || trimmed.contains('\n') || trimmed.contains('\r')) return null
        if (!PAIR_REGEX.matches(trimmed)) return null
        val isOtc = trimmed.contains("OTC")
        val core = trimmed
            .replace("(OTC)", "")
            .replace("OTC", "")
            .replace(" ", "")
            .trim()
        return core to isOtc
    }
}
