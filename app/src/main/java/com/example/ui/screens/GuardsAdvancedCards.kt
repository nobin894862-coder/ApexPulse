package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Webhook
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.alerts.WebhookAlertDispatcher
import com.example.domain.ScannerSettings
import com.example.domain.StakeMode
import com.example.execution.risk.MoneyManagementEngine
import com.example.execution.risk.StakeCalculationInput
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
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartStakeCalculatorCard(
    settings: ScannerSettings,
    livePayoutPercent: Int?,
    consecutiveLosses: Int,
    consecutiveWins: Int,
    onUpdateStakeConfig: (
        mode: StakeMode?,
        balance: Double?,
        baseAmount: Double?,
        riskPercent: Double?,
        multiplier: Double?,
        maxSteps: Int?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val effectivePayout = livePayoutPercent ?: settings.minPayoutPercent
    var balanceText by remember(settings.stakeAccountBalance) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.stakeAccountBalance))
    }
    var baseStakeText by remember(settings.stakeBaseAmount) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.stakeBaseAmount))
    }
    var riskPctText by remember(settings.stakeRiskPercent) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.stakeRiskPercent))
    }
    var multText by remember(settings.martingaleMultiplier) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.martingaleMultiplier))
    }

    val calc = remember(
        settings.stakeMode,
        settings.stakeAccountBalance,
        settings.stakeBaseAmount,
        settings.stakeRiskPercent,
        effectivePayout,
        consecutiveLosses,
        consecutiveWins,
        settings.martingaleMultiplier,
        settings.martingaleMaxSteps
    ) {
        MoneyManagementEngine.calculate(
            StakeCalculationInput(
                mode = settings.stakeMode,
                balance = settings.stakeAccountBalance,
                baseStake = settings.stakeBaseAmount,
                riskPercent = settings.stakeRiskPercent,
                payoutPercent = effectivePayout,
                consecutiveLosses = consecutiveLosses,
                consecutiveWins = consecutiveWins,
                martingaleMultiplier = settings.martingaleMultiplier,
                maxSteps = settings.martingaleMaxSteps
            )
        )
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_stake_calculator_card"),
        borderColor = EmeraldBull.copy(alpha = 0.45f)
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
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = EmeraldBull,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = tr("স্মার্ট মার্টিনগেল ও কম্পাউন্ড স্টেক", "Smart Martingale & Compound Stake"),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "${tr("লাইভ পেআউট", "Live Payout")}: $effectivePayout% • W:$consecutiveWins / L:$consecutiveLosses",
                            style = MonoTextStyles.microMetric,
                            color = InkSecondary
                        )
                    }
                }
            }

            // Stake Mode Chips (Fixed / Compound % / Martingale / Anti-Martingale)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StakeMode.entries.forEach { mode ->
                    val selected = settings.stakeMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateStakeConfig(mode, null, null, null, null, null) },
                        label = {
                            Text(
                                text = tr(mode.labelBn, mode.labelEn),
                                style = MonoTextStyles.microMetric
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("stake_mode_${mode.name.lowercase()}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldBullDim,
                            selectedLabelColor = EmeraldBull,
                            containerColor = ObsidianSurfaceHigh,
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = ObsidianOutline,
                            selectedBorderColor = EmeraldBull
                        )
                    )
                }
            }

            // Result Hero Strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${tr("পরবর্তী প্রস্তাবিত স্টেক", "Next Suggested Stake")} (Step ${calc.stepIndex})",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Text(
                            text = "$${calc.nextStake.toPlainString()}",
                            style = MonoTextStyles.heroMetric.copy(fontWeight = FontWeight.Bold),
                            color = CyanPulse
                        )
                        Text(
                            text = "${tr("ব্যালেন্স ঝুঁকি", "Risk")}: ${String.format(Locale.US, "%.2f%%", calc.riskOfBalancePct)}",
                            style = MonoTextStyles.microMetric,
                            color = if (calc.riskOfBalancePct >= 10.0) AmberWarn else InkMuted
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = tr("জিতলে নিট লাভ", "Est. Win Profit"),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Text(
                            text = "+$${calc.expectedProfitOnWin.toPlainString()}",
                            style = MonoTextStyles.compactMetric.copy(fontWeight = FontWeight.Bold),
                            color = EmeraldBull
                        )
                        if (consecutiveLosses > 0) {
                            Text(
                                text = "${tr("রিকভারি স্টেক", "Recovery")}: $${calc.payoutRecoveryStake.toPlainString()}",
                                style = MonoTextStyles.microMetric,
                                color = AmberWarn
                            )
                        }
                    }
                }
            }

            if (calc.isCappedByMaxSteps || calc.isCappedByBalance) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = AmberWarnDim,
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (calc.isCappedByBalance) {
                            tr("সতর্কতা: স্টেক আপনার অ্যাকাউন্ট ব্যালেন্সের মধ্যে সীমাবদ্ধ করা হয়েছে।", "Warning: Stake capped to available balance ceiling.")
                        } else {
                            tr("সুরক্ষা: ম্যাক্স মার্টিনগেল ধাপ (${settings.martingaleMaxSteps}) সীমায় পৌঁছেছে।", "Protection: Max Martingale step (${settings.martingaleMaxSteps}) reached.")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberWarn,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { raw ->
                        balanceText = raw
                        raw.trim().toDoubleOrNull()?.let { v ->
                            if (v >= 1.0) onUpdateStakeConfig(null, v, null, null, null, null)
                        }
                    },
                    label = { Text(tr("ব্যালেন্স ($)", "Balance ($)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("stake_balance_input")
                )
                OutlinedTextField(
                    value = baseStakeText,
                    onValueChange = { raw ->
                        baseStakeText = raw
                        raw.trim().toDoubleOrNull()?.let { v ->
                            if (v >= 1.0) onUpdateStakeConfig(null, null, v, null, null, null)
                        }
                    },
                    label = { Text(tr("বেস স্টেক ($)", "Base Stake ($)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("stake_base_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = riskPctText,
                    onValueChange = { raw ->
                        riskPctText = raw
                        raw.trim().toDoubleOrNull()?.let { v ->
                            if (v in 0.25..25.0) onUpdateStakeConfig(null, null, null, v, null, null)
                        }
                    },
                    label = { Text(tr("কম্পাউন্ড রিস্ক %", "Compound Risk %")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = multText,
                    onValueChange = { raw ->
                        multText = raw
                        raw.trim().toDoubleOrNull()?.let { v ->
                            if (v in 1.2..4.0) onUpdateStakeConfig(null, null, null, null, v, null)
                        }
                    },
                    label = { Text(tr("গুণক (Mult)", "Multiplier")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Auto-sync payout-safe multiplier button
            OutlinedButton(
                onClick = {
                    val rec = MoneyManagementEngine.recommendedMartingaleMultiplier(effectivePayout)
                    multText = String.format(Locale.US, "%.2f", rec)
                    onUpdateStakeConfig(null, null, null, null, rec, null)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("auto_payout_multiplier_button"),
                border = BorderStroke(1.dp, ObsidianOutline)
            ) {
                Text(
                    text = tr(
                        "$effectivePayout% পেআউটের জন্য নিরাপদ গুণক সেট করুন",
                        "Set Payout-Optimal Multiplier ($effectivePayout%)"
                    ),
                    color = CyanPulse
                )
            }
        }
    }
}

@Composable
fun WebhookAlertDispatcherCard(
    settings: ScannerSettings,
    isTesting: Boolean,
    testStatus: String?,
    onUpdateWebhookConfig: (
        enabled: Boolean?,
        telegramBotToken: String?,
        telegramChatId: String?,
        customWebhookUrl: String?
    ) -> Unit,
    onSendTestWebhook: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tokenText by remember(settings.telegramBotToken) { mutableStateOf(settings.telegramBotToken) }
    var chatIdText by remember(settings.telegramChatId) { mutableStateOf(settings.telegramChatId) }
    var webhookUrlText by remember(settings.customWebhookUrl) { mutableStateOf(settings.customWebhookUrl) }
    val isConfigured = WebhookAlertDispatcher.isConfigured(settings)

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("webhook_dispatcher_card"),
        borderColor = if (settings.webhookEnabled && isConfigured) CyanPulse.copy(alpha = 0.55f) else ObsidianOutline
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Webhook,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = tr("টেলিগ্রাম ও ওয়েবহুক অ্যালার্ট", "Telegram & Webhook Dispatcher"),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = tr("কনফার্মড সিগন্যাল এলে রিমোট অ্যালার্ট (অটো-ট্রেড নয়)", "Remote alert on confirmed entries (Alert-only, no auto-trade)"),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
                Box(modifier = Modifier.padding(start = 6.dp)) {
                    Switch(
                        checked = settings.webhookEnabled,
                        onCheckedChange = { onUpdateWebhookConfig(it, null, null, null) },
                        modifier = Modifier.testTag("webhook_enable_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = InkOnAccent,
                            checkedTrackColor = CyanPulse
                        )
                    )
                }
            }

            OutlinedTextField(
                value = tokenText,
                onValueChange = {
                    tokenText = it
                    onUpdateWebhookConfig(null, it, null, null)
                },
                label = { Text(tr("Telegram Bot Token (ঐচ্ছিক)", "Telegram Bot Token (Optional)")) },
                placeholder = { Text("123456:ABC...") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("telegram_token_input")
            )

            OutlinedTextField(
                value = chatIdText,
                onValueChange = {
                    chatIdText = it
                    onUpdateWebhookConfig(null, null, it, null)
                },
                label = { Text(tr("Telegram Chat ID", "Telegram Chat ID")) },
                placeholder = { Text("-1001234567890") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("telegram_chat_id_input")
            )

            OutlinedTextField(
                value = webhookUrlText,
                onValueChange = {
                    webhookUrlText = it
                    onUpdateWebhookConfig(null, null, null, it)
                },
                label = { Text(tr("Discord / HTTPS Webhook URL (ঐচ্ছিক)", "Discord / HTTPS Webhook URL (Optional)")) },
                placeholder = { Text("https://discord.com/api/webhooks/...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_webhook_url_input")
            )

            Button(
                onClick = onSendTestWebhook,
                enabled = isConfigured && !isTesting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("test_webhook_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = InkOnAccent
                )
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = InkOnAccent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(tr("পাঠানো হচ্ছে...", "Sending..."))
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(tr("টেস্ট ওয়েবহুক অ্যালার্ট পাঠান", "Send Test Webhook Alert"))
                }
            }

            if (!testStatus.isNullOrBlank()) {
                val isOk = testStatus.startsWith("OK")
                val displayMsg = when {
                    testStatus == "NOT_CONFIGURED" -> tr("প্রথমে Telegram Token + Chat ID বা HTTPS Webhook URL দিন।", "Enter Telegram Token + Chat ID or HTTPS Webhook URL first.")
                    isOk -> tr("সফলভাবে পাঠানো হয়েছে: ${testStatus.removePrefix("OK:")}", "Dispatched successfully: ${testStatus.removePrefix("OK:")}")
                    else -> tr("ত্রুটি: ${testStatus.removePrefix("ERR:")}", "Error: ${testStatus.removePrefix("ERR:")}")
                }
                Text(
                    text = displayMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOk) EmeraldBull else CrimsonBear
                )
            }
        }
    }
}
