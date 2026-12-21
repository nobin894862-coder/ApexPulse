package com.example.domain

import com.example.data.prefs.AppLanguage

enum class SignalType(val asciiLabel: String) {
    UP("UP"),
    DOWN("DOWN"),
    WAIT("WAIT"),
    STALE("STALE")
}

enum class WorkflowStage(val shortLabel: String, val bengaliLabel: String) {
    HTF_15M_1H("HTF 15m/1h", "বড় টাইমফ্রেম ট্রেন্ড (15m/1h)"),
    M5("5m", "মিডিয়াম কনফার্মেশন (5m)"),
    M1("Watch 1m", "এন্ট্রি ওয়াচ (1m)")
}

enum class TradeMode(val label: String) {
    DEMO("DEMO"),
    PAPER("PAPER"),
    LIVE("LIVE")
}

enum class TradeOutcome(val label: String) {
    PENDING("PENDING"),
    WIN("WIN"),
    LOSS("LOSS"),
    DRAW("DRAW"),
    VOID("VOID")
}

enum class CandleColor(val label: String) {
    BULL("BULL"),
    BEAR("BEAR"),
    DOJI("DOJI")
}

enum class RiskStatus {
    OK,
    WARN_LOW_PAYOUT,
    BLOCK_LOW_PAYOUT,
    BLOCK_LOSS_LIMIT
}

enum class CropZone(val label: String, val bengaliLabel: String) {
    PRICE("Price Axis", "প্রাইস অক্ষ"),
    PAYOUT("Payout %", "পেআউট %"),
    TIMER("Candle Timer", "ক্যান্ডেল টাইমার"),
    PAIR("Pair Name", "পেয়ার নাম"),
    CHART("Candle Area", "ক্যান্ডেল চার্ট")
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun clamped(): NormalizedRect {
        val l = left.coerceIn(0f, 0.92f)
        val t = top.coerceIn(0f, 0.92f)
        val r = right.coerceIn(l + 0.06f, 1f)
        val b = bottom.coerceIn(t + 0.05f, 1f)
        return NormalizedRect(l, t, r, b)
    }

    val width: Float get() = (right - left).coerceAtLeast(0.01f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.01f)
}

object DefaultCropPresets {
    fun portrait(): Map<CropZone, NormalizedRect> = mapOf(
        CropZone.PAIR to NormalizedRect(0.04f, 0.07f, 0.48f, 0.13f),
        CropZone.PAYOUT to NormalizedRect(0.54f, 0.07f, 0.78f, 0.13f),
        CropZone.TIMER to NormalizedRect(0.72f, 0.15f, 0.97f, 0.22f),
        CropZone.PRICE to NormalizedRect(0.76f, 0.24f, 0.99f, 0.70f),
        CropZone.CHART to NormalizedRect(0.04f, 0.24f, 0.74f, 0.70f)
    )

    fun landscape(): Map<CropZone, NormalizedRect> = mapOf(
        CropZone.PAIR to NormalizedRect(0.03f, 0.06f, 0.28f, 0.15f),
        CropZone.PAYOUT to NormalizedRect(0.29f, 0.06f, 0.42f, 0.15f),
        CropZone.TIMER to NormalizedRect(0.74f, 0.14f, 0.92f, 0.24f),
        CropZone.PRICE to NormalizedRect(0.69f, 0.20f, 0.84f, 0.82f),
        CropZone.CHART to NormalizedRect(0.04f, 0.20f, 0.68f, 0.82f)
    )
}

enum class MarketMode(val label: String, val bengaliLabel: String) {
    AUTO("AUTO", "অটো (OCR)"),
    OTC("OTC", "OTC (হার্ড)"),
    REAL("REAL", "REAL (হার্ড)")
}

/**
 * Pure Kotlin resolver strictly enforcing Hard Manual Market Mode Override.
 * When OTC or REAL is selected, OCR's market-type label is completely ignored.
 */
object MarketModeResolver {
    private val otcSuffixRegex = Regex("""\s*\(?OTC\)?\s*$""", RegexOption.IGNORE_CASE)

    fun resolveIsOtc(
        mode: MarketMode,
        ocrIsOtc: Boolean?,
        prevIsOtc: Boolean
    ): Boolean = when (mode) {
        MarketMode.OTC -> true
        MarketMode.REAL -> false
        MarketMode.AUTO -> ocrIsOtc ?: prevIsOtc
    }

    /**
     * Prevents contradictory pair labels when a manual override is active
     * (e.g., never logs "EUR/USD OTC" while MarketMode.REAL is enforced).
     */
    fun normalizePairLabel(rawPair: String, mode: MarketMode): String {
        val trimmed = rawPair.trim()
        if (trimmed.isEmpty() || trimmed == "--") return trimmed.ifEmpty { "--" }
        return when (mode) {
            MarketMode.AUTO -> trimmed
            MarketMode.REAL -> trimmed.replace(otcSuffixRegex, "").trim().ifEmpty { trimmed }
            MarketMode.OTC -> {
                val base = trimmed.replace(otcSuffixRegex, "").trim()
                if (base.isEmpty()) trimmed else "$base OTC"
            }
        }
    }

    fun shouldBypassNewsBlackout(mode: MarketMode, effectiveIsOtc: Boolean): Boolean {
        return mode == MarketMode.OTC || (mode == MarketMode.AUTO && effectiveIsOtc)
    }

    fun shouldBypassSpreadCheck(mode: MarketMode, effectiveIsOtc: Boolean): Boolean {
        return mode == MarketMode.OTC || (mode == MarketMode.AUTO && effectiveIsOtc)
    }
}

enum class StakeMode(val labelEn: String, val labelBn: String) {
    FIXED("Fixed", "ফিক্সড"),
    PERCENTAGE("Compound %", "কম্পাউন্ড %"),
    MARTINGALE("Martingale", "মার্টিনগেল"),
    ANTI_MARTINGALE("Anti-Martingale", "অ্যান্টি-মার্টিনগেল")
}

data class ConfluenceFactorSnapshot(
    val name: String,
    val statusTag: String, // BULL, BEAR, NEUTRAL
    val weightPoints: Int
)

data class ScannerSettings(
    val minPayoutPercent: Int = 85,
    val maxConsecutiveLosses: Int = 3,
    val maxLatencyMs: Long = 1500L,
    val defaultExpirySeconds: Int = 60,
    val minBodyRatio: Float = 0.45f,
    val srRejectionThreshold: Float = 0.35f,
    val tickRecorderEnabled: Boolean = false,
    val activeWorkflowStage: WorkflowStage = WorkflowStage.HTF_15M_1H,
    val portraitCrops: Map<CropZone, NormalizedRect> = DefaultCropPresets.portrait(),
    val landscapeCrops: Map<CropZone, NormalizedRect> = DefaultCropPresets.landscape(),
    // Module 2: Market Filter & Strategy hardening configs
    val isNewsBlackoutActive: Boolean = false,
    val allowedUtcStartHour: Int = 0,
    val allowedUtcEndHour: Int = 23,
    val maxSpreadBps: Double = 15.0,
    val optionalSpreadBps: Double? = null,
    val minAtrRatio: Double = 0.00005, // 5.0E-5 for Forex/OTC M1
    val maxAtrRatio: Double = 0.03,
    val enableEmaRsiFilter: Boolean = true,
    // Module 3: Local alerts & kill-switch configs
    val alertsEnabled: Boolean = true,
    val alertOnSignals: Boolean = true,
    val alertOnKillSwitch: Boolean = true,
    val alertOnFilterBlock: Boolean = false,
    val maxDailyLossPct: Double = 0.03,
    // OCR & Frame Validation Hardening configs
    val useHighContrastFallback: Boolean = true,
    val useCalibratedAnchors: Boolean = false,
    val portraitBuyAnchor: NormalizedRect? = null,
    val portraitSellAnchor: NormalizedRect? = null,
    val landscapeBuyAnchor: NormalizedRect? = null,
    val landscapeSellAnchor: NormalizedRect? = null,
    // Hard Manual Market Mode Override (AUTO / OTC / REAL)
    val marketMode: MarketMode = MarketMode.AUTO,
    // App Language (BN / EN)
    val appLanguage: AppLanguage = AppLanguage.BN,
    // Feature A: Smart Stake & Martingale Calculator configs
    val stakeMode: StakeMode = StakeMode.PERCENTAGE,
    val stakeAccountBalance: Double = 100.0,
    val stakeBaseAmount: Double = 5.0,
    val stakeRiskPercent: Double = 2.0,
    val martingaleMultiplier: Double = 2.15,
    val martingaleMaxSteps: Int = 3,
    // Feature D: Opt-in Telegram & Custom Webhook Dispatcher configs
    val webhookEnabled: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val customWebhookUrl: String = ""
)

data class LiveScannerState(
    val isServiceRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isMenuExpanded: Boolean = false,
    val isCaptureMasked: Boolean = false,
    val signal: SignalType = SignalType.WAIT,
    val hasEntryCall: Boolean = false,
    val signalReason: String = "স্ক্যান শুরু হয়নি",
    val pair: String = "--",
    val isOtc: Boolean = true,
    val marketMode: MarketMode = MarketMode.AUTO,
    val lastValidPrice: Double? = null,
    val payoutPercent: Int? = null,
    val candleSecondsRemaining: Int = 60,
    val lastLatencyMs: Long = 0L,
    val riskStatus: RiskStatus = RiskStatus.OK,
    val consecutiveLosses: Int = 0,
    val activeWorkflowStage: WorkflowStage = WorkflowStage.HTF_15M_1H,
    val htfBias: SignalType = SignalType.WAIT,
    val m5Bias: SignalType = SignalType.WAIT,
    val tickRecorderEnabled: Boolean = false,
    val lastCandleColor: CandleColor = CandleColor.DOJI,
    val lastBodyRatio: Float = 0f,
    val lastUpperWickRatio: Float = 0f,
    val lastLowerWickRatio: Float = 0f,
    val supportLevel: Double? = null,
    val resistanceLevel: Double? = null,
    val framesProcessed: Long = 0L,
    val ocrRejectCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    // Module 2 live strategy telemetry & TTL
    val marketRegime: String = "RANGING",
    val lastFilterCode: String = "PASSED",
    val lastFilterReason: String = "ফিল্টার প্রস্তুত",
    val emaFast: Double? = null,
    val emaSlow: Double? = null,
    val rsi14: Double? = null,
    val macdHistogram: Double? = null,
    val atr14: Double? = null,
    val inferenceDurationMs: Double = 0.0,
    val isBudgetExceeded: Boolean = false,
    val signalExpiresAtWallMs: Long = 0L,
    val closedCandleCount: Int = 0,
    // OCR & Frame Validation Hardening live telemetry
    val isAppInForeground: Boolean = true,
    val isOnChart: Boolean = false,
    val anchorStatus: String = "NOT_ON_CHART",
    val priceMaskMode: String = "NONE",
    val consensusVotes: Int = 0,
    val consensusState: String = "WAITING_VOTES",
    val lockedDecimals: Int? = null,
    val lastOcrLockReason: String = "WAITING_CHART",
    // System Health & Diagnostics live snapshot
    val health: com.example.engine.ScannerHealthSnapshot = com.example.engine.ScannerHealthSnapshot(),
    val newsBlackoutBypassedForOtc: Boolean = false,
    // Live Overlay Calibration & 3-Second Quick Peek state
    val isLiveCalibrating: Boolean = false,
    val isQuickPeeking: Boolean = false,
    val lastOrientationIsLandscape: Boolean = false,
    // Feature B: Multi-Indicator Confluence Matrix live snapshot
    val confluenceScorePercent: Int = 0,
    val confluenceBias: SignalType = SignalType.WAIT,
    val confluenceFactors: List<ConfluenceFactorSnapshot> = emptyList(),
    val bbSqueezeActive: Boolean = false,
    val bbBandwidth: Double? = null,
    val stochK: Double? = null,
    val stochD: Double? = null,
    // Feature C: Session Volatility & Tick Speed Heatmap live snapshot
    val ticksPerMinute: Double = 0.0,
    val ticksPerSecond: Double = 0.0,
    val activeTradingSession: String = "--",
    val sessionVolatilityStatus: String = "IDLE",
    val asianActivityScore: Float = 0f,
    val londonActivityScore: Float = 0f,
    val newYorkActivityScore: Float = 0f
)
