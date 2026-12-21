package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.LiveScannerState
import com.example.domain.ScannerSettings
import com.example.engine.MarketStats
import com.example.engine.ScannerHealthStatus
import com.example.ui.components.ObsidianCard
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
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.util.Locale

@Composable
fun PerformanceEdgeCard(
    stats: MarketStats,
    isOtc: Boolean,
    modifier: Modifier = Modifier
) {
    val hasData = stats.totalDecided > 0
    val marketTag = if (isOtc) "OTC" else "REAL"
    val marketAccent = if (isOtc) CyanPulse else EmeraldBull

    val edgeColor = when {
        !hasData -> InkSecondary
        stats.edgePoints > 0.0 -> EmeraldBull
        stats.edgePoints < 0.0 -> CrimsonBear
        else -> InkPrimary
    }
    val expectancyColor = when {
        !hasData -> InkSecondary
        stats.expectancyPct > 0.0 -> EmeraldBull
        stats.expectancyPct < 0.0 -> CrimsonBear
        else -> InkPrimary
    }
    val pfText = when {
        !hasData -> "--"
        stats.profitFactor == null -> "N/A"
        else -> String.format(Locale.US, "%.2f", stats.profitFactor)
    }
    val pfColor = when {
        !hasData -> InkSecondary
        stats.profitFactor == null -> EmeraldBull
        stats.profitFactor >= 1.0 -> EmeraldBull
        else -> CrimsonBear
    }
    val edgeText = if (hasData) {
        String.format(Locale.US, "%+.2f pts", stats.edgePoints)
    } else {
        "--"
    }
    val expectancyText = if (hasData) {
        String.format(Locale.US, "%+.2f%%", stats.expectancyPct)
    } else {
        "--"
    }
    val drawdownText = if (hasData) {
        String.format(Locale.US, "%.2f%%", stats.maxDrawdownPct)
    } else {
        "--"
    }
    val streakText = if (hasData) {
        "${stats.currentLosingStreak} / ${stats.maxLosingStreak}"
    } else {
        "--"
    }
    val wilsonLowerText = if (hasData) {
        String.format(Locale.US, "%.2f%%", stats.wilsonLower95 * 100.0)
    } else {
        "--"
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("performance_edge_card"),
        borderColor = if (hasData && stats.isSampleSufficient) {
            edgeColor.copy(alpha = 0.45f)
        } else {
            AmberWarn.copy(alpha = 0.35f)
        }
    ) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Analytics,
                        contentDescription = null,
                        tint = marketAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "পারফরম্যান্স এজ (Performance Edge)",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "১.০ ইউনিট রিস্ক (রিয়েল পেআউট % ভিত্তিক)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isOtc) CyanPulseDim else EmeraldBullDim,
                    border = BorderStroke(1.dp, marketAccent.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = marketTag,
                        style = MonoTextStyles.microMetric,
                        color = marketAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Row 1: Edge (pts) & Expectancy / Trade (%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuantMetricBox(
                    label = "এজ (Edge)",
                    metricTag = "Win% - BE%",
                    value = edgeText,
                    valueColor = edgeColor,
                    modifier = Modifier.weight(1f)
                )
                QuantMetricBox(
                    label = "এক্সপেকটেন্সি / ট্রেড",
                    metricTag = "Expectancy %",
                    value = expectancyText,
                    valueColor = expectancyColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2: Max Drawdown & Profit Factor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuantMetricBox(
                    label = "ম্যাক্স ড্রডাউন",
                    metricTag = "Max DD (100u base)",
                    value = drawdownText,
                    valueColor = when {
                        !hasData -> InkSecondary
                        stats.maxDrawdownPct >= 10.0 -> CrimsonBear
                        stats.maxDrawdownPct >= 5.0 -> AmberWarn
                        else -> InkPrimary
                    },
                    modifier = Modifier.weight(1f)
                )
                QuantMetricBox(
                    label = "প্রফিট ফ্যাক্টর",
                    metricTag = if (hasData && stats.losses == 0) "0 Losses" else "Profit Factor",
                    value = pfText,
                    valueColor = pfColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 3: Losing Streak (Current / Max)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, ObsidianOutline)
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
                            text = "লুজিং স্ট্রিক (বর্তমান / সর্বোচ্চ)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "Consecutive Losses: Current / Max",
                            style = MonoTextStyles.microMetric,
                            color = InkMuted
                        )
                    }
                    Text(
                        text = streakText,
                        style = MonoTextStyles.cardMetric,
                        color = when {
                            !hasData -> InkSecondary
                            stats.currentLosingStreak >= 3 -> CrimsonBear
                            stats.maxLosingStreak >= 4 -> AmberWarn
                            else -> InkPrimary
                        }
                    )
                }
            }

            // Sample Reliability Badge (strict N < 300 warning)
            val reliabilityBg = if (stats.isSampleSufficient) EmeraldBullDim else AmberWarnDim
            val reliabilityAccent = if (stats.isSampleSufficient) EmeraldBull else AmberWarn
            val reliabilityIcon = if (stats.isSampleSufficient) {
                Icons.Rounded.Verified
            } else {
                Icons.Rounded.WarningAmber
            }
            val reliabilityLabel = if (stats.isSampleSufficient) {
                "SAMPLE OK (N >= 300)"
            } else {
                "INSUFFICIENT SAMPLE (N < 300)"
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sample_reliability_badge"),
                shape = RoundedCornerShape(10.dp),
                color = reliabilityBg,
                border = BorderStroke(1.dp, reliabilityAccent.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = reliabilityIcon,
                        contentDescription = null,
                        tint = reliabilityAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = reliabilityLabel,
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                            color = reliabilityAccent
                        )
                        Text(
                            text = "স্যাম্পল N = ${stats.totalDecided} | 95% Wilson CI Lower = $wilsonLowerText",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SystemHealthDiagnosticsCard(
    liveState: LiveScannerState,
    settings: ScannerSettings,
    modifier: Modifier = Modifier
) {
    val health = liveState.health
    val (statusColor, statusBg) = when (health.status) {
        ScannerHealthStatus.ACTIVE -> EmeraldBull to EmeraldBullDim
        ScannerHealthStatus.NOT_ON_CHART -> AmberWarn to AmberWarnDim
        ScannerHealthStatus.STALE -> CrimsonBear to CrimsonBearDim
        ScannerHealthStatus.HALTED -> CrimsonBear to CrimsonBearDim
    }

    val lastLagText = if (health.lagSampleCount > 0) "${health.lastOcrLagMs} ms" else "--"
    val p95LagText = if (health.lagSampleCount > 0) "${health.p95OcrLagMs} ms" else "--"
    val acceptRateText = health.acceptRatePct?.let {
        String.format(Locale.US, "%.1f%%", it)
    } ?: "--"
    val spreadText = if (settings.optionalSpreadBps != null && settings.optionalSpreadBps > 0.0) {
        String.format(Locale.US, "%.1f bps", settings.optionalSpreadBps)
    } else {
        "N/A (OCR)"
    }
    val auditHealthText = "${health.auditSavedCount} saved, ${health.auditLostCount} lost"
    val auditHealthColor = if (health.auditLostCount > 0L) AmberWarn else EmeraldBull

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("system_health_card"),
        borderColor = statusColor.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Live Scanner State Pill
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
                        imageVector = Icons.Rounded.MonitorHeart,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "সিস্টেম হেলথ ও ডায়াগনস্টিকস",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "লাইভ OCR টেলিমেট্রি (Rolling 100 Frames)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusBg,
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.7f)),
                    modifier = Modifier.testTag("scanner_health_status_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = health.status.label,
                            style = MonoTextStyles.microMetric,
                            color = statusColor
                        )
                    }
                }
            }

            // Active FAULT_TEST_ONLY indicator banner
            if (health.isFaultTestActive) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fault_test_active_banner"),
                    shape = RoundedCornerShape(10.dp),
                    color = AmberWarnDim,
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = AmberWarn,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "FAULT_TEST_ONLY সক্রিয় (ইন-মেমোরি • ড্রপ ${health.consecutiveDrops}/10)",
                                style = MonoTextStyles.microMetric,
                                color = AmberWarn
                            )
                            if (health.lastFaultEvent.isNotBlank()) {
                                Text(
                                    text = health.lastFaultEvent,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Latency & Frame Accept Rate Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuantMetricBox(
                    label = "শেষ OCR ল্যাগ",
                    metricTag = "Last Lag",
                    value = lastLagText,
                    valueColor = when {
                        health.lagSampleCount == 0 -> InkSecondary
                        health.lastOcrLagMs > settings.maxLatencyMs -> CrimsonBear
                        health.lastOcrLagMs > 800L -> AmberWarn
                        else -> EmeraldBull
                    },
                    modifier = Modifier.weight(1f)
                )
                QuantMetricBox(
                    label = "p95 ল্যাগ",
                    metricTag = "n=${health.lagSampleCount}/100",
                    value = p95LagText,
                    valueColor = when {
                        health.lagSampleCount == 0 -> InkSecondary
                        health.p95OcrLagMs > settings.maxLatencyMs -> CrimsonBear
                        health.p95OcrLagMs > 800L -> AmberWarn
                        else -> CyanPulse
                    },
                    modifier = Modifier.weight(1f)
                )
                QuantMetricBox(
                    label = "অ্যাক্সেপ্ট রেট",
                    metricTag = "${health.acceptedFrames}/${health.totalCapturedFrames}",
                    value = acceptRateText,
                    valueColor = when {
                        health.acceptRatePct == null -> InkSecondary
                        health.acceptRatePct!! >= 80.0 -> EmeraldBull
                        health.acceptRatePct!! >= 50.0 -> AmberWarn
                        else -> CrimsonBear
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Drop Counter Breakdown Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactCounterTile(
                    label = "Stale Dropped",
                    count = health.staleDropped,
                    accent = if (health.staleDropped > 0L) AmberWarn else InkSecondary,
                    modifier = Modifier.weight(1f)
                )
                CompactCounterTile(
                    label = "Out-of-Order",
                    count = health.outOfOrderDropped,
                    accent = if (health.outOfOrderDropped > 0L) AmberWarn else InkSecondary,
                    modifier = Modifier.weight(1f)
                )
                CompactCounterTile(
                    label = "Clock Skew",
                    count = health.clockSkewDropped,
                    accent = if (health.clockSkewDropped > 0L) CrimsonBear else InkSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactCounterTile(
                    label = "Outlier (>0.5%)",
                    count = health.outlierDropped,
                    accent = if (health.outlierDropped > 0L) CrimsonBear else InkSecondary,
                    modifier = Modifier.weight(1f)
                )
                CompactCounterTile(
                    label = "Consensus Reject",
                    count = health.consensusRejects,
                    accent = if (health.consensusRejects > 0L) CyanPulse else InkSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Spread & Audit Writer Health Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, ObsidianOutline)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "স্প্রেড (Spread)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                        Text(
                            text = spreadText,
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.SemiBold),
                            color = InkPrimary
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, auditHealthColor.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "অডিট রাইটার হেলথ (AsyncAuditWriter)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = auditHealthText,
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.SemiBold),
                            color = auditHealthColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InteractiveDiagnosticsRow(
    isNewsBlackoutActive: Boolean,
    isOtcActive: Boolean,
    isFaultTestActive: Boolean,
    isHalted: Boolean,
    haltReason: String,
    onToggleNewsBlackout: (Boolean) -> Unit,
    onToggleFaultTest: (Boolean) -> Unit,
    onResetAndResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 2-column button row: News Blackout toggle | Fault Test toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val blackoutBypassed = isNewsBlackoutActive && isOtcActive
            val blackoutBg = when {
                blackoutBypassed -> AmberWarnDim
                isNewsBlackoutActive -> CrimsonBearDim
                else -> ObsidianSurfaceHigh
            }
            val blackoutBorder = when {
                blackoutBypassed -> AmberWarn
                isNewsBlackoutActive -> CrimsonBear
                else -> ObsidianOutline
            }
            val blackoutTextColor = when {
                blackoutBypassed -> AmberWarn
                isNewsBlackoutActive -> CrimsonBear
                else -> InkPrimary
            }

            Surface(
                onClick = { onToggleNewsBlackout(!isNewsBlackoutActive) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("news_blackout_quick_toggle"),
                shape = RoundedCornerShape(12.dp),
                color = blackoutBg,
                border = BorderStroke(1.dp, blackoutBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Newspaper,
                        contentDescription = "News Blackout toggle",
                        tint = blackoutTextColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isNewsBlackoutActive) "নিউজ ব্ল্যাকআউট: ON" else "নিউজ ব্ল্যাকআউট: OFF",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = blackoutTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                blackoutBypassed -> "OTC অটো-বাইপাস সক্রিয়"
                                isNewsBlackoutActive -> "REAL মার্কেট ব্লকড"
                                else -> "সকল মার্কেট সক্রিয়"
                            },
                            style = MonoTextStyles.microMetric,
                            color = if (blackoutBypassed) AmberWarn else InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val faultBg = if (isFaultTestActive) AmberWarnDim else ObsidianSurfaceHigh
            val faultBorder = if (isFaultTestActive) AmberWarn else ObsidianOutline
            val faultColor = if (isFaultTestActive) AmberWarn else InkPrimary

            Surface(
                onClick = { onToggleFaultTest(!isFaultTestActive) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("fault_test_toggle_button"),
                shape = RoundedCornerShape(12.dp),
                color = faultBg,
                border = BorderStroke(1.dp, faultBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isFaultTestActive) Icons.Rounded.BugReport else Icons.Rounded.CheckCircle,
                        contentDescription = "Fault Test toggle",
                        tint = if (isFaultTestActive) AmberWarn else CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isFaultTestActive) "ফল্ট টেস্ট: ON" else "ফল্ট টেস্ট: OFF",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = faultColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isFaultTestActive) "FAULT_TEST_ONLY (1/s)" else "ইন-মেমোরি সিমুলেশন",
                            style = MonoTextStyles.microMetric,
                            color = if (isFaultTestActive) AmberWarn else InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Conditional HALTED alert card with one-tap Reset & Resume button
        if (isHalted) {
            ObsidianCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scanner_halted_banner"),
                borderColor = CrimsonBear
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CrimsonBearDim.copy(alpha = 0.45f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = CrimsonBear,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "স্ক্যানার অটো-হল্ট হয়েছে (HALTED)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = CrimsonBear
                            )
                            Text(
                                text = haltReason.ifBlank { "টানা ১০টি খারাপ ফ্রেম প্রত্যাখ্যান করা হয়েছে।" },
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                        }
                    }
                    Button(
                        onClick = onResetAndResume,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_resume_diagnostics_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldBull,
                            contentColor = InkOnAccent
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "রিসেট ও রিজিউম (Reset & Resume)",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuantMetricBox(
    label: String,
    metricTag: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MonoTextStyles.cardMetric,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = metricTag,
                style = MonoTextStyles.microMetric,
                color = InkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactCounterTile(
    label: String,
    count: Long,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, if (count > 0L) accent.copy(alpha = 0.4f) else ObsidianOutline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MonoTextStyles.microMetric,
                color = InkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = count.toString(),
                style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
fun MarketModeSelectorCard(
    selectedMode: com.example.domain.MarketMode,
    effectiveIsOtc: Boolean,
    isNewsBlackoutActive: Boolean,
    onSelectMode: (com.example.domain.MarketMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAccent = when (selectedMode) {
        com.example.domain.MarketMode.AUTO -> CyanPulse
        com.example.domain.MarketMode.OTC -> AmberWarn
        com.example.domain.MarketMode.REAL -> EmeraldBull
    }
    val statusText = when {
        selectedMode == com.example.domain.MarketMode.OTC && isNewsBlackoutActive ->
            "হার্ড OTC সক্রিয় • নিউজ ব্ল্যাকআউট ও স্প্রেড বাইপাসড"
        selectedMode == com.example.domain.MarketMode.OTC ->
            "হার্ড OTC সক্রিয় • OCR লেবেল উপেক্ষা করা হচ্ছে"
        selectedMode == com.example.domain.MarketMode.REAL && isNewsBlackoutActive ->
            "হার্ড REAL সক্রিয় • নিউজ ব্ল্যাকআউট ও স্প্রেড ফিল্টার চালু"
        selectedMode == com.example.domain.MarketMode.REAL ->
            "হার্ড REAL সক্রিয় • OCR লেবেল উপেক্ষা করা হচ্ছে"
        effectiveIsOtc ->
            "অটো মোড • OCR শনাক্ত: OTC"
        else ->
            "অটো মোড • OCR শনাক্ত: REAL"
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("market_mode_selector_card"),
        borderColor = activeAccent.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "মার্কেট মোড ওভাররাইড (Market Mode)",
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary
                )
                Text(
                    text = selectedMode.label,
                    style = MonoTextStyles.microMetric,
                    color = activeAccent
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                com.example.domain.MarketMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val (bg, fg, border) = when {
                        !isSelected -> Triple(ObsidianSurfaceHigh, InkSecondary, ObsidianOutline)
                        mode == com.example.domain.MarketMode.AUTO -> Triple(CyanPulseDim, CyanPulse, CyanPulse)
                        mode == com.example.domain.MarketMode.OTC -> Triple(AmberWarnDim, AmberWarn, AmberWarn)
                        else -> Triple(EmeraldBullDim, EmeraldBull, EmeraldBull)
                    }
                    Surface(
                        onClick = { onSelectMode(mode) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("market_mode_${mode.name.lowercase()}_button"),
                        shape = RoundedCornerShape(10.dp),
                        color = bg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = mode.label,
                                style = MonoTextStyles.compactMetric.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = activeAccent
            )
        }
    }
}
