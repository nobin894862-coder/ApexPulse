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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.ControlPreset
import com.example.domain.ControlRuleId
import com.example.domain.LiveScannerState
import com.example.domain.ScanSpeedMode
import com.example.domain.ScannerSettings
import com.example.strategy.model.Timeframe
import com.example.ui.components.ObsidianCard
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AmberWarnDim
import com.example.ui.theme.CrimsonBear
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

@Composable
fun ControlCenterScreen(
    settings: ScannerSettings,
    liveState: LiveScannerState,
    onSelectAnalysisTimeframe: (Timeframe) -> Unit,
    onSelectScanSpeedMode: (ScanSpeedMode) -> Unit,
    onToggleObs120s: (Boolean) -> Unit,
    onToggleRule: (ControlRuleId, Boolean) -> Unit,
    onApplyPreset: (ControlPreset) -> Unit
) {
    val ruleList = ControlRuleId.entries
    val enabledCount = ruleList.count { isRuleEnabled(settings, it) }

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
            // Header + Payout No-Block Live Pill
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = CyanPulse,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text(
                                        text = tr("বট কন্ট্রোল ও রুলস", "Bot Controls & Rules"),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = tr(
                                            "প্রতিটি সিস্টেম এক সিরিয়ালে অন/অফ করুন",
                                            "Master ON/OFF switches in one serial list"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSecondary
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = CyanPulseDim,
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "$enabledCount/${ruleList.size} ON",
                                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                    color = CyanPulse,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // Payout Guard live indicator pill
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (!settings.enablePayoutBlock) EmeraldBullDim else AmberWarnDim,
                            border = BorderStroke(
                                1.dp,
                                if (!settings.enablePayoutBlock) EmeraldBull.copy(alpha = 0.5f) else AmberWarn.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (!settings.enablePayoutBlock) EmeraldBull else AmberWarn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (!settings.enablePayoutBlock) {
                                        tr(
                                            "পেআউট ব্লক বন্ধ — ৭৭% বা ১০০% যেকোনো পেআউটেই সিগন্যাল চালু থাকবে",
                                            "Payout Guard OFF — 1% to 100% payouts never block signals"
                                        )
                                    } else {
                                        tr(
                                            "পেআউট ব্লক চালু — Min ${settings.minPayoutPercent}% এর নিচে ব্লক হবে",
                                            "Payout Guard ON — Blocking below ${settings.minPayoutPercent}%"
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (!settings.enablePayoutBlock) EmeraldBull else AmberWarn
                                )
                            }
                        }
                    }
                }
            }

            // Hardcoded 120-Second Multi-Criteria Observation Mode (OBS_120S: ON / OFF)
            item {
                val obsOn = settings.obs120sEnabled
                ObsidianCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (obsOn) CyanPulse.copy(alpha = 0.7f) else ObsidianOutline
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (obsOn) "OBS_120S: ON" else "OBS_120S: OFF",
                                        style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                                        color = if (obsOn) CyanPulse else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (obsOn) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = CyanPulseDim,
                                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f))
                                        ) {
                                            Text(
                                                text = "${liveState.obsPhase} ${liveState.obsRemainingSeconds}s",
                                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                                color = CyanPulse,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = tr(
                                        "১২০-সেকেন্ড লাইভ অবজারভেশন গেট",
                                        "120-Second Live Observation Gate"
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Switch(
                                checked = obsOn,
                                onCheckedChange = onToggleObs120s,
                                modifier = Modifier.testTag("obs_120s_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = InkOnAccent,
                                    checkedTrackColor = CyanPulse,
                                    uncheckedThumbColor = InkSecondary,
                                    uncheckedTrackColor = ObsidianSurfaceHigh
                                )
                            )
                        }
                        Text(
                            text = tr(
                                "চালু করলে সিঙ্গেল-ফ্রেম এন্ট্রি বন্ধ হয়ে ১২০ সে. লাইভ OCR (P0/P60/P120 ড্রিফট, চপ ≤৩, ২টি ক্লোজড M1 ক্যান্ডেল, মোমেন্টাম ও রিলেটিভ ডিসপ্লেসমেন্ট) যাচাই করবে; ব্যর্থ হলে NO_TRADE + ৬০ সে. কুলডাউন।",
                                "When ON, replaces single-frame triggers with strict 120s live OCR observation (P0/P60/P120 drift, chop <=3, 2 closed M1 bias, velocity & relative displacement), else NO_TRADE + 60s cooldown."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            }

            // 1m / 2m / 3m / 5m Analysis & Expiry Window Card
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = CyanPulse,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = tr("এনালাইসিস ও এন্ট্রি সময়", "Analysis & Entry Window"),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "${settings.analysisTimeframe.displayLabel} (${settings.defaultExpirySeconds}s)",
                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                color = CyanPulse
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Timeframe.analysisOptions.forEach { tf ->
                                val selected = settings.analysisTimeframe == tf
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectAnalysisTimeframe(tf) },
                                    label = {
                                        Text(
                                            text = tf.displayLabel,
                                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("tf_chip_${tf.displayLabel}"),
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
                            text = tr(
                                "সক্রিয়: ${liveState.activeAnalysisTimeframe.displayLabel} • কনফ্লুয়েন্স ${liveState.confluenceScorePercent}% (${liveState.confluenceBias.asciiLabel})",
                                "Active: ${liveState.activeAnalysisTimeframe.displayLabel} • Confluence ${liveState.confluenceScorePercent}% (${liveState.confluenceBias.asciiLabel})"
                            ),
                            style = MonoTextStyles.microMetric,
                            color = InkSecondary
                        )
                    }
                }
            }

            // Adaptive Scan Cadence Card (Turbo 350ms / Fast 500ms / Standard 1s)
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
                                text = tr("স্ক্যান স্পিড (Scan Speed)", "Adaptive Scan Speed"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${settings.scanSpeedMode.intervalMs}ms",
                                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                color = CyanPulse
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScanSpeedMode.entries.forEach { mode ->
                                val selected = settings.scanSpeedMode == mode
                                val tint = when (mode) {
                                    ScanSpeedMode.TURBO_350MS -> EmeraldBull
                                    ScanSpeedMode.FAST_500MS -> CyanPulse
                                    ScanSpeedMode.STANDARD_1000MS -> AmberWarn
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectScanSpeedMode(mode) },
                                    label = {
                                        Text(
                                            text = tr(mode.labelBn, mode.labelEn),
                                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("speed_chip_${mode.name.lowercase()}"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = tint.copy(alpha = 0.18f),
                                        selectedLabelColor = tint,
                                        containerColor = ObsidianSurfaceHigh,
                                        labelColor = InkSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = ObsidianOutline,
                                        selectedBorderColor = tint
                                    )
                                )
                            }
                        }
                        Text(
                            text = tr(
                                "টার্বো ৩৫০ms সবচেয়ে দ্রুত সিগন্যাল লক করে; স্ট্যান্ডার্ড ১s ব্যাটারি বাঁচায়।",
                                "Turbo 350ms locks breakouts fastest; Standard 1s minimizes CPU & battery."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            }

            // One-Tap Quick Presets Card
            item {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = AmberWarn,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = tr("১-ট্যাপ মোড প্রিসেট", "One-Tap Strategy Presets"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ControlPreset.entries.forEach { preset ->
                                val tint = when (preset) {
                                    ControlPreset.FAST_SIGNAL -> EmeraldBull
                                    ControlPreset.BALANCED -> CyanPulse
                                    ControlPreset.STRICT_PRO -> AmberWarn
                                }
                                OutlinedButton(
                                    onClick = { onApplyPreset(preset) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("preset_${preset.name.lowercase()}"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, tint.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = tint),
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text(
                                        text = tr(preset.labelBn, preset.labelEn),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Section Title for Serial 01..17 List
            item {
                Text(
                    text = tr("সব এনালাইসিস রুলস (সিরিয়াল ০১–১৭)", "ALL ANALYSIS RULES (SERIAL 01–17)"),
                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                    color = InkSecondary,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
            }

            // Serial 01..12 ON/OFF Rule Cards
            itemsIndexed(ruleList, key = { _, rule -> rule.name }) { _, rule ->
                val isEnabled = isRuleEnabled(settings, rule)
                val isPayoutRule = rule == ControlRuleId.PAYOUT_BLOCK
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Serial Number Badge
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isEnabled) CyanPulseDim else ObsidianSurfaceHigh,
                            border = BorderStroke(
                                1.dp,
                                if (isEnabled) CyanPulse.copy(alpha = 0.6f) else ObsidianOutline
                            ),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = rule.serial,
                                    style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                                    color = if (isEnabled) CyanPulse else InkMuted
                                )
                            }
                        }

                        // Rule Name + Explanation
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = tr(rule.titleBn, rule.titleEn),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = when {
                                        isPayoutRule && !isEnabled -> EmeraldBullDim
                                        isPayoutRule && isEnabled -> CrimsonBear.copy(alpha = 0.2f)
                                        isEnabled -> EmeraldBullDim
                                        else -> ObsidianSurfaceHigh
                                    }
                                ) {
                                    Text(
                                        text = if (isEnabled) "ON" else "OFF",
                                        style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                        color = when {
                                            isPayoutRule && !isEnabled -> EmeraldBull
                                            isPayoutRule && isEnabled -> CrimsonBear
                                            isEnabled -> EmeraldBull
                                            else -> InkMuted
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = tr(rule.descBn, rule.descEn),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }

                        // Single ON/OFF Switch
                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { checked -> onToggleRule(rule, checked) },
                            modifier = Modifier.testTag("rule_toggle_${rule.serial}"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = InkOnAccent,
                                checkedTrackColor = if (isPayoutRule) AmberWarn else EmeraldBull,
                                uncheckedThumbColor = InkSecondary,
                                uncheckedTrackColor = ObsidianSurfaceHigh
                            )
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }
}

private fun isRuleEnabled(settings: ScannerSettings, rule: ControlRuleId): Boolean {
    return when (rule) {
        ControlRuleId.PAYOUT_BLOCK -> settings.enablePayoutBlock
        ControlRuleId.CONFLUENCE_SIGNAL -> settings.enableConfluenceSignals
        ControlRuleId.SR_REJECTION -> settings.enableSrRejectionFilter
        ControlRuleId.HTF_BIAS_LOCK -> settings.enableHtfBiasBlock
        ControlRuleId.EMA_TREND_FILTER -> settings.enableEmaRsiFilter
        ControlRuleId.RSI_EXHAUSTION -> settings.enableRsiExhaustionFilter
        ControlRuleId.WARMUP_15_CANDLES -> settings.enableWarmupGuard
        ControlRuleId.ATR_VOLATILITY -> settings.enableAtrFilter
        ControlRuleId.UTC_SESSION -> settings.enableUtcSessionGuard
        ControlRuleId.SPREAD_GUARD -> settings.enableSpreadGuard
        ControlRuleId.LATENCY_GUARD -> settings.enableLatencyGuard
        ControlRuleId.LOSS_LIMIT_GUARD -> settings.enableLossLimitGuard
        ControlRuleId.FAST_CONSENSUS_2FRAME -> settings.enableFastConsensus
        ControlRuleId.CANDLE_OPEN_TIMING -> settings.enableCandleOpenTiming
        ControlRuleId.A_PLUS_CONFLUENCE_80 -> settings.enableAPlusConfluence80
        ControlRuleId.MTF_M5_ALIGNMENT -> settings.enableMtfM5Alignment
        ControlRuleId.SPIKE_MOMENTUM_BOOST -> settings.enableSpikeMomentumBoost
    }
}
