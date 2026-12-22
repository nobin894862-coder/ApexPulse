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
import com.example.domain.MarketMode
import com.example.domain.MarketModeResolver
import com.example.domain.NormalizedRect
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import com.example.engine.CandleAnalyzer
import com.example.engine.ConsensusResult
import com.example.engine.MlKitOcrEngine
import com.example.engine.PriceMaskMode
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.QuotexAnchorDetector
import com.example.engine.ScreenCoordinateMapper
import com.example.engine.SignalEngine
import com.example.engine.SignalStrengthEvaluator
import com.example.engine.TemporalConsensusVoter
import com.example.execution.guard.ExecutionGuard
import com.example.storage.backup.BackupManager
import com.example.storage.entity.CandleEntity
import com.example.storage.entity.TradeJournalEntity
import com.example.storage.pipeline.AsyncAuditWriter
import com.example.storage.recovery.StateRecoveryCoordinator
import com.example.alerts.WebhookAlertDispatcher
import com.example.engine.SessionHeatmapTracker
import com.example.strategy.engine.ClosedCandleAggregator
import com.example.strategy.engine.CompositeStrategyEvaluator
import com.example.strategy.engine.ConfluenceEngine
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
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var prefsRepo: ApexPreferencesRepository
    private lateinit var dataRepo: ApexDataRepository
    private lateinit var bubbleController: FloatingBubbleController
    private lateinit var liveOverlayController: LiveCalibrationOverlayController
    private lateinit var alertDispatcher: ApexAlertDispatcher
    private val ocrEngine = MlKitOcrEngine()
    private val consensusVoter = TemporalConsensusVoter()
    private val signalEngine = SignalEngine()
    private val candleAggregator = ClosedCandleAggregator()
    private val strategyEvaluator = CompositeStrategyEvaluator()
    private val sessionHeatmapTracker = SessionHeatmapTracker()
    private val observationStateMachine = com.example.engine.ObservationStateMachine()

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
        liveOverlayController = LiveCalibrationOverlayController(
            context = applicationContext,
            onTestOcrRequested = { isLandscape, draftCrops ->
                runLiveCalibrationTestOcr(isLandscape, draftCrops)
            },
            onSaveAndHide = { isLandscape, finalCrops ->
                saveLiveCalibrationAndHide(isLandscape, finalCrops)
            },
            onCancel = {
                cancelLiveCalibration()
            },
            onQuickPeekFinished = {
                ScannerSessionHub.update {
                    it.copy(
                        isQuickPeeking = false,
                        isCaptureMasked = it.isPaused || it.isMenuExpanded || it.isAppInForeground || it.isLiveCalibrating
                    )
                }
            }
        )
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
        ScannerSessionHub.onStartLiveCalibrationRequested = {
            mainHandler.post { startLiveCalibration() }
        }
        ScannerSessionHub.onQuickPeekRequested = {
            mainHandler.post { triggerQuickPeek() }
        }
        ScannerSessionHub.onMarketModeChanged = { mode ->
            latestSettings = latestSettings.copy(marketMode = mode)
            serviceScope.launch {
                prefsRepo.updateMarketMode(mode)
            }
            ScannerSessionHub.update {
                val effectiveOtc = MarketModeResolver.resolveIsOtc(mode, null, it.isOtc)
                it.copy(
                    marketMode = mode,
                    isOtc = effectiveOtc,
                    pair = MarketModeResolver.normalizePairLabel(it.pair, mode),
                    newsBlackoutBypassedForOtc = latestSettings.isNewsBlackoutActive &&
                        MarketModeResolver.shouldBypassNewsBlackout(mode, effectiveOtc)
                )
            }
        }
        ScannerSessionHub.onAnalysisTimeframeChanged = { tf ->
            latestSettings = latestSettings.copy(
                analysisTimeframe = tf,
                defaultExpirySeconds = (tf.durationMs / 1000L).toInt()
            )
            serviceScope.launch {
                prefsRepo.updateAnalysisTimeframe(tf)
            }
            ScannerSessionHub.update {
                it.copy(activeAnalysisTimeframe = tf)
            }
        }

        settingsJob = serviceScope.launch {
            prefsRepo.settings.collect { settings ->
                latestSettings = settings
                consensusVoter.setFastMode(settings.enableFastConsensus)
                if (!settings.obs120sEnabled) {
                    observationStateMachine.reset()
                }
                ScannerSessionHub.update {
                    val effectiveOtc = MarketModeResolver.resolveIsOtc(settings.marketMode, null, it.isOtc)
                    it.copy(
                        activeWorkflowStage = settings.activeWorkflowStage,
                        activeAnalysisTimeframe = settings.analysisTimeframe,
                        tickRecorderEnabled = settings.tickRecorderEnabled,
                        marketMode = settings.marketMode,
                        isOtc = effectiveOtc,
                        pair = MarketModeResolver.normalizePairLabel(it.pair, settings.marketMode),
                        newsBlackoutBypassedForOtc = settings.isNewsBlackoutActive &&
                            MarketModeResolver.shouldBypassNewsBlackout(settings.marketMode, effectiveOtc),
                        obsEnabled = settings.obs120sEnabled,
                        activeScanIntervalMs = settings.scanSpeedMode.intervalMs
                    )
                }
            }
        }

        stateRenderJob = serviceScope.launch(Dispatchers.Main) {
            ScannerSessionHub.state.collect { state ->
                if (state.isAppInForeground && (liveOverlayController.isEditorShowing || liveOverlayController.isQuickPeekShowing)) {
                    liveOverlayController.hideAll()
                    ScannerSessionHub.update { it.copy(isLiveCalibrating = false, isQuickPeeking = false) }
                }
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
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (fullW, fullH) = ScreenCoordinateMapper.getFullDisplayBounds(wm)
        val dpi = resources.displayMetrics.densityDpi

        // Downscale capture gently to lower OCR latency while keeping exact physical aspect ratio
        val maxSide = maxOf(fullW, fullH)
        val scale = if (minOf(fullW, fullH) > 1080 || maxSide > 2400) 0.75f else 1.0f
        val width = (fullW * scale).toInt().coerceAtLeast(360)
        val height = (fullH * scale).toInt().coerceAtLeast(360)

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
        val isLand = ScreenCoordinateMapper.isLandscape(fullW, fullH)
        ScannerSessionHub.update { it.copy(lastOrientationIsLandscape = isLand) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!ScannerSessionHub.state.value.isServiceRunning) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (fullW, fullH) = ScreenCoordinateMapper.getFullDisplayBounds(wm)
        val isLand = ScreenCoordinateMapper.isLandscape(fullW, fullH)

        // Rebuild VirtualDisplay to match rotated physical WindowMetrics.bounds
        setupVirtualDisplay()
        consensusVoter.reset(clearPairLock = false)
        observationStateMachine.reset("RESET_NOT_ON_CHART")

        // Pause cleanly as NOT_ON_CHART until next anchor check confirms rotated Buy/Sell buttons
        ScannerSessionHub.update {
            it.copy(
                isOnChart = false,
                anchorStatus = "NOT_ON_CHART",
                hasEntryCall = false,
                signalExpiresAtWallMs = 0L,
                lastOrientationIsLandscape = isLand,
                obsPhase = "IDLE",
                obsRemainingSeconds = 0,
                obsChopCount = 0,
                obsP0 = null,
                obsP60 = null,
                obsP120 = null,
                signalReason = "স্ক্রিন রোটেশন — নতুন অ্যানকর যাচাই হচ্ছে"
            )
        }

        mainHandler.post {
            if (liveOverlayController.isQuickPeekShowing) {
                liveOverlayController.hideQuickPeek(notifyFinished = true)
            }
            if (liveOverlayController.isEditorShowing) {
                val crops = if (isLand) latestSettings.landscapeCrops else latestSettings.portraitCrops
                liveOverlayController.showEditor(isLand, crops)
            }
        }
    }

    private fun startLiveCalibration() {
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (fullW, fullH) = ScreenCoordinateMapper.getFullDisplayBounds(wm)
        val isLand = ScreenCoordinateMapper.isLandscape(fullW, fullH)
        val profile = if (isLand) latestSettings.landscapeCrops else latestSettings.portraitCrops

        ScannerSessionHub.update {
            it.copy(
                isLiveCalibrating = true,
                isQuickPeeking = false,
                isMenuExpanded = false,
                isCaptureMasked = true,
                hasEntryCall = false,
                lastOrientationIsLandscape = isLand,
                signalReason = "লাইভ বক্স এডিট চালু — স্ক্যান বিরত"
            )
        }
        liveOverlayController.showEditor(isLand, profile)
    }

    private fun cancelLiveCalibration() {
        liveOverlayController.hideEditor()
        ScannerSessionHub.update {
            it.copy(
                isLiveCalibrating = false,
                isCaptureMasked = it.isPaused || it.isMenuExpanded || it.isAppInForeground,
                signalReason = "লাইভ এডিট বাতিল — স্ক্যানিং পুনরায় চালু"
            )
        }
    }

    private fun saveLiveCalibrationAndHide(
        isLandscape: Boolean,
        crops: Map<CropZone, NormalizedRect>
    ) {
        // Immediately update in-memory settings so the very next hidden capture uses exact saved coords
        latestSettings = if (isLandscape) {
            latestSettings.copy(landscapeCrops = crops)
        } else {
            latestSettings.copy(portraitCrops = crops)
        }
        consensusVoter.reset(clearPairLock = false)
        serviceScope.launch(Dispatchers.IO) {
            prefsRepo.saveCrops(isLandscape, crops)
        }
        ScannerSessionHub.update {
            it.copy(
                isLiveCalibrating = false,
                isCaptureMasked = it.isPaused || it.isMenuExpanded || it.isAppInForeground,
                signalReason = if (isLandscape) {
                    "LANDSCAPE বক্স সেভ ও হাইড — সাইলেন্ট স্ক্যানিং চালু"
                } else {
                    "PORTRAIT বক্স সেভ ও হাইড — সাইলেন্ট স্ক্যানিং চালু"
                }
            )
        }
    }

    private fun triggerQuickPeek() {
        if (!Settings.canDrawOverlays(this)) return
        if (liveOverlayController.isEditorShowing) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (fullW, fullH) = ScreenCoordinateMapper.getFullDisplayBounds(wm)
        val isLand = ScreenCoordinateMapper.isLandscape(fullW, fullH)
        val profile = if (isLand) latestSettings.landscapeCrops else latestSettings.portraitCrops

        ScannerSessionHub.update {
            it.copy(
                isQuickPeeking = true,
                isCaptureMasked = true,
                lastOrientationIsLandscape = isLand
            )
        }
        liveOverlayController.showQuickPeek(profile, durationMs = 3000L)
    }

    /**
     * Single-frame live Test OCR:
     * 1) Temporarily hides all 5 borders + toolbar so overlay lines never pollute OCR.
     * 2) Waits for compositor refresh and grabs 1 clean MediaProjection frame.
     * 3) Runs anchor check + HSV mask + strict regex validation.
     * 4) Restores borders + prints parsed readout cleanly inside the toolbar.
     */
    private fun runLiveCalibrationTestOcr(
        isLandscape: Boolean,
        draftCrops: Map<CropZone, NormalizedRect>
    ) {
        liveOverlayController.setTestOcrRunning(true)
        serviceScope.launch {
            withContext(Dispatchers.Main) {
                liveOverlayController.setCaptureHidden(true)
            }
            // Drain any stale frame captured while overlay borders were still visible
            acquireLatestBitmap()?.recycle()
            // Wait for WindowManager compositor to flush a clean border-free display buffer
            delay(260L)

            var bitmap: Bitmap? = null
            for (attempt in 0 until 4) {
                bitmap = acquireLatestBitmap()
                if (bitmap != null) break
                delay(90L)
            }

            withContext(Dispatchers.Main) {
                liveOverlayController.setCaptureHidden(false)
            }

            if (bitmap == null) {
                withContext(Dispatchers.Main) {
                    liveOverlayController.showTestOcrStatus(
                        "ক্যাপচার ফ্রেম পাওয়া যায়নি — আবার চেষ্টা করুন",
                        isOk = false
                    )
                }
                return@launch
            }

            val summary: Pair<String, Boolean> = try {
                val frameIsLand = ScreenCoordinateMapper.isLandscape(bitmap.width, bitmap.height)
                val settings = latestSettings
                val anchor = QuotexAnchorDetector.detect(
                    fullFrame = bitmap,
                    isLandscape = frameIsLand,
                    useCalibratedAnchors = settings.useCalibratedAnchors,
                    calibratedBuyRect = if (frameIsLand) settings.landscapeBuyAnchor else settings.portraitBuyAnchor,
                    calibratedSellRect = if (frameIsLand) settings.landscapeSellAnchor else settings.portraitSellAnchor
                )

                val priceCrop = draftCrops[CropZone.PRICE]?.let { ocrEngine.cropZone(bitmap, it) }
                val payoutCrop = draftCrops[CropZone.PAYOUT]?.let { ocrEngine.cropZone(bitmap, it) }
                val timerCrop = draftCrops[CropZone.TIMER]?.let { ocrEngine.cropZone(bitmap, it) }
                val pairCrop = draftCrops[CropZone.PAIR]?.let { ocrEngine.cropZone(bitmap, it) }

                val (rawPrice, maskResult) = priceCrop?.let {
                    ocrEngine.recognizeMaskedPrice(
                        rawPriceCrop = it,
                        allowHighContrastFallback = settings.useHighContrastFallback,
                        keepPreviewBitmap = false
                    )
                } ?: ("" to com.example.engine.MaskedCropResult(null, PriceMaskMode.NONE, 0, 0, 0))
                val rawPayout = payoutCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""
                val rawTimer = timerCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""
                val rawPair = pairCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""

                priceCrop?.recycle()
                payoutCrop?.recycle()
                timerCrop?.recycle()
                pairCrop?.recycle()

                val parsedPrice = PriceSanityParser.parsePrice(rawPrice)
                val parsedPayout = PriceSanityParser.parsePayoutPercent(rawPayout)
                val parsedTimer = PriceSanityParser.parseTimerSeconds(rawTimer)
                val parsedPair = PriceSanityParser.parsePair(rawPair)
                val priceLabel = when (parsedPrice) {
                    is PriceParseResult.Valid -> parsedPrice.rawFormatted
                    is PriceParseResult.Rejected -> "ERR(${parsedPrice.reason})"
                }
                val rawPairLabel = parsedPair?.first ?: "--"
                val pairLabel = MarketModeResolver.normalizePairLabel(rawPairLabel, settings.marketMode)
                val effectiveIsOtc = MarketModeResolver.resolveIsOtc(
                    mode = settings.marketMode,
                    ocrIsOtc = parsedPair?.second,
                    prevIsOtc = ScannerSessionHub.state.value.isOtc
                )
                val marketTag = if (effectiveIsOtc) "OTC" else "REAL"
                val payoutLabel = parsedPayout?.let { "$it%" } ?: "--"
                val timerLabel = parsedTimer?.let { "${it}s" } ?: "--"
                val modeTag = if (isLandscape) "LAND" else "PORT"
                val anchorTag = if (anchor.isOnChart) "OK" else "NOT_ON_CHART"
                val ok = anchor.isOnChart && parsedPrice is PriceParseResult.Valid

                "[$modeTag|$marketTag] Pair:$pairLabel | Pay:$payoutLabel | T:$timerLabel\nPrice:$priceLabel | Mask:${maskResult.maskMode.shortLabel} | Anchor:$anchorTag" to ok
            } catch (e: Exception) {
                "OCR ত্রুটি: ${e.message ?: "unknown"}" to false
            } finally {
                bitmap.recycle()
            }

            withContext(Dispatchers.Main) {
                liveOverlayController.showTestOcrStatus(summary.first, isOk = summary.second)
            }
        }
    }

    private fun startScanLoop() {
        scanLoopJob?.cancel()
        scanLoopJob = serviceScope.launch {
            latestSettings = prefsRepo.settings.first()
            while (isActive) {
                val frameStartMs = System.currentTimeMillis()
                val currentState = ScannerSessionHub.state.value

                if (currentState.health.isHalted) {
                    if (latestSettings.obs120sEnabled) {
                        observationStateMachine.reset("RESET_HALTED")
                    }
                    ScannerSessionHub.update {
                        it.copy(
                            isCaptureMasked = true,
                            hasEntryCall = false,
                            signalExpiresAtWallMs = 0L,
                            obsPhase = "IDLE",
                            obsRemainingSeconds = 0,
                            obsChopCount = 0,
                            signalReason = it.health.haltReason.ifEmpty { "HALTED — Reset & Resume চাপুন" }
                        )
                    }
                    delay(450L)
                    continue
                }

                if (currentState.isAppInForeground) {
                    consensusVoter.reset(clearPairLock = false)
                    if (latestSettings.obs120sEnabled) {
                        observationStateMachine.reset("RESET_PAUSED_OR_MASKED")
                    }
                    ScannerSessionHub.update {
                        it.copy(
                            isCaptureMasked = true,
                            isOnChart = false,
                            anchorStatus = "PAUSED_IN_APP",
                            hasEntryCall = false,
                            signalExpiresAtWallMs = 0L,
                            lastOcrLockReason = "PAUSED_IN_APP",
                            obsPhase = "IDLE",
                            obsRemainingSeconds = 0,
                            obsChopCount = 0,
                            signalReason = "ApexPulse খোলা আছে — বাবল লুকানো ও স্ক্যান বিরত"
                        )
                    }
                    delay(450L)
                    continue
                }

                if (currentState.isPaused || currentState.isMenuExpanded ||
                    currentState.isLiveCalibrating || currentState.isQuickPeeking
                ) {
                    if (latestSettings.obs120sEnabled) {
                        observationStateMachine.reset("RESET_PAUSED_OR_MASKED")
                    }
                    ScannerSessionHub.update {
                        it.copy(
                            isCaptureMasked = true,
                            hasEntryCall = false,
                            obsPhase = "IDLE",
                            obsRemainingSeconds = 0,
                            obsChopCount = 0,
                            signalReason = when {
                                it.isLiveCalibrating -> "লাইভ বক্স এডিট চালু — স্ক্যান বিরত"
                                it.isQuickPeeking -> "বক্স প্রিভিউ (৩ সে.) — স্ক্যান মাস্কড"
                                else -> "মেনু খোলা/বিরতি — স্ক্যান মাস্ক করা আছে"
                            }
                        )
                    }
                    delay(350L)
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
                    if (latestSettings.obs120sEnabled) {
                        observationStateMachine.onWatchdogTick(frameStartMs)?.let { obsOut ->
                            ScannerSessionHub.update {
                                it.copy(
                                    signal = obsOut.signal,
                                    hasEntryCall = obsOut.hasEntryCall,
                                    signalExpiresAtWallMs = obsOut.expiresAtWallMs,
                                    obsPhase = obsOut.phase.name,
                                    obsRemainingSeconds = obsOut.remainingSeconds,
                                    obsChopCount = obsOut.chopCrossings,
                                    obsP0 = obsOut.p0,
                                    obsP60 = obsOut.p60,
                                    obsP120 = obsOut.p120,
                                    obsFailureReason = obsOut.failureReason,
                                    signalReason = obsOut.statusSummary
                                )
                            }
                        }
                    }
                    // Still auto-score pending trades using last valid price ONLY for matching pair
                    autoScorePendingTrades(currentState.pair, currentState.lastValidPrice, currentState.lastLatencyMs)
                }

                delay(latestSettings.scanSpeedMode.intervalMs.coerceIn(300L, 1500L))
            }
        }
        startTtlWatcher()
    }

    /**
     * Module 2 Signal TTL Watcher: expires active entry signals back to WAIT
     * immediately after expiresAtWallMs (5s M1/M5, 15s M15+, or 10s -> 60s cooldown in OBS_120S).
     */
    private fun startTtlWatcher() {
        ttlWatchJob?.cancel()
        ttlWatchJob = serviceScope.launch {
            while (isActive) {
                val st = ScannerSessionHub.state.value
                val now = System.currentTimeMillis()
                if (latestSettings.obs120sEnabled && st.isOnChart && !st.isPaused) {
                    observationStateMachine.onWatchdogTick(now)?.let { obsOut ->
                        ScannerSessionHub.update {
                            it.copy(
                                signal = obsOut.signal,
                                hasEntryCall = obsOut.hasEntryCall,
                                signalExpiresAtWallMs = obsOut.expiresAtWallMs,
                                obsPhase = obsOut.phase.name,
                                obsRemainingSeconds = obsOut.remainingSeconds,
                                obsChopCount = obsOut.chopCrossings,
                                obsP0 = obsOut.p0,
                                obsP60 = obsOut.p60,
                                obsP120 = obsOut.p120,
                                obsFailureReason = obsOut.failureReason,
                                signalReason = obsOut.statusSummary
                            )
                        }
                    }
                } else if (st.signalExpiresAtWallMs > 0L && now >= st.signalExpiresAtWallMs) {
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
        val isLandscape = ScreenCoordinateMapper.isLandscape(fullFrame.width, fullFrame.height)
        val settings = latestSettings
        consensusVoter.setFastMode(settings.enableFastConsensus)
        val crops = if (isLandscape) settings.landscapeCrops else settings.portraitCrops
        val prevState = ScannerSessionHub.state.value

        // Stage 4: Pre-OCR Quotex Anchor Detection (Green Buy & Red Sell buttons)
        val anchorResult = QuotexAnchorDetector.detect(
            fullFrame = fullFrame,
            isLandscape = isLandscape,
            useCalibratedAnchors = settings.useCalibratedAnchors,
            calibratedBuyRect = if (isLandscape) settings.landscapeBuyAnchor else settings.portraitBuyAnchor,
            calibratedSellRect = if (isLandscape) settings.landscapeSellAnchor else settings.portraitSellAnchor
        )
        if (!anchorResult.isOnChart) {
            consensusVoter.reset(clearPairLock = false)
            if (settings.obs120sEnabled) {
                observationStateMachine.reset("RESET_NOT_ON_CHART")
            }
            ScannerSessionHub.update {
                it.copy(
                    isCaptureMasked = true,
                    isOnChart = false,
                    anchorStatus = "NOT_ON_CHART",
                    signal = SignalType.WAIT,
                    hasEntryCall = false,
                    signalExpiresAtWallMs = 0L,
                    priceMaskMode = PriceMaskMode.NONE.shortLabel,
                    consensusVotes = 0,
                    consensusState = "WAITING_VOTES",
                    lastOcrLockReason = "NOT_ON_CHART",
                    obsPhase = "IDLE",
                    obsRemainingSeconds = 0,
                    obsChopCount = 0,
                    obsP0 = null,
                    obsP60 = null,
                    obsP120 = null,
                    obsFailureReason = if (settings.obs120sEnabled) "RESET_NOT_ON_CHART" else "",
                    signalReason = "NOT_ON_CHART — Buy/Sell অ্যানকর পাওয়া যায়নি, OCR বিরত",
                    lastUpdatedMs = System.currentTimeMillis()
                )
            }
            return
        }

        // 1. Crop isolated zones — never touch Quotex Buy/Sell button areas
        val priceCrop = crops[CropZone.PRICE]?.let { ocrEngine.cropZone(fullFrame, it) }
        val payoutCrop = crops[CropZone.PAYOUT]?.let { ocrEngine.cropZone(fullFrame, it) }
        val timerCrop = crops[CropZone.TIMER]?.let { ocrEngine.cropZone(fullFrame, it) }
        val pairCrop = crops[CropZone.PAIR]?.let { ocrEngine.cropZone(fullFrame, it) }
        val chartCrop = crops[CropZone.CHART]?.let { ocrEngine.cropZone(fullFrame, it) }

        // Stage 1: Targeted HSV blue pill masking + upscaling + binary thresholding (zero direct raw ML Kit)
        val (rawPrice, priceMaskResult) = priceCrop?.let {
            ocrEngine.recognizeMaskedPrice(
                rawPriceCrop = it,
                allowHighContrastFallback = settings.useHighContrastFallback,
                keepPreviewBitmap = false
            )
        } ?: ("" to com.example.engine.MaskedCropResult(null, PriceMaskMode.NONE, 0, 0, 0))

        val rawPayout = payoutCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""
        val rawTimer = timerCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""
        val rawPair = pairCrop?.let { ocrEngine.recognizePreprocessedText(it) } ?: ""

        val candleMetrics = chartCrop?.let { CandleAnalyzer.analyzeLatestCandle(it) }
            ?: CandleAnalyzer.analyzeLatestCandle(fullFrame)

        priceCrop?.recycle()
        payoutCrop?.recycle()
        timerCrop?.recycle()
        pairCrop?.recycle()
        chartCrop?.recycle()

        // Stage 2: Strict Regex & Grammar Locking
        val parsedPayout = PriceSanityParser.parsePayoutFlexible(rawPayout) ?: prevState.payoutPercent
        val parsedTimer = PriceSanityParser.parseTimerSeconds(rawTimer) ?: prevState.candleSecondsRemaining
        val parsedPair = PriceSanityParser.parsePair(rawPair)
        val isOtc = MarketModeResolver.resolveIsOtc(
            mode = settings.marketMode,
            ocrIsOtc = parsedPair?.second,
            prevIsOtc = prevState.isOtc
        )
        val basePair = parsedPair?.first ?: prevState.pair
        val pairName = MarketModeResolver.normalizePairLabel(basePair, settings.marketMode)
        consensusVoter.syncPair(pairName)

        var validPrice = prevState.lastValidPrice
        var rejectCountDelta = 0
        var consensusVotes = prevState.consensusVotes
        var consensusStateLabel = "WAITING_VOTES"
        var ocrLockReason = "OK"

        if (priceMaskResult.maskMode == PriceMaskMode.NONE) {
            rejectCountDelta = 1
            ocrLockReason = "MASK_NO_PILL"
            consensusStateLabel = "MASK_EMPTY"
            ocrErrorWriter.tryEnqueue(
                OcrErrorLogEntity(
                    timestampMs = System.currentTimeMillis(),
                    zoneName = CropZone.PRICE.label,
                    rawText = "",
                    reason = "MASK_NO_PILL",
                    previousValidPrice = prevState.lastValidPrice
                )
            )
        } else {
            when (val result = PriceSanityParser.parsePrice(
                rawText = rawPrice,
                previousValidPrice = prevState.lastValidPrice,
                lastKnownPayout = parsedPayout,
                lockedDecimals = consensusVoter.currentLockedDecimals()
            )) {
                is PriceParseResult.Valid -> {
                    // Stage 3: 3-frame Temporal Consensus Voting + 0.5% Outlier Rejection + Auto-Recovery
                    when (val vote = consensusVoter.submit(
                        pair = pairName,
                        price = result.price,
                        formatted = result.rawFormatted,
                        decimalCount = result.decimalCount
                    )) {
                        is ConsensusResult.Accepted -> {
                            validPrice = vote.price
                            consensusVotes = vote.votes
                            consensusStateLabel = "LOCKED"
                            ocrLockReason = if (vote.lockedDecimals != null) {
                                "LOCKED_${vote.lockedDecimals}DP"
                            } else {
                                "CONSENSUS_${vote.votes}/3"
                            }
                            val frameLag = (System.currentTimeMillis() - captureStartMs).coerceAtLeast(1L)
                            ScannerSessionHub.diagnosticsTracker.recordAcceptedFrame(frameLag, captureStartMs)
                        }
                        is ConsensusResult.Pending -> {
                            consensusVotes = vote.votes
                            consensusStateLabel = "WAITING_VOTES"
                            ocrLockReason = "CONSENSUS_PENDING (${vote.votes}/3)"
                            ScannerSessionHub.diagnosticsTracker.recordConsensusReject("CONSENSUS_PENDING_${vote.votes}/3")
                        }
                        is ConsensusResult.OutlierDropped -> {
                            rejectCountDelta = 1
                            consensusVotes = 0
                            consensusStateLabel = "OUTLIER_DROPPED"
                            ocrLockReason = "${vote.reason} (${vote.consecutiveOutliers}/5)"
                            ScannerSessionHub.diagnosticsTracker.recordOutlierDrop(vote.reason)
                            ocrErrorWriter.tryEnqueue(
                                OcrErrorLogEntity(
                                    timestampMs = System.currentTimeMillis(),
                                    zoneName = CropZone.PRICE.label,
                                    rawText = result.rawFormatted,
                                    reason = vote.reason,
                                    previousValidPrice = vote.bufferMean
                                )
                            )
                        }
                        is ConsensusResult.BufferReset -> {
                            rejectCountDelta = 1
                            consensusVotes = 1
                            consensusStateLabel = "BUFFER_RESET"
                            ocrLockReason = vote.reason
                            ScannerSessionHub.diagnosticsTracker.recordOutlierDrop(vote.reason)
                            ocrErrorWriter.tryEnqueue(
                                OcrErrorLogEntity(
                                    timestampMs = System.currentTimeMillis(),
                                    zoneName = CropZone.PRICE.label,
                                    rawText = vote.newSeedFormatted,
                                    reason = vote.reason,
                                    previousValidPrice = prevState.lastValidPrice
                                )
                            )
                        }
                    }
                }
                is PriceParseResult.Rejected -> {
                    rejectCountDelta = 1
                    ocrLockReason = result.reason
                    consensusStateLabel = "REGEX_REJECTED"
                    ScannerSessionHub.diagnosticsTracker.recordConsensusReject(result.reason)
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
        }

        // 3. Measure capture-to-display latency for LatencyGuard & rolling p95 diagnostics
        val nowWallMs = System.currentTimeMillis()
        val latencyMs = (nowWallMs - captureStartMs).coerceAtLeast(1L)
        ScannerSessionHub.diagnosticsTracker.recordLagSample(latencyMs)
        if (latencyMs > settings.maxLatencyMs) {
            ScannerSessionHub.diagnosticsTracker.recordStaleDrop("LATENCY_${latencyMs}MS")
        }
        val totalSaved = tickWriter.flushedCount + ocrErrorWriter.flushedCount +
            filterAuditWriter.flushedCount + candleWriter.flushedCount
        val totalLost = tickWriter.droppedCount + ocrErrorWriter.droppedCount +
            filterAuditWriter.droppedCount + candleWriter.droppedCount
        ScannerSessionHub.diagnosticsTracker.recordAuditWriterStats(totalSaved, totalLost)
        val consecutiveLosses = withContext(Dispatchers.IO) { dataRepo.computeConsecutiveLosses() }

        // Push validated tick into Module 2 ClosedCandleAggregator & Feature C SessionHeatmapTracker
        if (validPrice != null && pairName != "--") {
            candleAggregator.pushTick(pairName, validPrice, nowWallMs)
            sessionHeatmapTracker.recordTick(nowWallMs)
        }

        val activeTimeframe = if (settings.enableHtfBiasBlock && settings.activeWorkflowStage == WorkflowStage.HTF_15M_1H) {
            Timeframe.M15
        } else {
            settings.analysisTimeframe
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
                enforceCandleFreshness = closedCandles.isNotEmpty(),
                isOtc = isOtc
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

        // Feature B: Multi-Indicator Confluence Matrix (evaluated on selected 1m/2m/3m/5m window)
        val confluence = ConfluenceEngine.evaluate(
            closedCandles = closedCandles,
            indicators = mod2?.indicators,
            latestPrice = validPrice,
            primarySrSignal = eval.signal
        )

        val riskBlocked = (settings.enablePayoutBlock && eval.riskStatus == com.example.domain.RiskStatus.BLOCK_LOW_PAYOUT) ||
            (settings.enableLossLimitGuard && eval.riskStatus == com.example.domain.RiskStatus.BLOCK_LOSS_LIMIT)
        val isMenuOrPaused = ScannerSessionHub.state.value.isMenuExpanded || ScannerSessionHub.state.value.isPaused

        // Feature C: Session Volatility & Tick Speed Heatmap (computed before signal strength evaluation)
        val atrRatio = if (validPrice != null && validPrice > 0.0 && mod2?.indicators != null) {
            mod2.indicators.atr14 / validPrice
        } else null
        val sessionSnap = sessionHeatmapTracker.snapshot(
            nowWallMs = nowWallMs,
            marketRegime = mod2?.regime?.name ?: prevState.marketRegime,
            atrRatio = atrRatio,
            isServiceRunning = true
        )

        // Strictly feed live OCR frames into 120s Observation State Machine when OBS_120S is ON
        val closedM1Candles = candleAggregator.getClosedCandles(Timeframe.M1)
        val closedM5Candles = candleAggregator.getClosedCandles(Timeframe.M5)
        val liveM5Bias = SignalStrengthEvaluator.resolveLiveM5Bias(closedM5Candles, prevState.m5Bias)
        val isSrTap = validPrice != null && eval.supportLevel != null && eval.resistanceLevel != null && run {
            val span = (eval.resistanceLevel - eval.supportLevel).coerceAtLeast(validPrice * 0.00005)
            val distS = kotlin.math.abs(validPrice - eval.supportLevel) / span
            val distR = kotlin.math.abs(eval.resistanceLevel - validPrice) / span
            distS <= 0.28 || distR <= 0.28
        }
        val obsOutput = observationStateMachine.onLiveFrame(
            nowWallMs = nowWallMs,
            obsEnabled = settings.obs120sEnabled,
            pair = pairName,
            latestPrice = validPrice,
            isOnChart = true,
            isStale = eval.signal == SignalType.STALE,
            isPausedOrMasked = isMenuOrPaused,
            isSrTap = isSrTap,
            closedM1Candles = closedM1Candles
        )
        if (obsOutput.noTradeCode != null) {
            filterAuditWriter.tryEnqueue(
                FilterAuditLogEntity(
                    timestampMs = nowWallMs,
                    symbol = pairName,
                    code = obsOutput.noTradeCode,
                    reason = obsOutput.failureReason,
                    timeframe = "OBS_120S",
                    inferenceMs = 0.0
                )
            )
        }

        val finalSignal: SignalType
        val finalHasEntry: Boolean
        val finalReason: String
        val expiresAtWallMs: Long
        val strengthTier: String
        if (settings.obs120sEnabled) {
            if (eval.signal == SignalType.STALE) {
                finalSignal = SignalType.STALE
                finalHasEntry = false
                finalReason = eval.reason
                expiresAtWallMs = 0L
                strengthTier = "--"
            } else if (riskBlocked && obsOutput.hasEntryCall) {
                finalSignal = SignalType.WAIT
                finalHasEntry = false
                finalReason = "RISK_BLOCKED: ${eval.reason}"
                expiresAtWallMs = 0L
                strengthTier = "--"
            } else {
                finalSignal = obsOutput.signal
                finalHasEntry = obsOutput.hasEntryCall
                finalReason = obsOutput.statusSummary
                expiresAtWallMs = obsOutput.expiresAtWallMs
                strengthTier = if (obsOutput.hasEntryCall) "OBS_120S" else "--"
            }

            if (finalHasEntry && settings.alertsEnabled && settings.alertOnSignals) {
                alertDispatcher.sendSignalAlert(
                    pair = pairName,
                    direction = finalSignal.asciiLabel,
                    payoutPercent = parsedPayout,
                    reason = finalReason
                )
            }
        } else if (eval.signal == SignalType.STALE) {
            finalSignal = SignalType.STALE
            finalHasEntry = false
            finalReason = eval.reason
            expiresAtWallMs = 0L
            strengthTier = "--"
        } else if (mod2?.filterDecision is FilterDecision.Rejected) {
            val rej = mod2.filterDecision
            finalSignal = SignalType.WAIT
            finalHasEntry = false
            finalReason = "${rej.code}: ${rej.reason}"
            expiresAtWallMs = 0L
            strengthTier = "--"
            if (settings.alertsEnabled && settings.alertOnFilterBlock) {
                alertDispatcher.sendFilterWarningAlert(rej.code, rej.reason)
            }
        } else {
            alertDispatcher.recordFilterStatePassed()
            val primaryActionable = eval.signal == SignalType.UP || eval.signal == SignalType.DOWN
            val strengthOutcome = SignalStrengthEvaluator.evaluate(
                settings = settings,
                primarySignal = eval.signal,
                primaryHasEntry = primaryActionable && eval.hasEntryCall && mod2?.strategySignal != null,
                primaryReason = eval.reason,
                primaryExpiresAtWallMs = if (primaryActionable && eval.hasEntryCall) mod2?.strategySignal?.expiresAtWallMs ?: 0L else 0L,
                confluence = confluence,
                activeTimeframe = activeTimeframe,
                candleSecondsRemaining = parsedTimer,
                ticksPerMinute = sessionSnap.ticksPerMinute,
                candleColor = candleMetrics.color,
                candleBodyRatio = candleMetrics.bodyRatio,
                closedM5Candles = closedM5Candles,
                htfBias = prevState.htfBias,
                m5BiasFallback = prevState.m5Bias,
                validPriceAvailable = validPrice != null,
                isMenuOrPaused = isMenuOrPaused,
                riskBlocked = riskBlocked,
                nowWallMs = nowWallMs
            )

            finalSignal = strengthOutcome.signal
            finalHasEntry = strengthOutcome.hasEntryCall
            finalReason = strengthOutcome.reason
            expiresAtWallMs = strengthOutcome.expiresAtWallMs
            strengthTier = strengthOutcome.strengthTier

            val blockCode = strengthOutcome.blockCode
            if (blockCode != null && (blockCode != lastAuditCode || nowWallMs - lastAuditAtMs >= 15_000L)) {
                lastAuditCode = blockCode
                lastAuditAtMs = nowWallMs
                filterAuditWriter.tryEnqueue(
                    FilterAuditLogEntity(
                        timestampMs = nowWallMs,
                        symbol = pairName,
                        code = blockCode,
                        reason = strengthOutcome.reason,
                        timeframe = activeTimeframe.label,
                        inferenceMs = mod2?.inferenceDurationMs ?: 0.0
                    )
                )
            }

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

        if (finalHasEntry && settings.webhookEnabled) {
            serviceScope.launch(Dispatchers.IO) {
                WebhookAlertDispatcher.dispatchSignalIfAllowed(
                    settings = settings,
                    pair = pairName,
                    direction = finalSignal.asciiLabel,
                    payoutPercent = parsedPayout,
                    confluencePercent = confluence.scorePercent,
                    reason = finalReason
                )
            }
        }

        // Update top-down bias memory when scanning HTF, 5m stages, or live closed M5 candles
        val newHtfBias = if (settings.activeWorkflowStage == WorkflowStage.HTF_15M_1H &&
            (finalSignal == SignalType.UP || finalSignal == SignalType.DOWN)
        ) finalSignal else prevState.htfBias

        val newM5Bias = when {
            settings.activeWorkflowStage == WorkflowStage.M5 &&
                (finalSignal == SignalType.UP || finalSignal == SignalType.DOWN) -> finalSignal
            closedM5Candles.size >= 2 -> liveM5Bias
            else -> prevState.m5Bias
        }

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
                activeAnalysisTimeframe = activeTimeframe,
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
                closedCandleCount = closedCandles.size,
                isOnChart = true,
                anchorStatus = "OK",
                priceMaskMode = priceMaskResult.maskMode.shortLabel,
                consensusVotes = consensusVotes,
                consensusState = consensusStateLabel,
                lockedDecimals = consensusVoter.currentLockedDecimals(),
                lastOcrLockReason = ocrLockReason,
                marketMode = settings.marketMode,
                newsBlackoutBypassedForOtc = settings.isNewsBlackoutActive &&
                    MarketModeResolver.shouldBypassNewsBlackout(settings.marketMode, isOtc),
                health = ScannerSessionHub.diagnosticsTracker.snapshot(
                    isServiceRunning = it.isServiceRunning,
                    isOnChart = true,
                    isStale = finalSignal == SignalType.STALE,
                    isPaused = it.isPaused
                ),
                confluenceScorePercent = confluence.scorePercent,
                confluenceBias = confluence.bias,
                confluenceFactors = confluence.factors,
                bbSqueezeActive = confluence.bbSqueezeActive,
                bbBandwidth = confluence.bbBandwidth,
                stochK = confluence.stochK,
                stochD = confluence.stochD,
                ticksPerMinute = sessionSnap.ticksPerMinute,
                ticksPerSecond = sessionSnap.ticksPerSecond,
                activeTradingSession = sessionSnap.activeTradingSession,
                sessionVolatilityStatus = sessionSnap.volatilityRegime.name,
                asianActivityScore = sessionSnap.asianActivityScore,
                londonActivityScore = sessionSnap.londonActivityScore,
                newYorkActivityScore = sessionSnap.newYorkActivityScore,
                obsEnabled = settings.obs120sEnabled,
                obsPhase = obsOutput.phase.name,
                obsRemainingSeconds = obsOutput.remainingSeconds,
                obsChopCount = obsOutput.chopCrossings,
                obsP0 = obsOutput.p0,
                obsP60 = obsOutput.p60,
                obsP120 = obsOutput.p120,
                obsFailureReason = obsOutput.failureReason,
                signalStrengthTier = strengthTier,
                activeScanIntervalMs = settings.scanSpeedMode.intervalMs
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
                            notes = finalReason,
                            obsMode = if (settings.obs120sEnabled) "ON" else "OFF"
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
                            notes = "Hypothetical WAIT",
                            obsMode = if (settings.obs120sEnabled) "ON" else "OFF"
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
        consensusVoter.reset(clearPairLock = true)
        observationStateMachine.reset()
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
                liveOverlayController.hideAll()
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
        liveOverlayController.hideAll()
        bubbleController.hide()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        ocrEngine.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
