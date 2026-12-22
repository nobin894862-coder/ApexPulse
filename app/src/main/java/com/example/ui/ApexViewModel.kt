package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ApexDatabase
import com.example.data.local.CalibrationSampleStore
import com.example.data.local.FilterAuditLogEntity
import com.example.data.local.OcrErrorLogEntity
import com.example.data.local.TradeResultEntity
import com.example.data.prefs.ApexPreferencesRepository
import com.example.data.repository.ApexDataRepository
import com.example.domain.CropZone
import com.example.domain.LiveScannerState
import com.example.domain.NormalizedRect
import com.example.domain.ScannerSettings
import com.example.domain.TradeMode
import com.example.domain.WorkflowStage
import com.example.engine.AnchorCheckResult
import com.example.engine.CandleAnalyzer
import com.example.engine.CandleMetrics
import com.example.engine.MarketStats
import com.example.engine.MlKitOcrEngine
import com.example.engine.FaultTestInjector
import com.example.engine.PriceMaskMode
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.QuotexAnchorDetector
import com.example.engine.SplitComparison
import com.example.alerts.ApexAlertDispatcher
import com.example.alerts.WebhookAlertDispatcher
import com.example.alerts.WebhookDeliveryResult
import com.example.domain.StakeMode
import com.example.engine.StatsCalculator
import com.example.execution.backtest.BacktestRunner
import com.example.execution.backtest.MonteCarloConfig
import com.example.execution.backtest.MonteCarloResult
import com.example.execution.backtest.MonteCarloSimulator
import com.example.execution.guard.ExecutionGuard
import com.example.execution.model.BacktestConfig
import com.example.execution.model.BacktestMetrics
import com.example.execution.risk.RiskManager
import com.example.service.ScannerSessionHub
import com.example.storage.backup.BackupManager
import com.example.storage.backup.BackupVerifyResult
import com.example.storage.recovery.RecoverySnapshot
import com.example.storage.recovery.StateRecoveryCoordinator
import com.example.strategy.model.Timeframe
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MarketLabUiState(
    val isOtc: Boolean = true,
    val tradesDesc: List<TradeResultEntity> = emptyList(),
    val hypotheticalWaitDesc: List<TradeResultEntity> = emptyList(),
    val stats: MarketStats = StatsCalculator.calculate(emptyList()),
    val split: SplitComparison = StatsCalculator.chronologicalSplit(emptyList()),
    val equityCurvePoints: List<Double> = emptyList(),
    val obsComparison: com.example.engine.ObsComparisonSummary = StatsCalculator.compareObsModes(emptyList())
)

data class CalibrationOcrPreview(
    val isLandscape: Boolean,
    val pairRaw: String,
    val pairParsed: String?,
    val isOtc: Boolean?,
    val payoutRaw: String,
    val payoutParsed: Int?,
    val timerRaw: String,
    val timerSeconds: Int?,
    val priceRaw: String,
    val priceResult: PriceParseResult,
    val candle: CandleMetrics,
    val latencyMs: Long,
    val anchorResult: AnchorCheckResult = AnchorCheckResult(false, false, false, 0f, 0f, "NOT_ON_CHART"),
    val maskMode: PriceMaskMode = PriceMaskMode.NONE,
    val maskedPriceBitmap: Bitmap? = null
)

class ApexViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = ApexPreferencesRepository(application)
    private val dataRepo = ApexDataRepository(ApexDatabase.getInstance(application))
    private val sampleStore = CalibrationSampleStore(application)
    private val calibrationOcrEngine = MlKitOcrEngine()
    private val alertDispatcher = ApexAlertDispatcher(application)
    private val backupManager = BackupManager(File(application.filesDir, "backups"))
    private val recoveryCoordinator = StateRecoveryCoordinator(
        checkpointDao = dataRepo.botCheckpointDao,
        tradeJournalDao = dataRepo.tradeJournalDao,
        backupManager = backupManager
    )
    private val executionGuard = ExecutionGuard()
    private val faultTestInjector = FaultTestInjector(ScannerSessionHub.diagnosticsTracker)
    private var faultTestJob: kotlinx.coroutines.Job? = null

    private val _recoverySnapshot = MutableStateFlow<RecoverySnapshot?>(null)
    val recoverySnapshot: StateFlow<RecoverySnapshot?> = _recoverySnapshot.asStateFlow()

    private val _backupStatusMessage = MutableStateFlow<String?>(null)
    val backupStatusMessage: StateFlow<String?> = _backupStatusMessage.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    val candleCount: StateFlow<Int> = dataRepo.candleCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val journalCount: StateFlow<Int> = dataRepo.journalCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    private val _backtestConfig = MutableStateFlow(BacktestConfig())
    val backtestConfig: StateFlow<BacktestConfig> = _backtestConfig.asStateFlow()

    private val _backtestResult = MutableStateFlow<BacktestMetrics?>(null)
    val backtestResult: StateFlow<BacktestMetrics?> = _backtestResult.asStateFlow()

    private val _backtestClosedCandleCount = MutableStateFlow(0)
    val backtestClosedCandleCount: StateFlow<Int> = _backtestClosedCandleCount.asStateFlow()

    private val _isBacktestRunning = MutableStateFlow(false)
    val isBacktestRunning: StateFlow<Boolean> = _isBacktestRunning.asStateFlow()

    private val _backtestMessage = MutableStateFlow<String?>(null)
    val backtestMessage: StateFlow<String?> = _backtestMessage.asStateFlow()

    private val _monteCarloResult = MutableStateFlow<MonteCarloResult?>(null)
    val monteCarloResult: StateFlow<MonteCarloResult?> = _monteCarloResult.asStateFlow()

    private val _webhookTestStatus = MutableStateFlow<String?>(null)
    val webhookTestStatus: StateFlow<String?> = _webhookTestStatus.asStateFlow()

    private val _isWebhookTesting = MutableStateFlow(false)
    val isWebhookTesting: StateFlow<Boolean> = _isWebhookTesting.asStateFlow()

    private val _portraitSampleBitmap = MutableStateFlow<Bitmap?>(null)
    val portraitSampleBitmap: StateFlow<Bitmap?> = _portraitSampleBitmap.asStateFlow()

    private val _landscapeSampleBitmap = MutableStateFlow<Bitmap?>(null)
    val landscapeSampleBitmap: StateFlow<Bitmap?> = _landscapeSampleBitmap.asStateFlow()

    private val _calibrationOcrPreview = MutableStateFlow<CalibrationOcrPreview?>(null)
    val calibrationOcrPreview: StateFlow<CalibrationOcrPreview?> = _calibrationOcrPreview.asStateFlow()

    private val _isCalibrationOcrRunning = MutableStateFlow(false)
    val isCalibrationOcrRunning: StateFlow<Boolean> = _isCalibrationOcrRunning.asStateFlow()

    private val _calibrationSampleError = MutableStateFlow<String?>(null)
    val calibrationSampleError: StateFlow<String?> = _calibrationSampleError.asStateFlow()

    val liveState: StateFlow<LiveScannerState> = ScannerSessionHub.state

    val settings: StateFlow<ScannerSettings> = prefsRepo.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ScannerSettings()
    )

    init {
        viewModelScope.launch {
            _portraitSampleBitmap.value = sampleStore.loadSample(isLandscape = false)
            _landscapeSampleBitmap.value = sampleStore.loadSample(isLandscape = true)
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val persisted = prefsRepo.settings.first()
                _recoverySnapshot.value = recoveryCoordinator.recover(
                    executionGuard = executionGuard,
                    maxDailyLossPct = persisted.maxDailyLossPct
                )
            }
        }
    }

    private val _selectedMarketIsOtc = MutableStateFlow(true)
    val selectedMarketIsOtc: StateFlow<Boolean> = _selectedMarketIsOtc.asStateFlow()

    val tickCount: StateFlow<Int> = dataRepo.tickCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val ocrErrorLogs: StateFlow<List<OcrErrorLogEntity>> = dataRepo.ocrErrorLogs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val filterAuditLogs: StateFlow<List<FilterAuditLogEntity>> = dataRepo.filterAuditLogs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allTradesForExport: StateFlow<List<TradeResultEntity>> = dataRepo.allTrades.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val marketLabState: StateFlow<MarketLabUiState> = combine(
        _selectedMarketIsOtc,
        combine(
            dataRepo.observeMarketChronological(true),
            dataRepo.observeMarketChronological(false)
        ) { otcAsc, realAsc -> otcAsc to realAsc },
        combine(
            dataRepo.observeHypotheticalWait(true),
            dataRepo.observeHypotheticalWait(false)
        ) { otcWait, realWait -> otcWait to realWait },
        settings.map { it.minPayoutPercent }
    ) { isOtc, decidedPair, waitPair, minPayout ->
        val activeAsc = if (isOtc) decidedPair.first else decidedPair.second
        val activeWait = if (isOtc) waitPair.first else waitPair.second
        MarketLabUiState(
            isOtc = isOtc,
            tradesDesc = activeAsc.sortedByDescending { it.timestampMs },
            hypotheticalWaitDesc = activeWait,
            stats = StatsCalculator.calculate(activeAsc, minPayout.toDouble()),
            split = StatsCalculator.chronologicalSplit(activeAsc, minPayout.toDouble()),
            equityCurvePoints = StatsCalculator.computeEquityCurvePoints(activeAsc),
            obsComparison = StatsCalculator.compareObsModes(activeAsc, minPayout.toDouble())
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MarketLabUiState()
    )

    val consecutiveLosses: StateFlow<Int> = dataRepo.allTrades.map { list ->
        var streak = 0
        for (item in list) {
            if (item.isHypotheticalWait) continue
            if (item.result == "PENDING" || item.result == "DRAW" || item.result == "VOID") continue
            if (item.result == "LOSS") {
                streak++
            } else {
                break
            }
        }
        streak
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val consecutiveWins: StateFlow<Int> = dataRepo.allTrades.map { list ->
        var streak = 0
        for (item in list) {
            if (item.isHypotheticalWait) continue
            if (item.result == "PENDING" || item.result == "DRAW" || item.result == "VOID") continue
            if (item.result == "WIN") {
                streak++
            } else {
                break
            }
        }
        streak
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    fun selectMarketTab(isOtc: Boolean) {
        _selectedMarketIsOtc.value = isOtc
    }

    fun updateWorkflowStage(stage: WorkflowStage) {
        viewModelScope.launch {
            prefsRepo.updateWorkflowStage(stage)
            ScannerSessionHub.update { it.copy(activeWorkflowStage = stage) }
        }
    }

    fun updateTickRecorder(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateTickRecorder(enabled)
            ScannerSessionHub.update { it.copy(tickRecorderEnabled = enabled) }
        }
    }

    fun updateMinPayout(value: Int) {
        viewModelScope.launch { prefsRepo.updateMinPayout(value) }
    }

    fun updateMaxConsecutiveLosses(value: Int) {
        viewModelScope.launch { prefsRepo.updateMaxConsecutiveLosses(value) }
    }

    fun updateMaxLatencyMs(value: Long) {
        viewModelScope.launch { prefsRepo.updateMaxLatencyMs(value) }
    }

    fun updateDefaultExpiry(seconds: Int) {
        viewModelScope.launch { prefsRepo.updateDefaultExpiry(seconds) }
    }

    fun updateMinBodyRatio(ratio: Float) {
        viewModelScope.launch { prefsRepo.updateMinBodyRatio(ratio) }
    }

    fun updateSrRejectionThreshold(ratio: Float) {
        viewModelScope.launch { prefsRepo.updateSrRejectionThreshold(ratio) }
    }

    fun saveCrops(isLandscape: Boolean, crops: Map<CropZone, NormalizedRect>) {
        viewModelScope.launch { prefsRepo.saveCrops(isLandscape, crops) }
    }

    fun resetCrops(isLandscape: Boolean) {
        viewModelScope.launch { prefsRepo.resetCrops(isLandscape) }
    }

    fun updateNewsBlackout(active: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateNewsBlackout(active)
            val currentMode = settings.value.marketMode
            ScannerSessionHub.update {
                val effectiveOtc = com.example.domain.MarketModeResolver.resolveIsOtc(
                    mode = currentMode,
                    ocrIsOtc = null,
                    prevIsOtc = it.isOtc
                )
                it.copy(
                    isOtc = effectiveOtc,
                    marketMode = currentMode,
                    newsBlackoutBypassedForOtc = active &&
                        com.example.domain.MarketModeResolver.shouldBypassNewsBlackout(currentMode, effectiveOtc)
                )
            }
        }
    }

    fun updateMarketMode(mode: com.example.domain.MarketMode) {
        viewModelScope.launch {
            prefsRepo.updateMarketMode(mode)
            val blackoutActive = settings.value.isNewsBlackoutActive
            ScannerSessionHub.update {
                val effectiveOtc = com.example.domain.MarketModeResolver.resolveIsOtc(
                    mode = mode,
                    ocrIsOtc = null,
                    prevIsOtc = it.isOtc
                )
                it.copy(
                    marketMode = mode,
                    isOtc = effectiveOtc,
                    pair = com.example.domain.MarketModeResolver.normalizePairLabel(it.pair, mode),
                    newsBlackoutBypassedForOtc = blackoutActive &&
                        com.example.domain.MarketModeResolver.shouldBypassNewsBlackout(mode, effectiveOtc)
                )
            }
        }
    }

    fun updateAppLanguage(lang: com.example.data.prefs.AppLanguage) {
        viewModelScope.launch {
            prefsRepo.updateAppLanguage(lang)
        }
    }

    fun updateAnalysisTimeframe(tf: Timeframe) {
        viewModelScope.launch {
            prefsRepo.updateAnalysisTimeframe(tf)
            ScannerSessionHub.update {
                it.copy(
                    activeAnalysisTimeframe = tf,
                    activeWorkflowStage = if (tf == Timeframe.M5) WorkflowStage.M5 else WorkflowStage.M1
                )
            }
        }
    }

    fun updateObs120sEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateObs120sEnabled(enabled)
            ScannerSessionHub.update {
                if (!enabled) {
                    it.copy(
                        obsEnabled = false,
                        obsPhase = "IDLE",
                        obsRemainingSeconds = 0,
                        obsChopCount = 0,
                        obsP0 = null,
                        obsP60 = null,
                        obsP120 = null,
                        obsFailureReason = ""
                    )
                } else {
                    it.copy(obsEnabled = true)
                }
            }
        }
    }

    fun updateScanSpeedMode(mode: com.example.domain.ScanSpeedMode) {
        viewModelScope.launch {
            prefsRepo.updateScanSpeedMode(mode)
            ScannerSessionHub.update { it.copy(activeScanIntervalMs = mode.intervalMs) }
        }
    }

    fun updateControlRule(rule: com.example.domain.ControlRuleId, enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateControlRule(rule, enabled)
        }
    }

    fun applyControlPreset(preset: com.example.domain.ControlPreset) {
        viewModelScope.launch {
            prefsRepo.applyControlPreset(preset)
        }
    }

    /**
     * Toggles isolated in-memory Fault Test mode (1 synthetic bad frame/sec).
     * Never writes to Room trade_results or filter_audit_logs.
     * Auto-stops isFaultTestActive = false when 10 consecutive drops trigger HALTED.
     */
    fun toggleFaultTest(enable: Boolean) {
        faultTestJob?.cancel()
        faultTestJob = null
        ScannerSessionHub.diagnosticsTracker.setFaultTestActive(enable)
        ScannerSessionHub.refreshHealth()
        if (!enable) return

        faultTestJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                val basePrice = ScannerSessionHub.state.value.lastValidPrice ?: 1.08425
                val outcome = faultTestInjector.injectNextFault(basePrice = basePrice)
                ScannerSessionHub.refreshHealth()
                if (outcome.triggeredHalt) {
                    // Edge case: diagnosticsTracker already flipped isFaultTestActive = false
                    break
                }
                kotlinx.coroutines.delay(1_000L)
            }
        }
    }

    /**
     * One-tap Reset & Resume clearing HALTED state, consecutive drops, and Fault Test flag.
     */
    fun resetDiagnosticsAndResume() {
        faultTestJob?.cancel()
        faultTestJob = null
        ScannerSessionHub.resetDiagnosticsAndResume()
    }

    fun updateUtcSessionHours(startHour: Int, endHour: Int) {
        viewModelScope.launch { prefsRepo.updateUtcSessionHours(startHour, endHour) }
    }

    fun updateMaxSpreadBps(value: Double) {
        viewModelScope.launch { prefsRepo.updateMaxSpreadBps(value) }
    }

    fun updateOptionalSpreadBps(value: Double?) {
        viewModelScope.launch { prefsRepo.updateOptionalSpreadBps(value) }
    }

    fun updateAtrBounds(minRatio: Double, maxRatio: Double) {
        viewModelScope.launch { prefsRepo.updateAtrBounds(minRatio, maxRatio) }
    }

    fun updateEnableEmaRsiFilter(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateEnableEmaRsiFilter(enabled) }
    }

    fun clearFilterAuditLogs() {
        viewModelScope.launch { dataRepo.clearFilterAuditLogs() }
    }

    fun createAtomicBackup() {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            try {
                val checkpoint = dataRepo.getCheckpoint()
                    ?: recoveryCoordinator.saveCheckpoint(
                        mode = "PAPER",
                        isKillSwitchActive = false,
                        dailyRealizedPnl = BigDecimal.ZERO,
                        lastSequenceId = 0L
                    )
                val journal = dataRepo.getAllJournalAsc()
                val summary = backupManager.writeAtomicBackup(
                    checkpoint = checkpoint,
                    journal = journal
                )
                _recoverySnapshot.value = recoveryCoordinator.recover(
                    executionGuard = executionGuard,
                    maxDailyLossPct = settings.value.maxDailyLossPct
                )
                _backupStatusMessage.value =
                    "অ্যাটমিক ব্যাকআপ সম্পন্ন (${summary.retainedCount}/7 সংরক্ষিত) • SHA-256: ${summary.envelope.sha256Checksum.take(12)}..."
            } catch (e: Exception) {
                _backupStatusMessage.value = "ব্যাকআপ তৈরি ব্যর্থ: ${e.message ?: "অজানা ত্রুটি"}"
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun verifyAndRestoreLatestBackup() {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            try {
                when (val result = backupManager.verifyLatestBackup()) {
                    is BackupVerifyResult.Valid -> {
                        val count = recoveryCoordinator.restoreFromBackupFile(result)
                        _recoverySnapshot.value = recoveryCoordinator.recover(
                            executionGuard = executionGuard,
                            maxDailyLossPct = settings.value.maxDailyLossPct
                        )
                        _backupStatusMessage.value =
                            "SHA-256 যাচাই সফল! $count টি জার্নাল ও চেকপয়েন্ট রিস্টোর হয়েছে।"
                    }
                    is BackupVerifyResult.Invalid -> {
                        _backupStatusMessage.value = "ব্যাকআপ যাচাই ব্যর্থ: ${result.reason}"
                    }
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    suspend fun buildBackupJsonExport(): String = withContext(Dispatchers.IO) {
        val checkpoint = dataRepo.getCheckpoint()
        val journal = dataRepo.getAllJournalAsc()
        backupManager.serializeForExternalExport(checkpoint, journal)
    }

    fun updateAlertsConfig(
        enabled: Boolean? = null,
        onSignals: Boolean? = null,
        onKillSwitch: Boolean? = null,
        onFilterBlock: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateAlertsConfig(
                enabled = enabled,
                onSignals = onSignals,
                onKillSwitch = onKillSwitch,
                onFilterBlock = onFilterBlock
            )
        }
    }

    fun updateMaxDailyLossPct(pct: Double) {
        val clamped = pct.coerceIn(0.01, 0.20)
        _backtestConfig.value = _backtestConfig.value.copy(maxDailyLossPct = clamped)
        viewModelScope.launch { prefsRepo.updateMaxDailyLossPct(clamped) }
    }

    fun sendTestAlert() {
        alertDispatcher.sendTestAlert()
    }

    fun updateStakeConfig(
        mode: StakeMode? = null,
        balance: Double? = null,
        baseAmount: Double? = null,
        riskPercent: Double? = null,
        multiplier: Double? = null,
        maxSteps: Int? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateStakeConfig(
                mode = mode,
                balance = balance,
                baseAmount = baseAmount,
                riskPercent = riskPercent,
                multiplier = multiplier,
                maxSteps = maxSteps
            )
        }
    }

    fun updateWebhookConfig(
        enabled: Boolean? = null,
        telegramBotToken: String? = null,
        telegramChatId: String? = null,
        customWebhookUrl: String? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateWebhookConfig(
                enabled = enabled,
                telegramBotToken = telegramBotToken,
                telegramChatId = telegramChatId,
                customWebhookUrl = customWebhookUrl
            )
        }
    }

    fun sendTestWebhook() {
        if (_isWebhookTesting.value) return
        viewModelScope.launch {
            _isWebhookTesting.value = true
            _webhookTestStatus.value = null
            try {
                val snap = prefsRepo.settings.first()
                _webhookTestStatus.value = when (val res = WebhookAlertDispatcher.sendTestWebhook(snap)) {
                    is WebhookDeliveryResult.Sent -> "OK: ${res.targets.joinToString(", ")}"
                    is WebhookDeliveryResult.Failed -> "ERR: ${res.reason}"
                    WebhookDeliveryResult.NotConfigured -> "NOT_CONFIGURED"
                }
            } finally {
                _isWebhookTesting.value = false
            }
        }
    }

    fun runMonteCarloSimulation(
        initialCapital: Double,
        stakeFractionPerTrade: Double,
        winRate: Double,
        payoutDecimal: Double,
        tradesPerRun: Int = 100
    ) {
        viewModelScope.launch(Dispatchers.Default) {
            val result = MonteCarloSimulator.run(
                MonteCarloConfig(
                    initialCapital = initialCapital,
                    stakeFractionPerTrade = stakeFractionPerTrade,
                    winRate = winRate,
                    payoutDecimal = payoutDecimal,
                    tradesPerRun = tradesPerRun
                )
            )
            _monteCarloResult.value = result
        }
    }

    fun updateBacktestConfig(config: BacktestConfig) {
        _backtestConfig.value = config
    }

    fun runBacktestOnRecordedTicks(timeframe: Timeframe = Timeframe.M1) {
        if (_isBacktestRunning.value) return
        viewModelScope.launch(Dispatchers.Default) {
            _isBacktestRunning.value = true
            _backtestMessage.value = null
            try {
                val ticks = dataRepo.getAllTicksAsc()
                val cfg = _backtestConfig.value.copy(
                    maxDailyLossPct = settings.value.maxDailyLossPct
                )
                val runner = BacktestRunner(cfg)
                val closedCandles = runner.aggregateTicksToClosedCandles(ticks, timeframe)
                _backtestClosedCandleCount.value = closedCandles.size

                if (closedCandles.size < 6) {
                    _backtestResult.value = null
                    _backtestMessage.value =
                        "পর্যাপ্ত ক্লোজড ক্যান্ডেল নেই (${closedCandles.size}/6, টিক: ${ticks.size})। " +
                            "স্ক্যানার ট্যাবে Tick Recorder চালু করে বাস্তব Quotex টিক সংগ্রহ করুন — কোনো নকল ডেটা দেখানো হয় না।"
                } else {
                    val metrics = runner.run(closedCandles)
                    _backtestResult.value = metrics
                    _backtestMessage.value =
                        "${closedCandles.size}টি ক্লোজড ক্যান্ডেলে (${timeframe.name}) ডিটারমিনিস্টিক ব্যাকটেস্ট সম্পন্ন হয়েছে।"
                }
            } catch (e: Exception) {
                _backtestResult.value = null
                _backtestMessage.value = "ব্যাকটেস্ট চালাতে সমস্যা হয়েছে: ${e.message ?: "অজানা ত্রুটি"}"
            } finally {
                _isBacktestRunning.value = false
            }
        }
    }

    fun calculatePreviewPositionSize(
        equity: BigDecimal,
        riskPerTradePct: Double,
        entryPrice: BigDecimal,
        stopLoss: BigDecimal
    ): BigDecimal {
        return RiskManager(settings.value.maxDailyLossPct).calculatePositionSize(
            equity = equity,
            riskPerTradePct = riskPerTradePct,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            scale = 4
        )
    }

    fun addManualPaperTrade(
        pair: String,
        isOtc: Boolean,
        mode: TradeMode,
        direction: String,
        entryPrice: Double,
        expiryPrice: Double?,
        expirySeconds: Int,
        payoutPercent: Int,
        result: String,
        latencyMs: Long,
        notes: String
    ) {
        viewModelScope.launch {
            val cleanPair = pair.trim().uppercase().ifEmpty { "EUR/USD" }
            val entity = TradeResultEntity(
                timestampMs = System.currentTimeMillis(),
                pair = cleanPair,
                isOtc = isOtc,
                mode = mode.label,
                expirySeconds = expirySeconds,
                timeframeStage = settings.value.activeWorkflowStage.shortLabel,
                direction = direction,
                entryPrice = entryPrice,
                expiryPrice = expiryPrice,
                payoutPercent = payoutPercent,
                result = result,
                isHypotheticalWait = direction == "WAIT",
                latencyMs = latencyMs,
                notes = notes.trim(),
                obsMode = if (settings.value.obs120sEnabled) "ON" else "OFF"
            )
            dataRepo.insertTrade(entity)
        }
    }

    fun resolvePendingTrade(trade: TradeResultEntity, outcome: String, expiryPrice: Double?) {
        viewModelScope.launch {
            dataRepo.updateTrade(
                trade.copy(
                    result = outcome,
                    expiryPrice = expiryPrice ?: trade.expiryPrice ?: trade.entryPrice
                )
            )
        }
    }

    fun deleteTrade(id: Long) {
        viewModelScope.launch { dataRepo.deleteTrade(id) }
    }

    fun clearTrades() {
        viewModelScope.launch { dataRepo.clearTrades() }
    }

    fun clearTicks() {
        viewModelScope.launch { dataRepo.clearTicks() }
    }

    fun clearOcrLogs() {
        viewModelScope.launch { dataRepo.clearOcrLogs() }
    }

    fun buildCsvExport(filterOtcOnly: Boolean? = null): String {
        val list = when (filterOtcOnly) {
            null -> allTradesForExport.value
            else -> allTradesForExport.value.filter { it.isOtc == filterOtcOnly }
        }
        return StatsCalculator.toCsv(list)
    }

    fun saveCalibrationSample(isLandscape: Boolean, uri: Uri) {
        viewModelScope.launch {
            _calibrationSampleError.value = null
            val bitmap = sampleStore.saveSample(isLandscape, uri)
            if (bitmap != null) {
                if (isLandscape) {
                    _landscapeSampleBitmap.value = bitmap
                } else {
                    _portraitSampleBitmap.value = bitmap
                }
                _calibrationOcrPreview.value = null
            } else {
                _calibrationSampleError.value = "স্ক্রিনশট লোড করা যায়নি। অন্য একটি ছবি চেষ্টা করুন।"
            }
        }
    }

    fun clearCalibrationSample(isLandscape: Boolean) {
        viewModelScope.launch {
            sampleStore.clearSample(isLandscape)
            if (isLandscape) {
                _landscapeSampleBitmap.value = null
            } else {
                _portraitSampleBitmap.value = null
            }
            _calibrationOcrPreview.value = null
            _calibrationSampleError.value = null
        }
    }

    fun updateUseHighContrastFallback(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateUseHighContrastFallback(enabled) }
    }

    fun updateUseCalibratedAnchors(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateUseCalibratedAnchors(enabled) }
    }

    fun saveAnchorRects(
        isLandscape: Boolean,
        buyAnchor: NormalizedRect,
        sellAnchor: NormalizedRect
    ) {
        viewModelScope.launch { prefsRepo.saveAnchorRects(isLandscape, buyAnchor, sellAnchor) }
    }

    private fun replacePreview(next: CalibrationOcrPreview?) {
        val oldBmp = _calibrationOcrPreview.value?.maskedPriceBitmap
        _calibrationOcrPreview.value = next
        if (oldBmp != null && oldBmp !== next?.maskedPriceBitmap && !oldBmp.isRecycled) {
            oldBmp.recycle()
        }
    }

    fun clearCalibrationOcrPreview() {
        replacePreview(null)
    }

    fun runCalibrationOcrTest(
        isLandscape: Boolean,
        draftCrops: Map<CropZone, NormalizedRect>,
        draftBuyAnchor: NormalizedRect? = null,
        draftSellAnchor: NormalizedRect? = null,
        useCalibratedAnchors: Boolean = settings.value.useCalibratedAnchors,
        useHighContrastFallback: Boolean = settings.value.useHighContrastFallback
    ) {
        val source = if (isLandscape) _landscapeSampleBitmap.value else _portraitSampleBitmap.value
        if (source == null || source.isRecycled) return
        if (_isCalibrationOcrRunning.value) return

        viewModelScope.launch(Dispatchers.Default) {
            _isCalibrationOcrRunning.value = true
            val startMs = System.currentTimeMillis()
            try {
                // Stage 4: Anchor check (single-frame diagnostic report in Calibration)
                val anchorResult = QuotexAnchorDetector.detect(
                    fullFrame = source,
                    isLandscape = isLandscape,
                    useCalibratedAnchors = useCalibratedAnchors,
                    calibratedBuyRect = draftBuyAnchor ?: if (isLandscape) settings.value.landscapeBuyAnchor else settings.value.portraitBuyAnchor,
                    calibratedSellRect = draftSellAnchor ?: if (isLandscape) settings.value.landscapeSellAnchor else settings.value.portraitSellAnchor
                )

                val pairCrop = draftCrops[CropZone.PAIR]?.let { calibrationOcrEngine.cropZone(source, it) }
                val payoutCrop = draftCrops[CropZone.PAYOUT]?.let { calibrationOcrEngine.cropZone(source, it) }
                val timerCrop = draftCrops[CropZone.TIMER]?.let { calibrationOcrEngine.cropZone(source, it) }
                val priceCrop = draftCrops[CropZone.PRICE]?.let { calibrationOcrEngine.cropZone(source, it) }
                val chartCrop = draftCrops[CropZone.CHART]?.let { calibrationOcrEngine.cropZone(source, it) }

                // Stage 1: Single-frame mask + upscale + binary threshold (preview keeps masked bitmap)
                val (rawPrice, maskResult) = priceCrop?.let {
                    calibrationOcrEngine.recognizeMaskedPrice(
                        rawPriceCrop = it,
                        allowHighContrastFallback = useHighContrastFallback,
                        keepPreviewBitmap = true
                    )
                } ?: ("" to com.example.engine.MaskedCropResult(null, PriceMaskMode.NONE, 0, 0, 0))

                val rawPair = pairCrop?.let { calibrationOcrEngine.recognizePreprocessedText(it) } ?: ""
                val rawPayout = payoutCrop?.let { calibrationOcrEngine.recognizePreprocessedText(it) } ?: ""
                val rawTimer = timerCrop?.let { calibrationOcrEngine.recognizePreprocessedText(it) } ?: ""
                val candleMetrics = chartCrop?.let { CandleAnalyzer.analyzeLatestCandle(it) }
                    ?: CandleAnalyzer.analyzeLatestCandle(source)

                pairCrop?.recycle()
                payoutCrop?.recycle()
                timerCrop?.recycle()
                priceCrop?.recycle()
                chartCrop?.recycle()

                // Stage 2: Strict Regex & Grammar Locking (single-frame test — skips 3-frame voting)
                val parsedPair = PriceSanityParser.parsePair(rawPair)
                val parsedPayout = PriceSanityParser.parsePayoutPercent(rawPayout)
                val parsedTimer = PriceSanityParser.parseTimerSeconds(rawTimer)
                val priceResult = if (maskResult.maskMode == PriceMaskMode.NONE) {
                    PriceParseResult.Rejected("MASK_NO_PILL", rawPrice)
                } else {
                    PriceSanityParser.parsePrice(
                        rawText = rawPrice,
                        previousValidPrice = null,
                        lastKnownPayout = parsedPayout
                    )
                }

                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                replacePreview(
                    CalibrationOcrPreview(
                        isLandscape = isLandscape,
                        pairRaw = rawPair.replace("\n", " ").trim(),
                        pairParsed = parsedPair?.first,
                        isOtc = parsedPair?.second,
                        payoutRaw = rawPayout.replace("\n", " ").trim(),
                        payoutParsed = parsedPayout,
                        timerRaw = rawTimer.replace("\n", " ").trim(),
                        timerSeconds = parsedTimer,
                        priceRaw = rawPrice.replace("\n", " ").trim(),
                        priceResult = priceResult,
                        candle = candleMetrics,
                        latencyMs = elapsed,
                        anchorResult = anchorResult,
                        maskMode = maskResult.maskMode,
                        maskedPriceBitmap = maskResult.bitmap
                    )
                )
            } finally {
                _isCalibrationOcrRunning.value = false
            }
        }
    }

    override fun onCleared() {
        faultTestJob?.cancel()
        _calibrationOcrPreview.value?.maskedPriceBitmap?.let { if (!it.isRecycled) it.recycle() }
        calibrationOcrEngine.close()
        super.onCleared()
    }
}
