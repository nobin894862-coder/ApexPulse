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
import com.example.domain.WorkflowStage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
    }

    val settings: Flow<ScannerSettings> = context.apexPrefsDataStore.data.map { prefs ->
        val stageName = prefs[Keys.WORKFLOW_STAGE] ?: WorkflowStage.HTF_15M_1H.name
        val stage = runCatching { WorkflowStage.valueOf(stageName) }
            .getOrDefault(WorkflowStage.HTF_15M_1H)
        val modeName = prefs[Keys.MARKET_MODE] ?: MarketMode.AUTO.name
        val marketMode = runCatching { MarketMode.valueOf(modeName) }
            .getOrDefault(MarketMode.AUTO)

        ScannerSettings(
            minPayoutPercent = prefs[Keys.MIN_PAYOUT] ?: 85,
            maxConsecutiveLosses = prefs[Keys.MAX_CONSEC_LOSSES] ?: 3,
            maxLatencyMs = prefs[Keys.MAX_LATENCY_MS] ?: 1500L,
            defaultExpirySeconds = prefs[Keys.DEFAULT_EXPIRY] ?: 60,
            minBodyRatio = prefs[Keys.MIN_BODY_RATIO] ?: 0.45f,
            srRejectionThreshold = prefs[Keys.SR_REJECTION] ?: 0.35f,
            tickRecorderEnabled = prefs[Keys.TICK_RECORDER] ?: false,
            activeWorkflowStage = stage,
            portraitCrops = deserializeCrops(
                prefs[Keys.PORTRAIT_CROPS],
                DefaultCropPresets.portrait()
            ),
            landscapeCrops = deserializeCrops(
                prefs[Keys.LANDSCAPE_CROPS],
                DefaultCropPresets.landscape()
            ),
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
            marketMode = marketMode
        )
    }

    suspend fun updateMinPayout(value: Int) {
        context.apexPrefsDataStore.edit { it[Keys.MIN_PAYOUT] = value.coerceIn(50, 99) }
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
