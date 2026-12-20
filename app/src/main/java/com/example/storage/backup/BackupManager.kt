package com.example.storage.backup

import com.example.data.local.ApexDatabase
import com.example.storage.entity.BackupEnvelope
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.TradeJournalEntity
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

sealed class BackupVerifyResult {
    data class Valid(
        val envelope: BackupEnvelope,
        val checkpoint: BotCheckpointEntity?,
        val journal: List<TradeJournalEntity>,
        val sourceName: String
    ) : BackupVerifyResult()

    data class Invalid(val reason: String) : BackupVerifyResult()
}

data class BackupWriteSummary(
    val latestFile: File,
    val archiveFile: File,
    val envelope: BackupEnvelope,
    val retainedCount: Int
)

/**
 * Module 4 Atomic Backup Manager:
 * 1. Serializes checkpoint + trade journal JSON with explicit secret stripping.
 * 2. Computes SHA-256 integrity checksum and wraps in versioned BackupEnvelope.
 * 3. Writes to backup.tmp -> fd.sync() -> atomic rename to backup_latest.json.
 * 4. Maintains 7-file rotated backup history and purges older files.
 */
class BackupManager(
    private val backupDir: File,
    private val schemaVersion: Int = ApexDatabase.SCHEMA_VERSION,
    private val maxRetainedBackups: Int = MAX_ROTATED_BACKUPS
) {
    companion object {
        const val LATEST_FILE_NAME = "backup_latest.json"
        const val TEMP_FILE_NAME = "backup.tmp"
        const val MAX_ROTATED_BACKUPS = 7
        private const val ARCHIVE_DIR_NAME = "rotated"
        private const val ARCHIVE_PREFIX = "backup_"
        private const val ARCHIVE_SUFFIX = ".json"

        fun sha256Hex(content: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(content.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                hex.append("0123456789abcdef"[v ushr 4])
                hex.append("0123456789abcdef"[v and 0x0F])
            }
            return hex.toString()
        }
    }

    private val archiveDir: File get() = File(backupDir, ARCHIVE_DIR_NAME)

    fun latestBackupFile(): File = File(backupDir, LATEST_FILE_NAME)

    fun listRotatedBackups(): List<File> {
        if (!archiveDir.exists()) return emptyList()
        return archiveDir.listFiles { f ->
            f.isFile && f.name.startsWith(ARCHIVE_PREFIX) && f.name.endsWith(ARCHIVE_SUFFIX)
        }?.sortedByDescending { it.name } ?: emptyList()
    }

    fun createEnvelope(
        checkpoint: BotCheckpointEntity?,
        journal: List<TradeJournalEntity>,
        exportedAtUtcMs: Long = System.currentTimeMillis(),
        extraNotes: List<String> = emptyList()
    ): BackupEnvelope {
        val sanitizedPayload = BackupJsonCodec.encodePayload(
            checkpoint = checkpoint,
            journal = journal,
            extraNotes = extraNotes
        )
        val checksum = sha256Hex(sanitizedPayload)
        return BackupEnvelope(
            schemaVersion = schemaVersion,
            exportedAtUtcMs = exportedAtUtcMs,
            sha256Checksum = checksum,
            tradeCount = journal.size,
            payloadJson = sanitizedPayload
        )
    }

    fun writeAtomicBackup(
        checkpoint: BotCheckpointEntity?,
        journal: List<TradeJournalEntity>,
        exportedAtUtcMs: Long = System.currentTimeMillis(),
        extraNotes: List<String> = emptyList()
    ): BackupWriteSummary {
        if (!backupDir.exists()) backupDir.mkdirs()
        if (!archiveDir.exists()) archiveDir.mkdirs()

        val envelope = createEnvelope(checkpoint, journal, exportedAtUtcMs, extraNotes)
        val encoded = BackupJsonCodec.encodeEnvelope(envelope)
        val bytes = encoded.toByteArray(Charsets.UTF_8)

        // Step 1: Write backup_latest.json atomically via backup.tmp -> fd.sync() -> rename
        val latestFile = latestBackupFile()
        atomicWriteBytes(target = latestFile, tempFile = File(backupDir, TEMP_FILE_NAME), bytes = bytes)

        // Step 2: Write rotated archive copy atomically & purge beyond maxRetainedBackups (7)
        val archiveName = "${ARCHIVE_PREFIX}${exportedAtUtcMs}_${System.nanoTime() and 0xFFFF}$ARCHIVE_SUFFIX"
        val archiveFile = File(archiveDir, archiveName)
        val archiveTmp = File(archiveDir, "$archiveName.tmp")
        atomicWriteBytes(target = archiveFile, tempFile = archiveTmp, bytes = bytes)

        rotateBackups()
        return BackupWriteSummary(
            latestFile = latestFile,
            archiveFile = archiveFile,
            envelope = envelope,
            retainedCount = listRotatedBackups().size
        )
    }

    fun serializeForExternalExport(
        checkpoint: BotCheckpointEntity?,
        journal: List<TradeJournalEntity>,
        exportedAtUtcMs: Long = System.currentTimeMillis()
    ): String {
        val env = createEnvelope(checkpoint, journal, exportedAtUtcMs)
        return BackupJsonCodec.encodeEnvelope(env)
    }

    fun verifyLatestBackup(): BackupVerifyResult {
        return verifyFile(latestBackupFile())
    }

    fun verifyFile(file: File): BackupVerifyResult {
        if (!file.exists() || !file.isFile) {
            return BackupVerifyResult.Invalid("BACKUP_NOT_FOUND")
        }
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            ?: return BackupVerifyResult.Invalid("BACKUP_READ_FAILED")
        return verifyRawJson(raw, sourceName = file.name)
    }

    fun verifyRawJson(raw: String, sourceName: String = "external"): BackupVerifyResult {
        val envelope = BackupJsonCodec.decodeEnvelope(raw)
            ?: return BackupVerifyResult.Invalid("MALFORMED_ENVELOPE")

        if (envelope.schemaVersion != schemaVersion) {
            return BackupVerifyResult.Invalid("SCHEMA_MISMATCH_${envelope.schemaVersion}_EXPECTED_$schemaVersion")
        }

        val recomputed = sha256Hex(envelope.payloadJson)
        if (!recomputed.equals(envelope.sha256Checksum, ignoreCase = true)) {
            return BackupVerifyResult.Invalid("SHA256_CHECKSUM_MISMATCH")
        }

        val checkpoint = BackupJsonCodec.decodeCheckpoint(envelope.payloadJson)
        val journal = BackupJsonCodec.decodeTradeJournal(envelope.payloadJson)
        return BackupVerifyResult.Valid(
            envelope = envelope,
            checkpoint = checkpoint,
            journal = journal,
            sourceName = sourceName
        )
    }

    private fun rotateBackups() {
        val all = listRotatedBackups()
        if (all.size <= maxRetainedBackups) return
        all.drop(maxRetainedBackups).forEach { old ->
            runCatching { old.delete() }
        }
    }

    private fun atomicWriteBytes(target: File, tempFile: File, bytes: ByteArray) {
        if (tempFile.exists()) tempFile.delete()
        FileOutputStream(tempFile).use { fos ->
            fos.write(bytes)
            fos.flush()
            fos.fd.sync()
        }
        if (target.exists() && !target.delete()) {
            // Best-effort overwrite fallback if filesystem forbids deleting before rename
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
            return
        }
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }
    }
}
