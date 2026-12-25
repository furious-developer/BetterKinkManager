package com.privatno.trezor.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
        IntruderLogEntity::class
    ],
    version = 1,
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

    companion object {
        @Volatile
        private var nativeLoaded = false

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
                .build()
        }
    }
}
