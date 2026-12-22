package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.storage.dao.BotCheckpointDao
import com.example.storage.dao.CandleDao
import com.example.storage.dao.TradeJournalDao
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.CandleEntity
import com.example.storage.entity.TradeJournalEntity

@Database(
    entities = [
        TradeResultEntity::class,
        RecordedTickEntity::class,
        OcrErrorLogEntity::class,
        FilterAuditLogEntity::class,
        CandleEntity::class,
        TradeJournalEntity::class,
        BotCheckpointEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class ApexDatabase : RoomDatabase() {
    abstract fun tradeResultDao(): TradeResultDao
    abstract fun recordedTickDao(): RecordedTickDao
    abstract fun ocrErrorLogDao(): OcrErrorLogDao
    abstract fun filterAuditLogDao(): FilterAuditLogDao
    abstract fun candleDao(): CandleDao
    abstract fun tradeJournalDao(): TradeJournalDao
    abstract fun botCheckpointDao(): BotCheckpointDao

    companion object {
        const val SCHEMA_VERSION = 4

        @Volatile
        private var INSTANCE: ApexDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `filter_audit_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `code` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `inferenceMs` REAL NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `candles` (
                        `symbol` TEXT NOT NULL,
                        `timeframeMs` INTEGER NOT NULL,
                        `openTimeMs` INTEGER NOT NULL,
                        `closeTimeMs` INTEGER NOT NULL,
                        `open` TEXT NOT NULL,
                        `high` TEXT NOT NULL,
                        `low` TEXT NOT NULL,
                        `close` TEXT NOT NULL,
                        `volume` TEXT NOT NULL,
                        PRIMARY KEY(`symbol`, `timeframeMs`, `openTimeMs`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_candles_symbol_timeframeMs_closeTimeMs` " +
                        "ON `candles` (`symbol`, `timeframeMs`, `closeTimeMs`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trade_journal` (
                        `clientOrderId` TEXT NOT NULL,
                        `signalId` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `side` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `requestedQty` TEXT NOT NULL,
                        `filledQty` TEXT NOT NULL,
                        `avgFillPrice` TEXT,
                        `feePaid` TEXT NOT NULL,
                        `realizedPnl` TEXT NOT NULL,
                        `createdAtWallMs` INTEGER NOT NULL,
                        `updatedAtWallMs` INTEGER NOT NULL,
                        PRIMARY KEY(`clientOrderId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_trade_journal_symbol_createdAtWallMs` " +
                        "ON `trade_journal` (`symbol`, `createdAtWallMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_trade_journal_signalId` " +
                        "ON `trade_journal` (`signalId`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bot_checkpoint` (
                        `id` INTEGER NOT NULL,
                        `mode` TEXT NOT NULL,
                        `isKillSwitchActive` INTEGER NOT NULL,
                        `dailyRealizedPnl` TEXT NOT NULL,
                        `utcDayEpoch` INTEGER NOT NULL,
                        `lastSequenceId` INTEGER NOT NULL,
                        `updatedAtWallMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `trade_results` ADD COLUMN `obsMode` TEXT NOT NULL DEFAULT 'OFF'"
                )
            }
        }

        fun getInstance(context: Context): ApexDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ApexDatabase::class.java,
                    "apexpulse_local.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
