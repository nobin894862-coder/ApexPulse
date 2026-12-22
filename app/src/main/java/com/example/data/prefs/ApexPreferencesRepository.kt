package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.CropZone
import com.example.domain.DefaultCropPresets
import com.example.domain.MarketMode
import com.example.domain.NormalizedRect
import com.example.domain.ScannerSettings
import com.example.domain.StakeMode
import com.example.domain.WorkflowStage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppLanguage(val code: String, val label: String) {
    BN("bn", "বাংলা"),
    EN("en", "English")
}

private val Context.apexPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "apexpulse_preferences"
)

class ApexPreferencesRepository(private val context: Context) {

    private object Keys {
        val MIN_PAYOUT = intPreferencesKey("min_payout_percent")
        val MAX_CONSEC_LOSSES = intPreferencesKey("max_consecutive_losses")
        val MAX_LATENCY_MS = longPreferencesKey("max_latency_ms")
        val DEFAULT_EXPIRY = intPreferencesKey("default_expiry_seconds")
        val MIN_BODY_RATIO = floatPreferencesKey("min_body_ratio")
        val SR_REJECTION = floatPreferencesKey("sr_rejection_threshold")
        val TICK_RECORDER = booleanPreferencesKey("tick_recorder_enabled")
        val WORKFLOW_STAGE = stringPreferencesKey("active_workflow_stage")
        val PORTRAIT_CROPS = stringPreferencesKey("portrait_crops_serialized")
        val LANDSCAPE_CROPS = stringPreferencesKey("landscape_crops_serialized")
        // Module 2 keys
        val NEWS_BLACKOUT = booleanPreferencesKey("news_blackout_active")
        val UTC_START_HOUR = intPreferencesKey("utc_start_hour")
        val UTC_END_HOUR = intPreferencesKey("utc_end_hour")
        val MAX_SPREAD_BPS = doublePreferencesKey("max_spread_bps")
        val OPTIONAL_SPREAD_BPS = doublePreferencesKey("optional_spread_bps")
        val HAS_OPTIONAL_SPREAD = booleanPreferencesKey("has_optional_spread")
        val MIN_ATR_RATIO = doublePreferencesKey("min_atr_ratio")
        val MAX_ATR_RATIO = doublePreferencesKey("max_atr_ratio")
        val ENABLE_EMA_RSI_FILTER = booleanPreferencesKey("enable_ema_rsi_filter")
        // Module 3 keys
        val ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        val ALERT_ON_SIGNALS = booleanPreferencesKey("alert_on_signals")
        val ALERT_ON_KILL_SWITCH = booleanPreferencesKey("alert_on_kill_switch")
        val ALERT_ON_FILTER_BLOCK = booleanPreferencesKey("alert_on_filter_block")
        val MAX_DAILY_LOSS_PCT = doublePreferencesKey("max_daily_loss_pct")
        // OCR Hardening keys
        val HIGH_CONTRAST_FALLBACK = booleanPreferencesKey("use_high_contrast_fallback")
        val USE_CALIBRATED_ANCHORS = booleanPreferencesKey("use_calibrated_anchors")
        val PORTRAIT_BUY_ANCHOR = stringPreferencesKey("portrait_buy_anchor")
        val PORTRAIT_SELL_ANCHOR = stringPreferencesKey("portrait_sell_anchor")
        val LANDSCAPE_BUY_ANCHOR = stringPreferencesKey("landscape_buy_anchor")
        val LANDSCAPE_SELL_ANCHOR = stringPreferencesKey("landscape_sell_anchor")
        // Hard Manual Market Mode Override (defaults to AUTO)
        val MARKET_MODE = stringPreferencesKey("market_mode_override")
        // Language selector (BN / EN)
        val APP_LANGUAGE = stringPreferencesKey("app_language_code")
        // Feature A: Smart Stake & Martingale Calculator configs
        val STAKE_MODE = stringPreferencesKey("stake_mode")
        val STAKE_BALANCE = doublePreferencesKey("stake_balance")
        val STAKE_BASE_AMOUNT = doublePreferencesKey("stake_base_amount")
        val STAKE_RISK_PCT = doublePreferencesKey("stake_risk_pct")
        val MARTINGALE_MULTIPLIER = doublePreferencesKey("martingale_multiplier")
        val MARTINGALE_MAX_STEPS = intPreferencesKey("martingale_max_steps")
        // Feature D: Opt-in Telegram & Webhook Dispatcher configs
        val WEBHOOK_ENABLED = booleanPreferencesKey("webhook_enabled")
        val TELEGRAM_BOT_TOKEN = stringPreferencesKey("telegram_bot_token")
        val TELEGRAM_CHAT_ID = stringPreferencesKey("telegram_chat_id")
        val CUSTOM_WEBHOOK_URL = stringPreferencesKey("custom_webhook_url")
        // Modular Control Center rules & 1m/2m/3m/5m analysis timeframe
        val OBS_120S_ENABLED = booleanPreferencesKey("obs_120s_enabled")
        val ANALYSIS_TIMEFRAME = stringPreferencesKey("analysis_timeframe")
        val ENABLE_PAYOUT_BLOCK = booleanPreferencesKey("ctrl_enable_payout_block")
        val ENABLE_CONFLUENCE_SIGNALS = booleanPreferencesKey("ctrl_enable_confluence_signals")
        val ENABLE_SR_REJECTION_FILTER = booleanPreferencesKey("ctrl_enable_sr_rejection_filter")
        val ENABLE_HTF_BIAS_BLOCK = booleanPreferencesKey("ctrl_enable_htf_bias_block")
        val ENABLE_RSI_EXHAUSTION_FILTER = booleanPreferencesKey("ctrl_enable_rsi_exhaustion_filter")
        val ENABLE_WARMUP_GUARD = booleanPreferencesKey("ctrl_enable_warmup_guard")
        val ENABLE_ATR_FILTER = booleanPreferencesKey("ctrl_enable_atr_filter")
        val ENABLE_UTC_SESSION_GUARD = booleanPreferencesKey("ctrl_enable_utc_session_guard")
        val ENABLE_SPREAD_GUARD = booleanPreferencesKey("ctrl_enable_spread_guard")
        val ENABLE_LATENCY_GUARD = booleanPreferencesKey("ctrl_enable_latency_guard")
        val ENABLE_LOSS_LIMIT_GUARD = booleanPreferencesKey("ctrl_enable_loss_limit_guard")
        val SCAN_SPEED_MODE = stringPreferencesKey("ctrl_scan_speed_mode")
        val ENABLE_FAST_CONSENSUS = booleanPreferencesKey("ctrl_enable_fast_consensus")
        val ENABLE_CANDLE_OPEN_TIMING = booleanPreferencesKey("ctrl_enable_candle_open_timing")
        val ENABLE_A_PLUS_CONFLUENCE_80 = booleanPreferencesKey("ctrl_enable_a_plus_confluence_80")
        val ENABLE_MTF_M5_ALIGNMENT = booleanPreferencesKey("ctrl_enable_mtf_m5_alignment")
        val ENABLE_SPIKE_MOMENTUM_BOOST = booleanPreferencesKey("ctrl_enable_spike_momentum_boost")
    }

    val settings: Flow<ScannerSettings> = context.apexPrefsDataStore.data.map { prefs ->
        val stageName = prefs[Keys.WORKFLOW_STAGE] ?: WorkflowStage.M1.name
        val stage = runCatching { WorkflowStage.valueOf(stageName) }
            .getOrDefault(WorkflowStage.M1)
        val tfName = prefs[Keys.ANALYSIS_TIMEFRAME] ?: com.example.strategy.model.Timeframe.M1.name
        val analysisTf = runCatching { com.example.strategy.model.Timeframe.valueOf(tfName) }
            .getOrDefault(com.example.strategy.model.Timeframe.M1)
            .let {
                if (it in com.example.strategy.model.Timeframe.analysisOptions) it
                else com.example.strategy.model.Timeframe.M1
            }
        val modeName = prefs[Keys.MARKET_MODE] ?: MarketMode.AUTO.name
        val marketMode = runCatching { MarketMode.valueOf(modeName) }
            .getOrDefault(MarketMode.AUTO)
        val langCode = prefs[Keys.APP_LANGUAGE] ?: AppLanguage.BN.code
        val appLanguage = runCatching { AppLanguage.entries.first { it.code == langCode } }
            .getOrDefault(AppLanguage.BN)

        val stakeModeName = prefs[Keys.STAKE_MODE] ?: StakeMode.PERCENTAGE.name
        val stakeMode = runCatching { StakeMode.valueOf(stakeModeName) }
            .getOrDefault(StakeMode.PERCENTAGE)
        val scanSpeedName = prefs[Keys.SCAN_SPEED_MODE] ?: com.example.domain.ScanSpeedMode.FAST_500MS.name
        val scanSpeedMode = runCatching { com.example.domain.ScanSpeedMode.valueOf(scanSpeedName) }
            .getOrDefault(com.example.domain.ScanSpeedMode.FAST_500MS)

        ScannerSettings(
            minPayoutPercent = prefs[Keys.MIN_PAYOUT] ?: 85,
            maxConsecutiveLosses = prefs[Keys.MAX_CONSEC_LOSSES] ?: 3,
            maxLatencyMs = prefs[Keys.MAX_LATENCY_MS] ?: 1500L,
            defaultExpirySeconds = prefs[Keys.DEFAULT_EXPIRY] ?: (analysisTf.durationMs / 1000L).toInt(),
            minBodyRatio = prefs[Keys.MIN_BODY_RATIO] ?: 0.45f,
            srRejectionThreshold = prefs[Keys.SR_REJECTION] ?: 0.35f,
            tickRecorderEnabled = prefs[Keys.TICK_RECORDER] ?: false,
            activeWorkflowStage = stage,
            analysisTimeframe = analysisTf,
            portraitCrops = deserializeCrops(
                prefs[Keys.PORTRAIT_CROPS],
                DefaultCropPresets.portrait()
            ),
            landscapeCrops = deserializeCrops(
                prefs[Keys.LANDSCAPE_CROPS],
                DefaultCropPresets.landscape()
            ),
            obs120sEnabled = prefs[Keys.OBS_120S_ENABLED] ?: false,
            enablePayoutBlock = prefs[Keys.ENABLE_PAYOUT_BLOCK] ?: false,
            enableConfluenceSignals = prefs[Keys.ENABLE_CONFLUENCE_SIGNALS] ?: true,
            enableSrRejectionFilter = prefs[Keys.ENABLE_SR_REJECTION_FILTER] ?: false,
            enableHtfBiasBlock = prefs[Keys.ENABLE_HTF_BIAS_BLOCK] ?: false,
            enableRsiExhaustionFilter = prefs[Keys.ENABLE_RSI_EXHAUSTION_FILTER] ?: true,
            enableWarmupGuard = prefs[Keys.ENABLE_WARMUP_GUARD] ?: false,
            enableAtrFilter = prefs[Keys.ENABLE_ATR_FILTER] ?: false,
            enableUtcSessionGuard = prefs[Keys.ENABLE_UTC_SESSION_GUARD] ?: false,
            enableSpreadGuard = prefs[Keys.ENABLE_SPREAD_GUARD] ?: false,
            enableLatencyGuard = prefs[Keys.ENABLE_LATENCY_GUARD] ?: true,
            enableLossLimitGuard = prefs[Keys.ENABLE_LOSS_LIMIT_GUARD] ?: true,
            scanSpeedMode = scanSpeedMode,
            enableFastConsensus = prefs[Keys.ENABLE_FAST_CONSENSUS] ?: true,
            enableCandleOpenTiming = prefs[Keys.ENABLE_CANDLE_OPEN_TIMING] ?: false,
            enableAPlusConfluence80 = prefs[Keys.ENABLE_A_PLUS_CONFLUENCE_80] ?: false,
            enableMtfM5Alignment = prefs[Keys.ENABLE_MTF_M5_ALIGNMENT] ?: false,
            enableSpikeMomentumBoost = prefs[Keys.ENABLE_SPIKE_MOMENTUM_BOOST] ?: true,
            isNewsBlackoutActive = prefs[Keys.NEWS_BLACKOUT] ?: false,
            allowedUtcStartHour = (prefs[Keys.UTC_START_HOUR] ?: 0).coerceIn(0, 23),
            allowedUtcEndHour = (prefs[Keys.UTC_END_HOUR] ?: 23).coerceIn(0, 23),
            maxSpreadBps = prefs[Keys.MAX_SPREAD_BPS] ?: 15.0,
            optionalSpreadBps = if (prefs[Keys.HAS_OPTIONAL_SPREAD] == true) {
                prefs[Keys.OPTIONAL_SPREAD_BPS]
            } else null,
            minAtrRatio = prefs[Keys.MIN_ATR_RATIO] ?: 0.00005,
            maxAtrRatio = prefs[Keys.MAX_ATR_RATIO] ?: 0.03,
            enableEmaRsiFilter = prefs[Keys.ENABLE_EMA_RSI_FILTER] ?: true,
            alertsEnabled = prefs[Keys.ALERTS_ENABLED] ?: true,
            alertOnSignals = prefs[Keys.ALERT_ON_SIGNALS] ?: true,
            alertOnKillSwitch = prefs[Keys.ALERT_ON_KILL_SWITCH] ?: true,
            alertOnFilterBlock = prefs[Keys.ALERT_ON_FILTER_BLOCK] ?: false,
            maxDailyLossPct = prefs[Keys.MAX_DAILY_LOSS_PCT] ?: 0.03,
            useHighContrastFallback = prefs[Keys.HIGH_CONTRAST_FALLBACK] ?: true,
            useCalibratedAnchors = prefs[Keys.USE_CALIBRATED_ANCHORS] ?: false,
            portraitBuyAnchor = deserializeSingleRect(prefs[Keys.PORTRAIT_BUY_ANCHOR]),
            portraitSellAnchor = deserializeSingleRect(prefs[Keys.PORTRAIT_SELL_ANCHOR]),
            landscapeBuyAnchor = deserializeSingleRect(prefs[Keys.LANDSCAPE_BUY_ANCHOR]),
            landscapeSellAnchor = deserializeSingleRect(prefs[Keys.LANDSCAPE_SELL_ANCHOR]),
            marketMode = marketMode,
            appLanguage = appLanguage,
            stakeMode = stakeMode,
            stakeAccountBalance = (prefs[Keys.STAKE_BALANCE] ?: 100.0).coerceAtLeast(1.0),
            stakeBaseAmount = (prefs[Keys.STAKE_BASE_AMOUNT] ?: 5.0).coerceAtLeast(1.0),
            stakeRiskPercent = (prefs[Keys.STAKE_RISK_PCT] ?: 2.0).coerceIn(0.25, 25.0),
            martingaleMultiplier = (prefs[Keys.MARTINGALE_MULTIPLIER] ?: 2.15).coerceIn(1.2, 4.0),
            martingaleMaxSteps = (prefs[Keys.MARTINGALE_MAX_STEPS] ?: 3).coerceIn(1, 6),
            webhookEnabled = prefs[Keys.WEBHOOK_ENABLED] ?: false,
            telegramBotToken = prefs[Keys.TELEGRAM_BOT_TOKEN] ?: "",
            telegramChatId = prefs[Keys.TELEGRAM_CHAT_ID] ?: "",
            customWebhookUrl = prefs[Keys.CUSTOM_WEBHOOK_URL] ?: ""
        )
    }

    suspend fun updateAnalysisTimeframe(tf: com.example.strategy.model.Timeframe) {
        val safeTf = if (tf in com.example.strategy.model.Timeframe.analysisOptions) tf
        else com.example.strategy.model.Timeframe.M1
        val expirySec = (safeTf.durationMs / 1000L).toInt()
        context.apexPrefsDataStore.edit {
            it[Keys.ANALYSIS_TIMEFRAME] = safeTf.name
            it[Keys.DEFAULT_EXPIRY] = expirySec
            if (safeTf == com.example.strategy.model.Timeframe.M5) {
                it[Keys.WORKFLOW_STAGE] = WorkflowStage.M5.name
            } else {
                it[Keys.WORKFLOW_STAGE] = WorkflowStage.M1.name
            }
        }
    }

    suspend fun updateObs120sEnabled(enabled: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.OBS_120S_ENABLED] = enabled }
    }

    suspend fun updateScanSpeedMode(mode: com.example.domain.ScanSpeedMode) {
        context.apexPrefsDataStore.edit { it[Keys.SCAN_SPEED_MODE] = mode.name }
    }

    suspend fun updateControlRule(rule: com.example.domain.ControlRuleId, enabled: Boolean) {
        context.apexPrefsDataStore.edit { prefs ->
            when (rule) {
                com.example.domain.ControlRuleId.PAYOUT_BLOCK -> prefs[Keys.ENABLE_PAYOUT_BLOCK] = enabled
                com.example.domain.ControlRuleId.CONFLUENCE_SIGNAL -> prefs[Keys.ENABLE_CONFLUENCE_SIGNALS] = enabled
                com.example.domain.ControlRuleId.SR_REJECTION -> prefs[Keys.ENABLE_SR_REJECTION_FILTER] = enabled
                com.example.domain.ControlRuleId.HTF_BIAS_LOCK -> prefs[Keys.ENABLE_HTF_BIAS_BLOCK] = enabled
                com.example.domain.ControlRuleId.EMA_TREND_FILTER -> prefs[Keys.ENABLE_EMA_RSI_FILTER] = enabled
                com.example.domain.ControlRuleId.RSI_EXHAUSTION -> prefs[Keys.ENABLE_RSI_EXHAUSTION_FILTER] = enabled
                com.example.domain.ControlRuleId.WARMUP_15_CANDLES -> prefs[Keys.ENABLE_WARMUP_GUARD] = enabled
                com.example.domain.ControlRuleId.ATR_VOLATILITY -> prefs[Keys.ENABLE_ATR_FILTER] = enabled
                com.example.domain.ControlRuleId.UTC_SESSION -> prefs[Keys.ENABLE_UTC_SESSION_GUARD] = enabled
                com.example.domain.ControlRuleId.SPREAD_GUARD -> prefs[Keys.ENABLE_SPREAD_GUARD] = enabled
                com.example.domain.ControlRuleId.LATENCY_GUARD -> prefs[Keys.ENABLE_LATENCY_GUARD] = enabled
                com.example.domain.ControlRuleId.LOSS_LIMIT_GUARD -> prefs[Keys.ENABLE_LOSS_LIMIT_GUARD] = enabled
                com.example.domain.ControlRuleId.FAST_CONSENSUS_2FRAME -> prefs[Keys.ENABLE_FAST_CONSENSUS] = enabled
                com.example.domain.ControlRuleId.CANDLE_OPEN_TIMING -> prefs[Keys.ENABLE_CANDLE_OPEN_TIMING] = enabled
                com.example.domain.ControlRuleId.A_PLUS_CONFLUENCE_80 -> prefs[Keys.ENABLE_A_PLUS_CONFLUENCE_80] = enabled
                com.example.domain.ControlRuleId.MTF_M5_ALIGNMENT -> prefs[Keys.ENABLE_MTF_M5_ALIGNMENT] = enabled
                com.example.domain.ControlRuleId.SPIKE_MOMENTUM_BOOST -> prefs[Keys.ENABLE_SPIKE_MOMENTUM_BOOST] = enabled
            }
        }
    }

    suspend fun applyControlPreset(preset: com.example.domain.ControlPreset) {
        context.apexPrefsDataStore.edit { prefs ->
            // Always keep Payout Block OFF on presets unless user manually enables it!
            prefs[Keys.ENABLE_PAYOUT_BLOCK] = false
            when (preset) {
                com.example.domain.ControlPreset.FAST_SIGNAL -> {
                    prefs[Keys.ENABLE_CONFLUENCE_SIGNALS] = true
                    prefs[Keys.ENABLE_SR_REJECTION_FILTER] = false
                    prefs[Keys.ENABLE_HTF_BIAS_BLOCK] = false
                    prefs[Keys.ENABLE_EMA_RSI_FILTER] = false
                    prefs[Keys.ENABLE_RSI_EXHAUSTION_FILTER] = false
                    prefs[Keys.ENABLE_WARMUP_GUARD] = false
                    prefs[Keys.ENABLE_ATR_FILTER] = false
                    prefs[Keys.ENABLE_UTC_SESSION_GUARD] = false
                    prefs[Keys.ENABLE_SPREAD_GUARD] = false
                    prefs[Keys.ENABLE_LATENCY_GUARD] = false
                    prefs[Keys.ENABLE_LOSS_LIMIT_GUARD] = true
                    prefs[Keys.SCAN_SPEED_MODE] = com.example.domain.ScanSpeedMode.TURBO_350MS.name
                    prefs[Keys.ENABLE_FAST_CONSENSUS] = true
                    prefs[Keys.ENABLE_CANDLE_OPEN_TIMING] = false
                    prefs[Keys.ENABLE_A_PLUS_CONFLUENCE_80] = false
                    prefs[Keys.ENABLE_MTF_M5_ALIGNMENT] = false
                    prefs[Keys.ENABLE_SPIKE_MOMENTUM_BOOST] = true
                }
                com.example.domain.ControlPreset.BALANCED -> {
                    prefs[Keys.ENABLE_CONFLUENCE_SIGNALS] = true
                    prefs[Keys.ENABLE_SR_REJECTION_FILTER] = false
                    prefs[Keys.ENABLE_HTF_BIAS_BLOCK] = false
                    prefs[Keys.ENABLE_EMA_RSI_FILTER] = true
                    prefs[Keys.ENABLE_RSI_EXHAUSTION_FILTER] = true
                    prefs[Keys.ENABLE_WARMUP_GUARD] = false
                    prefs[Keys.ENABLE_ATR_FILTER] = false
                    prefs[Keys.ENABLE_UTC_SESSION_GUARD] = false
                    prefs[Keys.ENABLE_SPREAD_GUARD] = false
                    prefs[Keys.ENABLE_LATENCY_GUARD] = true
                    prefs[Keys.ENABLE_LOSS_LIMIT_GUARD] = true
                    prefs[Keys.SCAN_SPEED_MODE] = com.example.domain.ScanSpeedMode.FAST_500MS.name
                    prefs[Keys.ENABLE_FAST_CONSENSUS] = true
                    prefs[Keys.ENABLE_CANDLE_OPEN_TIMING] = true
                    prefs[Keys.ENABLE_A_PLUS_CONFLUENCE_80] = false
                    prefs[Keys.ENABLE_MTF_M5_ALIGNMENT] = true
                    prefs[Keys.ENABLE_SPIKE_MOMENTUM_BOOST] = true
                }
                com.example.domain.ControlPreset.STRICT_PRO -> {
                    prefs[Keys.ENABLE_CONFLUENCE_SIGNALS] = true
                    prefs[Keys.ENABLE_SR_REJECTION_FILTER] = true
                    prefs[Keys.ENABLE_HTF_BIAS_BLOCK] = true
                    prefs[Keys.ENABLE_EMA_RSI_FILTER] = true
                    prefs[Keys.ENABLE_RSI_EXHAUSTION_FILTER] = true
                    prefs[Keys.ENABLE_WARMUP_GUARD] = true
                    prefs[Keys.ENABLE_ATR_FILTER] = true
                    prefs[Keys.ENABLE_UTC_SESSION_GUARD] = true
                    prefs[Keys.ENABLE_SPREAD_GUARD] = true
                    prefs[Keys.ENABLE_LATENCY_GUARD] = true
                    prefs[Keys.ENABLE_LOSS_LIMIT_GUARD] = true
                    prefs[Keys.SCAN_SPEED_MODE] = com.example.domain.ScanSpeedMode.FAST_500MS.name
                    prefs[Keys.ENABLE_FAST_CONSENSUS] = false
                    prefs[Keys.ENABLE_CANDLE_OPEN_TIMING] = true
                    prefs[Keys.ENABLE_A_PLUS_CONFLUENCE_80] = true
                    prefs[Keys.ENABLE_MTF_M5_ALIGNMENT] = true
                    prefs[Keys.ENABLE_SPIKE_MOMENTUM_BOOST] = true
                }
            }
        }
    }

    suspend fun updateMinPayout(value: Int) {
        context.apexPrefsDataStore.edit { it[Keys.MIN_PAYOUT] = value.coerceIn(1, 100) }
    }

    suspend fun updateMaxConsecutiveLosses(value: Int) {
        context.apexPrefsDataStore.edit { it[Keys.MAX_CONSEC_LOSSES] = value.coerceIn(1, 15) }
    }

    suspend fun updateMaxLatencyMs(value: Long) {
        context.apexPrefsDataStore.edit { it[Keys.MAX_LATENCY_MS] = value.coerceIn(500L, 5000L) }
    }

    suspend fun updateDefaultExpiry(seconds: Int) {
        context.apexPrefsDataStore.edit { it[Keys.DEFAULT_EXPIRY] = seconds.coerceIn(30, 600) }
    }

    suspend fun updateMinBodyRatio(ratio: Float) {
        context.apexPrefsDataStore.edit { it[Keys.MIN_BODY_RATIO] = ratio.coerceIn(0.2f, 0.9f) }
    }

    suspend fun updateSrRejectionThreshold(ratio: Float) {
        context.apexPrefsDataStore.edit { it[Keys.SR_REJECTION] = ratio.coerceIn(0.15f, 0.8f) }
    }

    suspend fun updateTickRecorder(enabled: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.TICK_RECORDER] = enabled }
    }

    suspend fun updateWorkflowStage(stage: WorkflowStage) {
        context.apexPrefsDataStore.edit { it[Keys.WORKFLOW_STAGE] = stage.name }
    }

    suspend fun saveCrops(isLandscape: Boolean, crops: Map<CropZone, NormalizedRect>) {
        val serialized = serializeCrops(crops)
        context.apexPrefsDataStore.edit { prefs ->
            if (isLandscape) {
                prefs[Keys.LANDSCAPE_CROPS] = serialized
            } else {
                prefs[Keys.PORTRAIT_CROPS] = serialized
            }
        }
    }

    suspend fun resetCrops(isLandscape: Boolean) {
        val defaults = if (isLandscape) DefaultCropPresets.landscape() else DefaultCropPresets.portrait()
        saveCrops(isLandscape, defaults)
    }

    suspend fun updateNewsBlackout(active: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.NEWS_BLACKOUT] = active }
    }

    suspend fun updateMarketMode(mode: MarketMode) {
        context.apexPrefsDataStore.edit { it[Keys.MARKET_MODE] = mode.name }
    }

    suspend fun updateAppLanguage(lang: AppLanguage) {
        context.apexPrefsDataStore.edit { it[Keys.APP_LANGUAGE] = lang.code }
    }

    suspend fun updateStakeConfig(
        mode: StakeMode? = null,
        balance: Double? = null,
        baseAmount: Double? = null,
        riskPercent: Double? = null,
        multiplier: Double? = null,
        maxSteps: Int? = null
    ) {
        context.apexPrefsDataStore.edit { prefs ->
            mode?.let { prefs[Keys.STAKE_MODE] = it.name }
            balance?.let { if (it.isFinite()) prefs[Keys.STAKE_BALANCE] = it.coerceIn(1.0, 1_000_000.0) }
            baseAmount?.let { if (it.isFinite()) prefs[Keys.STAKE_BASE_AMOUNT] = it.coerceIn(1.0, 100_000.0) }
            riskPercent?.let { if (it.isFinite()) prefs[Keys.STAKE_RISK_PCT] = it.coerceIn(0.25, 25.0) }
            multiplier?.let { if (it.isFinite()) prefs[Keys.MARTINGALE_MULTIPLIER] = it.coerceIn(1.2, 4.0) }
            maxSteps?.let { prefs[Keys.MARTINGALE_MAX_STEPS] = it.coerceIn(1, 6) }
        }
    }

    suspend fun updateWebhookConfig(
        enabled: Boolean? = null,
        telegramBotToken: String? = null,
        telegramChatId: String? = null,
        customWebhookUrl: String? = null
    ) {
        context.apexPrefsDataStore.edit { prefs ->
            enabled?.let { prefs[Keys.WEBHOOK_ENABLED] = it }
            telegramBotToken?.let { prefs[Keys.TELEGRAM_BOT_TOKEN] = it.trim() }
            telegramChatId?.let { prefs[Keys.TELEGRAM_CHAT_ID] = it.trim() }
            customWebhookUrl?.let { prefs[Keys.CUSTOM_WEBHOOK_URL] = it.trim() }
        }
    }

    suspend fun updateUtcSessionHours(startHour: Int, endHour: Int) {
        context.apexPrefsDataStore.edit {
            it[Keys.UTC_START_HOUR] = startHour.coerceIn(0, 23)
            it[Keys.UTC_END_HOUR] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun updateMaxSpreadBps(value: Double) {
        context.apexPrefsDataStore.edit { it[Keys.MAX_SPREAD_BPS] = value.coerceIn(1.0, 100.0) }
    }

    suspend fun updateOptionalSpreadBps(value: Double?) {
        context.apexPrefsDataStore.edit {
            if (value == null || !value.isFinite() || value <= 0.0) {
                it[Keys.HAS_OPTIONAL_SPREAD] = false
                it.remove(Keys.OPTIONAL_SPREAD_BPS)
            } else {
                it[Keys.HAS_OPTIONAL_SPREAD] = true
                it[Keys.OPTIONAL_SPREAD_BPS] = value.coerceIn(0.1, 200.0)
            }
        }
    }

    suspend fun updateAtrBounds(minRatio: Double, maxRatio: Double) {
        val safeMin = minRatio.coerceIn(0.00005, 0.02)
        val safeMax = maxRatio.coerceIn(safeMin + 0.0005, 0.10)
        context.apexPrefsDataStore.edit {
            it[Keys.MIN_ATR_RATIO] = safeMin
            it[Keys.MAX_ATR_RATIO] = safeMax
        }
    }

    suspend fun updateEnableEmaRsiFilter(enabled: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.ENABLE_EMA_RSI_FILTER] = enabled }
    }

    suspend fun updateAlertsConfig(
        enabled: Boolean? = null,
        onSignals: Boolean? = null,
        onKillSwitch: Boolean? = null,
        onFilterBlock: Boolean? = null
    ) {
        context.apexPrefsDataStore.edit { prefs ->
            enabled?.let { prefs[Keys.ALERTS_ENABLED] = it }
            onSignals?.let { prefs[Keys.ALERT_ON_SIGNALS] = it }
            onKillSwitch?.let { prefs[Keys.ALERT_ON_KILL_SWITCH] = it }
            onFilterBlock?.let { prefs[Keys.ALERT_ON_FILTER_BLOCK] = it }
        }
    }

    suspend fun updateMaxDailyLossPct(pct: Double) {
        context.apexPrefsDataStore.edit { it[Keys.MAX_DAILY_LOSS_PCT] = pct.coerceIn(0.01, 0.20) }
    }

    suspend fun updateUseHighContrastFallback(enabled: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.HIGH_CONTRAST_FALLBACK] = enabled }
    }

    suspend fun updateUseCalibratedAnchors(enabled: Boolean) {
        context.apexPrefsDataStore.edit { it[Keys.USE_CALIBRATED_ANCHORS] = enabled }
    }

    suspend fun saveAnchorRects(
        isLandscape: Boolean,
        buyAnchor: NormalizedRect,
        sellAnchor: NormalizedRect
    ) {
        val buyStr = serializeSingleRect(buyAnchor.clamped())
        val sellStr = serializeSingleRect(sellAnchor.clamped())
        context.apexPrefsDataStore.edit { prefs ->
            if (isLandscape) {
                prefs[Keys.LANDSCAPE_BUY_ANCHOR] = buyStr
                prefs[Keys.LANDSCAPE_SELL_ANCHOR] = sellStr
            } else {
                prefs[Keys.PORTRAIT_BUY_ANCHOR] = buyStr
                prefs[Keys.PORTRAIT_SELL_ANCHOR] = sellStr
            }
        }
    }

    private fun serializeSingleRect(r: NormalizedRect): String =
        "${r.left},${r.top},${r.right},${r.bottom}"

    private fun deserializeSingleRect(raw: String?): NormalizedRect? {
        if (raw.isNullOrBlank()) return null
        val coords = raw.split(",").mapNotNull { it.toFloatOrNull() }
        return if (coords.size == 4) NormalizedRect(coords[0], coords[1], coords[2], coords[3]).clamped() else null
    }

    private fun serializeCrops(crops: Map<CropZone, NormalizedRect>): String {
        return crops.entries.joinToString(";") { (zone, r) ->
            "${zone.name}:${r.left},${r.top},${r.right},${r.bottom}"
        }
    }

    private fun deserializeCrops(
        raw: String?,
        fallback: Map<CropZone, NormalizedRect>
    ): Map<CropZone, NormalizedRect> {
        if (raw.isNullOrBlank()) return fallback
        val parsed = mutableMapOf<CropZone, NormalizedRect>()
        raw.split(";").forEach { entry ->
            val parts = entry.split(":")
            if (parts.size == 2) {
                val zone = runCatching { CropZone.valueOf(parts[0]) }.getOrNull()
                val coords = parts[1].split(",").mapNotNull { it.toFloatOrNull() }
                if (zone != null && coords.size == 4) {
                    parsed[zone] = NormalizedRect(coords[0], coords[1], coords[2], coords[3]).clamped()
                }
            }
        }
        return if (parsed.size == CropZone.entries.size) parsed else fallback
    }
}
