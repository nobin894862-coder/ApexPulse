package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.alerts.ApexAlertDispatcher
import com.example.data.local.ApexDatabase
import com.example.data.local.FilterAuditLogEntity
import com.example.data.local.OcrErrorLogEntity
import com.example.data.local.RecordedTickEntity
import com.example.data.local.TradeResultEntity
import com.example.data.prefs.ApexPreferencesRepository
import com.example.data.repository.ApexDataRepository
import com.example.domain.CropZone
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import com.example.engine.CandleAnalyzer
import com.example.engine.MlKitOcrEngine
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.SignalEngine
import com.example.execution.guard.ExecutionGuard
import com.example.storage.backup.BackupManager
import com.example.storage.entity.CandleEntity
import com.example.storage.entity.TradeJournalEntity
import com.example.storage.pipeline.AsyncAuditWriter
import com.example.storage.recovery.StateRecoveryCoordinator
import com.example.strategy.engine.ClosedCandleAggregator
import com.example.strategy.engine.CompositeStrategyEvaluator
import com.example.strategy.model.FilterDecision
import com.example.strategy.model.Timeframe
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ApexScannerService : Service() {

    companion object {
        const val CHANNEL_ID = "apexpulse_scanner_channel"
        const val NOTIFICATION_ID = 7041

        const val ACTION_START = "com.example.action.START_SCANNER"
        const val ACTION_STOP = "com.example.action.STOP_SCANNER"
        const val ACTION_TOGGLE_PAUSE = "com.example.action.TOGGLE_PAUSE"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val SCAN_INTERVAL_MS = 1000L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var prefsRepo: ApexPreferencesRepository
    private lateinit var dataRepo: ApexDataRepository
    private lateinit var bubbleController: FloatingBubbleController
    private lateinit var alertDispatcher: ApexAlertDispatcher
    private val ocrEngine = MlKitOcrEngine()
    private val signalEngine = SignalEngine()
    private val candleAggregator = ClosedCandleAggregator()
    private val strategyEvaluator = CompositeStrategyEvaluator()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var scanLoopJob: Job? = null
    private var ttlWatchJob: Job? = null
    private var settingsJob: Job? = null
    private var stateRenderJob: Job? = null

    private val executionGuard = ExecutionGuard()
    private lateinit var recoveryCoordinator: StateRecoveryCoordinator
    private lateinit var tickWriter: AsyncAuditWriter<RecordedTickEntity>
    private lateinit var ocrErrorWriter: AsyncAuditWriter<OcrErrorLogEntity>
    private lateinit var filterAuditWriter: AsyncAuditWriter<FilterAuditLogEntity>
    private lateinit var candleWriter: AsyncAuditWriter<CandleEntity>
    private var lastPersistedCandleCloseMs: Long = 0L
    private var checkpointSequenceId: Long = 0L

    @Volatile
    private var latestSettings: ScannerSettings = ScannerSettings()

    @Volatile
    private var lastAutoLoggedAtMs: Long = 0L

    @Volatile
    private var lastWaitLoggedAtMs: Long = 0L

    @Volatile
    private var lastAuditCode: String = ""

    @Volatile
    private var lastAuditAtMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        prefsRepo = ApexPreferencesRepository(applicationContext)
        dataRepo = ApexDataRepository(ApexDatabase.getInstance(applicationContext))
        bubbleController = FloatingBubbleController(applicationContext)
        alertDispatcher = ApexAlertDispatcher(applicationContext)

        val backupManager = BackupManager(File(filesDir, "backups"))
        recoveryCoordinator = StateRecoveryCoordinator(
            checkpointDao = dataRepo.botCheckpointDao,
            tradeJournalDao = dataRepo.tradeJournalDao,
            backupManager = backupManager
        )

        // Non-blocking bounded write buffers (capacity=512, DROP_OLDEST, flush every 32 items or 500ms)
        tickWriter = AsyncAuditWriter { batch -> dataRepo.insertTicksBatch(batch) }
        ocrErrorWriter = AsyncAuditWriter { batch -> dataRepo.insertOcrErrorsBatch(batch) }
        filterAuditWriter = AsyncAuditWriter { batch -> dataRepo.insertFilterAuditsBatch(batch) }
        candleWriter = AsyncAuditWriter { batch -> dataRepo.insertCandlesBatch(batch) }

        serviceScope.launch(Dispatchers.IO) { tickWriter.runFlushLoop() }
        serviceScope.launch(Dispatchers.IO) { ocrErrorWriter.runFlushLoop() }
        serviceScope.launch(Dispatchers.IO) { filterAuditWriter.runFlushLoop() }
        serviceScope.launch(Dispatchers.IO) { candleWriter.runFlushLoop() }

        // Restore checkpoint, UTC kill-switch state, and idempotency keys on startup
        serviceScope.launch(Dispatchers.IO) {
            val snap = recoveryCoordinator.recover(executionGuard, latestSettings.maxDailyLossPct)
            checkpointSequenceId = snap.lastSequenceId
        }

        createNotificationChannel()

        // Wire callbacks from floating menu
        ScannerSessionHub.onTogglePauseRequested = { togglePause() }
        ScannerSessionHub.onStopServiceRequested = { stopScanner() }
        ScannerSessionHub.onWorkflowStageChanged = { stage ->
            serviceScope.launch {
                prefsRepo.updateWorkflowStage(stage)
                ScannerSessionHub.update { it.copy(activeWorkflowStage = stage) }
            }
        }
        ScannerSessionHub.onTickRecorderToggled = { enabled ->
            serviceScope.launch {
                prefsRepo.updateTickRecorder(enabled)
                ScannerSessionHub.update { it.copy(tickRecorderEnabled = enabled) }
            }
        }

        settingsJob = serviceScope.launch {
            prefsRepo.settings.collect { settings ->
                latestSettings = settings
                ScannerSessionHub.update {
                    it.copy(
                        activeWorkflowStage = settings.activeWorkflowStage,
                        tickRecorderEnabled = settings.tickRecorderEnabled
                    )
                }
            }
        }

        stateRenderJob = serviceScope.launch(Dispatchers.Main) {
            ScannerSessionHub.state.collect { state ->
                bubbleController.update(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopScanner()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                togglePause()
                return START_STICKY
            }
        }

        // Start foreground immediately with mediaProjection type (required on Android 14+)
        val notification = buildNotification(isPaused = false)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            stopScanner()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopScanner()
            return START_NOT_STICKY
        }

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        mediaProjection = runCatching {
            projectionManager.getMediaProjection(resultCode, resultData)
        }.getOrNull()

        if (mediaProjection == null) {
            stopScanner()
            return START_NOT_STICKY
        }

        // Register callback before createVirtualDisplay (strict Android 14+ requirement)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post { stopScanner() }
            }
        }, mainHandler)

        setupVirtualDisplay()

        ScannerSessionHub.update {
            it.copy(
                isServiceRunning = true,
                isPaused = false,
                isMenuExpanded = false,
                isCaptureMasked = false,
                signal = SignalType.WAIT,
                hasEntryCall = false,
                signalReason = "স্ক্যানিং শুরু হয়েছে — প্রথম ডেটার অপেক্ষা"
            )
        }

        if (Settings.canDrawOverlays(this)) {
            mainHandler.post { bubbleController.show(ScannerSessionHub.state.value) }
        }

        startScanLoop()
        return START_NOT_STICKY
    }

    private fun setupVirtualDisplay() {
        val metrics = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)

        // Downscale capture gently to lower OCR latency while keeping digits razor-sharp
        val scale = if (metrics.widthPixels > 1080) 0.75f else 1.0f
        val width = (metrics.widthPixels * scale).toInt().coerceAtLeast(360)
        val height = (metrics.heightPixels * scale).toInt().coerceAtLeast(640)
        val dpi = metrics.densityDpi

        imageReader?.close()
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

        virtualDisplay?.release()
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ApexPulseCapture",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            mainHandler
        )
    }

    private fun startScanLoop() {
        scanLoopJob?.cancel()
        scanLoopJob = serviceScope.launch {
            latestSettings = prefsRepo.settings.first()
            while (isActive) {
                val frameStartMs = System.currentTimeMillis()
                val currentState = ScannerSessionHub.state.value

                if (currentState.isPaused || currentState.isMenuExpanded) {
                    ScannerSessionHub.update {
                        it.copy(
                            isCaptureMasked = true,
                            hasEntryCall = false,
                            signalReason = "মেনু খোলা/বিরতি — স্ক্যান মাস্ক করা আছে"
                        )
                    }
                    delay(400L)
                    continue
                }

                val bitmap = acquireLatestBitmap()
                if (bitmap != null) {
                    try {
                        processFrame(bitmap, frameStartMs)
                    } finally {
                        bitmap.recycle()
                    }
                } else {
                    // Still auto-score pending trades using last valid price ONLY for matching pair
                    autoScorePendingTrades(currentState.pair, currentState.lastValidPrice, currentState.lastLatencyMs)
                }

                delay(SCAN_INTERVAL_MS)
            }
        }
        startTtlWatcher()
    }

    /**
     * Module 2 Signal TTL Watcher: expires active entry signals back to WAIT
     * immediately after expiresAtWallMs (5s M1/M5, 15s M15+).
     */
    private fun startTtlWatcher() {
        ttlWatchJob?.cancel()
        ttlWatchJob = serviceScope.launch {
            while (isActive) {
                val st = ScannerSessionHub.state.value
                val now = System.currentTimeMillis()
                if (st.signalExpiresAtWallMs > 0L && now >= st.signalExpiresAtWallMs) {
                    ScannerSessionHub.update {
                        if (it.signalExpiresAtWallMs > 0L && now >= it.signalExpiresAtWallMs) {
                            it.copy(
                                signal = if (it.signal == SignalType.STALE) SignalType.STALE else SignalType.WAIT,
                                hasEntryCall = false,
                                signalExpiresAtWallMs = 0L,
                                signalReason = "সিগন্যাল TTL শেষ — নতুন ক্যান্ডেলের অপেক্ষা"
                            )
                        } else it
                    }
                }
                delay(250L)
            }
        }
    }

    private fun acquireLatestBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val rawBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)
            if (rowPadding == 0) {
                rawBitmap
            } else {
                val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
                rawBitmap.recycle()
                cropped
            }
        } catch (_: Exception) {
            null
        } finally {
            image.close()
        }
    }

    private suspend fun processFrame(fullFrame: Bitmap, captureStartMs: Long) {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val settings = latestSettings
        val crops = if (isLandscape) settings.landscapeCrops else settings.portraitCrops
        val prevState = ScannerSessionHub.state.value

        // 1. Crop isolated zones — never touch Quotex Buy/Sell button areas
        val priceCrop = crops[CropZone.PRICE]?.let { ocrEngine.cropZone(fullFrame, it) }
        val payoutCrop = crops[CropZone.PAYOUT]?.let { ocrEngine.cropZone(fullFrame, it) }
        val timerCrop = crops[CropZone.TIMER]?.let { ocrEngine.cropZone(fullFrame, it) }
        val pairCrop = crops[CropZone.PAIR]?.let { ocrEngine.cropZone(fullFrame, it) }
        val chartCrop = crops[CropZone.CHART]?.let { ocrEngine.cropZone(fullFrame, it) }

        val rawPrice = priceCrop?.let { ocrEngine.recognizeText(it) } ?: ""
        val rawPayout = payoutCrop?.let { ocrEngine.recognizeText(it) } ?: ""
        val rawTimer = timerCrop?.let { ocrEngine.recognizeText(it) } ?: ""
        val rawPair = pairCrop?.let { ocrEngine.recognizeText(it) } ?: ""

        val candleMetrics = chartCrop?.let { CandleAnalyzer.analyzeLatestCandle(it) }
            ?: CandleAnalyzer.analyzeLatestCandle(fullFrame)

        priceCrop?.recycle()
        payoutCrop?.recycle()
        timerCrop?.recycle()
        pairCrop?.recycle()
        chartCrop?.recycle()

        // 2. Parse isolated fields with strict payout/price separation
        val parsedPayout = PriceSanityParser.parsePayoutPercent(rawPayout) ?: prevState.payoutPercent
        val parsedTimer = PriceSanityParser.parseTimerSeconds(rawTimer) ?: prevState.candleSecondsRemaining
        val parsedPair = PriceSanityParser.parsePair(rawPair)
        val pairName = parsedPair?.first ?: prevState.pair
        val isOtc = parsedPair?.second ?: prevState.isOtc

        var validPrice = prevState.lastValidPrice
        var rejectCountDelta = 0
        when (val result = PriceSanityParser.parsePrice(rawPrice, prevState.lastValidPrice, parsedPayout)) {
            is PriceParseResult.Valid -> {
                validPrice = result.price
            }
            is PriceParseResult.Rejected -> {
                rejectCountDelta = 1
                // Non-blocking enqueue via AsyncAuditWriter (never stalls OCR hot path)
                ocrErrorWriter.tryEnqueue(
                    OcrErrorLogEntity(
                        timestampMs = System.currentTimeMillis(),
                        zoneName = CropZone.PRICE.label,
                        rawText = result.rawText.take(120),
                        reason = result.reason,
                        previousValidPrice = prevState.lastValidPrice
                    )
                )
            }
        }

        // 3. Measure capture-to-display latency for LatencyGuard
        val nowWallMs = System.currentTimeMillis()
        val latencyMs = (nowWallMs - captureStartMs).coerceAtLeast(1L)
        val consecutiveLosses = withContext(Dispatchers.IO) { dataRepo.computeConsecutiveLosses() }

        // Push validated tick into Module 2 ClosedCandleAggregator
        if (validPrice != null && pairName != "--") {
            candleAggregator.pushTick(pairName, validPrice, nowWallMs)
        }

        val activeTimeframe = when (settings.activeWorkflowStage) {
            WorkflowStage.HTF_15M_1H -> Timeframe.M15
            WorkflowStage.M5 -> Timeframe.M5
            WorkflowStage.M1 -> Timeframe.M1
        }
        val closedCandles = candleAggregator.getClosedCandles(activeTimeframe)
        val newestClosed = closedCandles.lastOrNull()
        if (newestClosed != null && newestClosed.closeTimeMs > lastPersistedCandleCloseMs && pairName != "--") {
            lastPersistedCandleCloseMs = newestClosed.closeTimeMs
            candleWriter.tryEnqueue(
                CandleEntity(
                    symbol = pairName,
                    timeframeMs = activeTimeframe.durationMs,
                    openTimeMs = newestClosed.openTimeMs,
                    closeTimeMs = newestClosed.closeTimeMs,
                    open = BigDecimal.valueOf(newestClosed.open).toPlainString(),
                    high = BigDecimal.valueOf(newestClosed.high).toPlainString(),
                    low = BigDecimal.valueOf(newestClosed.low).toPlainString(),
                    close = BigDecimal.valueOf(newestClosed.close).toPlainString(),
                    volume = "0"
                )
            )
        }

        // 4. Primary S/R rejection + candle body ratio evaluation
        val eval = signalEngine.evaluate(
            pair = pairName,
            latestPrice = validPrice,
            payoutPercent = parsedPayout,
            candle = candleMetrics,
            latencyMs = latencyMs,
            consecutiveLosses = consecutiveLosses,
            settings = settings,
            htfBias = prevState.htfBias,
            m5Bias = prevState.m5Bias,
            isMaskedOrPaused = ScannerSessionHub.state.value.isMenuExpanded ||
                ScannerSessionHub.state.value.isPaused
        )

        // 4b. Module 2 Two-Stage Market Filter + EMA/RSI-14 + R:R + TTL + 50ms Budget Guard
        val mod2 = if (validPrice != null) {
            strategyEvaluator.evaluate(
                symbol = pairName,
                timeframe = activeTimeframe,
                latestPrice = validPrice,
                primarySrSignal = eval.signal,
                closedCandles = closedCandles,
                nowWallMs = nowWallMs,
                settings = settings,
                enforceCandleFreshness = closedCandles.isNotEmpty()
            )
        } else null

        val filterCode = when (val d = mod2?.filterDecision) {
            is FilterDecision.Rejected -> d.code
            else -> "PASSED"
        }
        val filterReason = when (val d = mod2?.filterDecision) {
            is FilterDecision.Rejected -> d.reason
            else -> "মার্কেট ফিল্টার অনুমোদিত"
        }

        // Log deduplicated FilterDecision.Rejected & 50ms budget breaches into Room
        if (mod2 != null) {
            val d = mod2.filterDecision
            if (d is FilterDecision.Rejected && (d.code != lastAuditCode || nowWallMs - lastAuditAtMs >= 15_000L)) {
                lastAuditCode = d.code
                lastAuditAtMs = nowWallMs
                filterAuditWriter.tryEnqueue(
                    FilterAuditLogEntity(
                        timestampMs = nowWallMs,
                        symbol = pairName,
                        code = d.code,
                        reason = d.reason,
                        timeframe = activeTimeframe.label,
                        inferenceMs = mod2.inferenceDurationMs
                    )
                )
            }
            if (mod2.isBudgetExceeded && nowWallMs - lastAuditAtMs >= 10_000L) {
                lastAuditAtMs = nowWallMs
                filterAuditWriter.tryEnqueue(
                    FilterAuditLogEntity(
                        timestampMs = nowWallMs,
                        symbol = pairName,
                        code = "INFERENCE_BUDGET_EXCEEDED",
                        reason = "Evaluation took ${"%.2f".format(mod2.inferenceDurationMs)}ms (>50ms budget).",
                        timeframe = activeTimeframe.label,
                        inferenceMs = mod2.inferenceDurationMs
                    )
                )
            }
        }

        val finalSignal: SignalType
        val finalHasEntry: Boolean
        val finalReason: String
        val expiresAtWallMs: Long
        if (eval.signal == SignalType.STALE) {
            finalSignal = SignalType.STALE
            finalHasEntry = false
            finalReason = eval.reason
            expiresAtWallMs = 0L
        } else if (mod2?.filterDecision is FilterDecision.Rejected) {
            val rej = mod2.filterDecision
            finalSignal = SignalType.WAIT
            finalHasEntry = false
            finalReason = "${rej.code}: ${rej.reason}"
            expiresAtWallMs = 0L
            if (settings.alertsEnabled && settings.alertOnFilterBlock) {
                alertDispatcher.sendFilterWarningAlert(rej.code, rej.reason)
            }
        } else {
            finalSignal = eval.signal
            finalHasEntry = eval.hasEntryCall && mod2?.strategySignal != null
            finalReason = eval.reason
            expiresAtWallMs = if (finalHasEntry) mod2?.strategySignal?.expiresAtWallMs ?: 0L else 0L
            if (finalHasEntry && settings.alertsEnabled && settings.alertOnSignals) {
                alertDispatcher.sendSignalAlert(
                    pair = pairName,
                    direction = finalSignal.asciiLabel,
                    payoutPercent = parsedPayout,
                    reason = finalReason
                )
            }
        }

        if (eval.riskStatus == com.example.domain.RiskStatus.BLOCK_LOSS_LIMIT &&
            settings.alertsEnabled && settings.alertOnKillSwitch
        ) {
            alertDispatcher.sendKillSwitchAlert(eval.reason)
        }

        // Update top-down bias memory when scanning HTF or 5m stages
        val newHtfBias = if (settings.activeWorkflowStage == WorkflowStage.HTF_15M_1H &&
            (finalSignal == SignalType.UP || finalSignal == SignalType.DOWN)
        ) finalSignal else prevState.htfBias

        val newM5Bias = if (settings.activeWorkflowStage == WorkflowStage.M5 &&
            (finalSignal == SignalType.UP || finalSignal == SignalType.DOWN)
        ) finalSignal else prevState.m5Bias

        ScannerSessionHub.update {
            it.copy(
                isCaptureMasked = false,
                signal = finalSignal,
                hasEntryCall = finalHasEntry,
                signalReason = finalReason,
                pair = pairName,
                isOtc = isOtc,
                lastValidPrice = validPrice,
                payoutPercent = parsedPayout,
                candleSecondsRemaining = parsedTimer,
                lastLatencyMs = latencyMs,
                riskStatus = eval.riskStatus,
                consecutiveLosses = consecutiveLosses,
                htfBias = newHtfBias,
                m5Bias = newM5Bias,
                lastCandleColor = candleMetrics.color,
                lastBodyRatio = candleMetrics.bodyRatio,
                lastUpperWickRatio = candleMetrics.upperWickRatio,
                lastLowerWickRatio = candleMetrics.lowerWickRatio,
                supportLevel = eval.supportLevel,
                resistanceLevel = eval.resistanceLevel,
                framesProcessed = it.framesProcessed + 1,
                ocrRejectCount = it.ocrRejectCount + rejectCountDelta,
                lastUpdatedMs = nowWallMs,
                marketRegime = mod2?.regime?.name ?: it.marketRegime,
                lastFilterCode = filterCode,
                lastFilterReason = filterReason,
                emaFast = mod2?.indicators?.emaFast,
                emaSlow = mod2?.indicators?.emaSlow,
                rsi14 = mod2?.indicators?.rsi14,
                macdHistogram = mod2?.indicators?.macdHistogram,
                atr14 = mod2?.indicators?.atr14,
                inferenceDurationMs = mod2?.inferenceDurationMs ?: 0.0,
                isBudgetExceeded = mod2?.isBudgetExceeded ?: false,
                signalExpiresAtWallMs = expiresAtWallMs,
                closedCandleCount = closedCandles.size
            )
        }

        // 5. Optional Tick Recorder write (non-blocking bounded Channel)
        if (settings.tickRecorderEnabled && validPrice != null && pairName != "--") {
            tickWriter.tryEnqueue(
                RecordedTickEntity(
                    timestampMs = System.currentTimeMillis(),
                    pair = pairName,
                    isOtc = isOtc,
                    price = validPrice,
                    payoutPercent = parsedPayout,
                    candleColor = candleMetrics.color.label,
                    bodyRatio = candleMetrics.bodyRatio,
                    upperWickRatio = candleMetrics.upperWickRatio,
                    lowerWickRatio = candleMetrics.lowerWickRatio,
                    latencyMs = latencyMs
                )
            )
            checkpointSequenceId++
            if (checkpointSequenceId % 15L == 0L) {
                serviceScope.launch(Dispatchers.IO) {
                    recoveryCoordinator.saveCheckpoint(
                        mode = "PAPER",
                        isKillSwitchActive = eval.riskStatus == com.example.domain.RiskStatus.BLOCK_LOSS_LIMIT,
                        dailyRealizedPnl = BigDecimal.ZERO,
                        lastSequenceId = checkpointSequenceId,
                        nowWallMs = System.currentTimeMillis()
                    )
                }
            }
        }

        // 6. Log actionable paper signals & hypothetical WAIT snapshots for auto-scoring
        //    Strictly use finalHasEntry/finalSignal so Module 2 rejected signals are NEVER logged!
        val now = System.currentTimeMillis()
        if (validPrice != null && pairName != "--" && parsedPayout != null) {
            if (finalHasEntry && (finalSignal == SignalType.UP || finalSignal == SignalType.DOWN) &&
                now - lastAutoLoggedAtMs >= settings.defaultExpirySeconds * 1000L
            ) {
                lastAutoLoggedAtMs = now
                val clientOrderId = "apx-${now}-${pairName.replace("/", "")}"
                executionGuard.recordStatus(clientOrderId, com.example.execution.model.OrderStatus.SUBMITTED)
                withContext(Dispatchers.IO) {
                    dataRepo.insertTrade(
                        TradeResultEntity(
                            timestampMs = now,
                            pair = pairName,
                            isOtc = isOtc,
                            mode = "DEMO",
                            expirySeconds = settings.defaultExpirySeconds,
                            timeframeStage = settings.activeWorkflowStage.shortLabel,
                            direction = finalSignal.asciiLabel,
                            entryPrice = validPrice,
                            payoutPercent = parsedPayout,
                            result = "PENDING",
                            isHypotheticalWait = false,
                            latencyMs = latencyMs,
                            notes = finalReason
                        )
                    )
                    dataRepo.upsertJournal(
                        TradeJournalEntity(
                            clientOrderId = clientOrderId,
                            signalId = mod2?.strategySignal?.signalId ?: "sig-$now",
                            symbol = pairName,
                            side = if (finalSignal == SignalType.UP) "BUY" else "SELL",
                            status = "SUBMITTED",
                            requestedQty = "1",
                            filledQty = "1",
                            avgFillPrice = BigDecimal.valueOf(validPrice).toPlainString(),
                            feePaid = "0",
                            realizedPnl = "0",
                            createdAtWallMs = now,
                            updatedAtWallMs = now
                        )
                    )
                }
            } else if (finalSignal == SignalType.WAIT &&
                settings.activeWorkflowStage == WorkflowStage.M1 &&
                now - lastWaitLoggedAtMs >= 120_000L
            ) {
                lastWaitLoggedAtMs = now
                val hypotheticalDir = if (candleMetrics.lowerWickRatio >= candleMetrics.upperWickRatio) "UP" else "DOWN"
                withContext(Dispatchers.IO) {
                    dataRepo.insertTrade(
                        TradeResultEntity(
                            timestampMs = now,
                            pair = pairName,
                            isOtc = isOtc,
                            mode = "DEMO",
                            expirySeconds = settings.defaultExpirySeconds,
                            timeframeStage = settings.activeWorkflowStage.shortLabel,
                            direction = hypotheticalDir,
                            entryPrice = validPrice,
                            payoutPercent = parsedPayout,
                            result = "PENDING",
                            isHypotheticalWait = true,
                            latencyMs = latencyMs,
                            notes = "Hypothetical WAIT"
                        )
                    )
                }
            }
        }

        // 7. Auto-score matured PENDING trades at expiry (strictly matching pair!)
        autoScorePendingTrades(pairName, validPrice, latencyMs)
    }

    private suspend fun autoScorePendingTrades(activePair: String, currentPrice: Double?, latencyMs: Long) {
        if (activePair == "--") return
        val now = System.currentTimeMillis()
        val pending = withContext(Dispatchers.IO) { dataRepo.getPendingTrades() }
        for (trade in pending) {
            // Never score a pending trade using a different currency pair's price!
            if (!trade.pair.equals(activePair, ignoreCase = true)) continue
            val expiryTime = trade.timestampMs + trade.expirySeconds * 1000L
            if (now >= expiryTime) {
                val updated = when {
                    currentPrice == null || latencyMs > latestSettings.maxLatencyMs * 2 -> {
                        trade.copy(result = "VOID", expiryPrice = currentPrice)
                    }
                    currentPrice == trade.entryPrice -> {
                        trade.copy(result = "DRAW", expiryPrice = currentPrice)
                    }
                    trade.direction == "UP" -> {
                        trade.copy(
                            result = if (currentPrice > trade.entryPrice) "WIN" else "LOSS",
                            expiryPrice = currentPrice
                        )
                    }
                    trade.direction == "DOWN" -> {
                        trade.copy(
                            result = if (currentPrice < trade.entryPrice) "WIN" else "LOSS",
                            expiryPrice = currentPrice
                        )
                    }
                    else -> trade.copy(result = "VOID", expiryPrice = currentPrice)
                }
                withContext(Dispatchers.IO) {
                    dataRepo.updateTrade(updated)
                    if (!trade.isHypotheticalWait) {
                        val cid = "apx-${trade.timestampMs}-${trade.pair.replace("/", "")}"
                        val outcomePnl = when (updated.result) {
                            "WIN" -> BigDecimal.valueOf(trade.payoutPercent / 100.0).toPlainString()
                            "LOSS" -> "-1"
                            else -> "0"
                        }
                        dataRepo.upsertJournal(
                            TradeJournalEntity(
                                clientOrderId = cid,
                                signalId = "sig-${trade.timestampMs}",
                                symbol = trade.pair,
                                side = if (trade.direction == "UP") "BUY" else "SELL",
                                status = if (updated.result == "VOID") "CANCELLED" else "FILLED",
                                requestedQty = "1",
                                filledQty = if (updated.result == "VOID") "0" else "1",
                                avgFillPrice = BigDecimal.valueOf(trade.entryPrice).toPlainString(),
                                feePaid = "0",
                                realizedPnl = outcomePnl,
                                createdAtWallMs = trade.timestampMs,
                                updatedAtWallMs = now
                            )
                        )
                    }
                }
            }
        }
    }

    private fun togglePause() {
        val nextPaused = !ScannerSessionHub.state.value.isPaused
        ScannerSessionHub.update {
            it.copy(
                isPaused = nextPaused,
                isCaptureMasked = nextPaused || it.isMenuExpanded,
                hasEntryCall = if (nextPaused) false else it.hasEntryCall
            )
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(isPaused = nextPaused))
    }

    private fun stopScanner() {
        scanLoopJob?.cancel()
        ttlWatchJob?.cancel()
        // Flush any buffered audit/tick/candle items and save final checkpoint before teardown
        serviceScope.launch(Dispatchers.IO) {
            runCatching { tickWriter.flushRemaining() }
            runCatching { ocrErrorWriter.flushRemaining() }
            runCatching { filterAuditWriter.flushRemaining() }
            runCatching { candleWriter.flushRemaining() }
            runCatching {
                recoveryCoordinator.saveCheckpoint(
                    mode = "PAPER",
                    isKillSwitchActive = ScannerSessionHub.state.value.riskStatus == com.example.domain.RiskStatus.BLOCK_LOSS_LIMIT,
                    dailyRealizedPnl = BigDecimal.ZERO,
                    lastSequenceId = checkpointSequenceId,
                    nowWallMs = System.currentTimeMillis()
                )
            }
        }.invokeOnCompletion {
            mainHandler.post {
                virtualDisplay?.release()
                virtualDisplay = null
                imageReader?.close()
                imageReader = null
                mediaProjection?.stop()
                mediaProjection = null
                bubbleController.hide()
                ScannerSessionHub.resetStopped()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ApexScannerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_apexpulse)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(
                getString(
                    if (isPaused) R.string.notification_text_paused
                    else R.string.notification_text_scanning
                )
            )
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onDestroy() {
        scanLoopJob?.cancel()
        ttlWatchJob?.cancel()
        settingsJob?.cancel()
        stateRenderJob?.cancel()
        // Close non-blocking writers after final checkpoint save attempt
        tickWriter.close()
        ocrErrorWriter.close()
        filterAuditWriter.close()
        candleWriter.close()
        serviceScope.cancel()
        bubbleController.hide()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        ocrEngine.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
