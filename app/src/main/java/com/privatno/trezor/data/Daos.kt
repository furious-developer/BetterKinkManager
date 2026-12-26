package com.privatno.trezor.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {
    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL AND type != 'AUDIO' ORDER BY createdAt DESC")
    fun observeVisualMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL AND type = 'VIDEO' ORDER BY createdAt DESC")
    fun observeVideos(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL AND type = 'AUDIO' ORDER BY createdAt DESC")
    fun observeAudio(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    suspend fun getTrashedSnapshot(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items ORDER BY createdAt DESC")
    suspend fun getAllIncludingTrashedSnapshot(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE contentHash = :hash AND contentHash != '' AND deletedAt IS NULL LIMIT 1")
    suspend fun findByHash(hash: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE contentHash = :hash AND contentHash != '' LIMIT 1")
    suspend fun findByHashIncludingTrash(hash: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL AND type = 'VIDEO' ORDER BY RANDOM() LIMIT 1")
    suspend fun getRandomVideo(): MediaItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MediaItemEntity)

    @Update
    suspend fun update(item: MediaItemEntity)

    @Query("UPDATE media_items SET isFavorite = :favorite WHERE id = :id")
    suspend fun updateFavorite(id: String, favorite: Boolean)

    @Query("UPDATE media_items SET albumId = :albumId WHERE id = :id")
    suspend fun updateAlbum(id: String, albumId: String?)

    @Query("UPDATE media_items SET title = :title, tagsCsv = :tagsCsv, notes = :notes WHERE id = :id")
    suspend fun updateMetadata(id: String, title: String, tagsCsv: String, notes: String)

    @Query("UPDATE media_items SET lastPositionMs = :positionMs WHERE id = :id")
    suspend fun updatePlaybackPosition(id: String, positionMs: Long)

    @Query("UPDATE media_items SET playCount = playCount + 1 WHERE id = :id")
    suspend fun incrementPlayCount(id: String)

    @Query("UPDATE media_items SET encryptedThumbName = :thumbName WHERE id = :id")
    suspend fun updateThumbnail(id: String, thumbName: String?)

    @Query("UPDATE media_items SET rating = :rating WHERE id = :id")
    suspend fun updateRating(id: String, rating: Int)

    @Query("UPDATE media_items SET storageLocation = :location, externalDocUri = :docUri WHERE id = :id")
    suspend fun updateStorageLocation(id: String, location: String, docUri: String?)

    @Query("UPDATE media_items SET dHash = :dHash WHERE id = :id")
    suspend fun updateDHash(id: String, dHash: Long)

    @Query("UPDATE media_items SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Long)

    @Query("UPDATE media_items SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreFromTrash(id: String)

    @Query("SELECT * FROM media_items WHERE deletedAt IS NULL AND type = 'VIDEO' AND lastPositionMs > 3000 ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLastWatchedVideo(): MediaItemEntity?

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM media_items")
    suspend fun deleteAll()
}

@Dao
interface VideoBookmarkDao {
    @Query("SELECT * FROM video_bookmarks WHERE mediaItemId = :mediaItemId ORDER BY positionMs ASC")
    fun observeForMedia(mediaItemId: String): Flow<List<VideoBookmarkEntity>>

    @Query("SELECT * FROM video_bookmarks ORDER BY positionMs ASC")
    suspend fun getAllSnapshot(): List<VideoBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: VideoBookmarkEntity)

    @Query("DELETE FROM video_bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM video_bookmarks")
    suspend fun deleteAll()
}

@Dao
interface AlbumDao {
    @Query("SELECT * FROM albums ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<AlbumEntity>

    @Query("SELECT * FROM albums WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): AlbumEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(album: AlbumEntity)

    @Query("UPDATE albums SET isLocked = :locked WHERE id = :id")
    suspend fun updateLocked(id: String, locked: Boolean)

    @Query("UPDATE albums SET isHidden = :hidden WHERE id = :id")
    suspend fun updateHidden(id: String, hidden: Boolean)

    @Query("UPDATE albums SET coverMediaId = :coverMediaId WHERE id = :id")
    suspend fun updateCover(id: String, coverMediaId: String?)

    @Query("DELETE FROM albums WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM albums")
    suspend fun deleteAll()
}

@Dao
interface SextingNoteDao {
    @Query("SELECT * FROM sexting_notes ORDER BY isFavorite DESC, updatedAt DESC")
    fun observeAll(): Flow<List<SextingNoteEntity>>

    @Query("SELECT * FROM sexting_notes ORDER BY updatedAt DESC")
    suspend fun getAllSnapshot(): List<SextingNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: SextingNoteEntity)

    @Query("UPDATE sexting_notes SET isFavorite = :fav WHERE id = :id")
    suspend fun updateFavorite(id: String, fav: Boolean)

    @Query("DELETE FROM sexting_notes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM sexting_notes")
    suspend fun deleteAll()
}

@Dao
interface PartnerDao {
    @Query("SELECT * FROM partners ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PartnerEntity>>

    @Query("SELECT * FROM partners WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<PartnerEntity?>

    @Query("SELECT * FROM partners ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<PartnerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(partner: PartnerEntity)

    @Query("DELETE FROM partners WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM partners")
    suspend fun deleteAll()
}

@Dao
interface ShareLogDao {
    @Query("SELECT * FROM share_logs WHERE partnerId = :partnerId ORDER BY sharedAt DESC")
    fun observeForPartner(partnerId: String): Flow<List<ShareLogEntity>>

    @Query("SELECT * FROM share_logs WHERE mediaItemId = :mediaItemId ORDER BY sharedAt DESC")
    fun observeForMedia(mediaItemId: String): Flow<List<ShareLogEntity>>

    @Query("SELECT * FROM share_logs WHERE partnerId = :partnerId AND mediaItemId = :mediaItemId ORDER BY sharedAt DESC")
    suspend fun getForPartnerAndMedia(partnerId: String, mediaItemId: String): List<ShareLogEntity>

    @Query("SELECT DISTINCT mediaItemId FROM share_logs")
    fun observeAllSharedMediaIds(): Flow<List<String>>

    @Query("SELECT * FROM share_logs ORDER BY sharedAt DESC")
    suspend fun getAllSnapshot(): List<ShareLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ShareLogEntity)

    @Query("DELETE FROM share_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM share_logs")
    suspend fun deleteAll()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY isFavorite DESC, createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Query("UPDATE bookmarks SET isFavorite = :fav WHERE id = :id")
    suspend fun updateFavorite(id: String, fav: Boolean)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bookmarks")
    suspend fun deleteAll()
}

@Dao
interface IntruderLogDao {
    @Query("SELECT * FROM intruder_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<IntruderLogEntity>>

    @Query("SELECT COUNT(*) FROM intruder_logs WHERE acknowledged = 0")
    fun observeUnacknowledgedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: IntruderLogEntity)

    @Query("UPDATE intruder_logs SET acknowledged = 1")
    suspend fun markAllAcknowledged()

    @Query("DELETE FROM intruder_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM intruder_logs")
    suspend fun deleteAll()
}

// --- v2.0 DAOs ---

@Dao
interface SextingSetDao {
    @Query("SELECT * FROM sexting_sets ORDER BY createdAt DESC")
    fun observeAllSets(): Flow<List<SextingSetEntity>>

    @Query("SELECT * FROM sexting_set_steps WHERE setId = :setId ORDER BY orderIndex ASC")
    fun observeStepsForSet(setId: String): Flow<List<SextingSetStepEntity>>

    @Query("SELECT * FROM sexting_set_steps ORDER BY orderIndex ASC")
    fun observeAllSteps(): Flow<List<SextingSetStepEntity>>

    @Query("SELECT * FROM sexting_set_send_logs ORDER BY sentAt DESC")
    fun observeAllSendLogs(): Flow<List<SextingSetSendLogEntity>>

    @Query("SELECT * FROM sexting_set_send_logs WHERE setId = :setId ORDER BY sentAt DESC")
    fun observeSendLogsForSet(setId: String): Flow<List<SextingSetSendLogEntity>>

    @Query("SELECT * FROM sexting_sets ORDER BY createdAt DESC")
    suspend fun getAllSetsSnapshot(): List<SextingSetEntity>

    @Query("SELECT * FROM sexting_set_steps ORDER BY orderIndex ASC")
    suspend fun getAllStepsSnapshot(): List<SextingSetStepEntity>

    @Query("SELECT * FROM sexting_set_send_logs ORDER BY sentAt DESC")
    suspend fun getAllSendLogsSnapshot(): List<SextingSetSendLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSet(set: SextingSetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStep(step: SextingSetStepEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSendLog(log: SextingSetSendLogEntity)

    @Query("DELETE FROM sexting_set_steps WHERE id = :stepId")
    suspend fun deleteStep(stepId: String)

    @Query("DELETE FROM sexting_sets WHERE id = :setId")
    suspend fun deleteSet(setId: String)
}

@Dao
interface KinkDao {
    @Query("SELECT * FROM kink_entries ORDER BY category ASC, kinkName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<KinkEntryEntity>>

    @Query("SELECT * FROM kink_entries WHERE ownerId = :ownerId ORDER BY category ASC, kinkName COLLATE NOCASE ASC")
    fun observeForOwner(ownerId: String): Flow<List<KinkEntryEntity>>

    @Query("SELECT * FROM kink_entries")
    suspend fun getAllSnapshot(): List<KinkEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: KinkEntryEntity)

    @Query("DELETE FROM kink_entries WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CustomPromptDao {
    @Query("SELECT * FROM custom_prompts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CustomPromptEntity>>

    @Query("SELECT * FROM custom_prompts ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<CustomPromptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(prompt: CustomPromptEntity)

    @Query("DELETE FROM custom_prompts WHERE id = :id")
    suspend fun deleteById(id: String)
}

// --- v3.0 DAOs ---

@Dao
interface SmartPlaylistDao {
    @Query("SELECT * FROM smart_playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SmartPlaylistEntity>>

    @Query("SELECT * FROM smart_playlists ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<SmartPlaylistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(playlist: SmartPlaylistEntity)

    @Query("DELETE FROM smart_playlists WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AdultAccountDao {
    @Query("SELECT * FROM adult_accounts ORDER BY isFavorite DESC, serviceName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AdultAccountEntity>>

    @Query("SELECT * FROM adult_accounts ORDER BY updatedAt DESC")
    suspend fun getAllSnapshot(): List<AdultAccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AdultAccountEntity)

    @Query("UPDATE adult_accounts SET isFavorite = :fav WHERE id = :id")
    suspend fun updateFavorite(id: String, fav: Boolean)

    @Query("DELETE FROM adult_accounts WHERE id = :id")
    suspend fun deleteById(id: String)
}

// --- v4.0 DAOs ---

@Dao
interface SessionLogDao {
    @Query("SELECT * FROM session_logs ORDER BY dateMs DESC")
    fun observeAll(): Flow<List<SessionLogEntity>>

    @Query("SELECT * FROM session_logs ORDER BY dateMs DESC")
    suspend fun getAllSnapshot(): List<SessionLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: SessionLogEntity)

    @Query("DELETE FROM session_logs WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface WishlistDao {
    @Query("SELECT * FROM wishlist_items ORDER BY purchased ASC, createdAt DESC")
    fun observeAll(): Flow<List<WishlistItemEntity>>

    @Query("SELECT * FROM wishlist_items ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<WishlistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WishlistItemEntity)

    @Query("UPDATE wishlist_items SET purchased = :purchased WHERE id = :id")
    suspend fun updatePurchased(id: String, purchased: Boolean)

    @Query("DELETE FROM wishlist_items WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatArchiveDao {
    @Query("SELECT * FROM chat_archives WHERE partnerId = :partnerId ORDER BY importedAt DESC")
    fun observeForPartner(partnerId: String): Flow<List<ChatArchiveEntity>>

    @Query("SELECT * FROM chat_archives ORDER BY importedAt DESC")
    suspend fun getAllSnapshot(): List<ChatArchiveEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(archive: ChatArchiveEntity)

    @Query("DELETE FROM chat_archives WHERE id = :id")
    suspend fun deleteById(id: String)
}
