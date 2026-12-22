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

enum class ControlPreset(val labelBn: String, val labelEn: String) {
    FAST_SIGNAL("ফাস্ট সিগন্যাল", "Fast Signal"),
    BALANCED("ব্যালেন্সড", "Balanced"),
    STRICT_PRO("স্ট্রিক্ট প্রো", "Strict Pro")
}

enum class ScanSpeedMode(
    val intervalMs: Long,
    val labelBn: String,
    val labelEn: String
) {
    TURBO_350MS(350L, "টার্বো ৩৫০ms", "Turbo 350ms"),
    FAST_500MS(500L, "ফাস্ট ৫০০ms", "Fast 500ms"),
    STANDARD_1000MS(1000L, "স্ট্যান্ডার্ড ১s", "Standard 1s")
}

enum class ControlRuleId(
    val serial: String,
    val titleBn: String,
    val titleEn: String,
    val descBn: String,
    val descEn: String
) {
    PAYOUT_BLOCK(
        serial = "01",
        titleBn = "পেআউট ব্লক গার্ড (Payout Block)",
        titleEn = "Payout Block Guard",
        descBn = "বন্ধ রাখলে ৭৭% বা ১০০% — যেকোনো পেআউটেই সিগন্যাল ব্লক হবে না।",
        descEn = "When OFF, signals never block regardless of 77% or 100% payout."
    ),
    CONFLUENCE_SIGNAL(
        serial = "02",
        titleBn = "মাল্টি-ইন্ডিকেটর কনফ্লুয়েন্স (1m–5m)",
        titleEn = "Multi-Indicator Confluence (1m–5m)",
        descBn = "চালু রাখলে EMA+RSI+MACD+BB+Stoch ৬০%+ মিললেই পরিষ্কার UP/DOWN সিগন্যাল দেবে।",
        descEn = "When ON, >=60% indicator alignment triggers clear UP/DOWN entries."
    ),
    SR_REJECTION(
        serial = "03",
        titleBn = "কঠোর S/R উইক রিজেকশন ফিল্টার",
        titleEn = "Strict S/R Wick Rejection Filter",
        descBn = "বন্ধ রাখলে শুধু কঠিন S/R উইকের অপেক্ষায় বসে থাকবে না; মোমেন্টাম দেখে দ্রুত এন্ট্রি দেবে।",
        descEn = "When OFF, uses live candle momentum instead of waiting for extreme S/R wicks."
    ),
    HTF_BIAS_LOCK(
        serial = "04",
        titleBn = "HTF 15m/1h ও 5m ট্রেন্ড লক",
        titleEn = "HTF 15m/1h & 5m Bias Lock",
        descBn = "বন্ধ রাখলে বড় টাইমফ্রেমের ট্রেন্ডের জন্য ১-৫ মিনিটের এন্ট্রি আটকে যাবে না।",
        descEn = "When OFF, 1m–5m entries are never blocked by HTF/5m stage lock."
    ),
    EMA_TREND_FILTER(
        serial = "05",
        titleBn = "EMA 9/21 ট্রেন্ড অ্যালাইনমেন্ট",
        titleEn = "EMA 9/21 Trend Alignment",
        descBn = "বন্ধ রাখলে EMA9/21 বিপরীত হলেও এন্ট্রি ব্লক করবে না।",
        descEn = "When OFF, skips EMA9/21 directional conflict rejections."
    ),
    RSI_EXHAUSTION(
        serial = "06",
        titleBn = "RSI-14 ওভারবট/ওভারসোল্ড গার্ড",
        titleEn = "RSI-14 Exhaustion Guard",
        descBn = "বন্ধ রাখলে RSI ৭৫+ বা ২৫- হলেও সিগন্যাল বাতিল হবে না।",
        descEn = "When OFF, skips RSI-14 extreme overbought/oversold rejections."
    ),
    WARMUP_15_CANDLES(
        serial = "07",
        titleBn = "১৫ ক্যান্ডেল ওয়ার্মআপ অপেক্ষা",
        titleEn = "15-Candle Warmup Wait",
        descBn = "বন্ধ রাখলে প্রথম মিনিট থেকেই সরাসরি এনালাইসিস শুরু হবে (১৫–৭৫ মিনিট অপেক্ষা লাগবে না)।",
        descEn = "When OFF, analyzes immediately without waiting 15 closed candles."
    ),
    ATR_VOLATILITY(
        serial = "08",
        titleBn = "ATR ভোলাটিলিটি রেঞ্জ ফিল্টার",
        titleEn = "ATR Volatility Band Filter",
        descBn = "বন্ধ রাখলে শান্ত বা ধীর মার্কেটেও ATR_OUT_OF_RANGE ব্লক দেখাবে না।",
        descEn = "When OFF, skips ATR_OUT_OF_RANGE blocks on quiet or fast markets."
    ),
    UTC_SESSION(
        serial = "09",
        titleBn = "UTC সেশন সময় ফিল্টার",
        titleEn = "UTC Session Window Guard",
        descBn = "বন্ধ রাখলে ২৪ ঘণ্টা যেকোনো সময় মার্কেট স্ক্যান ও সিগন্যাল চালু থাকবে।",
        descEn = "When OFF, allows 24/7 scanning without OUTSIDE_SESSION blocks."
    ),
    SPREAD_GUARD(
        serial = "10",
        titleBn = "মার্কেট স্প্রেড গার্ড",
        titleEn = "Market Spread Guard",
        descBn = "বন্ধ রাখলে স্প্রেড বেশি হলেও সিগন্যাল আটকাবে না।",
        descEn = "When OFF, ignores spread threshold rejections."
    ),
    LATENCY_GUARD(
        serial = "11",
        titleBn = "ল্যাটেন্সি STALE গার্ড",
        titleEn = "Latency STALE Guard",
        descBn = "বন্ধ রাখলে OCR স্ক্যান সময় একটু বেশি হলেও STALE বলে এন্ট্রি আটকাবে না।",
        descEn = "When OFF, prevents STALE lock when OCR processing exceeds latency target."
    ),
    LOSS_LIMIT_GUARD(
        serial = "12",
        titleBn = "টানা লস লিমিট কিল-সুইচ",
        titleEn = "Consecutive Loss Limit Guard",
        descBn = "বন্ধ রাখলে টানা লসের পরও নতুন সিগন্যাল আসা বন্ধ হবে না।",
        descEn = "When OFF, disables automatic entry lock after consecutive losses."
    ),
    FAST_CONSENSUS_2FRAME(
        serial = "13",
        titleBn = "২-ফ্রেম ফাস্ট OCR কনসেনসাস",
        titleEn = "2-Frame Fast OCR Consensus",
        descBn = "চালু রাখলে ৩ ফ্রেমের বদলে মাত্র ২ ফ্রেমেই প্রাইস লক করে দ্বিগুণ দ্রুত সিগন্যাল দেবে।",
        descEn = "When ON, locks price in 2 in-band frames instead of 3 for ~2x faster triggers."
    ),
    CANDLE_OPEN_TIMING(
        serial = "14",
        titleBn = "ক্যান্ডেল-ওপেন এন্ট্রি টাইমিং গেট",
        titleEn = "Candle-Open Timing Gate",
        descBn = "চালু রাখলে ক্যান্ডেলের শেষ মুহূর্তে নয়, কেবল প্রথম ~৩৩ সেকেন্ডের ভেতর এন্ট্রি সিগন্যাল দেবে।",
        descEn = "When ON, allows entries only in the fresh first ~33s of a candle (blocks late entries)."
    ),
    A_PLUS_CONFLUENCE_80(
        serial = "15",
        titleBn = "A+ স্ট্রং কনফ্লুয়েন্স গেট (৮০%+)",
        titleEn = "A+ Strong Confluence Gate (80%+)",
        descBn = "চালু রাখলে ৬০% এর বদলে ৪+ ইন্ডিকেটর (৮০%+) একমত হলে তবেই A+ সিগন্যাল দেবে।",
        descEn = "When ON, requires >=80% multi-indicator alignment (4+ factors) for A+ signals."
    ),
    MTF_M5_ALIGNMENT(
        serial = "16",
        titleBn = "M5 ডাবল-টাইমফ্রেম ট্রেন্ড ফিল্টার",
        titleEn = "M5 Double-Timeframe Alignment",
        descBn = "চালু রাখলে 1m–3m সিগন্যাল অবশ্যই লাইভ 5m ক্লোজড ক্যান্ডেল ট্রেন্ডের সাথে মিলতে হবে।",
        descEn = "When ON, requires 1m–3m entries to agree with live closed M5 candle direction."
    ),
    SPIKE_MOMENTUM_BOOST(
        serial = "17",
        titleBn = "ব্রেকআউট স্পাইক ও মোমেন্টাম বুস্ট",
        titleEn = "Breakout Spike Momentum Boost",
        descBn = "চালু রাখলে হাই টিক-স্পিড ও শক্তিশালী ক্যান্ডেল বডি দেখলেই দ্রুত স্পাইক এন্ট্রি দেবে।",
        descEn = "When ON, elevates fast tick-speed + strong body breakouts into rapid boost signals."
    )
}

data class ScannerSettings(
    val minPayoutPercent: Int = 85,
    val maxConsecutiveLosses: Int = 3,
    val maxLatencyMs: Long = 1500L,
    val defaultExpirySeconds: Int = 60,
    val minBodyRatio: Float = 0.45f,
    val srRejectionThreshold: Float = 0.35f,
    val tickRecorderEnabled: Boolean = false,
    val activeWorkflowStage: WorkflowStage = WorkflowStage.M1,
    val analysisTimeframe: com.example.strategy.model.Timeframe = com.example.strategy.model.Timeframe.M1,
    val portraitCrops: Map<CropZone, NormalizedRect> = DefaultCropPresets.portrait(),
    val landscapeCrops: Map<CropZone, NormalizedRect> = DefaultCropPresets.landscape(),
    // Modular Control Rules (serial ON/OFF switches in Controls tab)
    val obs120sEnabled: Boolean = false,
    val enablePayoutBlock: Boolean = false,
    val enableConfluenceSignals: Boolean = true,
    val enableSrRejectionFilter: Boolean = true,
    val enableHtfBiasBlock: Boolean = false,
    val enableRsiExhaustionFilter: Boolean = true,
    val enableWarmupGuard: Boolean = true,
    val enableAtrFilter: Boolean = true,
    val enableUtcSessionGuard: Boolean = true,
    val enableSpreadGuard: Boolean = true,
    val enableLatencyGuard: Boolean = true,
    val enableLossLimitGuard: Boolean = true,
    // Fast & Strong Signal Pro Controls (serial 13-17 + scan speed)
    val scanSpeedMode: ScanSpeedMode = ScanSpeedMode.FAST_500MS,
    val enableFastConsensus: Boolean = true,
    val enableCandleOpenTiming: Boolean = false,
    val enableAPlusConfluence80: Boolean = false,
    val enableMtfM5Alignment: Boolean = false,
    val enableSpikeMomentumBoost: Boolean = true,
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
    val activeWorkflowStage: WorkflowStage = WorkflowStage.M1,
    val activeAnalysisTimeframe: com.example.strategy.model.Timeframe = com.example.strategy.model.Timeframe.M1,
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
    val newYorkActivityScore: Float = 0f,
    // Hardcoded 120-Second Multi-Criteria Observation State Machine (OBS_120S) telemetry
    val obsEnabled: Boolean = false,
    val obsPhase: String = "IDLE",
    val obsRemainingSeconds: Int = 0,
    val obsChopCount: Int = 0,
    val obsP0: Double? = null,
    val obsP60: Double? = null,
    val obsP120: Double? = null,
    val obsFailureReason: String = "",
    // Signal Strength Tier & Adaptive Scan Cadence telemetry
    val signalStrengthTier: String = "--",
    val activeScanIntervalMs: Long = 500L
)
