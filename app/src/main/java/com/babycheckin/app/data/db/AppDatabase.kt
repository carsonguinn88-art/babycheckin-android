package com.babycheckin.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppSettingsEntity::class,
        CheckinEntity::class,
        SpaceEntity::class,
        CategoryEntity::class,
        ChannelEntity::class,
        TxnEntity::class,
        PendingOpEntity::class,
        SyncCursorEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun checkinDao(): CheckinDao
    abstract fun spaceDao(): SpaceDao
    abstract fun categoryDao(): CategoryDao
    abstract fun channelDao(): ChannelDao
    abstract fun txnDao(): TxnDao
    abstract fun syncDao(): SyncDao

    companion object {
        private const val DB_NAME = "babycheckin.db"

        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE checkins ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE checkins ADD COLUMN spaceId TEXT NOT NULL DEFAULT 'family'")
                db.execSQL("ALTER TABLE checkins ADD COLUMN version INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE checkins ADD COLUMN deletedAtMillis INTEGER")
                db.execSQL("ALTER TABLE checkins ADD COLUMN serverSeq INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE checkins SET uuid = lower(hex(randomblob(16))) WHERE uuid = ''",
                )

                db.execSQL("ALTER TABLE app_settings ADD COLUMN serverUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN authToken TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN memberId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN memberName TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN activeSpaceId TEXT NOT NULL DEFAULT 'family'",
                )
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN lastSyncAtMillis INTEGER NOT NULL DEFAULT 0",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spaces` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `ownerMemberId` INTEGER,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `uuid` TEXT NOT NULL,
                        `serverId` INTEGER,
                        `spaceId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `sort` INTEGER NOT NULL,
                        `archived` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `deletedAtMillis` INTEGER,
                        `version` INTEGER NOT NULL,
                        `serverSeq` INTEGER NOT NULL,
                        PRIMARY KEY(`uuid`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_categories_spaceId_type_sort` " +
                        "ON `categories` (`spaceId`, `type`, `sort`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channels` (
                        `id` INTEGER NOT NULL,
                        `code` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `inStats` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `sort` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `txns` (
                        `uuid` TEXT NOT NULL,
                        `serverId` INTEGER,
                        `spaceId` TEXT NOT NULL,
                        `memberId` INTEGER NOT NULL,
                        `memberName` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `categoryUuid` TEXT NOT NULL,
                        `categoryServerId` INTEGER,
                        `categoryName` TEXT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `channelCode` TEXT NOT NULL,
                        `channelName` TEXT NOT NULL,
                        `channelInStats` INTEGER NOT NULL,
                        `occurredAtMillis` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `deletedAtMillis` INTEGER,
                        `version` INTEGER NOT NULL,
                        `serverSeq` INTEGER NOT NULL,
                        `hasConflict` INTEGER NOT NULL,
                        `conflictNote` TEXT NOT NULL,
                        PRIMARY KEY(`uuid`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_txns_spaceId_occurredAtMillis` " +
                        "ON `txns` (`spaceId`, `occurredAtMillis`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_ops` (
                        `clientOpId` TEXT NOT NULL,
                        `spaceId` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityUuid` TEXT NOT NULL,
                        `op` TEXT NOT NULL,
                        `baseVersion` INTEGER NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        PRIMARY KEY(`clientOpId`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_cursors` (
                        `spaceId` TEXT NOT NULL,
                        `lastSeq` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`spaceId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
