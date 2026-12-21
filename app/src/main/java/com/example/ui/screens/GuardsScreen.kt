package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.FilterAuditLogEntity
import com.example.data.local.OcrErrorLogEntity
import com.example.data.prefs.AppLanguage
import com.example.domain.LiveScannerState
import com.example.domain.MarketMode
import com.example.domain.ScannerSettings
import com.example.domain.StakeMode
import com.example.storage.recovery.RecoverySnapshot
import com.example.strategy.filter.MarketFilterEngine
import com.example.ui.components.ObsidianCard
import com.example.ui.components.formatPrice
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkOnAccent
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun GuardsScreen(
    settings: ScannerSettings,
    consecutiveLosses: Int,
    ocrLogs: List<OcrErrorLogEntity>,
    filterAuditLogs: List<FilterAuditLogEntity>,
    onUpdateMinPayout: (Int) -> Unit,
    onUpdateMaxConsecLosses: (Int) -> Unit,
    onUpdateMaxLatencyMs: (Long) -> Unit,
    onUpdateDefaultExpiry: (Int) -> Unit,
    onUpdateMinBodyRatio: (Float) -> Unit,
    onUpdateSrRejection: (Float) -> Unit,
    onUpdateNewsBlackout: (Boolean) -> Unit,
    onUpdateUtcSessionHours: (Int, Int) -> Unit,
    onUpdateMaxSpreadBps: (Double) -> Unit,
    onUpdateOptionalSpreadBps: (Double?) -> Unit,
    onUpdateAtrBounds: (Double, Double) -> Unit,
    onUpdateEnableEmaRsiFilter: (Boolean) -> Unit,
    onClearFilterAuditLogs: () -> Unit,
    onClearOcrLogs: () -> Unit,
    onClearTicks: () -> Unit,
    onClearTrades: () -> Unit,
    onUpdateAlertsConfig: (enabled: Boolean?, onSignals: Boolean?, onKillSwitch: Boolean?, onFilterBlock: Boolean?) -> Unit,
    onUpdateMaxDailyLossPct: (Double) -> Unit,
    onSendTestAlert: () -> Unit,
    onCalculatePositionSize: (equity: BigDecimal, riskPct: Double, entry: BigDecimal, stopLoss: BigDecimal) -> BigDecimal,
    recoverySnapshot: RecoverySnapshot?,
    candleCount: Int,
    journalCount: Int,
    isBackupBusy: Boolean,
    backupStatusMessage: String?,
    onCreateBackup: () -> Unit,
    onVerifyAndRestoreBackup: () -> Unit,
    onExportBackupJson: () -> Unit,
    liveState: LiveScannerState,
    onToggleFaultTest: (Boolean) -> Unit,
    onResetAndResumeDiagnostics: () -> Unit,
    onSelectMarketMode: (MarketMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    consecutiveWins: Int,
    webhookTestStatus: String?,
    isWebhookTesting: Boolean,
    onUpdateStakeConfig: (
        mode: StakeMode?,
        balance: Double?,
        baseAmount: Double?,
        riskPercent: Double?,
        multiplier: Double?,
        maxSteps: Int?
    ) -> Unit,
    onUpdateWebhookConfig: (
        enabled: Boolean?,
        telegramBotToken: String?,
        telegramChatId: String?,
        customWebhookUrl: String?
    ) -> Unit,
    onSendTestWebhook: () -> Unit
) {
    var confirmClearType by remember { mutableStateOf<String?>(null) }
    var optionalSpreadText by remember(settings.optionalSpreadBps) {
        mutableStateOf(settings.optionalSpreadBps?.toString() ?: "")
    }
    val utcFmt = remember {
        SimpleDateFormat("HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val currentUtcHour = remember { MarketFilterEngine.utcHourOf(System.currentTimeMillis()) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = tr("গার্ড, অ্যালার্ট ও স্টেক ল্যাব", "Guards, Alerts & Quant Lab"),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // System Health & Diagnostics Telemetry (Top of Guards tab)
            item {
                SystemHealthDiagnosticsCard(
                    liveState = liveState,
                    settings = settings
                )
            }

            // Hard Manual Market Mode Override (AUTO / OTC / REAL)
            item {
                MarketModeSelectorCard(
                    selectedMode = settings.marketMode,
                    effectiveIsOtc = liveState.isOtc,
                    isNewsBlackoutActive = settings.isNewsBlackoutActive,
                    onSelectMode = onSelectMarketMode
                )
            }

            // Language Selector (English / বাংলা)
            item {
                LanguageSelectorCard(
                    currentLanguage = settings.appLanguage,
                    onSelectLanguage = onSelectLanguage
                )
            }

            // Interactive Diagnostics & Controls (2-column News Blackout & Fault Test + Reset & Resume on halt)
            item {
                InteractiveDiagnosticsRow(
                    isNewsBlackoutActive = settings.isNewsBlackoutActive,
                    isOtcActive = liveState.isOtc,
                    isFaultTestActive = liveState.health.isFaultTestActive,
                    isHalted = liveState.health.isHalted,
                    haltReason = liveState.health.haltReason,
                    onToggleNewsBlackout = onUpdateNewsBlackout,
                    onToggleFaultTest = onToggleFaultTest,
                    onResetAndResume = onResetAndResumeDiagnostics
                )
            }

            // Module 4: Storage, Atomic Backup & Recovery Audit Card (directly below System Health)
            item {
                StorageBackupRecoveryCard(
                    recovery = recoverySnapshot,
                    candleCount = candleCount,
                    journalCount = journalCount,
                    isBusy = isBackupBusy,
                    statusMessage = backupStatusMessage,
                    onCreateBackup = onCreateBackup,
                    onVerifyAndRestore = onVerifyAndRestoreBackup,
                    onExportBackupJson = onExportBackupJson
                )
            }

            // Module 3: Local Alerts & Daily Drawdown Kill-Switch Card
            item {
                AlertsAndKillSwitchCard(
                    settings = settings,
                    onUpdateAlertsConfig = onUpdateAlertsConfig,
                    onUpdateMaxDailyLossPct = onUpdateMaxDailyLossPct,
                    onSendTestAlert = onSendTestAlert
                )
            }

            // Module 3: BigDecimal Fixed-Fractional Position Size Calculator Preview
            item {
                PositionSizeCalculatorCard(
                    onCalculatePositionSize = onCalculatePositionSize
                )
            }

            // Feature A: Smart Martingale & Compound Stake Calculator
            item {
                SmartStakeCalculatorCard(
                    settings = settings,
                    livePayoutPercent = liveState.payoutPercent,
                    consecutiveLosses = consecutiveLosses,
                    consecutiveWins = consecutiveWins,
                    onUpdateStakeConfig = onUpdateStakeConfig
                )
            }

            // Feature D: Opt-in Telegram & Custom Webhook Dispatcher
            item {
                WebhookAlertDispatcherCard(
                    settings = settings,
                    isTesting = isWebhookTesting,
                    testStatus = webhookTestStatus,
                    onUpdateWebhookConfig = onUpdateWebhookConfig,
                    onSendTestWebhook = onSendTestWebhook
                )
            }

            // Module 2: Market Filter Gate Controls
            item {
                ObsidianCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (settings.isNewsBlackoutActive) CrimsonBear.copy(alpha = 0.6f) else ObsidianOutline
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.FilterAlt, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "মার্কেট ফিল্টার গেট (Module 2)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Now: ${currentUtcHour}h UTC",
                                style = MonoTextStyles.microMetric,
                                color = CyanPulse
                            )
                        }

                        // News Blackout toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "নিউজ ব্ল্যাকআউট (News Blackout)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (settings.isNewsBlackoutActive && liveState.isOtc) {
                                        "সক্রিয় — তবে OTC মার্কেটে অটো-বাইপাস হচ্ছে"
                                    } else {
                                        "সক্রিয় থাকলে REAL মার্কেট সিগন্যাল ব্লক থাকবে (OTC অটো-বাইপাস)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        settings.isNewsBlackoutActive && liveState.isOtc -> AmberWarn
                                        settings.isNewsBlackoutActive -> CrimsonBear
                                        else -> InkMuted
                                    }
                                )
                            }
                            Switch(
                                checked = settings.isNewsBlackoutActive,
                                onCheckedChange = onUpdateNewsBlackout,
                                modifier = Modifier.testTag("news_blackout_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = InkOnAccent,
                                    checkedTrackColor = CrimsonBear,
                                    uncheckedThumbColor = InkSecondary,
                                    uncheckedTrackColor = ObsidianSurfaceHigh
                                )
                            )
                        }

                        // EMA + RSI-14 Filter toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "EMA + RSI-14 ফিল্টার",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "S/R রিজেকশনকে EMA9/21 ও RSI-14 (25–75) দিয়ে যাচাই করে",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkMuted
                                )
                            }
                            Switch(
                                checked = settings.enableEmaRsiFilter,
                                onCheckedChange = onUpdateEnableEmaRsiFilter,
                                modifier = Modifier.testTag("ema_rsi_filter_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = InkOnAccent,
                                    checkedTrackColor = EmeraldBull,
                                    uncheckedThumbColor = InkSecondary,
                                    uncheckedTrackColor = ObsidianSurfaceHigh
                                )
                            )
                        }

                        // UTC Session Window steppers (never local timezone)
                        Text(
                            text = "অনুমোদিত সেশন উইন্ডো (UTC — লোকাল নয়)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HourStepper(
                                label = "শুরু (UTC)",
                                hour = settings.allowedUtcStartHour,
                                onHourChange = { onUpdateUtcSessionHours(it, settings.allowedUtcEndHour) },
                                modifier = Modifier.weight(1f)
                            )
                            HourStepper(
                                label = "শেষ (UTC)",
                                hour = settings.allowedUtcEndHour,
                                onHourChange = { onUpdateUtcSessionHours(settings.allowedUtcStartHour, it) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // ATR Volatility Band sliders
                        SliderSettingRow(
                            label = "ন্যূনতম ATR অনুপাত",
                            valueText = String.format(Locale.US, "%.5f", settings.minAtrRatio),
                            value = settings.minAtrRatio.toFloat().coerceIn(0.00005f, 0.0050f),
                            range = 0.00005f..0.0050f,
                            steps = 19,
                            onValueChange = { onUpdateAtrBounds(it.toDouble(), settings.maxAtrRatio) }
                        )
                        SliderSettingRow(
                            label = "সর্বোচ্চ ATR অনুপাত",
                            valueText = String.format(Locale.US, "%.3f", settings.maxAtrRatio),
                            value = settings.maxAtrRatio.toFloat(),
                            range = 0.005f..0.060f,
                            steps = 10,
                            onValueChange = { onUpdateAtrBounds(settings.minAtrRatio, it.toDouble()) }
                        )

                        // Optional Spread bps check
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = optionalSpreadText,
                                onValueChange = { input ->
                                    optionalSpreadText = input
                                    val parsed = input.trim().toDoubleOrNull()
                                    if (input.isBlank()) {
                                        onUpdateOptionalSpreadBps(null)
                                    } else if (parsed != null && parsed >= 0.0) {
                                        onUpdateOptionalSpreadBps(parsed)
                                    }
                                },
                                label = { Text("ঐচ্ছিক Spread (bps)") },
                                placeholder = { Text("ফাঁকা = স্কিপ") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("optional_spread_input")
                            )
                            Text(
                                text = "Max\n${settings.maxSpreadBps.toInt()} bps",
                                style = MonoTextStyles.microMetric,
                                color = CyanPulse
                            )
                        }
                        SliderSettingRow(
                            label = "সর্বোচ্চ অনুমোদিত Spread (bps)",
                            valueText = "${settings.maxSpreadBps.toInt()} bps",
                            value = settings.maxSpreadBps.toFloat(),
                            range = 2f..50f,
                            steps = 23,
                            onValueChange = { onUpdateMaxSpreadBps(it.toDouble()) }
                        )
                    }
                }
            }

            // RiskGuard Card
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = EmeraldBull, modifier = Modifier.size(20.dp))
                            Text(
                                text = stringResource(R.string.label_risk_guard),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "বর্তমান টানা লস স্ট্রিক: $consecutiveLosses / ${settings.maxConsecutiveLosses}",
                            style = MonoTextStyles.compactMetric,
                            color = if (consecutiveLosses >= settings.maxConsecutiveLosses) CrimsonBear else EmeraldBull
                        )

                        SliderSettingRow(
                            label = "ন্যূনতম পেআউট সীমা",
                            valueText = "${settings.minPayoutPercent}%",
                            value = settings.minPayoutPercent.toFloat(),
                            range = 60f..95f,
                            steps = 34,
                            onValueChange = { onUpdateMinPayout(it.toInt()) }
                        )

                        SliderSettingRow(
                            label = "টানা লস লিমিট",
                            valueText = "${settings.maxConsecutiveLosses}",
                            value = settings.maxConsecutiveLosses.toFloat(),
                            range = 1f..10f,
                            steps = 8,
                            onValueChange = { onUpdateMaxConsecLosses(it.toInt()) }
                        )
                    }
                }
            }

            // LatencyGuard & Signal Thresholds Card
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(20.dp))
                            Text(
                                text = "${stringResource(R.string.label_latency_guard)} ও সিগন্যাল রুল",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        SliderSettingRow(
                            label = "সর্বোচ্চ ল্যাটেন্সি (STALE সীমা)",
                            valueText = "${settings.maxLatencyMs}ms",
                            value = settings.maxLatencyMs.toFloat(),
                            range = 500f..3000f,
                            steps = 9,
                            onValueChange = { onUpdateMaxLatencyMs(((it / 250f).toInt() * 250L).coerceAtLeast(500L)) }
                        )

                        SliderSettingRow(
                            label = "ক্যান্ডেল বডি অনুপাত (ন্যূনতম)",
                            valueText = "${(settings.minBodyRatio * 100).toInt()}%",
                            value = settings.minBodyRatio,
                            range = 0.25f..0.80f,
                            steps = 10,
                            onValueChange = { onUpdateMinBodyRatio(it) }
                        )

                        SliderSettingRow(
                            label = "S/R উইক রিজেকশন অনুপাত",
                            valueText = "${(settings.srRejectionThreshold * 100).toInt()}%",
                            value = settings.srRejectionThreshold,
                            range = 0.20f..0.65f,
                            steps = 8,
                            onValueChange = { onUpdateSrRejection(it) }
                        )

                        Text(
                            text = "ডিফল্ট এক্সপায়ারি (Auto-score)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(60 to "1m", 120 to "2m", 300 to "5m").forEach { (sec, label) ->
                                val selected = settings.defaultExpirySeconds == sec
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateDefaultExpiry(sec) },
                                    label = { Text(label, style = MonoTextStyles.compactMetric) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanPulseDim,
                                        selectedLabelColor = CyanPulse,
                                        containerColor = ObsidianSurfaceHigh,
                                        labelColor = InkSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Local Data Management
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "লোকাল ডেটা ম্যানেজমেন্ট",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { confirmClearType = "ticks" },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, ObsidianOutline)
                            ) {
                                Text("টিক মুছুন", color = InkSecondary, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { confirmClearType = "trades" },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CrimsonBear.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CrimsonBear, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("ট্রেড মুছুন", color = CrimsonBear, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Module 2 Filter Rejection Audit Log Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.FilterAlt, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(18.dp))
                        Text(
                            text = "ফিল্টার রিজেকশন অডিট লগ (${filterAuditLogs.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (filterAuditLogs.isNotEmpty()) {
                        TextButton(
                            onClick = onClearFilterAuditLogs,
                            modifier = Modifier.testTag("clear_filter_logs_button")
                        ) {
                            Text("ক্লিয়ার", color = CyanPulse)
                        }
                    }
                }
            }

            if (filterAuditLogs.isEmpty()) {
                item {
                    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "কোনো ফিল্টার রিজেকশন লগ নেই।",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted
                            )
                        }
                    }
                }
            } else {
                items(filterAuditLogs, key = { "fa_${it.id}" }) { log ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, ObsidianOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = log.code,
                                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                    color = if (log.code == "NEWS_BLACKOUT") CrimsonBear else AmberWarn
                                )
                                Text(
                                    text = utcFmt.format(Date(log.timestampMs)),
                                    style = MonoTextStyles.microMetric,
                                    color = InkMuted
                                )
                            }
                            Text(
                                text = log.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${log.symbol} • ${log.timeframe} • eval ${"%.2f".format(log.inferenceMs)}ms",
                                style = MonoTextStyles.microMetric,
                                color = InkSecondary
                            )
                        }
                    }
                }
            }

            // OCR Failure & Price Jump Log Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(18.dp))
                        Text(
                            text = "${stringResource(R.string.label_ocr_error_log)} (${ocrLogs.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (ocrLogs.isNotEmpty()) {
                        TextButton(
                            onClick = { onClearOcrLogs() },
                            modifier = Modifier.testTag("clear_ocr_logs_button")
                        ) {
                            Text("ক্লিয়ার", color = AmberWarn)
                        }
                    }
                }
            }

            if (ocrLogs.isEmpty()) {
                item {
                    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "কোনো OCR রিজেকশন বা >2% প্রাইস জাম্প লগ নেই।",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted
                            )
                        }
                    }
                }
            } else {
                items(ocrLogs, key = { "ocr_${it.id}" }) { log ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, ObsidianOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = log.reason,
                                    style = MonoTextStyles.microMetric,
                                    color = AmberWarn
                                )
                                Text(
                                    text = utcFmt.format(Date(log.timestampMs)),
                                    style = MonoTextStyles.microMetric,
                                    color = InkMuted
                                )
                            }
                            Text(
                                text = "Raw: \"${log.rawText.ifEmpty { "(empty)" }}\"",
                                style = MonoTextStyles.compactMetric,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Zone: ${log.zoneName} • Prev: ${formatPrice(log.previousValidPrice)}",
                                style = MonoTextStyles.microMetric,
                                color = InkSecondary
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    confirmClearType?.let { type ->
        AlertDialog(
            onDismissRequest = { confirmClearType = null },
            containerColor = ObsidianSurfaceHigh,
            title = {
                Text(
                    text = if (type == "trades") "সব ট্রেড রেকর্ড মুছে ফেলবেন?" else "সংরক্ষিত টিক ডেটা মুছবেন?",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = "এই কাজটি পূর্বাবস্থায় ফেরানো যাবে না।",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (type == "trades") onClearTrades() else onClearTicks()
                        confirmClearType = null
                    }
                ) {
                    Text("মুছে ফেলুন", color = CrimsonBear)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearType = null }) {
                    Text("বাতিল", color = InkSecondary)
                }
            }
        )
    }
}

@Composable
private fun HourStepper(
    label: String,
    hour: Int,
    onHourChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = InkMuted)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = { onHourChange((hour + 23) % 24) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease hour", tint = InkSecondary)
                }
                Text(
                    text = String.format(Locale.US, "%02d:00", hour),
                    style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                    color = CyanPulse
                )
                IconButton(onClick = { onHourChange((hour + 1) % 24) }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Increase hour", tint = InkSecondary)
                }
            }
        }
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MonoTextStyles.compactMetric,
                color = CyanPulse
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = CyanPulse,
                activeTrackColor = CyanPulse,
                inactiveTrackColor = ObsidianOutline
            )
        )
    }
}

@Composable
private fun AlertsAndKillSwitchCard(
    settings: ScannerSettings,
    onUpdateAlertsConfig: (enabled: Boolean?, onSignals: Boolean?, onKillSwitch: Boolean?, onFilterBlock: Boolean?) -> Unit,
    onUpdateMaxDailyLossPct: (Double) -> Unit,
    onSendTestAlert: () -> Unit
) {
    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "অ্যালার্ট ও কিল-সুইচ (Module 3)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Switch(
                    checked = settings.alertsEnabled,
                    onCheckedChange = { onUpdateAlertsConfig(it, null, null, null) },
                    modifier = Modifier.testTag("alerts_master_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = InkOnAccent,
                        checkedTrackColor = CyanPulse,
                        uncheckedThumbColor = InkSecondary,
                        uncheckedTrackColor = ObsidianSurfaceHigh
                    )
                )
            }

            AlertToggleRow(
                title = "অ্যাকশনেবল সিগন্যাল অ্যালার্ট",
                subtitle = "বৈধ UP/DOWN সিগন্যালে লোকাল নোটিফিকেশন",
                checked = settings.alertOnSignals,
                enabled = settings.alertsEnabled,
                testTag = "alert_on_signals_switch",
                onCheckedChange = { onUpdateAlertsConfig(null, it, null, null) }
            )
            AlertToggleRow(
                title = "কিল-সুইচ অ্যালার্ট",
                subtitle = "দৈনিক লস লিমিট বা টানা লস ব্লক হলে সতর্কবার্তা",
                checked = settings.alertOnKillSwitch,
                enabled = settings.alertsEnabled,
                testTag = "alert_on_kill_switch",
                onCheckedChange = { onUpdateAlertsConfig(null, null, it, null) }
            )
            AlertToggleRow(
                title = "ফিল্টার ব্লক অ্যালার্ট",
                subtitle = "NEWS_BLACKOUT / ATR ফিল্টারে থামলে সতর্কবার্তা",
                checked = settings.alertOnFilterBlock,
                enabled = settings.alertsEnabled,
                testTag = "alert_on_filter_block_switch",
                onCheckedChange = { onUpdateAlertsConfig(null, null, null, it) }
            )

            SliderSettingRow(
                label = "দৈনিক লস কিল-সুইচ (00:00 UTC রিসেট)",
                valueText = String.format(Locale.US, "%.1f%%", settings.maxDailyLossPct * 100.0),
                value = (settings.maxDailyLossPct * 100.0).toFloat(),
                range = 1f..15f,
                steps = 13,
                onValueChange = { onUpdateMaxDailyLossPct(it.toDouble() / 100.0) }
            )

            OutlinedButton(
                onClick = onSendTestAlert,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("send_test_alert_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Test Alert পাঠান", color = CyanPulse)
            }
        }
    }
}

@Composable
private fun AlertToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else InkMuted
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = InkMuted
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = InkOnAccent,
                checkedTrackColor = EmeraldBull,
                uncheckedThumbColor = InkSecondary,
                uncheckedTrackColor = ObsidianSurfaceHigh
            )
        )
    }
}

@Composable
private fun PositionSizeCalculatorCard(
    onCalculatePositionSize: (equity: BigDecimal, riskPct: Double, entry: BigDecimal, stopLoss: BigDecimal) -> BigDecimal
) {
    var equityText by remember { mutableStateOf("10000") }
    var riskPctText by remember { mutableStateOf("1.0") }
    var entryText by remember { mutableStateOf("1.0850") }
    var slText by remember { mutableStateOf("1.0800") }

    val equity = equityText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
    val riskPct = (riskPctText.trim().toDoubleOrNull() ?: 0.0) / 100.0
    val entry = entryText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
    val sl = slText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
    val qty = remember(equity, riskPct, entry, sl) {
        onCalculatePositionSize(equity, riskPct, entry, sl)
    }
    val riskCapital = remember(equity, riskPct) {
        if (equity > BigDecimal.ZERO && riskPct > 0.0) {
            equity.multiply(BigDecimal.valueOf(riskPct)).setScale(2, java.math.RoundingMode.DOWN)
        } else {
            BigDecimal.ZERO
        }
    }

    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Calculate,
                    contentDescription = null,
                    tint = EmeraldBull,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "BigDecimal পজিশন সাইজ ক্যালকুলেটর",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = equityText,
                    onValueChange = { equityText = it },
                    label = { Text("Equity") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("calc_equity_input")
                )
                OutlinedTextField(
                    value = riskPctText,
                    onValueChange = { riskPctText = it },
                    label = { Text("Risk %") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("calc_risk_input")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = entryText,
                    onValueChange = { entryText = it },
                    label = { Text("Entry") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("calc_entry_input")
                )
                OutlinedTextField(
                    value = slText,
                    onValueChange = { slText = it },
                    label = { Text("Stop Loss") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("calc_sl_input")
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, EmeraldBull.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "রিস্ক ক্যাপিটাল: ${riskCapital.toPlainString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Text(
                            text = "RoundingMode.DOWN (ওভারসাইজ প্রতিরোধ)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    }
                    Text(
                        text = qty.toPlainString(),
                        style = MonoTextStyles.cardMetric.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldBull
                    )
                }
            }
        }
    }
}

