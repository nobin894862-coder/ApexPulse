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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.example.engine.MarketStats
import com.example.execution.backtest.MonteCarloResult
import com.example.ui.components.MetricTile
import com.example.ui.components.ObsidianCard
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkOnAccent
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import java.util.Locale

@Composable
fun JournalEquityCurveCard(
    equityPoints: List<Double>,
    isOtc: Boolean,
    modifier: Modifier = Modifier
) {
    val startEq = equityPoints.firstOrNull() ?: 100.0
    val latestEq = equityPoints.lastOrNull() ?: 100.0
    val netChange = latestEq - startEq
    val lineColor = if (netChange >= 0.0) EmeraldBull else CrimsonBear

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("journal_equity_curve_card"),
        borderColor = lineColor.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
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
                    Icon(
                        imageVector = Icons.Rounded.AutoGraph,
                        contentDescription = null,
                        tint = lineColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = tr(
                            "লাইভ ইক্যুইটি কার্ভ (${if (isOtc) "OTC" else "REAL"})",
                            "Live Equity Curve (${if (isOtc) "OTC" else "REAL"})"
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                }
                Text(
                    text = if (equityPoints.size >= 2) {
                        String.format(Locale.US, "%+.2fu", netChange)
                    } else {
                        "--"
                    },
                    style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                    color = if (equityPoints.size >= 2) lineColor else InkMuted
                )
            }

            if (equityPoints.size < 2) {
                Text(
                    text = tr(
                        "লাইভ ইক্যুইটি কার্ভ দেখাতে অন্তত ১টি নির্ধারিত (WIN/LOSS) ট্রেড প্রয়োজন।",
                        "At least 1 decided (WIN/LOSS) trade is required to plot the live equity curve."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                val minVal = equityPoints.minOrNull() ?: startEq
                val maxVal = equityPoints.maxOrNull() ?: startEq
                val range = (maxVal - minVal).coerceAtLeast(0.5)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp)
                        .padding(vertical = 4.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val pad = 10f
                    val chartH = (h - 2f * pad).coerceAtLeast(1f)
                    val stepX = w / (equityPoints.size - 1).coerceAtLeast(1)

                    fun yFor(v: Double): Float {
                        val norm = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
                        return pad + (1f - norm) * chartH
                    }

                    val gridColor = Color(0xFF1E2C3A)
                    for (g in 0..3) {
                        val gy = pad + (chartH / 3f) * g
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1.5f
                        )
                    }

                    val path = Path()
                    val fillPath = Path()
                    equityPoints.forEachIndexed { idx, v ->
                        val x = idx * stepX
                        val y = yFor(v)
                        if (idx == 0) {
                            path.moveTo(x, y)
                            fillPath.moveTo(x, pad + chartH)
                            fillPath.lineTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        if (idx == equityPoints.lastIndex) {
                            fillPath.lineTo(x, pad + chartH)
                            fillPath.close()
                        }
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent),
                            startY = pad,
                            endY = pad + chartH
                        )
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Min: ${String.format(Locale.US, "%.2fu", minVal)}",
                        style = MonoTextStyles.microMetric,
                        color = InkMuted
                    )
                    Text(
                        text = "N = ${equityPoints.size - 1}",
                        style = MonoTextStyles.microMetric,
                        color = CyanPulse
                    )
                    Text(
                        text = "Max: ${String.format(Locale.US, "%.2fu", maxVal)}",
                        style = MonoTextStyles.microMetric,
                        color = InkMuted
                    )
                }
            }
        }
    }
}

@Composable
fun MonteCarloRiskCard(
    stats: MarketStats,
    defaultPayoutPercent: Int,
    monteCarloResult: MonteCarloResult?,
    onRunSimulation: (initialCapital: Double, stakeFraction: Double, winRate: Double, payoutDecimal: Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val defaultWinPct = if (stats.totalDecided > 0) stats.winRate * 100.0 else 58.0
    val defaultPayPct = if (stats.totalDecided > 0) stats.avgPayoutPercent else defaultPayoutPercent.toDouble()

    var capitalText by remember { mutableStateOf("100") }
    var riskPctText by remember { mutableStateOf("2.0") }
    var winRateText by remember(stats.totalDecided) {
        mutableStateOf(String.format(Locale.US, "%.1f", defaultWinPct))
    }
    var payoutText by remember(stats.totalDecided, defaultPayoutPercent) {
        mutableStateOf(String.format(Locale.US, "%.0f", defaultPayPct))
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("monte_carlo_risk_card"),
        borderColor = CyanPulse.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Casino,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = tr("মন্টে কার্লো ১০০-ট্রেড রিস্ক সিমুলেটর", "Monte Carlo 100-Trade Risk Simulator"),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = tr("৪০০টি র‍্যান্ডম পাথে সম্ভাব্য লাভ ও ড্রডাউন বিশ্লেষণ", "400-path probabilistic equity & drawdown bounds"),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = capitalText,
                    onValueChange = { capitalText = it },
                    label = { Text(tr("ক্যাপিটাল ($)", "Capital ($)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = riskPctText,
                    onValueChange = { riskPctText = it },
                    label = { Text(tr("রিস্ক %/ট্রেড", "Risk %/Trade")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = winRateText,
                    onValueChange = { winRateText = it },
                    label = { Text(tr("উইন রেট %", "Win Rate %")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = payoutText,
                    onValueChange = { payoutText = it },
                    label = { Text(tr("পেআউট %", "Payout %")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = {
                    val cap = capitalText.trim().toDoubleOrNull()?.coerceAtLeast(10.0) ?: 100.0
                    val riskFrac = ((riskPctText.trim().toDoubleOrNull() ?: 2.0) / 100.0).coerceIn(0.0025, 0.25)
                    val wr = ((winRateText.trim().toDoubleOrNull() ?: 58.0) / 100.0).coerceIn(0.05, 0.95)
                    val pay = ((payoutText.trim().toDoubleOrNull() ?: 85.0) / 100.0).coerceIn(0.50, 1.0)
                    onRunSimulation(cap, riskFrac, wr, pay)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("run_monte_carlo_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = InkOnAccent
                )
            ) {
                Text(tr("১০০-ট্রেড মন্টে কার্লো সিমুলেশন চালান", "Run 100-Trade Monte Carlo"))
            }

            if (monteCarloResult != null) {
                val p5 = monteCarloResult.p5Curve
                val p50 = monteCarloResult.p50Curve
                val p95 = monteCarloResult.p95Curve
                if (p50.size >= 2) {
                    val minVal = (p5.minOrNull() ?: 0.0).coerceAtLeast(0.0)
                    val maxVal = (p95.maxOrNull() ?: 100.0).coerceAtLeast(minVal + 1.0)
                    val range = (maxVal - minVal).coerceAtLeast(1.0)

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .padding(vertical = 4.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val pad = 10f
                        val chartH = (h - 2f * pad).coerceAtLeast(1f)
                        val stepX = w / (p50.size - 1).coerceAtLeast(1)

                        fun yFor(v: Double): Float {
                            val norm = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
                            return pad + (1f - norm) * chartH
                        }

                        fun buildPath(series: List<Double>): Path {
                            val p = Path()
                            series.forEachIndexed { idx, v ->
                                val x = idx * stepX
                                val y = yFor(v)
                                if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
                            }
                            return p
                        }

                        drawPath(
                            path = buildPath(p95),
                            color = EmeraldBull.copy(alpha = 0.75f),
                            style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                        )
                        drawPath(
                            path = buildPath(p5),
                            color = CrimsonBear.copy(alpha = 0.75f),
                            style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                        )
                        drawPath(
                            path = buildPath(p50),
                            color = CyanPulse,
                            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = "p50 Median",
                        value = String.format(Locale.US, "$%.1f", monteCarloResult.p50FinalEquity),
                        valueColor = CyanPulse,
                        subLabel = "p5: $${String.format(Locale.US, "%.0f", monteCarloResult.p5FinalEquity)} | p95: $${String.format(Locale.US, "%.0f", monteCarloResult.p95FinalEquity)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = tr("লাভের সম্ভাবনা", "Profit Prob"),
                        value = String.format(Locale.US, "%.1f%%", monteCarloResult.profitProbabilityPct),
                        valueColor = if (monteCarloResult.profitProbabilityPct >= 55.0) EmeraldBull else AmberWarn,
                        subLabel = "p95 DD: ${String.format(Locale.US, "%.1f%%", monteCarloResult.p95MaxDrawdownPct)}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
