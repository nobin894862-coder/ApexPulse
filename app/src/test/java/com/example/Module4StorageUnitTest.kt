package com.example

import com.example.data.local.ApexDatabase
import com.example.execution.guard.ExecutionGuard
import com.example.execution.model.OrderRequest
import com.example.execution.model.OrderSide
import com.example.execution.model.OrderStatus
import com.example.execution.model.OrderType
import com.example.execution.risk.RiskManager
import com.example.storage.backup.BackupJsonCodec
import com.example.storage.backup.BackupManager
import com.example.storage.backup.BackupVerifyResult
import com.example.storage.dao.BotCheckpointDao
import com.example.storage.dao.OrderIdempotencyRow
import com.example.storage.dao.TradeJournalDao
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.TradeJournalEntity
import com.example.storage.pipeline.AsyncAuditWriter
import com.example.storage.recovery.StateRecoveryCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone

class Module4StorageUnitTest {

    private fun sampleCheckpoint(
        utcDayEpoch: Long,
        halted: Boolean = true,
        pnl: String = "-310.50",
        seq: Long = 42L
    ) = BotCheckpointEntity(
        id = 1,
        mode = "PAPER",
        isKillSwitchActive = halted,
        dailyRealizedPnl = pnl,
        utcDayEpoch = utcDayEpoch,
        lastSequenceId = seq,
        updatedAtWallMs = 1_700_000_000_000L
    )

    private fun sampleJournal(id: String = "ord-m4-1") = TradeJournalEntity(
        clientOrderId = id,
        signalId = "sig-99",
        symbol = "EUR/USD",
        side = "BUY",
        status = "FILLED",
        requestedQty = "100.0000",
        filledQty = "62.5000",
        avgFillPrice = "1.08425",
        feePaid = "0.0271",
        realizedPnl = "12.4500",
        createdAtWallMs = 1_700_000_000_000L,
        updatedAtWallMs = 1_700_000_001_000L
    )

    @Test
    fun asyncAuditWriterFlushesByBatchSizeAndTimeoutAndNeverBlocks() = runBlocking {
        val batches = mutableListOf<List<Int>>()
        val writer = AsyncAuditWriter<Int>(
            capacity = 8,
            batchSize = 4,
            flushIntervalMs = 80L,
            persistBatch = { batch -> batches.add(batch) }
        )

        val job = launch { writer.runFlushLoop() }

        // Push 6 items: first 4 flush immediately as batch, remaining 2 flush via timeout
        for (i in 1..6) {
            assertTrue(writer.tryEnqueue(i))
        }
        delay(220L)
        job.cancel()

        assertEquals(6L, writer.flushedCount)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), batches.flatten())
        assertTrue("Expected at least 2 flushed batches (size + timeout)", batches.size >= 2)
    }

    @Test
    fun asyncAuditWriterDropOldestNeverStallsWhenFull() = runBlocking {
        val writer = AsyncAuditWriter<Int>(
            capacity = 4,
            batchSize = 4,
            flushIntervalMs = 500L,
            persistBatch = {}
        )
        // Flood buffer beyond capacity without a consumer running
        for (i in 1..20) {
            assertTrue(writer.tryEnqueue(i))
        }
        writer.flushRemaining()
        assertEquals(4L, writer.flushedCount)
    }

    @Test
    fun backupManagerAtomicWriteChecksumVerificationAndTamperRejection() {
        val dir = Files.createTempDirectory("apex_backup_test").toFile()
        try {
            val manager = BackupManager(dir, schemaVersion = ApexDatabase.SCHEMA_VERSION, maxRetainedBackups = 7)
            val cp = sampleCheckpoint(utcDayEpoch = 2026354L, halted = false, pnl = "25.00")
            val journal = listOf(sampleJournal("cid-a"), sampleJournal("cid-b"))

            val summary = manager.writeAtomicBackup(cp, journal, exportedAtUtcMs = 1_700_000_000_000L)
            assertTrue(summary.latestFile.exists())
            assertFalse("Temp file must not linger after atomic rename", File(dir, BackupManager.TEMP_FILE_NAME).exists())

            val verifyOk = manager.verifyLatestBackup()
            assertTrue(verifyOk is BackupVerifyResult.Valid)
            val valid = verifyOk as BackupVerifyResult.Valid
            assertEquals(2, valid.journal.size)
            assertEquals("62.5000", valid.journal.first().filledQty)
            assertEquals("25.00", valid.checkpoint?.dailyRealizedPnl)

            // Tamper with payloadJson inside backup_latest.json -> SHA-256 check MUST fail
            val tampered = summary.latestFile.readText(Charsets.UTF_8).replace("25.00", "999999.00")
            summary.latestFile.writeText(tampered, Charsets.UTF_8)
            val verifyTampered = manager.verifyLatestBackup()
            assertTrue(verifyTampered is BackupVerifyResult.Invalid)
            assertEquals("SHA256_CHECKSUM_MISMATCH", (verifyTampered as BackupVerifyResult.Invalid).reason)

            // Mismatched schema version MUST fail
            val wrongSchemaEnv = BackupJsonCodec.encodeEnvelope(
                summary.envelope.copy(schemaVersion = 99)
            )
            val wrongSchemaRes = manager.verifyRawJson(wrongSchemaEnv)
            assertTrue(wrongSchemaRes is BackupVerifyResult.Invalid)
            assertTrue((wrongSchemaRes as BackupVerifyResult.Invalid).reason.startsWith("SCHEMA_MISMATCH"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backupManagerEnforces7FileRotationAndSanitizesSecrets() {
        val dir = Files.createTempDirectory("apex_rotation_test").toFile()
        try {
            val manager = BackupManager(dir, maxRetainedBackups = 7)
            val baseTs = 1_700_000_000_000L
            for (i in 1..10) {
                manager.writeAtomicBackup(
                    checkpoint = sampleCheckpoint(2026354L, halted = false, seq = i.toLong()),
                    journal = listOf(sampleJournal("ord-$i")),
                    exportedAtUtcMs = baseTs + i * 1_000L
                )
            }
            assertEquals(7, manager.listRotatedBackups().size)

            // Verify secret sanitizer strips API keys, bearer tokens, and raw keys
            val leakyJson = """{"symbol":"EUR/USD","apiKey":"AIzaSySecretKey12345678901234567","note":"Bearer abc.def.ghi"}"""
            val scrubbed = BackupJsonCodec.sanitizeSecrets(leakyJson)
            assertFalse(scrubbed.contains("AIzaSySecretKey"))
            assertFalse(scrubbed.contains("abc.def.ghi"))
            assertTrue(scrubbed.contains("[REDACTED]"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stateRecoveryCoordinatorRestoresIdempotencyAndResetsKillSwitchAtUtcMidnight() = runBlocking {
        val dir = Files.createTempDirectory("apex_recovery_test").toFile()
        try {
            val day1Ms = utcEpochMs(2026, Calendar.DECEMBER, 20, 23, 55)
            val day2Ms = utcEpochMs(2026, Calendar.DECEMBER, 21, 0, 5)
            val day1Key = RiskManager().utcDayKey(day1Ms).toLong()

            val fakeCpDao = FakeCheckpointDao(sampleCheckpoint(utcDayEpoch = day1Key, halted = true, pnl = "-320.00"))
            val fakeJournalDao = FakeTradeJournalDao(listOf(sampleJournal("recover-cid-1")))
            val bm = BackupManager(dir)
            bm.writeAtomicBackup(fakeCpDao.current, fakeJournalDao.rows, exportedAtUtcMs = day1Ms)

            val coordinator = StateRecoveryCoordinator(fakeCpDao, fakeJournalDao, bm)

            // Same UTC day: kill-switch stays active and idempotency key restored
            val guard1 = ExecutionGuard(nowWallMs = { day1Ms + 1000L })
            val snap1 = coordinator.recover(guard1, maxDailyLossPct = 0.03, nowWallMs = day1Ms + 1000L)
            assertTrue(snap1.checkpointLoaded)
            assertTrue(snap1.isKillSwitchActive)
            assertEquals("-320.00", snap1.dailyRealizedPnl)
            assertEquals(1, snap1.restoredIdempotencyKeys)
            assertTrue(snap1.backupVerified)

            // Re-submitting restored clientOrderId MUST be rejected as duplicate!
            val dupReason = guard1.preTradeCheck(
                OrderRequest(
                    clientOrderId = "recover-cid-1",
                    signalId = "sig-99",
                    symbol = "EUR/USD",
                    side = OrderSide.BUY,
                    type = OrderType.MARKET,
                    quantity = BigDecimal("10"),
                    stopLoss = BigDecimal("1.08"),
                    takeProfit = BigDecimal("1.09"),
                    signalExpiresAtWallMs = day1Ms + 10_000L,
                    createdAtWallMs = day1Ms + 900L
                ),
                latestTickAgeMs = 100L
            )
            assertEquals("DUPLICATE_CLIENT_ORDER_ID", dupReason)

            // Next UTC day (past 00:00 UTC): kill-switch automatically resets to READY & 0
            val guard2 = ExecutionGuard(nowWallMs = { day2Ms })
            val snap2 = coordinator.recover(guard2, maxDailyLossPct = 0.03, nowWallMs = day2Ms)
            assertFalse(snap2.isKillSwitchActive)
            assertEquals("0", snap2.dailyRealizedPnl)
            assertEquals(OrderStatus.FILLED, guard2.getStatus("recover-cid-1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun migration2To3CreatesAllTablesAndCompositeIndices() {
        val executedSql = mutableListOf<String>()
        val dbProxy = java.lang.reflect.Proxy.newProxyInstance(
            androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
                executedSql.add(args[0] as String)
                null
            } else {
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }
        } as androidx.sqlite.db.SupportSQLiteDatabase

        ApexDatabase.MIGRATION_2_3.migrate(dbProxy)

        val joined = executedSql.joinToString("\n")
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `candles`"))
        assertTrue(joined.contains("index_candles_symbol_timeframeMs_closeTimeMs"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `trade_journal`"))
        assertTrue(joined.contains("index_trade_journal_symbol_createdAtWallMs"))
        assertTrue(joined.contains("index_trade_journal_signalId"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `bot_checkpoint`"))
    }

    private fun utcEpochMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private class FakeCheckpointDao(var current: BotCheckpointEntity?) : BotCheckpointDao {
        private val flow = MutableStateFlow(current)
        override suspend fun save(checkpoint: BotCheckpointEntity) {
            current = checkpoint
            flow.value = checkpoint
        }
        override suspend fun getCheckpoint(): BotCheckpointEntity? = current
        override fun observeCheckpoint(): Flow<BotCheckpointEntity?> = flow
    }

    private class FakeTradeJournalDao(initial: List<TradeJournalEntity>) : TradeJournalDao {
        val rows = initial.toMutableList()
        private val countFlow = MutableStateFlow(rows.size)
        override suspend fun upsert(entry: TradeJournalEntity) {
            rows.removeAll { it.clientOrderId == entry.clientOrderId }
            rows.add(entry)
            countFlow.value = rows.size
        }
        override suspend fun upsertAll(entries: List<TradeJournalEntity>) {
            entries.forEach { upsert(it) }
        }
        override suspend fun upsertBatchTransactional(entries: List<TradeJournalEntity>) {
            upsertAll(entries)
        }
        override suspend fun getAllDesc(): List<TradeJournalEntity> = rows.sortedByDescending { it.createdAtWallMs }
        override suspend fun getAllAsc(): List<TradeJournalEntity> = rows.sortedBy { it.createdAtWallMs }
        override suspend fun getIdempotencyKeys(): List<OrderIdempotencyRow> =
            rows.map { OrderIdempotencyRow(it.clientOrderId, it.status) }
        override fun observeCount(): Flow<Int> = countFlow
    }
}
