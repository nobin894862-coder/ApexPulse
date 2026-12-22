package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.runtime.CompositionLocalProvider
import com.example.data.prefs.AppLanguage
import com.example.service.ApexScannerService
import com.example.service.ScannerSessionHub
import com.example.ui.ApexViewModel
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.screens.CalibrationScreen
import com.example.ui.screens.ControlCenterScreen
import com.example.ui.screens.GuardsScreen
import com.example.ui.screens.ResultsScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.theme.ApexPulseTheme
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.InkMuted
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val ROUTE_SCANNER = "scanner"
        const val ROUTE_CONTROLS = "controls"
        const val ROUTE_RESULTS = "results"
        const val ROUTE_GUARDS = "guards"
        const val ROUTE_CALIBRATION = "calibration"
    }

    private val viewModel: ApexViewModel by viewModels()
    private var pendingTabFromIntent by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingTabFromIntent = intent?.getStringExtra(EXTRA_OPEN_TAB)

        setContent {
            ApexPulseTheme {
                ApexPulseApp(
                    viewModel = viewModel,
                    pendingTab = pendingTabFromIntent,
                    onConsumePendingTab = { pendingTabFromIntent = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_TAB)?.let {
            pendingTabFromIntent = it
        }
    }
}

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestination(
        route = MainActivity.ROUTE_SCANNER,
        labelRes = R.string.nav_scanner,
        selectedIcon = Icons.Rounded.Radar,
        unselectedIcon = Icons.Outlined.Radar,
        testTag = "nav_scanner_tab"
    ),
    NavDestination(
        route = MainActivity.ROUTE_CONTROLS,
        labelRes = R.string.nav_controls,
        selectedIcon = Icons.Rounded.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_controls_tab"
    ),
    NavDestination(
        route = MainActivity.ROUTE_RESULTS,
        labelRes = R.string.nav_results,
        selectedIcon = Icons.Rounded.Analytics,
        unselectedIcon = Icons.Outlined.Analytics,
        testTag = "nav_results_tab"
    ),
    NavDestination(
        route = MainActivity.ROUTE_GUARDS,
        labelRes = R.string.nav_guards,
        selectedIcon = Icons.Rounded.Shield,
        unselectedIcon = Icons.Outlined.Shield,
        testTag = "nav_guards_tab"
    )
)

@Composable
private fun ApexPulseApp(
    viewModel: ApexViewModel,
    pendingTab: String?,
    onConsumePendingTab: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MainActivity.ROUTE_SCANNER

    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val marketLabState by viewModel.marketLabState.collectAsStateWithLifecycle()
    val tickCount by viewModel.tickCount.collectAsStateWithLifecycle()
    val ocrLogs by viewModel.ocrErrorLogs.collectAsStateWithLifecycle()
    val filterAuditLogs by viewModel.filterAuditLogs.collectAsStateWithLifecycle()
    val consecutiveLosses by viewModel.consecutiveLosses.collectAsStateWithLifecycle()
    val portraitSample by viewModel.portraitSampleBitmap.collectAsStateWithLifecycle()
    val landscapeSample by viewModel.landscapeSampleBitmap.collectAsStateWithLifecycle()
    val ocrPreview by viewModel.calibrationOcrPreview.collectAsStateWithLifecycle()
    val isOcrRunning by viewModel.isCalibrationOcrRunning.collectAsStateWithLifecycle()
    val sampleError by viewModel.calibrationSampleError.collectAsStateWithLifecycle()
    val backtestConfig by viewModel.backtestConfig.collectAsStateWithLifecycle()
    val backtestResult by viewModel.backtestResult.collectAsStateWithLifecycle()
    val backtestClosedCandleCount by viewModel.backtestClosedCandleCount.collectAsStateWithLifecycle()
    val isBacktestRunning by viewModel.isBacktestRunning.collectAsStateWithLifecycle()
    val backtestMessage by viewModel.backtestMessage.collectAsStateWithLifecycle()
    val recoverySnapshot by viewModel.recoverySnapshot.collectAsStateWithLifecycle()
    val candleCount by viewModel.candleCount.collectAsStateWithLifecycle()
    val journalCount by viewModel.journalCount.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val backupStatusMessage by viewModel.backupStatusMessage.collectAsStateWithLifecycle()
    val consecutiveWins by viewModel.consecutiveWins.collectAsStateWithLifecycle()
    val monteCarloResult by viewModel.monteCarloResult.collectAsStateWithLifecycle()
    val webhookTestStatus by viewModel.webhookTestStatus.collectAsStateWithLifecycle()
    val isWebhookTesting by viewModel.isWebhookTesting.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    var pendingCsvContent by remember { mutableStateOf("") }
    var pendingBackupJson by remember { mutableStateOf("") }

    // Re-check overlay & notification permissions and hide floating bubble while ApexPulse is foregrounded
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    ScannerSessionHub.setAppInForeground(true)
                }
                Lifecycle.Event.ON_STOP -> {
                    ScannerSessionHub.setAppInForeground(false)
                }
                Lifecycle.Event.ON_RESUME -> {
                    ScannerSessionHub.setAppInForeground(true)
                    hasOverlayPermission = Settings.canDrawOverlays(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        hasNotificationPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Handle quick jump to Results tab from floating menu
    LaunchedEffect(pendingTab) {
        if (pendingTab == MainActivity.ROUTE_RESULTS) {
            navController.navigate(MainActivity.ROUTE_RESULTS) {
                launchSingleTop = true
                restoreState = true
            }
            onConsumePendingTab()
        }
    }

    DisposableEffect(Unit) {
        ScannerSessionHub.onOpenResultsRequested = {
            // Intent delivery handles bringing activity forward
        }
        onDispose {
            ScannerSessionHub.onOpenResultsRequested = null
        }
    }

    // Notification runtime permission launcher (API 33+)
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    // MediaProjection screen capture consent launcher
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(context, ApexScannerService::class.java).apply {
                action = ApexScannerService.ACTION_START
                putExtra(ApexScannerService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ApexScannerService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } else {
            Toast.makeText(context, "স্ক্রিন ক্যাপচার অনুমতি বাতিল হয়েছে", Toast.LENGTH_SHORT).show()
        }
    }

    // SAF CSV document creator (zero broad storage permissions)
    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(pendingCsvContent.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "CSV এক্সপোর্ট সম্পন্ন হয়েছে", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "CSV সংরক্ষণে ত্রুটি হয়েছে", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // SAF JSON Backup document creator (zero broad storage permissions)
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(pendingBackupJson.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "JSON ব্যাকআপ এক্সপোর্ট সম্পন্ন হয়েছে", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "ব্যাকআপ সংরক্ষণে ত্রুটি হয়েছে", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val startScannerAction = {
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, "প্রথমে ফ্লোটিং বাবল অনুমতি দিন", Toast.LENGTH_SHORT).show()
        } else {
            val mgr = context.getSystemService(MediaProjectionManager::class.java)
            mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
    }

    val isCalibration = currentRoute == MainActivity.ROUTE_CALIBRATION

    CompositionLocalProvider(LocalAppLanguage provides settings.appLanguage) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp

            Scaffold(
                containerColor = ObsidianBg,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail && !isCalibration) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            TopLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                val tabLabel = when (dest.route) {
                                    MainActivity.ROUTE_SCANNER -> tr("স্ক্যানার", "Scanner")
                                    MainActivity.ROUTE_CONTROLS -> tr("কন্ট্রোল", "Controls")
                                    MainActivity.ROUTE_RESULTS -> tr("ফলাফল", "Results")
                                    else -> tr("গার্ড", "Guards")
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(MainActivity.ROUTE_SCANNER) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = tabLabel
                                        )
                                    },
                                    label = { Text(tabLabel) },
                                modifier = Modifier.testTag(dest.testTag),
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPulse,
                                    selectedTextColor = CyanPulse,
                                    indicatorColor = CyanPulseDim,
                                    unselectedIconColor = InkMuted,
                                    unselectedTextColor = InkMuted
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !isCalibration) {
                    NavigationRail(
                        containerColor = ObsidianSurface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val tabLabel = when (dest.route) {
                                MainActivity.ROUTE_SCANNER -> tr("স্ক্যানার", "Scanner")
                                MainActivity.ROUTE_CONTROLS -> tr("কন্ট্রোল", "Controls")
                                MainActivity.ROUTE_RESULTS -> tr("ফলাফল", "Results")
                                else -> tr("গার্ড", "Guards")
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(MainActivity.ROUTE_SCANNER) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = tabLabel
                                    )
                                },
                                label = { Text(tabLabel) },
                                modifier = Modifier.testTag(dest.testTag),
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanPulse,
                                    selectedTextColor = CyanPulse,
                                    indicatorColor = CyanPulseDim,
                                    unselectedIconColor = InkMuted,
                                    unselectedTextColor = InkMuted
                                )
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = MainActivity.ROUTE_SCANNER
                    ) {
                        composable(MainActivity.ROUTE_SCANNER) {
                            ScannerScreen(
                                liveState = liveState,
                                settings = settings,
                                tickCount = tickCount,
                                consecutiveLosses = consecutiveLosses,
                                hasOverlayPermission = hasOverlayPermission,
                                hasNotificationPermission = hasNotificationPermission,
                                onRequestOverlayPermission = {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(intent)
                                },
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onStartScanner = startScannerAction,
                                onTogglePause = {
                                    val intent = Intent(context, ApexScannerService::class.java).apply {
                                        action = ApexScannerService.ACTION_TOGGLE_PAUSE
                                    }
                                    context.startService(intent)
                                },
                                onStopScanner = {
                                    val intent = Intent(context, ApexScannerService::class.java).apply {
                                        action = ApexScannerService.ACTION_STOP
                                    }
                                    context.startService(intent)
                                },
                                onOpenCalibration = {
                                    navController.navigate(MainActivity.ROUTE_CALIBRATION)
                                },
                                onSelectWorkflowStage = { viewModel.updateWorkflowStage(it) },
                                onToggleTickRecorder = { viewModel.updateTickRecorder(it) },
                                onSelectMarketMode = { viewModel.updateMarketMode(it) },
                                onSelectLanguage = { viewModel.updateAppLanguage(it) }
                            )
                        }

                        composable(MainActivity.ROUTE_CONTROLS) {
                            ControlCenterScreen(
                                settings = settings,
                                liveState = liveState,
                                onSelectAnalysisTimeframe = { viewModel.updateAnalysisTimeframe(it) },
                                onSelectScanSpeedMode = { viewModel.updateScanSpeedMode(it) },
                                onToggleObs120s = { viewModel.updateObs120sEnabled(it) },
                                onToggleRule = { rule, enabled -> viewModel.updateControlRule(rule, enabled) },
                                onApplyPreset = { viewModel.applyControlPreset(it) }
                            )
                        }

                        composable(MainActivity.ROUTE_RESULTS) {
                            ResultsScreen(
                                labState = marketLabState,
                                defaultPayoutPercent = settings.minPayoutPercent,
                                onSelectMarket = { viewModel.selectMarketTab(it) },
                                onAddManualTrade = viewModel::addManualPaperTrade,
                                onResolvePending = viewModel::resolvePendingTrade,
                                onDeleteTrade = viewModel::deleteTrade,
                                onExportCsv = { isOtcOnly ->
                                    pendingCsvContent = viewModel.buildCsvExport(isOtcOnly)
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                    val label = when (isOtcOnly) {
                                        true -> "otc"
                                        false -> "real"
                                        null -> "all"
                                    }
                                    csvExportLauncher.launch("apexpulse_${label}_$stamp.csv")
                                },
                                backtestConfig = backtestConfig,
                                backtestResult = backtestResult,
                                tickCount = tickCount,
                                backtestClosedCandleCount = backtestClosedCandleCount,
                                isBacktestRunning = isBacktestRunning,
                                backtestMessage = backtestMessage,
                                onUpdateBacktestConfig = viewModel::updateBacktestConfig,
                                onRunBacktest = viewModel::runBacktestOnRecordedTicks,
                                monteCarloResult = monteCarloResult,
                                onRunMonteCarlo = { cap, riskFrac, wr, pay ->
                                    viewModel.runMonteCarloSimulation(cap, riskFrac, wr, pay)
                                }
                            )
                        }

                        composable(MainActivity.ROUTE_GUARDS) {
                            GuardsScreen(
                                settings = settings,
                                consecutiveLosses = consecutiveLosses,
                                ocrLogs = ocrLogs,
                                filterAuditLogs = filterAuditLogs,
                                onUpdateMinPayout = viewModel::updateMinPayout,
                                onUpdateMaxConsecLosses = viewModel::updateMaxConsecutiveLosses,
                                onUpdateMaxLatencyMs = viewModel::updateMaxLatencyMs,
                                onUpdateDefaultExpiry = viewModel::updateDefaultExpiry,
                                onUpdateMinBodyRatio = viewModel::updateMinBodyRatio,
                                onUpdateSrRejection = viewModel::updateSrRejectionThreshold,
                                onUpdateNewsBlackout = viewModel::updateNewsBlackout,
                                onUpdateUtcSessionHours = viewModel::updateUtcSessionHours,
                                onUpdateMaxSpreadBps = viewModel::updateMaxSpreadBps,
                                onUpdateOptionalSpreadBps = viewModel::updateOptionalSpreadBps,
                                onUpdateAtrBounds = viewModel::updateAtrBounds,
                                onUpdateEnableEmaRsiFilter = viewModel::updateEnableEmaRsiFilter,
                                onClearFilterAuditLogs = viewModel::clearFilterAuditLogs,
                                onClearOcrLogs = viewModel::clearOcrLogs,
                                onClearTicks = viewModel::clearTicks,
                                onClearTrades = viewModel::clearTrades,
                                onUpdateAlertsConfig = viewModel::updateAlertsConfig,
                                onUpdateMaxDailyLossPct = viewModel::updateMaxDailyLossPct,
                                onSendTestAlert = viewModel::sendTestAlert,
                                onCalculatePositionSize = viewModel::calculatePreviewPositionSize,
                                recoverySnapshot = recoverySnapshot,
                                candleCount = candleCount,
                                journalCount = journalCount,
                                isBackupBusy = isBackupBusy,
                                backupStatusMessage = backupStatusMessage,
                                onCreateBackup = viewModel::createAtomicBackup,
                                onVerifyAndRestoreBackup = viewModel::verifyAndRestoreLatestBackup,
                                onExportBackupJson = {
                                    coroutineScope.launch {
                                        pendingBackupJson = viewModel.buildBackupJsonExport()
                                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        backupExportLauncher.launch("apexpulse_backup_$stamp.json")
                                    }
                                },
                                liveState = liveState,
                                onToggleFaultTest = viewModel::toggleFaultTest,
                                onResetAndResumeDiagnostics = viewModel::resetDiagnosticsAndResume,
                                onSelectMarketMode = viewModel::updateMarketMode,
                                onSelectLanguage = { viewModel.updateAppLanguage(it) },
                                consecutiveWins = consecutiveWins,
                                webhookTestStatus = webhookTestStatus,
                                isWebhookTesting = isWebhookTesting,
                                onUpdateStakeConfig = viewModel::updateStakeConfig,
                                onUpdateWebhookConfig = viewModel::updateWebhookConfig,
                                onSendTestWebhook = viewModel::sendTestWebhook
                            )
                        }

                        composable(MainActivity.ROUTE_CALIBRATION) {
                            CalibrationScreen(
                                settings = settings,
                                portraitSample = portraitSample,
                                landscapeSample = landscapeSample,
                                ocrPreview = ocrPreview,
                                isOcrRunning = isOcrRunning,
                                sampleError = sampleError,
                                onPickSample = { isLandscape, uri -> viewModel.saveCalibrationSample(isLandscape, uri) },
                                onClearSample = { isLandscape -> viewModel.clearCalibrationSample(isLandscape) },
                                onRunTestOcr = { isLandscape, draft, buyAnchor, sellAnchor, useCalibrated, useFallback ->
                                    viewModel.runCalibrationOcrTest(
                                        isLandscape = isLandscape,
                                        draftCrops = draft,
                                        draftBuyAnchor = buyAnchor,
                                        draftSellAnchor = sellAnchor,
                                        useCalibratedAnchors = useCalibrated,
                                        useHighContrastFallback = useFallback
                                    )
                                },
                                onClearOcrPreview = { viewModel.clearCalibrationOcrPreview() },
                                onToggleHighContrastFallback = viewModel::updateUseHighContrastFallback,
                                onToggleUseCalibratedAnchors = viewModel::updateUseCalibratedAnchors,
                                onSaveAnchors = viewModel::saveAnchorRects,
                                onSave = { isLandscape, crops -> viewModel.saveCrops(isLandscape, crops) },
                                onReset = { isLandscape -> viewModel.resetCrops(isLandscape) },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
    }
}
