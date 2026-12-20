package com.example.storage.recovery

import com.example.execution.guard.ExecutionGuard
import com.example.execution.model.OrderStatus
import com.example.execution.risk.RiskManager
import com.example.storage.backup.BackupManager
import com.example.storage.backup.BackupVerifyResult
import com.example.storage.dao.BotCheckpointDao
import com.example.storage.dao.TradeJournalDao
import com.example.storage.entity.BotCheckpointEntity
import java.math.BigDecimal

data class RecoverySnapshot(
    val checkpointLoaded: Boolean,
    val mode: String,
    val isKillSwitchActive: Boolean,
    val dailyRealizedPnl: String,
    val restoredIdempotencyKeys: Int,
    val lastSequenceId: Long,
    val backupVerified: Boolean,
    val backupStatus: String,
    val lastBackupChecksumPrefix: String?,
    val lastBackupAtUtcMs: Long?,
    val rotatedBackupCount: Int,
    val recoveredAtWallMs: Long
)

/**
 * Module 4 StateRecoveryCoordinator:
 * Restores checkpoint, UTC-bounded daily kill-switch status, and active clientOrderId
 * idempotency keys from SQLite (plus verifies atomic JSON backup integrity) on startup.
 */
class StateRecoveryCoordinator(
    private val checkpointDao: BotCheckpointDao,
    private val tradeJournalDao: TradeJournalDao,
    private val backupManager: BackupManager
) {
    suspend fun recover(
        executionGuard: ExecutionGuard,
        maxDailyLossPct: Double,
        nowWallMs: Long = System.currentTimeMillis()
    ): RecoverySnapshot {
        val checkpoint = checkpointDao.getCheckpoint()
        val idempotencyRows = tradeJournalDao.getIdempotencyKeys()

        // 1. Restore active clientOrderId idempotency keys into ExecutionGuard
        var restoredKeys = 0
        for (row in idempotencyRows) {
            val status = runCatching { OrderStatus.valueOf(row.status) }.getOrNull()
                ?: OrderStatus.PENDING
            executionGuard.recordStatus(row.clientOrderId, status)
            restoredKeys++
        }

        // 2. Restore UTC-aware kill-switch state (resets automatically if past 00:00 UTC)
        val riskManager = RiskManager(maxDailyLossPct)
        val currentUtcDay = riskManager.utcDayKey(nowWallMs).toLong()
        val effectiveKillSwitch: Boolean
        val effectiveDailyPnl: String
        if (checkpoint != null && checkpoint.utcDayEpoch == currentUtcDay) {
            effectiveKillSwitch = checkpoint.isKillSwitchActive
            effectiveDailyPnl = checkpoint.dailyRealizedPnl
        } else {
            effectiveKillSwitch = false
            effectiveDailyPnl = BigDecimal.ZERO.toPlainString()
            if (checkpoint != null && checkpoint.isKillSwitchActive) {
                // Persist automatic 00:00 UTC rollover reset
                checkpointDao.save(
                    checkpoint.copy(
                        isKillSwitchActive = false,
                        dailyRealizedPnl = effectiveDailyPnl,
                        utcDayEpoch = currentUtcDay,
                        updatedAtWallMs = nowWallMs
                    )
                )
            }
        }

        // 3. Validate latest atomic JSON backup integrity (never crashes on missing/corrupt)
        val verify = backupManager.verifyLatestBackup()
        val (verified, statusText, checksumPrefix, exportedAt) = when (verify) {
            is BackupVerifyResult.Valid -> Quad(
                true,
                "VERIFIED_SHA256",
                verify.envelope.sha256Checksum.take(12),
                verify.envelope.exportedAtUtcMs
            )
            is BackupVerifyResult.Invalid -> Quad(
                false,
                verify.reason,
                null,
                null
            )
        }

        return RecoverySnapshot(
            checkpointLoaded = checkpoint != null,
            mode = checkpoint?.mode ?: "PAPER",
            isKillSwitchActive = effectiveKillSwitch,
            dailyRealizedPnl = effectiveDailyPnl,
            restoredIdempotencyKeys = restoredKeys,
            lastSequenceId = checkpoint?.lastSequenceId ?: 0L,
            backupVerified = verified,
            backupStatus = statusText,
            lastBackupChecksumPrefix = checksumPrefix,
            lastBackupAtUtcMs = exportedAt,
            rotatedBackupCount = backupManager.listRotatedBackups().size,
            recoveredAtWallMs = nowWallMs
        )
    }

    suspend fun saveCheckpoint(
        mode: String,
        isKillSwitchActive: Boolean,
        dailyRealizedPnl: BigDecimal,
        lastSequenceId: Long,
        nowWallMs: Long = System.currentTimeMillis()
    ): BotCheckpointEntity {
        val utcDay = RiskManager().utcDayKey(nowWallMs).toLong()
        val entity = BotCheckpointEntity(
            id = 1,
            mode = mode,
            isKillSwitchActive = isKillSwitchActive,
            dailyRealizedPnl = dailyRealizedPnl.toPlainString(),
            utcDayEpoch = utcDay,
            lastSequenceId = lastSequenceId,
            updatedAtWallMs = nowWallMs
        )
        checkpointDao.save(entity)
        return entity
    }

    suspend fun restoreFromBackupFile(verifyResult: BackupVerifyResult.Valid): Int {
        verifyResult.checkpoint?.let { checkpointDao.save(it) }
        if (verifyResult.journal.isNotEmpty()) {
            tradeJournalDao.upsertBatchTransactional(verifyResult.journal)
        }
        return verifyResult.journal.size
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
