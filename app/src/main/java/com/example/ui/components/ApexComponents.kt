package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.SignalType
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AmberWarnDim
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CrimsonBearDim
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.EmeraldBullDim
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import java.util.Locale

data class SignalVisual(
    val fg: Color,
    val bg: Color,
    val icon: ImageVector
)

fun signalVisualFor(signal: SignalType): SignalVisual = when (signal) {
    SignalType.UP -> SignalVisual(EmeraldBull, EmeraldBullDim, Icons.Rounded.ArrowUpward)
    SignalType.DOWN -> SignalVisual(CrimsonBear, CrimsonBearDim, Icons.Rounded.ArrowDownward)
    SignalType.WAIT -> SignalVisual(AmberWarn, AmberWarnDim, Icons.Rounded.HourglassEmpty)
    SignalType.STALE -> SignalVisual(AmberWarn, CrimsonBearDim, Icons.Rounded.WarningAmber)
}

@Composable
fun ObsidianCard(
    modifier: Modifier = Modifier,
    borderColor: Color = ObsidianOutline,
    containerColor: Color = ObsidianSurface,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        content = content
    )
}

@Composable
fun SignalChip(
    signal: SignalType,
    modifier: Modifier = Modifier
) {
    val visual = signalVisualFor(signal)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = visual.bg,
        border = BorderStroke(1.dp, visual.fg.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = signal.asciiLabel,
                tint = visual.fg,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = signal.asciiLabel,
                style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                color = visual.fg
            )
        }
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    subLabel: String? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MonoTextStyles.cardMetric,
                color = valueColor,
                maxLines = 1
            )
            if (subLabel != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subLabel,
                    style = MonoTextStyles.microMetric,
                    color = InkMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun StatusDot(
    color: Color,
    sizeDp: Int = 8
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * Draws the 95% Wilson Confidence Interval vs exact Break-Even marker cleanly using Compose Canvas.
 */
@Composable
fun WilsonIntervalBar(
    lower: Double,
    upper: Double,
    pointEstimate: Double,
    breakEven: Double,
    hasData: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
        ) {
            val w = size.width
            val h = size.height
            val centerY = h / 2f
            val trackHeight = 6.dp.toPx()

            // Base obsidian track
            drawRoundRect(
                color = ObsidianSurfaceHigh,
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(w, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Wilson CI span
            if (hasData) {
                val startX = (lower.coerceIn(0.0, 1.0) * w).toFloat()
                val endX = (upper.coerceIn(0.0, 1.0) * w).toFloat().coerceAtLeast(startX + 4f)
                val barColor = if (lower > breakEven) EmeraldBull else AmberWarn
                drawRoundRect(
                    color = barColor.copy(alpha = 0.7f),
                    topLeft = Offset(startX, centerY - trackHeight / 2f),
                    size = Size(endX - startX, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )

                // Point estimate dot
                val ptX = (pointEstimate.coerceIn(0.0, 1.0) * w).toFloat()
                drawCircle(
                    color = CyanPulse,
                    radius = 5.5.dp.toPx(),
                    center = Offset(ptX, centerY)
                )
            }

            // Exact Break-Even vertical line
            val beX = (breakEven.coerceIn(0.0, 1.0) * w).toFloat()
            drawLine(
                color = CrimsonBear,
                start = Offset(beX, 2.dp.toPx()),
                end = Offset(beX, h - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "0%",
                style = MonoTextStyles.microMetric,
                color = InkMuted
            )
            Text(
                text = "BE ${String.format(Locale.US, "%.2f%%", breakEven * 100.0)}",
                style = MonoTextStyles.microMetric,
                color = CrimsonBear
            )
            Text(
                text = "100%",
                style = MonoTextStyles.microMetric,
                color = InkMuted
            )
        }
    }
}

fun formatPrice(value: Double?): String {
    if (value == null || !value.isFinite()) return "--"
    return when {
        value >= 100.0 -> String.format(Locale.US, "%.2f", value)
        value >= 10.0 -> String.format(Locale.US, "%.3f", value)
        else -> String.format(Locale.US, "%.5f", value)
    }
}

fun formatPercent(fraction: Double): String =
    String.format(Locale.US, "%.2f%%", fraction * 100.0)
