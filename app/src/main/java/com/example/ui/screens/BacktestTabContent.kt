package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.execution.model.BacktestConfig
import com.example.execution.model.BacktestMetrics
import com.example.strategy.model.Timeframe
import com.example.ui.components.MetricTile
import com.example.ui.components.ObsidianCard
import com.example.ui.components.formatPercent
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AmberWarnDim
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkOnAccent
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.math.BigDecimal
import java.util.Locale

fun LazyListScope.backtestTabItems(
    config: BacktestConfig,
    metrics: BacktestMetrics?,
    tickCount: Int,
    closedCandleCount: Int,
    isRunning: Boolean,
    message: String?,
    selectedTimeframe: Timeframe,
    onSelectTimeframe: (Timeframe) -> Unit,
    onUpdateConfig: (BacktestConfig) -> Unit,
    onRunBacktest: (Timeframe) -> Unit
) {
    // Config & Controls Card
    item(key = "bt_config_card") {
        BacktestConfigCard(
            config = config,
            tickCount = tickCount,
            closedCandleCount = closedCandleCount,
            isRunning = isRunning,
            selectedTimeframe = selectedTimeframe,
            onSelectTimeframe = onSelectTimeframe,
            onUpdateConfig = onUpdateConfig,
            onRunBacktest = { onRunBacktest(selectedTimeframe) }
        )
    }

    // Status / Honest Insufficient Data Message
    if (!message.isNullOrBlank()) {
        item(key = "bt_status_msg") {
            val isWarn = metrics == null
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = if (isWarn) AmberWarnDim else CyanPulseDim,
                border = BorderStroke(1.dp, (if (isWarn) AmberWarn else CyanPulse).copy(alpha = 0.5f))
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isWarn) AmberWarn else CyanPulse,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }

    // Empty state before first run
    if (metrics == null) {
        item(key = "bt_empty_card") {
            ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                        contentDescription = null,
                        tint = CyanPulse.copy(alpha = 0.7f),
                        modifier = Modifier.size(38.dp)
                    )
                    Text(
                        text = "ডিটারমিনিস্টিক ব্যাকটেস্ট প্রস্তুত",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "বাস্তব Recorded Ticks থেকে শুধুমাত্র isClosed == true ক্যান্ডেলে অ্যাডভার্স স্লিপেজ, উভয় দিকের ফি, ও SL-first রুলসহ রিপ্লে চালানো হবে। কোনো নকল ফলাফল তৈরি করা হয় না।",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    } else {
        // Equity Curve Card
        item(key = "bt_equity_curve") {
            EquityCurveCard(
                initialCapital = config.initialCapital.toDouble(),
                equityCurve = metrics.equityCurve,
                maxDrawdownPct = metrics.maxDrawdownPct
            )
        }

        // BacktestMetrics Grid Card
        item(key = "bt_metrics_grid") {
            BacktestMetricsCard(metrics = metrics)
        }
    }
}

@Composable
private fun BacktestConfigCard(
    config: BacktestConfig,
    tickCount: Int,
    closedCandleCount: Int,
    isRunning: Boolean,
    selectedTimeframe: Timeframe,
    onSelectTimeframe: (Timeframe) -> Unit,
    onUpdateConfig: (BacktestConfig) -> Unit,
    onRunBacktest: () -> Unit
) {
    var capitalText by remember(config.initialCapital) {
        mutableStateOf(config.initialCapital.stripTrailingZeros().toPlainString())
    }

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
                    text = "BacktestConfig (Module 3)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Ticks: $tickCount • Bars: $closedCandleCount",
                    style = MonoTextStyles.microMetric,
                    color = CyanPulse
                )
            }

            // Timeframe chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(Timeframe.M1, Timeframe.M5, Timeframe.M15).forEach { tf ->
                    val selected = selectedTimeframe == tf
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTimeframe(tf) },
                        label = {
                            Text(
                                text = tf.name,
                                style = MonoTextStyles.compactMetric,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("bt_tf_${tf.name.lowercase()}"),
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

            OutlinedTextField(
                value = capitalText,
                onValueChange = { raw ->
                    capitalText = raw
                    val parsed = raw.trim().toBigDecimalOrNull()
                    if (parsed != null && parsed >= BigDecimal.TEN) {
                        onUpdateConfig(config.copy(initialCapital = parsed))
                    }
                },
                label = { Text("প্রাথমিক ক্যাপিটাল (Initial Capital)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bt_initial_capital_input")
            )

            BacktestSliderRow(
                label = "ট্রেড প্রতি রিস্ক (Risk %)",
                valueText = String.format(Locale.US, "%.2f%%", config.riskPerTradePct * 100.0),
                value = (config.riskPerTradePct * 100.0).toFloat(),
                range = 0.25f..5.0f,
                steps = 18,
                onValueChange = { onUpdateConfig(config.copy(riskPerTradePct = it.toDouble() / 100.0)) }
            )

            BacktestSliderRow(
                label = "ফি প্রতি সাইড (Fee bps)",
                valueText = String.format(Locale.US, "%.1f bps", config.feeBpsPerSide),
                value = config.feeBpsPerSide.toFloat(),
                range = 0f..25f,
                steps = 24,
                onValueChange = { onUpdateConfig(config.copy(feeBpsPerSide = it.toDouble())) }
            )

            BacktestSliderRow(
                label = "অ্যাডভার্স স্লিপেজ (Slippage bps)",
                valueText = String.format(Locale.US, "%.1f bps", config.slippageBps),
                value = config.slippageBps.toFloat(),
                range = 0f..20f,
                steps = 19,
                onValueChange = { onUpdateConfig(config.copy(slippageBps = it.toDouble())) }
            )

            BacktestSliderRow(
                label = "দৈনিক লস কিল-সুইচ (00:00 UTC)",
                valueText = String.format(Locale.US, "%.1f%%", config.maxDailyLossPct * 100.0),
                value = (config.maxDailyLossPct * 100.0).toFloat(),
                range = 1f..15f,
                steps = 13,
                onValueChange = { onUpdateConfig(config.copy(maxDailyLossPct = it.toDouble() / 100.0)) }
            )

            Button(
                onClick = onRunBacktest,
                enabled = !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("run_backtest_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = InkOnAccent
                )
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = InkOnAccent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("রিপ্লে চলছে...")
                } else {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ব্যাকটেস্ট চালান (Recorded Ticks)")
                }
            }
        }
    }
}

@Composable
private fun EquityCurveCard(
    initialCapital: Double,
    equityCurve: List<Double>,
    maxDrawdownPct: Double
) {
    val curveColor = if ((equityCurve.lastOrNull() ?: initialCapital) >= initialCapital) {
        EmeraldBull
    } else {
        CrimsonBear
    }

    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Equity Curve বনাম Peak Equity",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Max DD ${formatPercent(maxDrawdownPct)}",
                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                    color = AmberWarn
                )
            }

            if (equityCurve.size < 2) {
                Text(
                    text = "গ্রাফের জন্য অন্তত ২টি ক্লোজড ইক্যুইটি পয়েন্ট প্রয়োজন (ট্রেড: ${equityCurve.size - 1})।",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                val minVal = equityCurve.minOrNull() ?: initialCapital
                val maxVal = equityCurve.maxOrNull() ?: initialCapital
                val range = (maxVal - minVal).coerceAtLeast(1.0)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .padding(vertical = 4.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val padTop = 10f
                    val padBottom = 10f
                    val chartH = (h - padTop - padBottom).coerceAtLeast(1f)
                    val stepX = w / (equityCurve.size - 1).coerceAtLeast(1)

                    fun yFor(value: Double): Float {
                        val norm = ((value - minVal) / range).toFloat().coerceIn(0f, 1f)
                        return padTop + (1f - norm) * chartH
                    }

                    // Horizontal subtle grid lines
                    val gridColor = Color(0xFF1E2C3A)
                    for (g in 0..3) {
                        val gy = padTop + (chartH / 3f) * g
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1.5f
                        )
                    }

                    // Build running peak equity path + equity path
                    val eqPath = Path()
                    val fillPath = Path()
                    val peakPath = Path()
                    var runningPeak = equityCurve.first()

                    equityCurve.forEachIndexed { idx, value ->
                        val x = idx * stepX
                        val y = yFor(value)
                        if (value > runningPeak) runningPeak = value
                        val py = yFor(runningPeak)

                        if (idx == 0) {
                            eqPath.moveTo(x, y)
                            peakPath.moveTo(x, py)
                            fillPath.moveTo(x, padTop + chartH)
                            fillPath.lineTo(x, y)
                        } else {
                            eqPath.lineTo(x, y)
                            peakPath.lineTo(x, py)
                            fillPath.lineTo(x, y)
                        }
                        if (idx == equityCurve.lastIndex) {
                            fillPath.lineTo(x, padTop + chartH)
                            fillPath.close()
                        }
                    }

                    // Soft gradient fill under equity curve
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(curveColor.copy(alpha = 0.25f), Color.Transparent),
                            startY = padTop,
                            endY = padTop + chartH
                        )
                    )

                    // Running Peak Equity dashed line
                    drawPath(
                        path = peakPath,
                        color = CyanPulse.copy(alpha = 0.55f),
                        style = Stroke(
                            width = 2.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    )

                    // Primary Equity Curve line
                    drawPath(
                        path = eqPath,
                        color = curveColor,
                        style = Stroke(
                            width = 4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Min: ${String.format(Locale.US, "%.2f", minVal)}",
                        style = MonoTextStyles.microMetric,
                        color = InkMuted
                    )
                    Text(
                        text = "--- Peak Equity",
                        style = MonoTextStyles.microMetric,
                        color = CyanPulse
                    )
                    Text(
                        text = "Max: ${String.format(Locale.US, "%.2f", maxVal)}",
                        style = MonoTextStyles.microMetric,
                        color = InkMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun BacktestMetricsCard(metrics: BacktestMetrics) {
    val pnlColor = when {
        metrics.netPnl > BigDecimal.ZERO -> EmeraldBull
        metrics.netPnl < BigDecimal.ZERO -> CrimsonBear
        else -> InkSecondary
    }
    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "BacktestMetrics ফলাফল",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Total Trades",
                    value = "${metrics.totalTrades}",
                    subLabel = "W:${metrics.winningTrades} / L:${metrics.losingTrades}",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Win Rate",
                    value = if (metrics.totalTrades > 0) formatPercent(metrics.winRate) else "--",
                    valueColor = if (metrics.winRate >= 0.5) EmeraldBull else AmberWarn,
                    subLabel = "SL-first rule",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Profit Factor",
                    value = String.format(Locale.US, "%.2f", metrics.profitFactor),
                    valueColor = if (metrics.profitFactor >= 1.2) EmeraldBull else AmberWarn,
                    subLabel = "Gross P / L",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Max Drawdown",
                    value = formatPercent(metrics.maxDrawdownPct),
                    valueColor = AmberWarn,
                    subLabel = "(Peak-Eq)/Peak",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Net PnL",
                    value = metrics.netPnl.toPlainString(),
                    valueColor = pnlColor,
                    subLabel = "After fee+slip",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Final Equity",
                    value = metrics.finalEquity.toPlainString(),
                    valueColor = CyanPulse,
                    subLabel = "Fees: ${metrics.totalFeesPaid.toPlainString()}",
                    modifier = Modifier.weight(1f)
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, ObsidianOutline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kill-Switch Halted Days (00:00 UTC)",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Text(
                        text = "${metrics.haltedDaysByKillSwitch}",
                        style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                        color = if (metrics.haltedDaysByKillSwitch > 0) CrimsonBear else EmeraldBull
                    )
                }
            }
        }
    }
}

@Composable
private fun BacktestSliderRow(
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
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Text(
                text = valueText,
                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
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
