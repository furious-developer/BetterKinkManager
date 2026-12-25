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
        CustomPromptEntity::class
    ],
    version = 2,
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
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
