package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.ApexDatabase
import com.example.storage.recovery.RecoverySnapshot
import com.example.ui.components.ObsidianCard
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
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun StorageBackupRecoveryCard(
    recovery: RecoverySnapshot?,
    candleCount: Int,
    journalCount: Int,
    isBusy: Boolean,
    statusMessage: String?,
    onCreateBackup: () -> Unit,
    onVerifyAndRestore: () -> Unit,
    onExportBackupJson: () -> Unit
) {
    val utcFmt = remember {
        SimpleDateFormat("dd MMM HH:mm 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    ObsidianCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (recovery?.backupVerified == true) EmeraldBull.copy(alpha = 0.45f) else ObsidianOutline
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
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "ব্যাকআপ, রিকভারি ও অডিট (Module 4)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = EmeraldBullDim,
                    border = BorderStroke(1.dp, EmeraldBull.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "WAL • v${ApexDatabase.SCHEMA_VERSION}",
                        style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldBull,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Integrity & Hardening badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AuditBadge(label = "No Destructive Mig", color = EmeraldBull, modifier = Modifier.weight(1f))
                AuditBadge(label = "Secrets Scrubbed", color = CyanPulse, modifier = Modifier.weight(1f))
                AuditBadge(
                    label = "Rotated ${recovery?.rotatedBackupCount ?: 0}/7",
                    color = if ((recovery?.rotatedBackupCount ?: 0) > 0) EmeraldBull else AmberWarn,
                    modifier = Modifier.weight(1f)
                )
            }

            // Metrics summary grid
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, ObsidianOutline)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Closed Candles (String)", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        Text("$candleCount", style = MonoTextStyles.microMetric, color = CyanPulse)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Trade Journal Rows", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        Text("$journalCount", style = MonoTextStyles.microMetric, color = CyanPulse)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Restored Idempotency Keys", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        Text("${recovery?.restoredIdempotencyKeys ?: 0}", style = MonoTextStyles.microMetric, color = EmeraldBull)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Checkpoint Kill-Switch", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        val halted = recovery?.isKillSwitchActive == true
                        Text(
                            text = if (halted) "HALTED" else "READY",
                            style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                            color = if (halted) CrimsonBear else EmeraldBull
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Last Backup (SHA-256)", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        Text(
                            text = recovery?.let { r ->
                                if (r.backupVerified && r.lastBackupChecksumPrefix != null) {
                                    "${r.lastBackupChecksumPrefix}..."
                                } else {
                                    r.backupStatus
                                }
                            } ?: "NONE",
                            style = MonoTextStyles.microMetric,
                            color = if (recovery?.backupVerified == true) EmeraldBull else AmberWarn
                        )
                    }
                    recovery?.lastBackupAtUtcMs?.let { ts ->
                        Text(
                            text = "Exported: ${utcFmt.format(Date(ts))}",
                            style = MonoTextStyles.microMetric,
                            color = InkMuted
                        )
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                val isErr = statusMessage.contains("ব্যর্থ")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = if (isErr) AmberWarnDim else CyanPulseDim,
                    border = BorderStroke(1.dp, (if (isErr) AmberWarn else CyanPulse).copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = if (isErr) AmberWarn else CyanPulse,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isErr) AmberWarn else CyanPulse
                        )
                    }
                }
            }

            // Action buttons (all >= 48.dp touch target)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onCreateBackup,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_atomic_backup_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = InkOnAccent
                    )
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = InkOnAccent
                        )
                    } else {
                        Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ব্যাকআপ", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onVerifyAndRestore,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("verify_restore_backup_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldBull.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, tint = EmeraldBull, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("যাচাই/রিস্টোর", color = EmeraldBull, maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = onExportBackupJson,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("export_backup_json_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ObsidianOutline)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("JSON ব্যাকআপ এক্সপোর্ট (SAF)", color = CyanPulse, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AuditBadge(
    label: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = MonoTextStyles.microMetric,
            color = color,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
        )
    }
}
