package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TradeResultEntity
import com.example.domain.TradeMode
import com.example.engine.MarketStats
import com.example.engine.StatisticalVerdict
import com.example.engine.StatsCalculator
import com.example.execution.backtest.MonteCarloResult
import com.example.execution.model.BacktestConfig
import com.example.execution.model.BacktestMetrics
import com.example.strategy.model.Timeframe
import com.example.ui.MarketLabUiState
import com.example.ui.components.MetricTile
import com.example.ui.components.ObsidianCard
import com.example.ui.components.WilsonIntervalBar
import com.example.ui.components.formatPercent
import com.example.ui.components.formatPrice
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
import com.example.ui.theme.ObsidianSurfaceHigh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ResultsScreen(
    labState: MarketLabUiState,
    defaultPayoutPercent: Int,
    onSelectMarket: (isOtc: Boolean) -> Unit,
    onAddManualTrade: (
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
    ) -> Unit,
    onResolvePending: (TradeResultEntity, outcome: String, expiryPrice: Double?) -> Unit,
    onDeleteTrade: (Long) -> Unit,
    onExportCsv: (isOtcOnly: Boolean?) -> Unit,
    backtestConfig: BacktestConfig,
    backtestResult: BacktestMetrics?,
    tickCount: Int,
    backtestClosedCandleCount: Int,
    isBacktestRunning: Boolean,
    backtestMessage: String?,
    onUpdateBacktestConfig: (BacktestConfig) -> Unit,
    onRunBacktest: (Timeframe) -> Unit,
    monteCarloResult: MonteCarloResult?,
    onRunMonteCarlo: (initialCapital: Double, stakeFraction: Double, winRate: Double, payoutDecimal: Double) -> Unit
) {
    var showBacktestTab by remember { mutableStateOf(false) }
    var selectedBacktestTimeframe by remember { mutableStateOf(Timeframe.M1) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showWaitSection by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.US) }

    val stats = labState.stats
    val verdictColors = when (stats.verdict) {
        StatisticalVerdict.INSUFFICIENT_DATA -> AmberWarn to AmberWarnDim
        StatisticalVerdict.NOT_PROVEN -> CrimsonBear to CrimsonBearDim
        StatisticalVerdict.POTENTIAL_EDGE -> EmeraldBull to EmeraldBullDim
    }

    val waitStats = remember(labState.hypotheticalWaitDesc, defaultPayoutPercent) {
        StatsCalculator.calculate(labState.hypotheticalWaitDesc, defaultPayoutPercent.toDouble())
    }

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("ফলাফল ও ব্যাকটেস্ট ল্যাব", "Results & Backtest Lab"),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (showBacktestTab) {
                                tr("ক্লোজড ক্যান্ডেল রিপ্লে • স্লিপেজ ও ফি সহ", "Closed Candle Replay • Slippage & Fees")
                            } else {
                                tr("OTC এবং REAL আলাদাভাবে সংরক্ষিত (Room DB)", "OTC and REAL tracked separately (Room DB)")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    if (!showBacktestTab) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = verdictColors.second,
                            border = BorderStroke(1.dp, verdictColors.first.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = stats.verdict.bengaliLabel,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = verdictColors.first,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Segmented sub-tab: Live Results vs Backtest Engine
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = !showBacktestTab,
                        onClick = { showBacktestTab = false },
                        label = {
                            Text(
                                text = tr("লাইভ ফলাফল", "Live Results"),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("subtab_live_results"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPulseDim,
                            selectedLabelColor = CyanPulse,
                            containerColor = ObsidianSurfaceHigh,
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = !showBacktestTab,
                            borderColor = ObsidianOutline,
                            selectedBorderColor = CyanPulse
                        )
                    )
                    FilterChip(
                        selected = showBacktestTab,
                        onClick = { showBacktestTab = true },
                        label = {
                            Text(
                                text = tr("ব্যাকটেস্ট ইঞ্জিন", "Backtest Engine"),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("subtab_backtest_engine"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPulseDim,
                            selectedLabelColor = CyanPulse,
                            containerColor = ObsidianSurfaceHigh,
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = showBacktestTab,
                            borderColor = ObsidianOutline,
                            selectedBorderColor = CyanPulse
                        )
                    )
                }
            }

            if (showBacktestTab) {
                backtestTabItems(
                    config = backtestConfig,
                    metrics = backtestResult,
                    tickCount = tickCount,
                    closedCandleCount = backtestClosedCandleCount,
                    isRunning = isBacktestRunning,
                    message = backtestMessage,
                    selectedTimeframe = selectedBacktestTimeframe,
                    onSelectTimeframe = { selectedBacktestTimeframe = it },
                    onUpdateConfig = onUpdateBacktestConfig,
                    onRunBacktest = onRunBacktest
                )
            } else {
            // OTC vs REAL strict market toggle
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = labState.isOtc,
                        onClick = { onSelectMarket(true) },
                        label = {
                            Text(
                                text = stringResource(R.string.tab_otc),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tab_otc_button"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPulseDim,
                            selectedLabelColor = CyanPulse,
                            containerColor = ObsidianSurfaceHigh,
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = labState.isOtc,
                            borderColor = ObsidianOutline,
                            selectedBorderColor = CyanPulse
                        )
                    )
                    FilterChip(
                        selected = !labState.isOtc,
                        onClick = { onSelectMarket(false) },
                        label = {
                            Text(
                                text = stringResource(R.string.tab_real),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tab_real_button"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldBullDim,
                            selectedLabelColor = EmeraldBull,
                            containerColor = ObsidianSurfaceHigh,
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = !labState.isOtc,
                            borderColor = ObsidianOutline,
                            selectedBorderColor = EmeraldBull
                        )
                    )
                }
            }

            // Stats Summary Card with exact Break-Even & 95% Wilson CI
            item {
                ObsidianCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = verdictColors.first.copy(alpha = 0.4f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricTile(
                                label = "স্যাম্পল (N)",
                                value = "${stats.totalDecided}",
                                subLabel = "W:${stats.wins} L:${stats.losses} D:${stats.draws}",
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "উইন রেট",
                                value = if (stats.totalDecided > 0) formatPercent(stats.winRate) else "--",
                                valueColor = when {
                                    stats.totalDecided == 0 -> InkSecondary
                                    stats.wilsonLower95 > stats.breakEvenRate -> EmeraldBull
                                    else -> AmberWarn
                                },
                                subLabel = "Pending: ${stats.pending}",
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "ব্রেক-ইভেন",
                                value = formatPercent(stats.breakEvenRate),
                                valueColor = CrimsonBear,
                                subLabel = "1/(1+${String.format(Locale.US, "%.2f", stats.avgPayoutPercent / 100.0)})",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "95% Wilson Confidence Interval",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
                                )
                                Text(
                                    text = if (stats.totalDecided > 0) {
                                        "${formatPercent(stats.wilsonLower95)} - ${formatPercent(stats.wilsonUpper95)}"
                                    } else {
                                        "-- - --"
                                    },
                                    style = MonoTextStyles.microMetric,
                                    color = CyanPulse
                                )
                            }
                            WilsonIntervalBar(
                                lower = stats.wilsonLower95,
                                upper = stats.wilsonUpper95,
                                pointEstimate = stats.winRate,
                                breakEven = stats.breakEvenRate,
                                hasData = stats.totalDecided > 0
                            )
                        }

                        val thresholdNote = when {
                            stats.totalDecided < 300 -> "N < 300: অপর্যাপ্ত ডেটা (আরও ${300 - stats.totalDecided}টি প্রয়োজন)"
                            stats.wilsonLower95 < stats.breakEvenRate -> "Wilson lower < Break-Even: প্রমাণিত নয়"
                            stats.totalDecided >= 1000 && stats.wilsonLower95 > stats.breakEvenRate -> "N >= 1000 ও lower > Break-Even: সম্ভাব্য এজ"
                            else -> "Wilson lower > BE তবে N < 1000 — প্রমাণিত নয় (আরও ${1000 - stats.totalDecided}টি)"
                        }
                        Text(
                            text = thresholdNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = verdictColors.first
                        )
                    }
                }
            }

            // Performance Edge Grid (strictly OTC vs REAL, normalized to 1.0u risk)
            item {
                PerformanceEdgeCard(
                    stats = stats,
                    isOtc = labState.isOtc
                )
            }

            // OBS_ON vs OBS_OFF Scientific Benchmark Card (isolated per OTC / REAL)
            item {
                ObsComparisonBenchmarkCard(
                    comparison = labState.obsComparison,
                    isOtc = labState.isOtc
                )
            }

            // Feature E: Live Journal Equity Curve & Monte Carlo 100-Trade Risk Simulator
            item {
                JournalEquityCurveCard(
                    equityPoints = labState.equityCurvePoints,
                    isOtc = labState.isOtc
                )
            }
            item {
                MonteCarloRiskCard(
                    stats = stats,
                    defaultPayoutPercent = defaultPayoutPercent,
                    monteCarloResult = monteCarloResult,
                    onRunSimulation = onRunMonteCarlo
                )
            }

            // Chronological 50/50 Out-Of-Sample Split Card
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.label_oos_split),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SplitHalfTile(
                                title = "প্রথম ৫০% (In-Sample)",
                                stats = labState.split.firstHalf,
                                modifier = Modifier.weight(1f)
                            )
                            SplitHalfTile(
                                title = "দ্বিতীয় ৫০% (Out-of-Sample)",
                                stats = labState.split.secondHalf,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Action Buttons: Manual Paper Entry & CSV Export
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showManualDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("manual_entry_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPulse,
                            contentColor = InkOnAccent
                        )
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_manual_entry), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onExportCsv(labState.isOtc) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("export_csv_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianOutline)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("CSV", color = CyanPulse, style = MonoTextStyles.compactMetric)
                    }
                }
            }

            // Separate Hypothetical WAIT Evaluation Section
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        TextButton(
                            onClick = { showWaitSection = !showWaitSection },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.label_hypothetical_wait),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmberWarn
                                    )
                                    Text(
                                        text = "N=${waitStats.totalDecided} • Win Rate=${if (waitStats.totalDecided > 0) formatPercent(waitStats.winRate) else "--"}",
                                        style = MonoTextStyles.microMetric,
                                        color = InkMuted
                                    )
                                }
                                Icon(
                                    imageVector = if (showWaitSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle hypothetical WAIT list",
                                    tint = AmberWarn
                                )
                            }
                        }
                        AnimatedVisibility(visible = showWaitSection) {
                            Column(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (labState.hypotheticalWaitDesc.isEmpty()) {
                                    Text(
                                        text = "কোনো কাল্পনিক WAIT এন্ট্রি নেই।",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkMuted
                                    )
                                } else {
                                    labState.hypotheticalWaitDesc.take(10).forEach { w ->
                                        Text(
                                            text = "${w.pair} • ${w.direction} @ ${formatPrice(w.entryPrice)} -> ${w.result} (${w.latencyMs}ms)",
                                            style = MonoTextStyles.microMetric,
                                            color = InkSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Empty State at N=0 vs Trade History Cards
            if (labState.tradesDesc.isEmpty()) {
                item {
                    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Analytics,
                                contentDescription = null,
                                tint = CyanPulse.copy(alpha = 0.7f),
                                modifier = Modifier.size(42.dp)
                            )
                            Text(
                                text = stringResource(R.string.empty_results_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.empty_results_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(labState.tradesDesc, key = { it.id }) { trade ->
                    TradeResultCard(
                        trade = trade,
                        formattedTime = dateFmt.format(Date(trade.timestampMs)),
                        onResolve = { outcome -> onResolvePending(trade, outcome, trade.expiryPrice) },
                        onDelete = { onDeleteTrade(trade.id) }
                    )
                }
            }
            } // end live results branch

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    if (showManualDialog) {
        ManualPaperEntryDialog(
            initialIsOtc = labState.isOtc,
            defaultPayoutPercent = defaultPayoutPercent,
            onDismiss = { showManualDialog = false },
            onSubmit = { pair, isOtc, mode, dir, entry, expiry, expirySec, payout, res, latency, notes ->
                onAddManualTrade(pair, isOtc, mode, dir, entry, expiry, expirySec, payout, res, latency, notes)
                showManualDialog = false
            }
        )
    }
}

@Composable
private fun SplitHalfTile(
    title: String,
    stats: MarketStats,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 1
            )
            Text(
                text = if (stats.totalDecided > 0) formatPercent(stats.winRate) else "--",
                style = MonoTextStyles.cardMetric,
                color = if (stats.totalDecided > 0 && stats.wilsonLower95 > stats.breakEvenRate) EmeraldBull else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "N=${stats.totalDecided} • W:${stats.wins}",
                style = MonoTextStyles.microMetric,
                color = InkMuted
            )
            Text(
                text = if (stats.totalDecided > 0) {
                    "CI ${formatPercent(stats.wilsonLower95)}–${formatPercent(stats.wilsonUpper95)}"
                } else {
                    "CI --"
                },
                style = MonoTextStyles.microMetric,
                color = CyanPulse
            )
        }
    }
}

@Composable
private fun TradeResultCard(
    trade: TradeResultEntity,
    formattedTime: String,
    onResolve: (String) -> Unit,
    onDelete: () -> Unit
) {
    val outcomeColor = when (trade.result) {
        "WIN" -> EmeraldBull
        "LOSS" -> CrimsonBear
        "DRAW" -> AmberWarn
        "VOID" -> InkMuted
        else -> CyanPulse
    }
    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Text(
                        text = "${trade.pair} ${if (trade.isOtc) "OTC" else "REAL"}",
                        style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ObsidianSurfaceHigh
                    ) {
                        Text(
                            text = trade.mode,
                            style = MonoTextStyles.microMetric,
                            color = InkSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (trade.obsMode.equals("ON", ignoreCase = true)) CyanPulseDim else ObsidianSurfaceHigh
                    ) {
                        Text(
                            text = "OBS:${trade.obsMode}",
                            style = MonoTextStyles.microMetric,
                            color = if (trade.obsMode.equals("ON", ignoreCase = true)) CyanPulse else InkMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = outcomeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "${trade.direction} • ${trade.result}",
                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                            color = outcomeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete trade",
                        tint = InkMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Entry: ${formatPrice(trade.entryPrice)}  Exp: ${formatPrice(trade.expiryPrice)}",
                    style = MonoTextStyles.microMetric,
                    color = InkSecondary
                )
                Text(
                    text = "${trade.payoutPercent}% • ${trade.expirySeconds}s • ${trade.latencyMs}ms",
                    style = MonoTextStyles.microMetric,
                    color = CyanPulse
                )
            }
            Text(
                text = formattedTime + if (trade.notes.isNotBlank()) " • ${trade.notes}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = InkMuted,
                maxLines = 1
            )

            if (trade.result == "PENDING") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("WIN" to EmeraldBull, "LOSS" to CrimsonBear, "DRAW" to AmberWarn, "VOID" to InkSecondary).forEach { (res, col) ->
                        OutlinedButton(
                            onClick = { onResolve(res) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, col.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            Text(res, style = MonoTextStyles.microMetric, color = col)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualPaperEntryDialog(
    initialIsOtc: Boolean,
    defaultPayoutPercent: Int,
    onDismiss: () -> Unit,
    onSubmit: (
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
    ) -> Unit
) {
    var pair by remember { mutableStateOf("EUR/USD") }
    var isOtc by remember { mutableStateOf(initialIsOtc) }
    var mode by remember { mutableStateOf(TradeMode.PAPER) }
    var direction by remember { mutableStateOf("UP") }
    var entryPriceText by remember { mutableStateOf("1.08450") }
    var expiryPriceText by remember { mutableStateOf("1.08495") }
    var payoutText by remember { mutableStateOf(defaultPayoutPercent.toString()) }
    var outcome by remember { mutableStateOf("WIN") }
    var latencyText by remember { mutableStateOf("420") }
    var notes by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurfaceHigh,
        title = { Text("ম্যানুয়াল পেপার এন্ট্রি", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = pair,
                    onValueChange = { pair = it },
                    label = { Text("পেয়ার (যেমন EUR/USD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isOtc,
                        onClick = { isOtc = true },
                        label = { Text("OTC") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !isOtc,
                        onClick = { isOtc = false },
                        label = { Text("REAL") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TradeMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(m.label, style = MonoTextStyles.microMetric) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("UP", "DOWN", "WAIT").forEach { d ->
                        FilterChip(
                            selected = direction == d,
                            onClick = { direction = d },
                            label = { Text(d, style = MonoTextStyles.microMetric) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = entryPriceText,
                        onValueChange = { entryPriceText = it },
                        label = { Text("Entry Price") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = expiryPriceText,
                        onValueChange = { expiryPriceText = it },
                        label = { Text("Expiry Price") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = payoutText,
                        onValueChange = { payoutText = it },
                        label = { Text("Payout %") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = latencyText,
                        onValueChange = { latencyText = it },
                        label = { Text("Latency ms") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("WIN", "LOSS", "DRAW", "PENDING").forEach { o ->
                        FilterChip(
                            selected = outcome == o,
                            onClick = { outcome = o },
                            label = { Text(o, style = MonoTextStyles.microMetric) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("নোট (ঐচ্ছিক)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                validationError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = CrimsonBear)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val entry = entryPriceText.toDoubleOrNull()
                    val payout = payoutText.toIntOrNull()
                    val latency = latencyText.toLongOrNull() ?: 0L
                    if (entry == null || entry <= 0.0) {
                        validationError = "সঠিক Entry Price দিন।"
                        return@Button
                    }
                    if (payout == null || payout !in 50..100) {
                        validationError = "Payout 50–100 এর মধ্যে হতে হবে।"
                        return@Button
                    }
                    val expiry = expiryPriceText.toDoubleOrNull()
                    onSubmit(
                        pair,
                        isOtc,
                        mode,
                        direction,
                        entry,
                        expiry,
                        60,
                        payout,
                        outcome,
                        latency,
                        notes
                    )
                },
                modifier = Modifier.testTag("confirm_manual_entry_button"),
                colors = ButtonDefaults.buttonColors(containerColor = CyanPulse, contentColor = InkOnAccent)
            ) {
                Text("সংরক্ষণ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("বাতিল", color = InkSecondary)
            }
        }
    )
}

@Composable
private fun ObsComparisonBenchmarkCard(
    comparison: com.example.engine.ObsComparisonSummary,
    isOtc: Boolean
) {
    val marketLabel = if (isOtc) "OTC" else "REAL"
    val statusColor = when {
        comparison.isNonViable -> CrimsonBear
        comparison.isOutperforming -> EmeraldBull
        else -> AmberWarn
    }
    val statusLabel = when {
        comparison.isNonViable -> tr(
            "NON-VIABLE (N>=300): OBS_ON বেসলাইনকে হারাতে পারেনি",
            "NON-VIABLE (N>=300): OBS_ON underperforms baseline"
        )
        comparison.isOutperforming -> tr(
            "OUTPERFORMING (N>=300): OBS_ON বেসলাইনের চেয়ে ভালো",
            "OUTPERFORMING (N>=300): OBS_ON beats baseline"
        )
        else -> tr(
            "বেঞ্চমার্ক সংগ্রহ চলছে (${comparison.obsOn.totalDecided}/300)",
            "Benchmarking in progress (${comparison.obsOn.totalDecided}/300)"
        )
    }

    ObsidianCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("obs_comparison_card"),
        borderColor = statusColor.copy(alpha = 0.5f)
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
                Text(
                    text = tr("OBS_ON বনাম OBS_OFF ($marketLabel)", "OBS_ON vs OBS_OFF ($marketLabel)"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = when {
                            comparison.isNonViable -> "NON-VIABLE"
                            comparison.isOutperforming -> "VIABLE+"
                            else -> "${comparison.obsOn.totalDecided}/300"
                        },
                        style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ObsCohortColumn(
                    title = "OBS_ON (120s)",
                    stats = comparison.obsOn,
                    accent = CyanPulse,
                    modifier = Modifier.weight(1f)
                )
                ObsCohortColumn(
                    title = "OBS_OFF (Base)",
                    stats = comparison.obsOff,
                    accent = InkSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = statusColor
            )
        }
    }
}

@Composable
private fun ObsCohortColumn(
    title: String,
    stats: MarketStats,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = "N=${stats.totalDecided} (W:${stats.wins} L:${stats.losses})",
                style = MonoTextStyles.microMetric,
                color = InkSecondary
            )
            Text(
                text = "WR: ${if (stats.totalDecided > 0) formatPercent(stats.winRate) else "--"}",
                style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                color = if (stats.totalDecided > 0 && stats.winRate > stats.breakEvenRate) EmeraldBull else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Exp: ${if (stats.totalDecided > 0) String.format(Locale.US, "%+.2f%%", stats.expectancyPct) else "--"}",
                style = MonoTextStyles.microMetric,
                color = if (stats.expectancyPct > 0.0) EmeraldBull else if (stats.totalDecided > 0) CrimsonBear else InkMuted
            )
            Text(
                text = "Win Streak: ${stats.currentWinningStreak}/${stats.maxWinningStreak}",
                style = MonoTextStyles.microMetric,
                color = EmeraldBull
            )
            Text(
                text = "Loss Streak: ${stats.currentLosingStreak}/${stats.maxLosingStreak}",
                style = MonoTextStyles.microMetric,
                color = CrimsonBear
            )
        }
    }
}

