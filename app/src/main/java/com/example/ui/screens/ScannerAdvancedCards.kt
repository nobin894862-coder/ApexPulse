package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.ConfluenceFactorSnapshot
import com.example.domain.LiveScannerState
import com.example.domain.SignalType
import com.example.engine.SessionVolatilityRegime
import com.example.ui.components.ObsidianCard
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
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfluenceMatrixCard(
    liveState: LiveScannerState,
    modifier: Modifier = Modifier
) {
    val score = liveState.confluenceScorePercent.coerceIn(0, 100)
    val biasColor = when (liveState.confluenceBias) {
        SignalType.UP -> EmeraldBull
        SignalType.DOWN -> CrimsonBear
        else -> AmberWarn
    }
    val biasLabel = when (liveState.confluenceBias) {
        SignalType.UP -> tr("বুলিশ কনফ্লুয়েন্স", "BULLISH CONFLUENCE")
        SignalType.DOWN -> tr("বিয়ারিশ কনফ্লুয়েন্স", "BEARISH CONFLUENCE")
        else -> tr("নিরপেক্ষ / অপেক্ষা", "NEUTRAL / WAIT")
    }

    val displayFactors = if (liveState.confluenceFactors.isNotEmpty()) {
        liveState.confluenceFactors
    } else {
        listOf(
            ConfluenceFactorSnapshot("EMA 9/21", "NEUTRAL", 20),
            ConfluenceFactorSnapshot("RSI-14", "NEUTRAL", 20),
            ConfluenceFactorSnapshot("MACD 12/26/9", "NEUTRAL", 20),
            ConfluenceFactorSnapshot("BB 20/2", "NEUTRAL", 20),
            ConfluenceFactorSnapshot("STOCH + S/R", "NEUTRAL", 20)
        )
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("confluence_matrix_card"),
        borderColor = biasColor.copy(alpha = 0.45f)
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
                    Icon(
                        imageVector = Icons.Rounded.GridView,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(19.dp)
                    )
                    Column {
                        Text(
                            text = tr("মাল্টি-ইন্ডিকেটর কনফ্লুয়েন্স ম্যাট্রিক্স", "Multi-Indicator Confluence Matrix"),
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = biasLabel,
                            style = MonoTextStyles.microMetric,
                            color = biasColor
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = biasColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, biasColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "$score%",
                        style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                        color = biasColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { score / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp),
                color = biasColor,
                trackColor = ObsidianSurfaceHigh
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                displayFactors.forEach { factor ->
                    val (bg, fg) = when (factor.statusTag) {
                        "BULL" -> EmeraldBullDim to EmeraldBull
                        "BEAR" -> CrimsonBearDim to CrimsonBear
                        else -> ObsidianSurfaceHigh to InkSecondary
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = bg,
                        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = factor.name,
                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.SemiBold),
                                color = InkPrimary
                            )
                            Text(
                                text = factor.statusTag,
                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                color = fg
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val stochText = if (liveState.stochK != null && liveState.stochD != null) {
                    String.format(Locale.US, "Stoch %.0f/%.0f", liveState.stochK, liveState.stochD)
                } else {
                    "Stoch --/--"
                }
                val bbText = if (liveState.bbBandwidth != null) {
                    val tag = if (liveState.bbSqueezeActive) "SQUEEZE" else "NORMAL"
                    String.format(Locale.US, "BBW %.3f%% (%s)", liveState.bbBandwidth * 100.0, tag)
                } else {
                    "BBW --"
                }
                Text(
                    text = stochText,
                    style = MonoTextStyles.microMetric,
                    color = InkMuted
                )
                Text(
                    text = bbText,
                    style = MonoTextStyles.microMetric,
                    color = if (liveState.bbSqueezeActive) AmberWarn else InkMuted
                )
            }
        }
    }
}

@Composable
fun SessionHeatmapCard(
    liveState: LiveScannerState,
    modifier: Modifier = Modifier
) {
    val regimeEnum = runCatching {
        SessionVolatilityRegime.valueOf(liveState.sessionVolatilityStatus)
    }.getOrDefault(SessionVolatilityRegime.IDLE)

    val regimeColor = when (regimeEnum) {
        SessionVolatilityRegime.TRENDING -> EmeraldBull
        SessionVolatilityRegime.HIGH -> CyanPulse
        SessionVolatilityRegime.CHOPPY -> AmberWarn
        SessionVolatilityRegime.DEAD -> CrimsonBear
        SessionVolatilityRegime.WARMING_UP -> AmberWarn
        SessionVolatilityRegime.IDLE -> InkMuted
    }
    val regimeLabel = tr(regimeEnum.labelBn, regimeEnum.labelEn)

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("session_heatmap_card"),
        borderColor = regimeColor.copy(alpha = 0.45f)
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
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(19.dp)
                    )
                    Column {
                        Text(
                            text = tr("সেশন ভলাটিলিটি ও টিক হিটম্যাপ", "Session Volatility & Tick Heatmap"),
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = "${tr("সক্রিয় সেশন", "Session")}: ${liveState.activeTradingSession}",
                            style = MonoTextStyles.microMetric,
                            color = CyanPulse
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = regimeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, regimeColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = regimeLabel,
                        style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                        color = regimeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Live tick speed metrics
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
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = CyanPulse,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = tr("টিক/মিনিট", "Ticks/min"),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.0f", liveState.ticksPerMinute),
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                            color = CyanPulse
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, ObsidianOutline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tr("টিক গতি", "Velocity"),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Text(
                            text = String.format(Locale.US, "%.2f/s", liveState.ticksPerSecond),
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                            color = regimeColor
                        )
                    }
                }
            }

            // 3-Session Activity Heatmap Canvas (Asian / London / New York)
            val sessions = listOf(
                Triple("ASIAN (00-08 UTC)", liveState.asianActivityScore, CyanPulse),
                Triple("LONDON (08-16 UTC)", liveState.londonActivityScore, EmeraldBull),
                Triple("NEW YORK (13-21 UTC)", liveState.newYorkActivityScore, AmberWarn)
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sessions.forEach { (label, score, barColor) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = label,
                            style = MonoTextStyles.microMetric,
                            color = InkSecondary,
                            modifier = Modifier.weight(0.50f)
                        )
                        Box(modifier = Modifier.weight(0.50f)) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                            ) {
                                drawRoundRect(
                                    color = Color(0xFF1A2532),
                                    cornerRadius = CornerRadius(6f, 6f),
                                    size = size
                                )
                                val fillW = (size.width * score.coerceIn(0.05f, 1f))
                                drawRoundRect(
                                    color = barColor.copy(alpha = if (score >= 0.5f) 0.9f else 0.45f),
                                    cornerRadius = CornerRadius(6f, 6f),
                                    topLeft = Offset.Zero,
                                    size = Size(fillW, size.height)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
