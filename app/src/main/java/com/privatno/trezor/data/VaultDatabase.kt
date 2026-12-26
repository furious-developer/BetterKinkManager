package com.privatno.trezor.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        AlbumEntity::class,
        MediaItemEntity::class,
        VideoBookmarkEntity::class,
        SextingNoteEntity::class,
        PartnerEntity::class,
        ShareLogEntity::class,
        BookmarkEntity::class,
        IntruderLogEntity::class,
        SextingSetEntity::class,
        SextingSetStepEntity::class,
        SextingSetSendLogEntity::class,
        KinkEntryEntity::class,
        CustomPromptEntity::class,
        SmartPlaylistEntity::class,
        AdultAccountEntity::class,
        SessionLogEntity::class,
        WishlistItemEntity::class,
        ChatArchiveEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun albumDao(): AlbumDao
    abstract fun mediaDao(): MediaDao
    abstract fun videoBookmarkDao(): VideoBookmarkDao
    abstract fun sextingNoteDao(): SextingNoteDao
    abstract fun partnerDao(): PartnerDao
    abstract fun shareLogDao(): ShareLogDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun intruderLogDao(): IntruderLogDao
    abstract fun sextingSetDao(): SextingSetDao
    abstract fun kinkDao(): KinkDao
    abstract fun customPromptDao(): CustomPromptDao
    abstract fun smartPlaylistDao(): SmartPlaylistDao
    abstract fun adultAccountDao(): AdultAccountDao
    abstract fun sessionLogDao(): SessionLogDao
    abstract fun wishlistDao(): WishlistDao
    abstract fun chatArchiveDao(): ChatArchiveDao

    companion object {
        @Volatile
        private var nativeLoaded = false

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sexting_sets` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sexting_set_steps` (
                        `id` TEXT NOT NULL,
                        `setId` TEXT NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `mediaItemId` TEXT,
                        `caption` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`setId`) REFERENCES `sexting_sets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sexting_set_steps_setId` ON `sexting_set_steps` (`setId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sexting_set_send_logs` (
                        `id` TEXT NOT NULL,
                        `setId` TEXT NOT NULL,
                        `partnerId` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `sentAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`setId`) REFERENCES `sexting_sets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`partnerId`) REFERENCES `partners`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sexting_set_send_logs_setId` ON `sexting_set_send_logs` (`setId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sexting_set_send_logs_partnerId` ON `sexting_set_send_logs` (`partnerId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `kink_entries` (
                        `id` TEXT NOT NULL,
                        `ownerId` TEXT NOT NULL,
                        `kinkName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_kink_entries_ownerId` ON `kink_entries` (`ownerId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_prompts` (
                        `id` TEXT NOT NULL,
                        `intensity` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `rating` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `storageLocation` TEXT NOT NULL DEFAULT 'INTERNAL'")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `externalDocUri` TEXT")
                db.execSQL("ALTER TABLE `partners` ADD COLUMN `microCode` TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_playlists` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `mediaTypeFilter` TEXT NOT NULL,
                        `requiredTag` TEXT NOT NULL,
                        `minDurationMin` INTEGER NOT NULL,
                        `minRating` INTEGER NOT NULL,
                        `onlyUnwatched` INTEGER NOT NULL,
                        `onlyNeverShared` INTEGER NOT NULL,
                        `onlyFavorites` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `adult_accounts` (
                        `id` TEXT NOT NULL,
                        `serviceName` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `email` TEXT NOT NULL,
                        `password` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `recoveryCodes` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `albums` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `albums` ADD COLUMN `isHidden` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `dHash` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `sexting_notes` ADD COLUMN `attachedMediaIdsCsv` TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_logs` (
                        `id` TEXT NOT NULL,
                        `partnerId` TEXT,
                        `title` TEXT NOT NULL,
                        `dateMs` INTEGER NOT NULL,
                        `rating` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `linkedMediaIdsCsv` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_logs_partnerId` ON `session_logs` (`partnerId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wishlist_items` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `price` TEXT NOT NULL,
                        `sizeInfo` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `partnerName` TEXT NOT NULL,
                        `purchased` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_archives` (
                        `id` TEXT NOT NULL,
                        `partnerId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `messagesJson` TEXT NOT NULL,
                        `messageCount` INTEGER NOT NULL,
                        `importedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`partnerId`) REFERENCES `partners`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_archives_partnerId` ON `chat_archives` (`partnerId`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `albums` ADD COLUMN `coverMediaId` TEXT")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `deletedAt` INTEGER")
            }
        }

        fun openEncrypted(
            context: Context,
            dbName: String,
            dbKeyBytes: ByteArray
        ): VaultDatabase {
            if (!nativeLoaded) {
                synchronized(this) {
                    if (!nativeLoaded) {
                        System.loadLibrary("sqlcipher")
                        nativeLoaded = true
                    }
                }
            }
            val factory = SupportOpenHelperFactory(dbKeyBytes)
            return Room.databaseBuilder(
                context.applicationContext,
                VaultDatabase::class.java,
                dbName
            )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
        }
    }
}
