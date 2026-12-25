package com.privatno.trezor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.privatno.trezor.media.EncryptedAndroidMediaDataSource
import com.privatno.trezor.security.ChunkedAesGcmFile
import com.privatno.trezor.security.IntruderManager
import com.privatno.trezor.security.SessionKeyManager
import com.privatno.trezor.security.VaultCrypto
import com.privatno.trezor.security.VaultMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed interface ImportResult {
    data class Imported(val item: MediaItemEntity) : ImportResult
    data class Duplicate(val existing: MediaItemEntity) : ImportResult
    data class Failed(val reason: String) : ImportResult
}

data class StorageStats(
    val mediaCount: Int,
    val imageCount: Int,
    val videoCount: Int,
    val audioCount: Int,
    val totalEncryptedBytes: Long
)

class VaultRepository(
    private val context: Context,
    val sessionManager: SessionKeyManager,
    val intruderManager: IntruderManager
) {
    @Volatile
    private var db: VaultDatabase? = null

    @Synchronized
    fun openForActiveSession() {
        closeSession()
        val dbKey = sessionManager.requireDbKey()
        val dbName = sessionManager.getDatabaseName()
        try {
            db = VaultDatabase.openEncrypted(context, dbName, dbKey)
        } finally {
            VaultCrypto.wipe(dbKey)
        }
    }

    @Synchronized
    fun closeSession() {
        runCatching { db?.close() }
        db = null
    }

    fun requireDb(): VaultDatabase = db ?: error("Baza trezora nije otvorena")

    // --- Flows ---
    fun observeVisualMedia(): Flow<List<MediaItemEntity>> = db?.mediaDao()?.observeVisualMedia() ?: emptyFlow()
    fun observeVideos(): Flow<List<MediaItemEntity>> = db?.mediaDao()?.observeVideos() ?: emptyFlow()
    fun observeAudio(): Flow<List<MediaItemEntity>> = db?.mediaDao()?.observeAudio() ?: emptyFlow()
    fun observeMediaById(id: String): Flow<MediaItemEntity?> = db?.mediaDao()?.observeById(id) ?: emptyFlow()
    fun observeVideoBookmarks(mediaId: String): Flow<List<VideoBookmarkEntity>> =
        db?.videoBookmarkDao()?.observeForMedia(mediaId) ?: emptyFlow()
    fun observeAlbums(): Flow<List<AlbumEntity>> = db?.albumDao()?.observeAll() ?: emptyFlow()
    fun observeSextingNotes(): Flow<List<SextingNoteEntity>> = db?.sextingNoteDao()?.observeAll() ?: emptyFlow()
    fun observePartners(): Flow<List<PartnerEntity>> = db?.partnerDao()?.observeAll() ?: emptyFlow()
    fun observePartnerById(id: String): Flow<PartnerEntity?> = db?.partnerDao()?.observeById(id) ?: emptyFlow()
    fun observeShareLogsForPartner(partnerId: String): Flow<List<ShareLogEntity>> =
        db?.shareLogDao()?.observeForPartner(partnerId) ?: emptyFlow()
    fun observeShareLogsForMedia(mediaId: String): Flow<List<ShareLogEntity>> =
        db?.shareLogDao()?.observeForMedia(mediaId) ?: emptyFlow()
    fun observeAllSharedMediaIds(): Flow<List<String>> =
        db?.shareLogDao()?.observeAllSharedMediaIds() ?: emptyFlow()
    fun observeBookmarks(): Flow<List<BookmarkEntity>> = db?.bookmarkDao()?.observeAll() ?: emptyFlow()
    fun observeIntruderLogs(): Flow<List<IntruderLogEntity>> = db?.intruderLogDao()?.observeAll() ?: emptyFlow()
    fun observeUnacknowledgedIntruderCount(): Flow<Int> =
        db?.intruderLogDao()?.observeUnacknowledgedCount() ?: emptyFlow()

    // --- v2.0 Flows ---
    fun observeSextingSets(): Flow<List<SextingSetEntity>> = db?.sextingSetDao()?.observeAllSets() ?: emptyFlow()
    fun observeAllSextingSetSteps(): Flow<List<SextingSetStepEntity>> = db?.sextingSetDao()?.observeAllSteps() ?: emptyFlow()
    fun observeStepsForSet(setId: String): Flow<List<SextingSetStepEntity>> =
        db?.sextingSetDao()?.observeStepsForSet(setId) ?: emptyFlow()
    fun observeAllSetSendLogs(): Flow<List<SextingSetSendLogEntity>> =
        db?.sextingSetDao()?.observeAllSendLogs() ?: emptyFlow()
    fun observeAllKinks(): Flow<List<KinkEntryEntity>> = db?.kinkDao()?.observeAll() ?: emptyFlow()
    fun observeKinksForOwner(ownerId: String): Flow<List<KinkEntryEntity>> =
        db?.kinkDao()?.observeForOwner(ownerId) ?: emptyFlow()
    fun observeCustomPrompts(): Flow<List<CustomPromptEntity>> = db?.customPromptDao()?.observeAll() ?: emptyFlow()

    // --- File helpers ---
    fun resolveEncryptedFile(fileName: String): File = File(sessionManager.getMediaDir(), fileName)

    fun deriveFileKey(fileName: String): ByteArray {
        val masterFilesKey = sessionManager.requireFilesKey()
        return try {
            ChunkedAesGcmFile.deriveFileKey(masterFilesKey, fileName)
        } finally {
            VaultCrypto.wipe(masterFilesKey)
        }
    }

    fun decryptFileToBytes(fileName: String): ByteArray {
        val file = resolveEncryptedFile(fileName)
        val key = deriveFileKey(fileName)
        return try {
            ChunkedAesGcmFile.decryptToBytes(file, key)
        } finally {
            VaultCrypto.wipe(key)
        }
    }

    fun openRandomAccessReader(fileName: String): ChunkedAesGcmFile.RandomAccessReader {
        val file = resolveEncryptedFile(fileName)
        val key = deriveFileKey(fileName)
        return try {
            ChunkedAesGcmFile.openRandomAccessReader(file, key)
        } finally {
            VaultCrypto.wipe(key)
        }
    }

    // --- Intruder Dropbox Drain ---
    suspend fun drainIntruderDropboxIfReal(): Int = withContext(Dispatchers.IO) {
        if (sessionManager.currentMode() != VaultMode.REAL) return@withContext 0
        val rsaPriv = sessionManager.requireRsaPrivateKey() ?: return@withContext 0
        val records = try {
            intruderManager.drainDropbox(rsaPriv)
        } finally {
            VaultCrypto.wipe(rsaPriv)
        }
        val database = db ?: return@withContext 0
        for (rec in records) {
            var photoFileName: String? = null
            if (rec.photoJpegBytes != null && rec.photoJpegBytes.isNotEmpty()) {
                val fname = "intruder_${UUID.randomUUID()}.enc"
                val key = deriveFileKey(fname)
                try {
                    ChunkedAesGcmFile.encryptBytes(rec.photoJpegBytes, resolveEncryptedFile(fname), key)
                    photoFileName = fname
                } finally {
                    VaultCrypto.wipe(key, rec.photoJpegBytes)
                }
            }
            database.intruderLogDao().insert(
                IntruderLogEntity(
                    id = UUID.randomUUID().toString(),
                    attemptedPin = rec.attemptedPin,
                    timestamp = rec.timestamp,
                    encryptedPhotoFileName = photoFileName,
                    acknowledged = false
                )
            )
        }
        records.size
    }

    // --- Media Import ---
    suspend fun importFromUri(
        uri: Uri,
        forcedType: String? = null,
        albumId: String? = null,
        skipDuplicates: Boolean = true
    ): ImportResult = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: "application/octet-stream"
            val displayName = queryDisplayName(uri) ?: "Stavka_${System.currentTimeMillis() % 100000}"
            val type = forcedType ?: detectMediaType(mime, displayName)

            val id = UUID.randomUUID().toString()
            val encFileName = "m_${id}.enc"
            val encFile = resolveEncryptedFile(encFileName)
            val fileKey = deriveFileKey(encFileName)

            val encResult = try {
                cr.openInputStream(uri)?.use { ins ->
                    ChunkedAesGcmFile.encryptStream(ins, encFile, fileKey)
                } ?: return@withContext ImportResult.Failed("Nije moguće otvoriti datoteku")
            } finally {
                VaultCrypto.wipe(fileKey)
            }

            if (skipDuplicates && encResult.sha256Hex.isNotEmpty()) {
                val existing = requireDb().mediaDao().findByHash(encResult.sha256Hex)
                if (existing != null) {
                    encFile.delete()
                    return@withContext ImportResult.Duplicate(existing)
                }
            }

            val meta = extractMetadataAndEncryptThumb(id, type, encFileName)
            val entity = MediaItemEntity(
                id = id,
                type = type,
                title = displayName.substringBeforeLast('.').ifBlank { displayName },
                mimeType = mime,
                sizeBytes = encResult.plaintextLength,
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                contentHash = encResult.sha256Hex,
                albumId = albumId,
                encryptedFileName = encFileName,
                encryptedThumbName = meta.thumbFileName,
                createdAt = System.currentTimeMillis()
            )
            requireDb().mediaDao().insert(entity)
            ImportResult.Imported(entity)
        }.getOrElse { e ->
            ImportResult.Failed(e.message ?: "Greška pri uvozu")
        }
    }

    suspend fun importBytes(
        bytes: ByteArray,
        title: String,
        mimeType: String,
        type: String = MediaTypes.IMAGE,
        albumId: String? = null,
        subFolder: String? = null,
        skipDuplicates: Boolean = false
    ): ImportResult = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString()
            val prefix = subFolder?.trim('/')?.takeIf { it.isNotEmpty() }?.let { "$it/" } ?: ""
            val encFileName = "${prefix}m_${id}.enc"
            val encFile = resolveEncryptedFile(encFileName)
            encFile.parentFile?.let { dir ->
                dir.mkdirs()
                val nomedia = File(dir, ".nomedia")
                if (!nomedia.exists()) nomedia.createNewFile()
            }
            val fileKey = deriveFileKey(encFileName)
            val encResult = try {
                ChunkedAesGcmFile.encryptBytes(bytes, encFile, fileKey)
            } finally {
                VaultCrypto.wipe(fileKey)
            }

            if (skipDuplicates) {
                val existing = requireDb().mediaDao().findByHash(encResult.sha256Hex)
                if (existing != null) {
                    encFile.delete()
                    return@withContext ImportResult.Duplicate(existing)
                }
            }

            val meta = extractMetadataAndEncryptThumb(id, type, encFileName, prefix)
            val entity = MediaItemEntity(
                id = id,
                type = type,
                title = title,
                mimeType = mimeType,
                sizeBytes = encResult.plaintextLength,
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                contentHash = encResult.sha256Hex,
                albumId = albumId,
                encryptedFileName = encFileName,
                encryptedThumbName = meta.thumbFileName,
                createdAt = System.currentTimeMillis()
            )
            requireDb().mediaDao().insert(entity)
            ImportResult.Imported(entity)
        }.getOrElse { ImportResult.Failed(it.message ?: "Greška pri spremanju") }
    }

    suspend fun importTempFileAndDelete(
        tempFile: File,
        type: String,
        mimeType: String,
        title: String,
        tagsCsv: String = "",
        albumId: String? = null,
        subFolder: String? = null
    ): ImportResult = withContext(Dispatchers.IO) {
        try {
            val id = UUID.randomUUID().toString()
            val prefix = subFolder?.trim('/')?.takeIf { it.isNotEmpty() }?.let { "$it/" } ?: ""
            val encFileName = "${prefix}m_${id}.enc"
            val encFile = resolveEncryptedFile(encFileName)
            encFile.parentFile?.let { dir ->
                dir.mkdirs()
                val nomedia = File(dir, ".nomedia")
                if (!nomedia.exists()) nomedia.createNewFile()
            }
            val fileKey = deriveFileKey(encFileName)
            val encResult = try {
                tempFile.inputStream().use { ins ->
                    ChunkedAesGcmFile.encryptStream(ins, encFile, fileKey)
                }
            } finally {
                VaultCrypto.wipe(fileKey)
            }

            val meta = extractMetadataAndEncryptThumb(id, type, encFileName, prefix)
            val entity = MediaItemEntity(
                id = id,
                type = type,
                title = title,
                mimeType = mimeType,
                sizeBytes = encResult.plaintextLength,
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                contentHash = encResult.sha256Hex,
                albumId = albumId,
                tagsCsv = tagsCsv,
                encryptedFileName = encFileName,
                encryptedThumbName = meta.thumbFileName,
                createdAt = System.currentTimeMillis()
            )
            requireDb().mediaDao().insert(entity)
            ImportResult.Imported(entity)
        } catch (e: Exception) {
            ImportResult.Failed(e.message ?: "Greška pri enkripciji snimke")
        } finally {
            tempFile.delete()
        }
    }

    suspend fun updateVideoThumbnailAtPosition(mediaItemId: String, positionMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val item = requireDb().mediaDao().getById(mediaItemId) ?: return@withContext false
                val retriever = MediaMetadataRetriever()
                val reader = openRandomAccessReader(item.encryptedFileName)
                val frame: Bitmap? = try {
                    retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
                    retriever.getFrameAtTime(
                        positionMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    ) ?: retriever.getFrameAtTime(positionMs * 1000L)
                } finally {
                    runCatching { retriever.release() }
                    runCatching { reader.close() }
                }

                if (frame == null) return@withContext false
                val jpegBytes = bitmapToThumbJpeg(frame)
                frame.recycle()

                val newThumbName = "t_${item.id}_${System.currentTimeMillis() % 10000}.enc"
                val thumbKey = deriveFileKey(newThumbName)
                try {
                    ChunkedAesGcmFile.encryptBytes(jpegBytes, resolveEncryptedFile(newThumbName), thumbKey)
                } finally {
                    VaultCrypto.wipe(thumbKey)
                }

                item.encryptedThumbName?.let { old -> resolveEncryptedFile(old).delete() }
                requireDb().mediaDao().updateThumbnail(mediaItemId, newThumbName)
                true
            }.getOrDefault(false)
        }

    // --- Media CRUD & v2 Batch operations ---
    suspend fun deleteMediaItem(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().deleteById(item.id)
        resolveEncryptedFile(item.encryptedFileName).delete()
        item.encryptedThumbName?.let { resolveEncryptedFile(it).delete() }
    }

    suspend fun batchDeleteMedia(items: List<MediaItemEntity>) = withContext(Dispatchers.IO) {
        items.forEach { deleteMediaItem(it) }
    }

    suspend fun batchAssignAlbum(mediaIds: Collection<String>, albumId: String?) = withContext(Dispatchers.IO) {
        val dao = requireDb().mediaDao()
        mediaIds.forEach { dao.updateAlbum(it, albumId) }
    }

    suspend fun batchAddTags(mediaIds: Collection<String>, extraTagsCsv: String) = withContext(Dispatchers.IO) {
        val newTags = extraTagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (newTags.isEmpty()) return@withContext
        val dao = requireDb().mediaDao()
        mediaIds.forEach { id ->
            val item = dao.getById(id) ?: return@forEach
            val merged = (item.tagList() + newTags).distinctBy { it.lowercase() }.joinToString(", ")
            dao.updateMetadata(item.id, item.title, merged, item.notes)
        }
    }

    suspend fun batchSetFavorite(mediaIds: Collection<String>, favorite: Boolean) = withContext(Dispatchers.IO) {
        val dao = requireDb().mediaDao()
        mediaIds.forEach { dao.updateFavorite(it, favorite) }
    }

    suspend fun toggleMediaFavorite(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().updateFavorite(item.id, !item.isFavorite)
    }

    suspend fun assignMediaToAlbum(mediaId: String, albumId: String?) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().updateAlbum(mediaId, albumId)
    }

    suspend fun updateMediaMetadata(mediaId: String, title: String, tagsCsv: String, notes: String) =
        withContext(Dispatchers.IO) {
            requireDb().mediaDao().updateMetadata(mediaId, title.trim(), tagsCsv.trim(), notes.trim())
        }

    suspend fun updatePlaybackPosition(mediaId: String, positionMs: Long) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().updatePlaybackPosition(mediaId, positionMs.coerceAtLeast(0L))
    }

    suspend fun incrementPlayCount(mediaId: String) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().incrementPlayCount(mediaId)
    }

    suspend fun getRandomVideo(): MediaItemEntity? = withContext(Dispatchers.IO) {
        requireDb().mediaDao().getRandomVideo()
    }

    // --- Video Bookmarks ---
    suspend fun addVideoBookmark(mediaItemId: String, positionMs: Long, label: String) =
        withContext(Dispatchers.IO) {
            requireDb().videoBookmarkDao().insert(
                VideoBookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    mediaItemId = mediaItemId,
                    positionMs = positionMs,
                    label = label.ifBlank { "Scena" },
                    createdAt = System.currentTimeMillis()
                )
            )
        }

    suspend fun deleteVideoBookmark(id: String) = withContext(Dispatchers.IO) {
        requireDb().videoBookmarkDao().deleteById(id)
    }

    // --- Albums ---
    suspend fun createAlbum(name: String) = withContext(Dispatchers.IO) {
        requireDb().albumDao().insert(
            AlbumEntity(UUID.randomUUID().toString(), name.trim(), System.currentTimeMillis())
        )
    }

    suspend fun getOrCreateAlbumId(name: String): String = withContext(Dispatchers.IO) {
        val dao = requireDb().albumDao()
        val existing = dao.findByName(name.trim())
        if (existing != null) return@withContext existing.id
        val id = UUID.randomUUID().toString()
        dao.insert(AlbumEntity(id, name.trim(), System.currentTimeMillis()))
        id
    }

    suspend fun deleteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        val all = requireDb().mediaDao().getAllSnapshot()
        all.filter { it.albumId == albumId }.forEach {
            requireDb().mediaDao().updateAlbum(it.id, null)
        }
        requireDb().albumDao().deleteById(albumId)
    }

    // --- Sexting Notes ---
    suspend fun upsertSextingNote(note: SextingNoteEntity) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().upsert(note)
    }

    suspend fun toggleSextingFavorite(note: SextingNoteEntity) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().updateFavorite(note.id, !note.isFavorite)
    }

    suspend fun deleteSextingNote(id: String) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().deleteById(id)
    }

    // --- v2.0 Sexting Sets ---
    suspend fun createSextingSet(title: String, description: String): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        requireDb().sextingSetDao().upsertSet(
            SextingSetEntity(id, title.trim(), description.trim(), System.currentTimeMillis())
        )
        id
    }

    suspend fun addStepToSextingSet(setId: String, orderIndex: Int, mediaItemId: String?, caption: String) =
        withContext(Dispatchers.IO) {
            requireDb().sextingSetDao().upsertStep(
                SextingSetStepEntity(
                    id = UUID.randomUUID().toString(),
                    setId = setId,
                    orderIndex = orderIndex,
                    mediaItemId = mediaItemId,
                    caption = caption.trim()
                )
            )
        }

    suspend fun deleteSextingSetStep(stepId: String) = withContext(Dispatchers.IO) {
        requireDb().sextingSetDao().deleteStep(stepId)
    }

    suspend fun deleteSextingSet(setId: String) = withContext(Dispatchers.IO) {
        requireDb().sextingSetDao().deleteSet(setId)
    }

    suspend fun logSextingSetSent(setId: String, partnerId: String, note: String = "") = withContext(Dispatchers.IO) {
        requireDb().sextingSetDao().insertSendLog(
            SextingSetSendLogEntity(
                id = UUID.randomUUID().toString(),
                setId = setId,
                partnerId = partnerId,
                note = note.trim(),
                sentAt = System.currentTimeMillis()
            )
        )
    }

    // --- v2.0 Kink Matrix ---
    suspend fun upsertKinkEntry(entry: KinkEntryEntity) = withContext(Dispatchers.IO) {
        requireDb().kinkDao().upsert(entry)
    }

    suspend fun deleteKinkEntry(id: String) = withContext(Dispatchers.IO) {
        requireDb().kinkDao().deleteById(id)
    }

    // --- v2.0 Custom Prompts ---
    suspend fun addCustomPrompt(intensity: String, type: String, text: String) = withContext(Dispatchers.IO) {
        requireDb().customPromptDao().upsert(
            CustomPromptEntity(
                id = UUID.randomUUID().toString(),
                intensity = intensity,
                type = type,
                text = text.trim(),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteCustomPrompt(id: String) = withContext(Dispatchers.IO) {
        requireDb().customPromptDao().deleteById(id)
    }

    // --- Partners & Share Logs ---
    suspend fun upsertPartner(partner: PartnerEntity) = withContext(Dispatchers.IO) {
        requireDb().partnerDao().upsert(partner)
    }

    suspend fun deletePartner(id: String) = withContext(Dispatchers.IO) {
        requireDb().partnerDao().deleteById(id)
    }

    suspend fun logSharedMedia(partnerId: String, mediaItemId: String, watermarkText: String = "", note: String = "") =
        withContext(Dispatchers.IO) {
            requireDb().shareLogDao().insert(
                ShareLogEntity(
                    id = UUID.randomUUID().toString(),
                    partnerId = partnerId,
                    mediaItemId = mediaItemId,
                    watermarkText = watermarkText,
                    note = note,
                    sharedAt = System.currentTimeMillis()
                )
            )
        }

    // --- Bookmarks ---
    suspend fun upsertBookmark(bookmark: BookmarkEntity) = withContext(Dispatchers.IO) {
        requireDb().bookmarkDao().upsert(bookmark)
    }

    suspend fun toggleBookmarkFavorite(bookmark: BookmarkEntity) = withContext(Dispatchers.IO) {
        requireDb().bookmarkDao().updateFavorite(bookmark.id, !bookmark.isFavorite)
    }

    suspend fun deleteBookmark(id: String) = withContext(Dispatchers.IO) {
        requireDb().bookmarkDao().deleteById(id)
    }

    // --- Intruder Logs ---
    suspend fun markAllIntrudersAcknowledged() = withContext(Dispatchers.IO) {
        requireDb().intruderLogDao().markAllAcknowledged()
    }

    suspend fun deleteIntruderLog(log: IntruderLogEntity) = withContext(Dispatchers.IO) {
        requireDb().intruderLogDao().deleteById(log.id)
        log.encryptedPhotoFileName?.let { resolveEncryptedFile(it).delete() }
    }

    suspend fun clearAllIntruderLogs() = withContext(Dispatchers.IO) {
        val dir = sessionManager.getMediaDir()
        dir.listFiles { f -> f.name.startsWith("intruder_") }?.forEach { it.delete() }
        requireDb().intruderLogDao().deleteAll()
    }

    // --- Storage Stats ---
    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val items = requireDb().mediaDao().getAllSnapshot()
        val totalDisk = sessionManager.getMediaDir()
            .walkTopDown()
            .filter { it.isFile && it.name != ".nomedia" }
            .sumOf { it.length() }
        StorageStats(
            mediaCount = items.size,
            imageCount = items.count { it.type == MediaTypes.IMAGE || it.type == MediaTypes.GIF },
            videoCount = items.count { it.type == MediaTypes.VIDEO },
            audioCount = items.count { it.type == MediaTypes.AUDIO },
            totalEncryptedBytes = totalDisk
        )
    }

    // --- Encrypted Backup (.mvault) v2 ---
    suspend fun exportEncryptedBackup(destinationUri: Uri, backupPassword: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val database = requireDb()
                val albums = database.albumDao().getAllSnapshot()
                val media = database.mediaDao().getAllSnapshot()
                val videoBookmarks = database.videoBookmarkDao().getAllSnapshot()
                val sexting = database.sextingNoteDao().getAllSnapshot()
                val partners = database.partnerDao().getAllSnapshot()
                val shareLogs = database.shareLogDao().getAllSnapshot()
                val bookmarks = database.bookmarkDao().getAllSnapshot()
                val sets = database.sextingSetDao().getAllSetsSnapshot()
                val steps = database.sextingSetDao().getAllStepsSnapshot()
                val setLogs = database.sextingSetDao().getAllSendLogsSnapshot()
                val kinks = database.kinkDao().getAllSnapshot()
                val prompts = database.customPromptDao().getAllSnapshot()

                val manifestBytes = VaultBackupSerializer.buildManifestJson(
                    albums, media, videoBookmarks, sexting, partners, shareLogs, bookmarks,
                    sets, steps, setLogs, kinks, prompts
                ).toByteArray(Charsets.UTF_8)

                val entries = mutableListOf<BackupCryptoCodec.ArchiveEntry>()
                entries.add(
                    BackupCryptoCodec.ArchiveEntry("manifest.json", manifestBytes.size.toLong()) {
                        ByteArrayInputStream(manifestBytes)
                    }
                )

                val fileNames = linkedSetOf<String>()
                media.forEach { m ->
                    fileNames.add(m.encryptedFileName)
                    m.encryptedThumbName?.let { fileNames.add(it) }
                }

                for (fname in fileNames) {
                    val encFile = resolveEncryptedFile(fname)
                    if (!encFile.exists()) continue
                    val header = ChunkedAesGcmFile.readHeader(encFile)
                    entries.add(
                        BackupCryptoCodec.ArchiveEntry("file/$fname", header.plaintextLength) {
                            val key = deriveFileKey(fname)
                            VaultBackupSerializer.openDecryptedInputStream(encFile, key).also {
                                VaultCrypto.wipe(key)
                            }
                        }
                    )
                }

                context.contentResolver.openOutputStream(destinationUri)?.use { os ->
                    BackupCryptoCodec.writeEncryptedBackup(backupPassword.toCharArray(), entries, os)
                } ?: error("Nije moguće otvoriti odredišnu datoteku")

                media.size + sexting.size + partners.size + bookmarks.size + sets.size + kinks.size
            }
        }

    suspend fun importEncryptedBackup(sourceUri: Uri, backupPassword: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                var manifestJson: JSONObject? = null

                context.contentResolver.openInputStream(sourceUri)?.use { ins ->
                    BackupCryptoCodec.readEncryptedBackup(backupPassword.toCharArray(), ins) { name, _, stream ->
                        if (name == "manifest.json") {
                            manifestJson = JSONObject(stream.readBytes().toString(Charsets.UTF_8))
                        } else if (name.startsWith("file/")) {
                            val fname = name.removePrefix("file/")
                            val destFile = resolveEncryptedFile(fname)
                            val key = deriveFileKey(fname)
                            try {
                                ChunkedAesGcmFile.encryptStream(stream, destFile, key)
                            } finally {
                                VaultCrypto.wipe(key)
                            }
                        }
                    }
                } ?: error("Nije moguće otvoriti backup datoteku")

                val root = manifestJson ?: error("Backup ne sadrži manifest")
                val database = requireDb()
                var totalRecords = 0

                root.optJSONArray("albums")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.albumDao().insert(AlbumEntity(o.getString("id"), o.getString("name"), o.getLong("createdAt")))
                    }
                }
                root.optJSONArray("media")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.mediaDao().insert(
                            MediaItemEntity(
                                id = o.getString("id"), type = o.getString("type"), title = o.getString("title"),
                                mimeType = o.getString("mimeType"), sizeBytes = o.getLong("sizeBytes"),
                                durationMs = o.optLong("durationMs", 0L), width = o.optInt("width", 0),
                                height = o.optInt("height", 0), contentHash = o.optString("contentHash", ""),
                                lastPositionMs = o.optLong("lastPositionMs", 0L), playCount = o.optInt("playCount", 0),
                                albumId = if (o.isNull("albumId")) null else o.getString("albumId"),
                                isFavorite = o.optBoolean("isFavorite", false), tagsCsv = o.optString("tagsCsv", ""),
                                encryptedFileName = o.getString("encryptedFileName"),
                                encryptedThumbName = if (o.isNull("encryptedThumbName")) null else o.getString("encryptedThumbName"),
                                createdAt = o.getLong("createdAt"), notes = o.optString("notes", "")
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("videoBookmarks")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.videoBookmarkDao().insert(
                                VideoBookmarkEntity(o.getString("id"), o.getString("mediaItemId"), o.getLong("positionMs"), o.getString("label"), o.getLong("createdAt"))
                            )
                        }
                    }
                }
                root.optJSONArray("sextingNotes")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.sextingNoteDao().upsert(
                            SextingNoteEntity(
                                o.getString("id"), o.getString("category"), o.getString("title"), o.getString("content"),
                                o.optString("tagsCsv", ""), o.optBoolean("isFavorite", false),
                                o.getLong("createdAt"), o.optLong("updatedAt", o.getLong("createdAt"))
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("partners")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.partnerDao().upsert(
                            PartnerEntity(
                                o.getString("id"), o.getString("name"), o.optString("platform", ""),
                                o.optString("preferences", ""), o.optString("boundaries", ""),
                                o.optString("notes", ""), o.getLong("createdAt")
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("shareLogs")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.shareLogDao().insert(
                                ShareLogEntity(o.getString("id"), o.getString("partnerId"), o.getString("mediaItemId"), o.optString("watermarkText", ""), o.optString("note", ""), o.getLong("sharedAt"))
                            )
                        }
                    }
                }
                root.optJSONArray("bookmarks")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.bookmarkDao().upsert(
                            BookmarkEntity(
                                o.getString("id"), o.getString("title"), o.getString("url"),
                                o.optString("category", "Općenito"), o.optString("tagsCsv", ""),
                                o.optString("notes", ""), o.optBoolean("isFavorite", false), o.getLong("createdAt")
                            )
                        )
                        totalRecords++
                    }
                }
                // v2.0 tablice
                root.optJSONArray("sextingSets")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.sextingSetDao().upsertSet(
                            SextingSetEntity(o.getString("id"), o.getString("title"), o.optString("description", ""), o.getLong("createdAt"))
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("sextingSetSteps")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.sextingSetDao().upsertStep(
                                SextingSetStepEntity(
                                    o.getString("id"), o.getString("setId"), o.getInt("orderIndex"),
                                    if (o.isNull("mediaItemId")) null else o.getString("mediaItemId"),
                                    o.optString("caption", "")
                                )
                            )
                        }
                    }
                }
                root.optJSONArray("sextingSetSendLogs")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.sextingSetDao().insertSendLog(
                                SextingSetSendLogEntity(o.getString("id"), o.getString("setId"), o.getString("partnerId"), o.optString("note", ""), o.getLong("sentAt"))
                            )
                        }
                    }
                }
                root.optJSONArray("kinkEntries")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.kinkDao().upsert(
                            KinkEntryEntity(
                                o.getString("id"), o.getString("ownerId"), o.getString("kinkName"),
                                o.optString("category", "Općenito"), o.optString("status", KinkStatuses.MAYBE),
                                o.optString("notes", ""), o.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("customPrompts")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.customPromptDao().upsert(
                            CustomPromptEntity(o.getString("id"), o.getString("intensity"), o.getString("type"), o.getString("text"), o.getLong("createdAt"))
                        )
                        totalRecords++
                    }
                }

                totalRecords
            }
        }

    // --- Internal Metadata & Thumbnail Extraction ---
    private data class ExtractedMeta(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L,
        val thumbFileName: String? = null
    )

    private fun extractMetadataAndEncryptThumb(
        id: String,
        type: String,
        encFileName: String,
        subFolderPrefix: String = ""
    ): ExtractedMeta {
        return when (type) {
            MediaTypes.IMAGE, MediaTypes.GIF -> {
                runCatching {
                    val plainBytes = decryptFileToBytes(encFileName)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size, bounds)
                    val w = bounds.outWidth.coerceAtLeast(0)
                    val h = bounds.outHeight.coerceAtLeast(0)

                    val sample = calculateInSampleSize(w, h, 420, 420)
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size, decodeOpts)
                    VaultCrypto.wipe(plainBytes)

                    val thumbName = if (bmp != null) {
                        val thumbJpeg = bitmapToThumbJpeg(bmp)
                        bmp.recycle()
                        val tName = "${subFolderPrefix}t_${id}.enc"
                        val tKey = deriveFileKey(tName)
                        try {
                            ChunkedAesGcmFile.encryptBytes(thumbJpeg, resolveEncryptedFile(tName), tKey)
                            tName
                        } finally {
                            VaultCrypto.wipe(tKey)
                        }
                    } else null
                    ExtractedMeta(width = w, height = h, thumbFileName = thumbName)
                }.getOrDefault(ExtractedMeta())
            }

            MediaTypes.VIDEO -> {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    val reader = openRandomAccessReader(encFileName)
                    try {
                        retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
                        val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val sampleTimeUs = if (dur > 3000L) 2_000_000L else (dur * 500L)
                        val frame = retriever.getFrameAtTime(sampleTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.getFrameAtTime(0L)
                        val thumbName = if (frame != null) {
                            val thumbJpeg = bitmapToThumbJpeg(frame)
                            frame.recycle()
                            val tName = "${subFolderPrefix}t_${id}.enc"
                            val tKey = deriveFileKey(tName)
                            try {
                                ChunkedAesGcmFile.encryptBytes(thumbJpeg, resolveEncryptedFile(tName), tKey)
                                tName
                            } finally {
                                VaultCrypto.wipe(tKey)
                            }
                        } else null
                        ExtractedMeta(width = w, height = h, durationMs = dur, thumbFileName = thumbName)
                    } finally {
                        runCatching { retriever.release() }
                        runCatching { reader.close() }
                    }
                }.getOrDefault(ExtractedMeta())
            }

            MediaTypes.AUDIO -> {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    val reader = openRandomAccessReader(encFileName)
                    try {
                        retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
                        val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        ExtractedMeta(durationMs = dur)
                    } finally {
                        runCatching { retriever.release() }
                        runCatching { reader.close() }
                    }
                }.getOrDefault(ExtractedMeta())
            }

            else -> ExtractedMeta()
        }
    }

    private fun bitmapToThumbJpeg(src: Bitmap): ByteArray {
        val maxDim = 420f
        val scale = minOf(1f, maxDim / maxOf(src.width, src.height).coerceAtLeast(1).toFloat())
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                src,
                (src.width * scale).toInt().coerceAtLeast(1),
                (src.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else src
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        if (scaled !== src) scaled.recycle()
        return out.toByteArray()
    }

    private fun calculateInSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var inSample = 1
        if (h > reqH || w > reqW) {
            val halfH = h / 2
            val halfW = w / 2
            while (halfH / inSample >= reqH && halfW / inSample >= reqW) inSample *= 2
        }
        return inSample
    }

    private fun detectMediaType(mime: String, name: String): String {
        val lowerMime = mime.lowercase()
        val lowerName = name.lowercase()
        return when {
            lowerMime == "image/gif" || lowerName.endsWith(".gif") -> MediaTypes.GIF
            lowerMime.startsWith("video/") || lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") || lowerName.endsWith(".webm") -> MediaTypes.VIDEO
            lowerMime.startsWith("audio/") || lowerName.endsWith(".mp3") || lowerName.endsWith(".m4a") || lowerName.endsWith(".ogg") || lowerName.endsWith(".wav") || lowerName.endsWith(".opus") -> MediaTypes.AUDIO
            else -> MediaTypes.IMAGE
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
