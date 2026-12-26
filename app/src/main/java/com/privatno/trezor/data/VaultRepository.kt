package com.privatno.trezor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.privatno.trezor.media.EncryptedAndroidMediaDataSource
import com.privatno.trezor.security.ChunkedAesGcmFile
import com.privatno.trezor.security.IntruderManager
import com.privatno.trezor.security.SecureFileShredder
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
import java.io.InputStream
import java.util.UUID

sealed interface ImportResult {
    data class Imported(val item: MediaItemEntity) : ImportResult
    data class Duplicate(val existing: MediaItemEntity) : ImportResult
    data class Failed(val reason: String) : ImportResult
}

data class FolderImportSummary(
    val imported: Int,
    val duplicates: Int,
    val failed: Int,
    val albumsCreated: Int,
    val firstError: String? = null,
    val reassignedOrRestored: Int = 0,
    val deletedOriginals: Int = 0
)

data class StorageStats(
    val mediaCount: Int,
    val imageCount: Int,
    val videoCount: Int,
    val audioCount: Int,
    val externalCount: Int,
    val totalEncryptedBytes: Long
)

class VaultRepository(
    private val context: Context,
    val sessionManager: SessionKeyManager,
    val intruderManager: IntruderManager
) {
    @Volatile
    private var db: VaultDatabase? = null

    val maintenance: VaultMaintenanceManager by lazy { VaultMaintenanceManager(context, this) }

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
    fun observeTrashedMedia(): Flow<List<MediaItemEntity>> = db?.mediaDao()?.observeTrashed() ?: emptyFlow()
    fun observeMediaById(id: String): Flow<MediaItemEntity?> = db?.mediaDao()?.observeById(id) ?: emptyFlow()
    suspend fun getMediaById(id: String): MediaItemEntity? = db?.mediaDao()?.getById(id)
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

    // --- v2.0 & v3.0 Flows ---
    fun observeSextingSets(): Flow<List<SextingSetEntity>> = db?.sextingSetDao()?.observeAllSets() ?: emptyFlow()
    fun observeAllSextingSetSteps(): Flow<List<SextingSetStepEntity>> = db?.sextingSetDao()?.observeAllSteps() ?: emptyFlow()
    fun observeAllSetSendLogs(): Flow<List<SextingSetSendLogEntity>> = db?.sextingSetDao()?.observeAllSendLogs() ?: emptyFlow()
    fun observeAllKinks(): Flow<List<KinkEntryEntity>> = db?.kinkDao()?.observeAll() ?: emptyFlow()
    fun observeKinksForOwner(ownerId: String): Flow<List<KinkEntryEntity>> = db?.kinkDao()?.observeForOwner(ownerId) ?: emptyFlow()
    fun observeCustomPrompts(): Flow<List<CustomPromptEntity>> = db?.customPromptDao()?.observeAll() ?: emptyFlow()
    fun observeSmartPlaylists(): Flow<List<SmartPlaylistEntity>> = db?.smartPlaylistDao()?.observeAll() ?: emptyFlow()
    fun observeAdultAccounts(): Flow<List<AdultAccountEntity>> = db?.adultAccountDao()?.observeAll() ?: emptyFlow()
    // v4.0 Flows
    fun observeSessionLogs(): Flow<List<SessionLogEntity>> = db?.sessionLogDao()?.observeAll() ?: emptyFlow()
    fun observeWishlist(): Flow<List<WishlistItemEntity>> = db?.wishlistDao()?.observeAll() ?: emptyFlow()
    fun observeChatArchivesForPartner(partnerId: String): Flow<List<ChatArchiveEntity>> =
        db?.chatArchiveDao()?.observeForPartner(partnerId) ?: emptyFlow()

    // --- File & External SD / USB-C OTG helpers (#49) ---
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

    fun decryptMediaToBytes(item: MediaItemEntity): ByteArray {
        if (!item.isExternal()) return decryptFileToBytes(item.encryptedFileName)
        val out = ByteArrayOutputStream()
        openRandomAccessReaderForItem(item).use { reader ->
            val buf = ByteArray(reader.chunkSize)
            var pos = 0L
            while (pos < reader.plaintextLength) {
                val r = reader.read(pos, buf, 0, buf.size)
                if (r <= 0) break
                out.write(buf, 0, r)
                pos += r
            }
        }
        return out.toByteArray()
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

    fun openRandomAccessReaderForItem(item: MediaItemEntity): ChunkedAesGcmFile.RandomAccessReader {
        if (!item.isExternal()) return openRandomAccessReader(item.encryptedFileName)
        val docUri = Uri.parse(item.externalDocUri!!)
        val pfd = context.contentResolver.openFileDescriptor(docUri, "r")
            ?: error("Vanjska SD/USB pohrana nije spojena")
        val key = deriveFileKey(item.encryptedFileName)
        return try {
            ChunkedAesGcmFile.openRandomAccessReader(pfd, key)
        } catch (e: Exception) {
            runCatching { pfd.close() }
            throw e
        } finally {
            VaultCrypto.wipe(key)
        }
    }

    fun isExternalStorageAvailable(): Boolean {
        val treeStr = sessionManager.settings.value.externalStorageTreeUri ?: return false
        return runCatching {
            val treeUri = Uri.parse(treeStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            context.contentResolver.query(childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use {
                true
            } ?: false
        }.getOrDefault(false)
    }

    fun isExternalItemAccessible(item: MediaItemEntity): Boolean {
        if (!item.isExternal()) return true
        return runCatching {
            val uri = Uri.parse(item.externalDocUri!!)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun createExternalDocument(treeUriStr: String, fileName: String): Uri? {
        return runCatching {
            val treeUri = Uri.parse(treeUriStr)
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/octet-stream",
                fileName
            )
        }.getOrNull()
    }

    /**
     * Prebacuje postojeću internu stavku (npr. veliki film) na vanjski SD/USB-C OTG stick (#49)
     * uz sigurno brisanje interne kopije nakon verifikacije!
     */
    suspend fun moveMediaToExternalStorage(item: MediaItemEntity): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (item.isExternal()) return@runCatching
            val treeUriStr = sessionManager.settings.value.externalStorageTreeUri
                ?: error("Prvo odaberi vanjsku SD/USB mapu u Postavkama.")
            val srcFile = resolveEncryptedFile(item.encryptedFileName)
            require(srcFile.exists()) { "Izvorna datoteka ne postoji." }

            val safeName = item.encryptedFileName.replace('/', '_')
            val dstUri = createExternalDocument(treeUriStr, safeName)
                ?: error("Nije moguće kreirati datoteku na vanjskoj pohrani.")

            context.contentResolver.openOutputStream(dstUri)?.use { out ->
                srcFile.inputStream().use { ins -> ins.copyTo(out, 65_536) }
            } ?: error("Nije moguće pisati na vanjsku pohranu.")

            // Verificiraj čitljivost zaglavlja na vanjskom mediju prije brisanja interne kopije
            ChunkedAesGcmFile.readHeaderFromSafUri(context, dstUri)

            requireDb().mediaDao().updateStorageLocation(item.id, StorageLocations.EXTERNAL_SAF, dstUri.toString())
            SecureFileShredder.shredAndDelete(srcFile, sessionManager.settings.value.secureShredEnabled)
        }
    }

    suspend fun moveMediaToInternalStorage(item: MediaItemEntity): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!item.isExternal()) return@runCatching
            val srcUri = Uri.parse(item.externalDocUri!!)
            val dstFile = resolveEncryptedFile(item.encryptedFileName)
            dstFile.parentFile?.mkdirs()

            context.contentResolver.openInputStream(srcUri)?.use { ins ->
                dstFile.outputStream().use { out -> ins.copyTo(out, 65_536) }
            } ?: error("Vanjska datoteka nije dostupna (provjeri je li USB/SD spojen).")

            ChunkedAesGcmFile.readHeader(dstFile)

            requireDb().mediaDao().updateStorageLocation(item.id, StorageLocations.INTERNAL, null)
            SecureFileShredder.shredAndDeleteSafUri(context, srcUri, sessionManager.settings.value.secureShredEnabled)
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
                IntruderLogEntity(UUID.randomUUID().toString(), rec.attemptedPin, rec.timestamp, photoFileName, false)
            )
        }
        records.size
    }

    // --- Media Import (podržava i Move-Import #2 te automatski vraća obrisane/bez-albuma duplikate u ciljani album!) ---
    suspend fun importFromUri(
        uri: Uri,
        forcedType: String? = null,
        albumId: String? = null,
        skipDuplicates: Boolean = true,
        knownDisplayName: String? = null,
        knownMimeType: String? = null,
        deleteOriginalAfterVerify: Boolean = false
    ): ImportResult = withContext(Dispatchers.IO) {
        sessionManager.beginProtectedWork()
        var createdLocalEncFile: File? = null
        var createdExtDocUri: Uri? = null
        try {
            val cr = context.contentResolver
            val mime = knownMimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: runCatching { cr.getType(uri) }.getOrNull()
                ?: "application/octet-stream"
            val displayName = knownDisplayName?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(uri)
                ?: "Stavka_${System.currentTimeMillis() % 100000}"
            val type = forcedType ?: detectMediaType(mime, displayName)

            val id = UUID.randomUUID().toString()
            val encFileName = "m_${id}.enc"
            val settings = sessionManager.settings.value
            val useExternal = type == MediaTypes.VIDEO &&
                settings.importVideosToExternal &&
                !settings.externalStorageTreeUri.isNullOrBlank() &&
                sessionManager.currentMode() == VaultMode.REAL

            val fileKey = deriveFileKey(encFileName)
            var extDocUri: Uri? = null
            val encResult: ChunkedAesGcmFile.EncryptResult

            fun openSourceStream(): InputStream? {
                return runCatching { cr.openInputStream(uri) }.getOrNull()
                    ?: runCatching {
                        cr.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }
                    }.getOrNull()
            }

            if (useExternal) {
                if (!isExternalStorageAvailable()) {
                    VaultCrypto.wipe(fileKey)
                    return@withContext ImportResult.Failed(
                        "Vanjska SD/USB pohrana nije spojena — spoji uređaj ili isključi 'Uvozi videe na SD/USB' u Postavkama."
                    )
                }
                extDocUri = createExternalDocument(settings.externalStorageTreeUri!!, encFileName)
                    ?: run {
                        VaultCrypto.wipe(fileKey)
                        return@withContext ImportResult.Failed("Nije moguće kreirati datoteku na vanjskoj SD/USB pohrani.")
                    }
                createdExtDocUri = extDocUri
                encResult = try {
                    openSourceStream()?.use { ins ->
                        ChunkedAesGcmFile.encryptStreamToSafUri(context, ins, extDocUri, fileKey)
                    } ?: return@withContext ImportResult.Failed("Nije moguće otvoriti datoteku '$displayName' (provjeri postoji li još na toj lokaciji).")
                } finally {
                    VaultCrypto.wipe(fileKey)
                }
            } else {
                val encFile = resolveEncryptedFile(encFileName)
                createdLocalEncFile = encFile
                encResult = try {
                    openSourceStream()?.use { ins ->
                        ChunkedAesGcmFile.encryptStream(ins, encFile, fileKey)
                    } ?: return@withContext ImportResult.Failed("Nije moguće otvoriti datoteku '$displayName' (provjeri postoji li još na toj lokaciji).")
                } finally {
                    VaultCrypto.wipe(fileKey)
                }
            }

            if (skipDuplicates && encResult.sha256Hex.isNotEmpty()) {
                val existing = requireDb().mediaDao().findByHashIncludingTrash(encResult.sha256Hex)
                if (existing != null) {
                    if (extDocUri != null) {
                        SecureFileShredder.shredAndDeleteSafUri(context, extDocUri, false)
                    } else {
                        resolveEncryptedFile(encFileName).delete()
                    }
                    // Ako je stavka bila u Košu ili bez albuma (npr. obrisan album Step_Taboo), odmah je vrati i dodijeli!
                    if (existing.isTrashed()) {
                        requireDb().mediaDao().restoreFromTrash(existing.id)
                    }
                    if (albumId != null && (existing.albumId == null || existing.isTrashed())) {
                        requireDb().mediaDao().updateAlbum(existing.id, albumId)
                    }
                    if (deleteOriginalAfterVerify) {
                        runCatching { DocumentsContract.deleteDocument(cr, uri) }
                    }
                    return@withContext ImportResult.Duplicate(existing)
                }
            }

            // Verificiraj čitljivost enkriptiranog MYKV zaglavlja prije upisa u bazu i eventualnog brisanja originala (#2)
            if (extDocUri != null) {
                ChunkedAesGcmFile.readHeaderFromSafUri(context, extDocUri)
            } else {
                ChunkedAesGcmFile.readHeader(resolveEncryptedFile(encFileName))
            }

            val draftEntity = MediaItemEntity(
                id = id,
                type = type,
                title = displayName.substringBeforeLast('.').ifBlank { displayName },
                mimeType = mime,
                sizeBytes = encResult.plaintextLength,
                contentHash = encResult.sha256Hex,
                albumId = albumId,
                encryptedFileName = encFileName,
                createdAt = System.currentTimeMillis(),
                storageLocation = if (extDocUri != null) StorageLocations.EXTERNAL_SAF else StorageLocations.INTERNAL,
                externalDocUri = extDocUri?.toString()
            )
            val meta = extractMetadataAndEncryptThumb(draftEntity)
            val finalEntity = draftEntity.copy(
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                encryptedThumbName = meta.thumbFileName,
                dHash = meta.dHash
            )
            requireDb().mediaDao().insert(finalEntity)
            if (deleteOriginalAfterVerify) {
                runCatching { DocumentsContract.deleteDocument(cr, uri) }
            }
            ImportResult.Imported(finalEntity)
        } catch (e: Throwable) {
            runCatching { createdLocalEncFile?.delete() }
            runCatching {
                createdExtDocUri?.let { SecureFileShredder.shredAndDeleteSafUri(context, it, false) }
            }
            val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            ImportResult.Failed("${e.javaClass.simpleName}: $msg")
        } finally {
            sessionManager.endProtectedWork()
        }
    }

    /**
     * Rekurzivni uvoz cijele mape (SAF OpenDocumentTree) -> podmape automatski postaju albumi (#3)
     * + opcionalni Move-Import (#2) + otkazivanje!
     */
    suspend fun importFolderTree(
        treeUri: Uri,
        skipDuplicates: Boolean = true,
        deleteOriginalsAfterVerify: Boolean = false,
        shouldCancel: () -> Boolean = { false },
        onProgress: (done: Int, total: Int, folderName: String) -> Unit = { _, _, _ -> }
    ): FolderImportSummary = withContext(Dispatchers.IO) {
        sessionManager.beginProtectedWork()
        try {
            data class FoundDoc(val uri: Uri, val name: String, val mime: String, val folderName: String)

            val discovered = mutableListOf<FoundDoc>()
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootName = queryTreeDocDisplayName(treeUri, rootDocId) ?: "Uvezena mapa"

            fun walk(parentDocId: String, currentFolderName: String, depth: Int) {
                if (depth > 6 || shouldCancel()) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        if (shouldCancel()) return
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: ""
                        val mime = c.getString(2) ?: ""
                        if (name.startsWith(".")) continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, name.ifBlank { currentFolderName }, depth + 1)
                        } else if (
                            mime.startsWith("image/") ||
                            mime.startsWith("video/") ||
                            mime.startsWith("audio/") ||
                            name.lowercase().let { n ->
                                n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
                                    n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".heic") ||
                                    n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".webm") ||
                                    n.endsWith(".mp3") || n.endsWith(".m4a")
                            }
                        ) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            discovered.add(FoundDoc(docUri, name, mime, currentFolderName))
                        }
                    }
                }
            }

            walk(rootDocId, rootName, 0)

            val albumCache = HashMap<String, String>()
            var imported = 0
            var duplicates = 0
            var reassignedOrRestored = 0
            var deletedOriginals = 0
            var failed = 0
            var firstError: String? = null
            val createdAlbums = HashSet<String>()

            for ((idx, doc) in discovered.withIndex()) {
                if (shouldCancel()) break
                onProgress(idx + 1, discovered.size, doc.folderName)
                val albumId = albumCache.getOrPut(doc.folderName) {
                    val existed = requireDb().albumDao().findByName(doc.folderName) != null
                    val aid = getOrCreateAlbumId(doc.folderName)
                    if (!existed) createdAlbums.add(aid)
                    aid
                }
                when (
                    val res = importFromUri(
                        uri = doc.uri,
                        albumId = albumId,
                        skipDuplicates = skipDuplicates,
                        knownDisplayName = doc.name,
                        knownMimeType = doc.mime,
                        deleteOriginalAfterVerify = deleteOriginalsAfterVerify
                    )
                ) {
                    is ImportResult.Imported -> {
                        imported++
                        if (deleteOriginalsAfterVerify) deletedOriginals++
                    }
                    is ImportResult.Duplicate -> {
                        if (res.existing.albumId == null || res.existing.isTrashed()) {
                            reassignedOrRestored++
                        } else {
                            duplicates++
                        }
                        if (deleteOriginalsAfterVerify) deletedOriginals++
                    }
                    is ImportResult.Failed -> {
                        failed++
                        if (firstError == null) firstError = res.reason
                    }
                }
            }

            FolderImportSummary(imported, duplicates, failed, createdAlbums.size, firstError, reassignedOrRestored, deletedOriginals)
        } catch (e: Throwable) {
            FolderImportSummary(0, 0, 1, 0, "${e.javaClass.simpleName}: ${e.message ?: "Greška pri uvozu mape"}")
        } finally {
            sessionManager.endProtectedWork()
        }
    }

    private fun queryTreeDocDisplayName(treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return runCatching {
            context.contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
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

            val draft = MediaItemEntity(
                id = id, type = type, title = title, mimeType = mimeType,
                sizeBytes = encResult.plaintextLength, contentHash = encResult.sha256Hex,
                albumId = albumId, encryptedFileName = encFileName, createdAt = System.currentTimeMillis()
            )
            val meta = extractMetadataAndEncryptThumb(draft, prefix)
            val entity = draft.copy(
                durationMs = meta.durationMs, width = meta.width, height = meta.height,
                encryptedThumbName = meta.thumbFileName, dHash = meta.dHash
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

            val draft = MediaItemEntity(
                id = id, type = type, title = title, mimeType = mimeType,
                sizeBytes = encResult.plaintextLength, contentHash = encResult.sha256Hex,
                albumId = albumId, tagsCsv = tagsCsv, encryptedFileName = encFileName,
                createdAt = System.currentTimeMillis()
            )
            val meta = extractMetadataAndEncryptThumb(draft, prefix)
            val entity = draft.copy(
                durationMs = meta.durationMs, width = meta.width, height = meta.height,
                encryptedThumbName = meta.thumbFileName, dHash = meta.dHash
            )
            requireDb().mediaDao().insert(entity)
            ImportResult.Imported(entity)
        } catch (e: Exception) {
            ImportResult.Failed(e.message ?: "Greška pri enkripciji snimke")
        } finally {
            SecureFileShredder.shredAndDelete(tempFile, sessionManager.settings.value.secureShredEnabled)
        }
    }

    suspend fun updateVideoThumbnailAtPosition(mediaItemId: String, positionMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val item = requireDb().mediaDao().getById(mediaItemId) ?: return@withContext false
                val retriever = MediaMetadataRetriever()
                val reader = openRandomAccessReaderForItem(item)
                val frame: Bitmap? = try {
                    retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
                    retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(positionMs * 1000L)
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

                item.encryptedThumbName?.let { old ->
                    SecureFileShredder.shredAndDelete(resolveEncryptedFile(old), sessionManager.settings.value.secureShredEnabled)
                }
                requireDb().mediaDao().updateThumbnail(mediaItemId, newThumbName)
                true
            }.getOrDefault(false)
        }

    // --- Media CRUD, Koš za smeće (#3), Ocjene (#4) & Secure Shredder (#44) ---
    suspend fun deleteMediaItem(item: MediaItemEntity, permanent: Boolean = false) = withContext(Dispatchers.IO) {
        if (!permanent) {
            requireDb().mediaDao().softDelete(item.id, System.currentTimeMillis())
        } else {
            permanentlyShredMediaItem(item)
        }
    }

    suspend fun permanentlyShredMediaItem(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        val shred = sessionManager.settings.value.secureShredEnabled
        requireDb().mediaDao().deleteById(item.id)
        if (item.isExternal()) {
            SecureFileShredder.shredAndDeleteSafUri(context, Uri.parse(item.externalDocUri!!), shred)
        } else {
            SecureFileShredder.shredAndDelete(resolveEncryptedFile(item.encryptedFileName), shred)
        }
        item.encryptedThumbName?.let {
            SecureFileShredder.shredAndDelete(resolveEncryptedFile(it), shred)
        }
    }

    suspend fun batchDeleteMedia(items: List<MediaItemEntity>, permanent: Boolean = false) = withContext(Dispatchers.IO) {
        items.forEach { deleteMediaItem(it, permanent = permanent) }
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

    suspend fun updateMediaRating(mediaId: String, rating: Int) = withContext(Dispatchers.IO) {
        requireDb().mediaDao().updateRating(mediaId, rating.coerceIn(0, 5))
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

    suspend fun getLastWatchedVideo(): MediaItemEntity? = withContext(Dispatchers.IO) {
        requireDb().mediaDao().getLastWatchedVideo()
    }

    /**
     * #53 Računa 64-bit dHash za slike koje ga još nemaju (npr. uvezene prije v4.0) za detekciju sličnih fotki.
     */
    suspend fun ensureDHashesForAllImages(): Int = withContext(Dispatchers.IO) {
        val dao = requireDb().mediaDao()
        val missing = dao.getAllSnapshot().filter {
            (it.type == MediaTypes.IMAGE || it.type == MediaTypes.GIF) && it.dHash == 0L
        }
        var computed = 0
        for (item in missing) {
            runCatching {
                val srcName = item.encryptedThumbName ?: item.encryptedFileName
                val bytes = if (item.encryptedThumbName != null) decryptFileToBytes(srcName) else decryptMediaToBytes(item)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                VaultCrypto.wipe(bytes)
                if (bmp != null) {
                    val h = PerceptualHash.computeDHash64(bmp)
                    bmp.recycle()
                    if (h != 0L) {
                        dao.updateDHash(item.id, h)
                        computed++
                    }
                }
            }
        }
        computed
    }

    // --- Video Bookmarks ---
    suspend fun addVideoBookmark(mediaItemId: String, positionMs: Long, label: String) = withContext(Dispatchers.IO) {
        requireDb().videoBookmarkDao().insert(
            VideoBookmarkEntity(UUID.randomUUID().toString(), mediaItemId, positionMs, label.ifBlank { "Scena" }, System.currentTimeMillis())
        )
    }

    suspend fun deleteVideoBookmark(id: String) = withContext(Dispatchers.IO) {
        requireDb().videoBookmarkDao().deleteById(id)
    }

    // --- Albums ---
    suspend fun createAlbum(name: String) = withContext(Dispatchers.IO) {
        requireDb().albumDao().insert(AlbumEntity(UUID.randomUUID().toString(), name.trim(), System.currentTimeMillis()))
    }

    suspend fun getOrCreateAlbumId(name: String): String = withContext(Dispatchers.IO) {
        val dao = requireDb().albumDao()
        val existing = dao.findByName(name.trim())
        if (existing != null) return@withContext existing.id
        val id = UUID.randomUUID().toString()
        dao.insert(AlbumEntity(id, name.trim(), System.currentTimeMillis()))
        id
    }

    suspend fun deleteAlbum(albumId: String, moveMediaToTrash: Boolean = false) = withContext(Dispatchers.IO) {
        val all = requireDb().mediaDao().getAllSnapshot()
        val now = System.currentTimeMillis()
        all.filter { it.albumId == albumId }.forEach { m ->
            if (moveMediaToTrash) {
                requireDb().mediaDao().softDelete(m.id, now)
            } else {
                requireDb().mediaDao().updateAlbum(m.id, null)
            }
        }
        requireDb().albumDao().deleteById(albumId)
    }

    suspend fun setAlbumLocked(albumId: String, locked: Boolean) = withContext(Dispatchers.IO) {
        requireDb().albumDao().updateLocked(albumId, locked)
    }

    suspend fun setAlbumHidden(albumId: String, hidden: Boolean) = withContext(Dispatchers.IO) {
        requireDb().albumDao().updateHidden(albumId, hidden)
    }

    suspend fun setAlbumCover(albumId: String, coverMediaId: String?) = withContext(Dispatchers.IO) {
        requireDb().albumDao().updateCover(albumId, coverMediaId)
    }

    // --- v4.0 Dnevnik susreta (#16), Lista želja (#17), Chat Arhiva (#54) ---
    suspend fun upsertSessionLog(log: SessionLogEntity) = withContext(Dispatchers.IO) {
        requireDb().sessionLogDao().upsert(log)
    }

    suspend fun deleteSessionLog(id: String) = withContext(Dispatchers.IO) {
        requireDb().sessionLogDao().deleteById(id)
    }

    suspend fun upsertWishlistItem(item: WishlistItemEntity) = withContext(Dispatchers.IO) {
        requireDb().wishlistDao().upsert(item)
    }

    suspend fun toggleWishlistPurchased(item: WishlistItemEntity) = withContext(Dispatchers.IO) {
        requireDb().wishlistDao().updatePurchased(item.id, !item.purchased)
    }

    suspend fun deleteWishlistItem(id: String) = withContext(Dispatchers.IO) {
        requireDb().wishlistDao().deleteById(id)
    }

    suspend fun importChatArchiveFromUri(partnerId: String, uri: Uri): Result<ChatArchiveEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: error("Nije moguće pročitati .txt datoteku")
                val title = queryDisplayName(uri)?.substringBeforeLast('.')?.ifBlank { "Razgovor" } ?: "Razgovor"
                val parsed = ChatArchiveParser.parseText(raw)
                require(parsed.isNotEmpty()) { "Datoteka ne sadrži poruke" }
                val entity = ChatArchiveEntity(
                    id = UUID.randomUUID().toString(),
                    partnerId = partnerId,
                    title = title,
                    messagesJson = ChatArchiveParser.toJson(parsed),
                    messageCount = parsed.size,
                    importedAt = System.currentTimeMillis()
                )
                requireDb().chatArchiveDao().insert(entity)
                entity
            }
        }

    suspend fun deleteChatArchive(id: String) = withContext(Dispatchers.IO) {
        requireDb().chatArchiveDao().deleteById(id)
    }

    // --- Smart Playlists (#24) ---
    suspend fun upsertSmartPlaylist(playlist: SmartPlaylistEntity) = withContext(Dispatchers.IO) {
        requireDb().smartPlaylistDao().upsert(playlist)
    }

    suspend fun deleteSmartPlaylist(id: String) = withContext(Dispatchers.IO) {
        requireDb().smartPlaylistDao().deleteById(id)
    }

    // --- 18+ Alt-Računi i Lozinke (#47) ---
    suspend fun upsertAdultAccount(account: AdultAccountEntity) = withContext(Dispatchers.IO) {
        requireDb().adultAccountDao().upsert(account)
    }

    suspend fun toggleAdultAccountFavorite(account: AdultAccountEntity) = withContext(Dispatchers.IO) {
        requireDb().adultAccountDao().updateFavorite(account.id, !account.isFavorite)
    }

    suspend fun deleteAdultAccount(id: String) = withContext(Dispatchers.IO) {
        requireDb().adultAccountDao().deleteById(id)
    }

    // --- Sexting Notes & Sets ---
    suspend fun upsertSextingNote(note: SextingNoteEntity) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().upsert(note)
    }

    suspend fun toggleSextingFavorite(note: SextingNoteEntity) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().updateFavorite(note.id, !note.isFavorite)
    }

    suspend fun deleteSextingNote(id: String) = withContext(Dispatchers.IO) {
        requireDb().sextingNoteDao().deleteById(id)
    }

    suspend fun createSextingSet(title: String, description: String): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        requireDb().sextingSetDao().upsertSet(SextingSetEntity(id, title.trim(), description.trim(), System.currentTimeMillis()))
        id
    }

    suspend fun addStepToSextingSet(setId: String, orderIndex: Int, mediaItemId: String?, caption: String) =
        withContext(Dispatchers.IO) {
            requireDb().sextingSetDao().upsertStep(
                SextingSetStepEntity(UUID.randomUUID().toString(), setId, orderIndex, mediaItemId, caption.trim())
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
            SextingSetSendLogEntity(UUID.randomUUID().toString(), setId, partnerId, note.trim(), System.currentTimeMillis())
        )
    }

    // --- Kink Matrix & Custom Prompts ---
    suspend fun upsertKinkEntry(entry: KinkEntryEntity) = withContext(Dispatchers.IO) {
        requireDb().kinkDao().upsert(entry)
    }

    suspend fun deleteKinkEntry(id: String) = withContext(Dispatchers.IO) {
        requireDb().kinkDao().deleteById(id)
    }

    suspend fun addCustomPrompt(intensity: String, type: String, text: String) = withContext(Dispatchers.IO) {
        requireDb().customPromptDao().upsert(
            CustomPromptEntity(UUID.randomUUID().toString(), intensity, type, text.trim(), System.currentTimeMillis())
        )
    }

    suspend fun deleteCustomPrompt(id: String) = withContext(Dispatchers.IO) {
        requireDb().customPromptDao().deleteById(id)
    }

    // --- Partners & Share Logs (uključujući #34 provjeru duplog slanja!) ---
    suspend fun upsertPartner(partner: PartnerEntity) = withContext(Dispatchers.IO) {
        requireDb().partnerDao().upsert(partner)
    }

    suspend fun deletePartner(id: String) = withContext(Dispatchers.IO) {
        requireDb().partnerDao().deleteById(id)
    }

    suspend fun logSharedMedia(partnerId: String, mediaItemId: String, watermarkText: String = "", note: String = "") =
        withContext(Dispatchers.IO) {
            requireDb().shareLogDao().insert(
                ShareLogEntity(UUID.randomUUID().toString(), partnerId, mediaItemId, watermarkText, note, System.currentTimeMillis())
            )
        }

    suspend fun getShareHistoryForPartnerAndMedia(partnerId: String, mediaItemId: String): List<ShareLogEntity> =
        withContext(Dispatchers.IO) {
            requireDb().shareLogDao().getForPartnerAndMedia(partnerId, mediaItemId)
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
        log.encryptedPhotoFileName?.let {
            SecureFileShredder.shredAndDelete(resolveEncryptedFile(it), sessionManager.settings.value.secureShredEnabled)
        }
    }

    suspend fun clearAllIntruderLogs() = withContext(Dispatchers.IO) {
        val shred = sessionManager.settings.value.secureShredEnabled
        sessionManager.getMediaDir().listFiles { f -> f.name.startsWith("intruder_") }?.forEach {
            SecureFileShredder.shredAndDelete(it, shred)
        }
        requireDb().intruderLogDao().deleteAll()
    }

    // --- Storage Stats ---
    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val items = requireDb().mediaDao().getAllSnapshot()
        val totalInternalDisk = sessionManager.getMediaDir()
            .walkTopDown()
            .filter { it.isFile && it.name != ".nomedia" }
            .sumOf { it.length() }
        StorageStats(
            mediaCount = items.size,
            imageCount = items.count { it.type == MediaTypes.IMAGE || it.type == MediaTypes.GIF },
            videoCount = items.count { it.type == MediaTypes.VIDEO },
            audioCount = items.count { it.type == MediaTypes.AUDIO },
            externalCount = items.count { it.isExternal() },
            totalEncryptedBytes = totalInternalDisk
        )
    }

    // --- Encrypted Backup (.mvault) v4 + Inkrementalni način (#42) ---
    suspend fun exportEncryptedBackup(
        destinationUri: Uri,
        backupPassword: String,
        incrementalOnly: Boolean = false
    ): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sinceMs = if (incrementalOnly) sessionManager.settings.value.lastBackupTimestampMs else 0L
                val database = requireDb()
                val albums = database.albumDao().getAllSnapshot()
                val allMedia = database.mediaDao().getAllSnapshot()
                val mediaToExport = if (sinceMs > 0L) allMedia.filter { it.createdAt >= sinceMs } else allMedia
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
                val smartPlaylists = database.smartPlaylistDao().getAllSnapshot()
                val adultAccounts = database.adultAccountDao().getAllSnapshot()
                val sessionLogs = database.sessionLogDao().getAllSnapshot()
                val wishlistItems = database.wishlistDao().getAllSnapshot()
                val chatArchives = database.chatArchiveDao().getAllSnapshot()

                val manifestBytes = VaultBackupSerializer.buildManifestJson(
                    albums, mediaToExport, videoBookmarks, sexting, partners, shareLogs, bookmarks,
                    sets, steps, setLogs, kinks, prompts, smartPlaylists, adultAccounts,
                    sessionLogs, wishlistItems, chatArchives
                ).toByteArray(Charsets.UTF_8)

                val entries = mutableListOf<BackupCryptoCodec.ArchiveEntry>()
                entries.add(
                    BackupCryptoCodec.ArchiveEntry("manifest.json", manifestBytes.size.toLong()) {
                        ByteArrayInputStream(manifestBytes)
                    }
                )

                val addedNames = hashSetOf<String>()
                for (m in mediaToExport) {
                    if (addedNames.add(m.encryptedFileName)) {
                        if (m.isExternal()) {
                            if (isExternalItemAccessible(m)) {
                                val hdr = ChunkedAesGcmFile.readHeaderFromSafUri(context, Uri.parse(m.externalDocUri!!))
                                entries.add(
                                    BackupCryptoCodec.ArchiveEntry("file/${m.encryptedFileName}", hdr.plaintextLength) {
                                        openDecryptedItemStream(m)
                                    }
                                )
                            }
                        } else {
                            val encFile = resolveEncryptedFile(m.encryptedFileName)
                            if (encFile.exists()) {
                                val hdr = ChunkedAesGcmFile.readHeader(encFile)
                                entries.add(
                                    BackupCryptoCodec.ArchiveEntry("file/${m.encryptedFileName}", hdr.plaintextLength) {
                                        val key = deriveFileKey(m.encryptedFileName)
                                        VaultBackupSerializer.openDecryptedInputStream(encFile, key).also {
                                            VaultCrypto.wipe(key)
                                        }
                                    }
                                )
                            }
                        }
                    }
                    val tName = m.encryptedThumbName
                    if (tName != null && addedNames.add(tName)) {
                        val encThumb = resolveEncryptedFile(tName)
                        if (encThumb.exists()) {
                            val hdr = ChunkedAesGcmFile.readHeader(encThumb)
                            entries.add(
                                BackupCryptoCodec.ArchiveEntry("file/$tName", hdr.plaintextLength) {
                                    val key = deriveFileKey(tName)
                                    VaultBackupSerializer.openDecryptedInputStream(encThumb, key).also {
                                        VaultCrypto.wipe(key)
                                    }
                                }
                            )
                        }
                    }
                }

                context.contentResolver.openOutputStream(destinationUri)?.use { os ->
                    BackupCryptoCodec.writeEncryptedBackup(backupPassword.toCharArray(), entries, os)
                } ?: error("Nije moguće otvoriti odredišnu datoteku")

                sessionManager.updateSettings { it.copy(lastBackupTimestampMs = System.currentTimeMillis()) }
                mediaToExport.size + sexting.size + partners.size + bookmarks.size + sets.size + kinks.size + adultAccounts.size + sessionLogs.size + wishlistItems.size
            }
        }

    private fun openDecryptedItemStream(item: MediaItemEntity): InputStream {
        val reader = openRandomAccessReaderForItem(item)
        return object : InputStream() {
            private var pos = 0L
            private val oneByte = ByteArray(1)
            override fun read(): Int {
                val r = read(oneByte, 0, 1)
                return if (r == -1) -1 else oneByte[0].toInt() and 0xFF
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= reader.plaintextLength) return -1
                val r = reader.read(pos, b, off, len)
                if (r > 0) pos += r
                return r
            }
            override fun close() = reader.close()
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
                        database.albumDao().insert(
                            AlbumEntity(o.getString("id"), o.getString("name"), o.getLong("createdAt"), o.optBoolean("isLocked", false), o.optBoolean("isHidden", false))
                        )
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
                                createdAt = o.getLong("createdAt"), notes = o.optString("notes", ""),
                                rating = o.optInt("rating", 0), dHash = o.optLong("dHash", 0L)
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
                                o.getLong("createdAt"), o.optLong("updatedAt", o.getLong("createdAt")),
                                o.optString("attachedMediaIdsCsv", "")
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
                                o.optString("notes", ""), o.getLong("createdAt"),
                                o.optString("microCode", "")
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
                root.optJSONArray("sextingSets")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.sextingSetDao().upsertSet(SextingSetEntity(o.getString("id"), o.getString("title"), o.optString("description", ""), o.getLong("createdAt")))
                        totalRecords++
                    }
                }
                root.optJSONArray("sextingSetSteps")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.sextingSetDao().upsertStep(
                                SextingSetStepEntity(o.getString("id"), o.getString("setId"), o.getInt("orderIndex"), if (o.isNull("mediaItemId")) null else o.getString("mediaItemId"), o.optString("caption", ""))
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
                            KinkEntryEntity(o.getString("id"), o.getString("ownerId"), o.getString("kinkName"), o.optString("category", "Općenito"), o.optString("status", KinkStatuses.MAYBE), o.optString("notes", ""), o.optLong("updatedAt", System.currentTimeMillis()))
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
                root.optJSONArray("smartPlaylists")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.smartPlaylistDao().upsert(
                            SmartPlaylistEntity(
                                o.getString("id"), o.getString("name"), o.optString("mediaTypeFilter", "ALL"),
                                o.optString("requiredTag", ""), o.optInt("minDurationMin", 0),
                                o.optInt("minRating", 0), o.optBoolean("onlyUnwatched", false),
                                o.optBoolean("onlyNeverShared", false), o.optBoolean("onlyFavorites", false),
                                o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("adultAccounts")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.adultAccountDao().upsert(
                            AdultAccountEntity(
                                o.getString("id"), o.getString("serviceName"), o.getString("username"),
                                o.optString("email", ""), o.getString("password"), o.optString("url", ""),
                                o.optString("recoveryCodes", ""), o.optString("notes", ""),
                                o.optBoolean("isFavorite", false), o.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("sessionLogs")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.sessionLogDao().upsert(
                            SessionLogEntity(
                                o.getString("id"), if (o.isNull("partnerId")) null else o.getString("partnerId"),
                                o.getString("title"), o.getLong("dateMs"), o.optInt("rating", 5),
                                o.optString("notes", ""), o.optString("linkedMediaIdsCsv", ""), o.getLong("createdAt")
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("wishlistItems")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        database.wishlistDao().upsert(
                            WishlistItemEntity(
                                o.getString("id"), o.getString("title"), o.optString("category", "Igračke"),
                                o.optString("price", ""), o.optString("sizeInfo", ""), o.optString("url", ""),
                                o.optString("partnerName", ""), o.optBoolean("purchased", false),
                                o.optString("notes", ""), o.getLong("createdAt")
                            )
                        )
                        totalRecords++
                    }
                }
                root.optJSONArray("chatArchives")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        runCatching {
                            database.chatArchiveDao().insert(
                                ChatArchiveEntity(o.getString("id"), o.getString("partnerId"), o.getString("title"), o.getString("messagesJson"), o.optInt("messageCount", 0), o.getLong("importedAt"))
                            )
                            totalRecords++
                        }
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
        val thumbFileName: String? = null,
        val dHash: Long = 0L
    )

    private fun extractMetadataAndEncryptThumb(
        item: MediaItemEntity,
        subFolderPrefix: String = ""
    ): ExtractedMeta {
        return when (item.type) {
            MediaTypes.IMAGE, MediaTypes.GIF -> {
                runCatching {
                    val plainBytes = decryptMediaToBytes(item)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size, bounds)
                    val w = bounds.outWidth.coerceAtLeast(0)
                    val h = bounds.outHeight.coerceAtLeast(0)

                    val sample = calculateInSampleSize(w, h, 420, 420)
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size, decodeOpts)
                    VaultCrypto.wipe(plainBytes)

                    var computedDHash = 0L
                    val thumbName = if (bmp != null) {
                        computedDHash = runCatching { PerceptualHash.computeDHash64(bmp) }.getOrDefault(0L)
                        val thumbJpeg = bitmapToThumbJpeg(bmp)
                        bmp.recycle()
                        val tName = "${subFolderPrefix}t_${item.id}.enc"
                        val tKey = deriveFileKey(tName)
                        try {
                            ChunkedAesGcmFile.encryptBytes(thumbJpeg, resolveEncryptedFile(tName), tKey)
                            tName
                        } finally {
                            VaultCrypto.wipe(tKey)
                        }
                    } else null
                    ExtractedMeta(width = w, height = h, thumbFileName = thumbName, dHash = computedDHash)
                }.getOrDefault(ExtractedMeta())
            }

            MediaTypes.VIDEO -> {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    val reader = openRandomAccessReaderForItem(item)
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
                            val tName = "${subFolderPrefix}t_${item.id}.enc"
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
                    val reader = openRandomAccessReaderForItem(item)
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
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true)
        } else src
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        if (scaled !== src) scaled.recycle()
        return out.toByteArray()
    }

    private fun calculateInSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var inSample = 1
        if (h > reqH || w > reqW) {
            val halfH = h / 2; val halfW = w / 2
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
