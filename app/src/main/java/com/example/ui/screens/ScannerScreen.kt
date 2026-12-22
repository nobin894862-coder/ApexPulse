package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.AppLanguage
import com.example.domain.LiveScannerState
import com.example.domain.MarketMode
import com.example.domain.RiskStatus
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import com.example.ui.components.MetricTile
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SignalChip
import com.example.ui.components.StatusDot
import com.example.ui.components.formatPrice
import com.example.ui.components.signalVisualFor
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AmberWarnDim
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CrimsonBearDim
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.EmeraldBullDim
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkOnAccent
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh

@Composable
fun ScannerScreen(
    liveState: LiveScannerState,
    settings: ScannerSettings,
    tickCount: Int,
    consecutiveLosses: Int,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onStartScanner: () -> Unit,
    onTogglePause: () -> Unit,
    onStopScanner: () -> Unit,
    onOpenCalibration: () -> Unit,
    onSelectWorkflowStage: (WorkflowStage) -> Unit,
    onToggleTickRecorder: (Boolean) -> Unit,
    onSelectMarketMode: (MarketMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "scanner_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val signalVisual = signalVisualFor(liveState.signal)
    val riskBlocked = (settings.enablePayoutBlock && liveState.riskStatus == RiskStatus.BLOCK_LOW_PAYOUT) ||
        (settings.enableLossLimitGuard &&
            (liveState.riskStatus == RiskStatus.BLOCK_LOSS_LIMIT ||
                consecutiveLosses >= settings.maxConsecutiveLosses))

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
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusDot(
                                color = when {
                                    liveState.isServiceRunning && !liveState.isPaused -> EmeraldBull
                                    liveState.isServiceRunning && liveState.isPaused -> AmberWarn
                                    else -> InkMuted
                                },
                                sizeDp = 10
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Text(
                            text = tr("কোটেক্স চার্ট স্ক্যানার • লোকাল অনলি", "Quotex Chart Scanner • Local Only"),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, ObsidianOutline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = "Local only",
                                tint = CyanPulse,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "LOCAL",
                                style = MonoTextStyles.microMetric,
                                color = CyanPulse
                            )
                        }
                    }
                }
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

            // Hero Signal Telemetry Card with subtle atmospheric glow
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (liveState.isServiceRunning) signalVisual.fg.copy(alpha = 0.55f) else ObsidianOutline
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        (if (liveState.isServiceRunning) signalVisual.fg else CyanPulse).copy(alpha = 0.14f),
                                        Color.Transparent
                                    ),
                                    radius = 520f
                                )
                            )
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = if (liveState.pair == "--") "QUOTEX PAIR: --" else {
                                            "${liveState.pair} ${if (liveState.isOtc) "(OTC)" else "(REAL)"}"
                                        },
                                        style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                                        color = CyanPulse
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = formatPrice(liveState.lastValidPrice),
                                        style = MonoTextStyles.heroMetric,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                // Live circular status preview matching floating bubble
                                Surface(
                                    shape = CircleShape,
                                    color = ObsidianSurfaceHigh,
                                    border = BorderStroke(
                                        width = 2.dp,
                                        color = signalVisual.fg.copy(
                                            alpha = if (liveState.isServiceRunning && !liveState.isPaused) pulseAlpha else 0.8f
                                        )
                                    ),
                                    modifier = Modifier.size(76.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = liveState.signal.asciiLabel,
                                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                                            color = signalVisual.fg
                                        )
                                        Text(
                                            text = "${liveState.candleSecondsRemaining}s",
                                            style = MonoTextStyles.microMetric,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = liveState.payoutPercent?.let { "$it%" } ?: "--%",
                                            style = MonoTextStyles.microMetric,
                                            color = InkSecondary
                                        )
                                    }
                                }
                            }

                            // Entry Status Strip — strictly never shows "এখনই এন্ট্রি!" on WAIT/STALE/Risk Block
                            val bannerBg: Color
                            val bannerFg: Color
                            val bannerText: String
                            when {
                                liveState.isServiceRunning && !liveState.isPaused && !liveState.isOnChart -> {
                                    bannerBg = AmberWarnDim
                                    bannerFg = AmberWarn
                                    bannerText = if (liveState.isAppInForeground) {
                                        "ApexPulse খোলা আছে — বাবল লুকানো ও স্ক্যান বিরত"
                                    } else {
                                        "NOT_ON_CHART — Quotex চার্ট খোলা নেই"
                                    }
                                }
                                liveState.signal == SignalType.STALE -> {
                                    bannerBg = CrimsonBearDim
                                    bannerFg = AmberWarn
                                    bannerText = stringResource(R.string.label_stale_blocked)
                                }
                                riskBlocked -> {
                                    bannerBg = CrimsonBearDim
                                    bannerFg = CrimsonBear
                                    bannerText = stringResource(R.string.label_risk_blocked)
                                }
                                liveState.isOnChart && liveState.hasEntryCall &&
                                    (liveState.signal == SignalType.UP || liveState.signal == SignalType.DOWN) -> {
                                    bannerBg = if (liveState.signal == SignalType.UP) EmeraldBull else CrimsonBear
                                    bannerFg = InkOnAccent
                                    val tierSuffix = liveState.signalStrengthTier
                                        .takeIf { it.isNotBlank() && it != "--" }
                                        ?.let { " • [$it]" }
                                        .orEmpty()
                                    bannerText = "${stringResource(R.string.label_entry_now)} (${liveState.signal.asciiLabel})$tierSuffix"
                                }
                                else -> {
                                    bannerBg = AmberWarnDim
                                    bannerFg = AmberWarn
                                    bannerText = stringResource(R.string.label_no_entry)
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = bannerBg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_status_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (liveState.hasEntryCall && !riskBlocked) signalVisual.icon else Icons.Rounded.WarningAmber,
                                        contentDescription = bannerText,
                                        tint = bannerFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = bannerText,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = bannerFg
                                    )
                                }
                            }

                            Text(
                                text = liveState.signalReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )

                            // Compact telemetry row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricTile(
                                    label = tr("পেআউট", "Payout"),
                                    value = liveState.payoutPercent?.let { "$it%" } ?: "--%",
                                    valueColor = when {
                                        liveState.payoutPercent == null -> InkSecondary
                                        settings.enablePayoutBlock && liveState.payoutPercent < settings.minPayoutPercent -> CrimsonBear
                                        else -> EmeraldBull
                                    },
                                    subLabel = if (settings.enablePayoutBlock) {
                                        "Min ${settings.minPayoutPercent}%"
                                    } else {
                                        tr("নো ব্লক • সচল", "No Block • Active")
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "ল্যাটেন্সি",
                                    value = "${liveState.lastLatencyMs}ms",
                                    valueColor = if (liveState.lastLatencyMs > settings.maxLatencyMs) AmberWarn else CyanPulse,
                                    subLabel = "Max ${settings.maxLatencyMs}ms",
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "ক্যান্ডেল বডি",
                                    value = "${(liveState.lastBodyRatio * 100).toInt()}%",
                                    valueColor = MaterialTheme.colorScheme.onSurface,
                                    subLabel = liveState.lastCandleColor.label,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Module 2: Market Regime, Filter Gate, Signal TTL & Closed-Candle Indicators
                            val filterPassed = liveState.lastFilterCode == "PASSED"
                            val ttlRemainingSec = if (liveState.signalExpiresAtWallMs > 0L) {
                                ((liveState.signalExpiresAtWallMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                            } else 0L

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurfaceHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (filterPassed) ObsidianOutline else AmberWarn.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("module2_status_strip")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "FILTER: ${liveState.lastFilterCode}",
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            color = if (filterPassed) EmeraldBull else AmberWarn
                                        )
                                        Text(
                                            text = "${settings.analysisTimeframe.displayLabel} • ${liveState.marketRegime}",
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            color = CyanPulse
                                        )
                                        Text(
                                            text = if (liveState.signalExpiresAtWallMs > 0L) "TTL ${ttlRemainingSec}s" else "TTL --",
                                            style = MonoTextStyles.microMetric,
                                            color = if (ttlRemainingSec > 0L) EmeraldBull else InkMuted
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("ocr_hardening_status_row"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "ANCHOR: ${liveState.anchorStatus}",
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            color = if (liveState.isOnChart) EmeraldBull else AmberWarn
                                        )
                                        Text(
                                            text = "MASK: ${liveState.priceMaskMode}",
                                            style = MonoTextStyles.microMetric,
                                            color = when (liveState.priceMaskMode) {
                                                "BLUE" -> CyanPulse
                                                "FALLBACK" -> AmberWarn
                                                else -> InkMuted
                                            }
                                        )
                                        val dpLabel = liveState.lockedDecimals?.let { " • ${it}DP" } ?: ""
                                        Text(
                                            text = "VOTE: ${liveState.consensusVotes}/3$dpLabel",
                                            style = MonoTextStyles.microMetric,
                                            color = if (liveState.consensusState == "LOCKED") EmeraldBull else InkSecondary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "EMA ${formatPrice(liveState.emaFast)}/${formatPrice(liveState.emaSlow)}",
                                            style = MonoTextStyles.microMetric,
                                            color = InkSecondary
                                        )
                                        Text(
                                            text = "RSI ${liveState.rsi14?.let { "%.1f".format(it) } ?: "--"}",
                                            style = MonoTextStyles.microMetric,
                                            color = when {
                                                liveState.rsi14 == null -> InkSecondary
                                                liveState.rsi14 >= 75.0 || liveState.rsi14 <= 25.0 -> AmberWarn
                                                else -> InkSecondary
                                            }
                                        )
                                        Text(
                                            text = "EVAL ${"%.1f".format(liveState.inferenceDurationMs)}ms",
                                            style = MonoTextStyles.microMetric,
                                            color = if (liveState.isBudgetExceeded) AmberWarn else InkMuted
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val tierColor = when {
                                            liveState.signalStrengthTier.contains("A+") -> EmeraldBull
                                            liveState.signalStrengthTier.contains("SPIKE") -> CyanPulse
                                            liveState.signalStrengthTier == "STRONG" -> CyanPulse
                                            else -> InkMuted
                                        }
                                        Text(
                                            text = "TIER: ${liveState.signalStrengthTier}",
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            color = tierColor
                                        )
                                        Text(
                                            text = "SCAN: ${liveState.activeScanIntervalMs}ms",
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            color = CyanPulse
                                        )
                                        Text(
                                            text = if (settings.enableFastConsensus) "OCR 2F-FAST" else "OCR 3F-STD",
                                            style = MonoTextStyles.microMetric,
                                            color = InkSecondary
                                        )
                                    }
                                }
                            }

                            if (settings.obs120sEnabled) {
                                val obsPhaseColor = when (liveState.obsPhase) {
                                    "OBSERVING" -> CyanPulse
                                    "DECISION" -> EmeraldBull
                                    "COOLDOWN" -> AmberWarn
                                    else -> InkSecondary
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ObsidianSurfaceHigh,
                                    border = BorderStroke(1.dp, obsPhaseColor.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("obs_120s_status_strip")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "OBS_120S: ${liveState.obsPhase}",
                                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                                color = obsPhaseColor
                                            )
                                            Text(
                                                text = if (liveState.obsRemainingSeconds > 0) "${liveState.obsRemainingSeconds}s" else "--",
                                                style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                                                color = obsPhaseColor
                                            )
                                            Text(
                                                text = "CHOP ${liveState.obsChopCount}/3",
                                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                                color = if (liveState.obsChopCount >= 3) CrimsonBear else InkSecondary
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "P0:${formatPrice(liveState.obsP0)}",
                                                style = MonoTextStyles.microMetric,
                                                color = InkSecondary
                                            )
                                            Text(
                                                text = "P60:${formatPrice(liveState.obsP60)}",
                                                style = MonoTextStyles.microMetric,
                                                color = InkSecondary
                                            )
                                            Text(
                                                text = "P120:${formatPrice(liveState.obsP120)}",
                                                style = MonoTextStyles.microMetric,
                                                color = InkSecondary
                                            )
                                        }
                                        if (liveState.obsFailureReason.isNotBlank()) {
                                            Text(
                                                text = "REASON: ${liveState.obsFailureReason}",
                                                style = MonoTextStyles.microMetric,
                                                color = AmberWarn,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                            }

                            // Primary Scan Action Controls
                            if (!liveState.isServiceRunning) {
                                Button(
                                    onClick = onStartScanner,
                                    enabled = hasOverlayPermission,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("start_scanner_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CyanPulse,
                                        contentColor = InkOnAccent,
                                        disabledContainerColor = ObsidianSurfaceHigh,
                                        disabledContentColor = InkMuted
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = tr("ফ্লোটিং স্ক্যানার চালু করুন", "Start Floating Scanner"),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onTogglePause,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("pause_scanner_button"),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, ObsidianOutline)
                                    ) {
                                        Icon(
                                            imageVector = if (liveState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            tint = AmberWarn,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (liveState.isPaused) {
                                                tr("চালু", "Resume")
                                            } else {
                                                tr("বিরতি", "Pause")
                                            },
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Button(
                                        onClick = onStopScanner,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("stop_scanner_button"),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = CrimsonBearDim,
                                            contentColor = CrimsonBear
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Stop,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(text = tr("স্ক্যানার বন্ধ করুন", "Stop Scanner"))
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = InkMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = tr("শুধুমাত্র স্ক্যান • কখনো Buy/Sell ট্যাপ করে না", "Scan Only • Never taps Buy/Sell"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkMuted
                                )
                            }
                        }
                    }
                }
            }

            // Feature B: Multi-Indicator Confluence Matrix
            item {
                ConfluenceMatrixCard(liveState = liveState)
            }

            // Feature C: Session Volatility & Tick Speed Heatmap
            item {
                SessionHeatmapCard(liveState = liveState)
            }

            // Top-Down Workflow Card: Scan HTF 15m/1h -> Scan 5m -> Watch 1m
            item {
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
                            Text(
                                text = tr("টপ-ডাউন স্ক্যান ধাপ", "Top-Down Workflow"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = settings.activeWorkflowStage.shortLabel,
                                style = MonoTextStyles.microMetric,
                                color = CyanPulse
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WorkflowStage.entries.forEach { stage ->
                                val selected = settings.activeWorkflowStage == stage
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectWorkflowStage(stage) },
                                    label = {
                                        Text(
                                            text = stage.shortLabel,
                                            style = MonoTextStyles.microMetric,
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("stage_${stage.name.lowercase()}"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanPulseDim,
                                        selectedLabelColor = CyanPulse,
                                        containerColor = ObsidianSurfaceHigh,
                                        labelColor = InkSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = ObsidianOutline,
                                        selectedBorderColor = CyanPulse
                                    )
                                )
                            }
                        }
                        Text(
                            text = settings.activeWorkflowStage.bengaliLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("HTF:", style = MonoTextStyles.microMetric, color = InkMuted)
                                SignalChip(signal = liveState.htfBias)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("5m:", style = MonoTextStyles.microMetric, color = InkMuted)
                                SignalChip(signal = liveState.m5Bias)
                            }
                        }
                    }
                }
            }

            // Quick Actions: Crop Calibration & Tick Recorder
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = null,
                                    tint = if (settings.tickRecorderEnabled) EmeraldBull else InkMuted,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .alpha(if (settings.tickRecorderEnabled) pulseAlpha else 1f)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.label_tick_recorder),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "সংরক্ষিত টিক: $tickCount • OCR রিজেক্ট: ${liveState.ocrRejectCount}",
                                        style = MonoTextStyles.microMetric,
                                        color = InkSecondary
                                    )
                                }
                            }
                            Switch(
                                checked = settings.tickRecorderEnabled,
                                onCheckedChange = onToggleTickRecorder,
                                modifier = Modifier.testTag("tick_recorder_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = InkOnAccent,
                                    checkedTrackColor = EmeraldBull,
                                    uncheckedThumbColor = InkSecondary,
                                    uncheckedTrackColor = ObsidianSurfaceHigh
                                )
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenCalibration,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_calibration_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CropFree,
                                contentDescription = null,
                                tint = CyanPulse,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_calibrate),
                                color = CyanPulse,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Permissions Readiness Panel
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "অনুমতি ও সিস্টেম প্রস্তুতি",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        PermissionRow(
                            icon = Icons.Rounded.Layers,
                            title = stringResource(R.string.perm_overlay_title),
                            desc = stringResource(R.string.perm_overlay_desc),
                            granted = hasOverlayPermission,
                            buttonTag = "grant_overlay_button",
                            onGrant = onRequestOverlayPermission
                        )
                        PermissionRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = stringResource(R.string.perm_notification_title),
                            desc = stringResource(R.string.perm_notification_desc),
                            granted = hasNotificationPermission,
                            buttonTag = "grant_notification_button",
                            onGrant = onRequestNotificationPermission
                        )
                        AnimatedVisibility(visible = !hasOverlayPermission) {
                            Text(
                                text = "ফ্লোটিং বাবল চালু করতে SYSTEM_ALERT_WINDOW অনুমতি দিন।",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberWarn
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    desc: String,
    granted: Boolean,
    buttonTag: String,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (granted) EmeraldBullDim else AmberWarnDim,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (granted) EmeraldBull else AmberWarn,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = EmeraldBullDim
            ) {
                Text(
                    text = stringResource(R.string.status_granted),
                    style = MaterialTheme.typography.bodySmall,
                    color = EmeraldBull,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        } else {
            OutlinedButton(
                onClick = onGrant,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(buttonTag),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AmberWarn),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.action_grant),
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberWarn
                )
            }
        }
    }
}
