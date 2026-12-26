package com.privatno.trezor.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.privatno.trezor.security.ChunkedAesGcmFile
import com.privatno.trezor.security.SecureFileShredder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class OrphanFileInfo(
    val file: File,
    val relativeName: String,
    val sizeBytes: Long
)

data class BackupVerifySummary(
    val manifestVersion: Int,
    val mediaCount: Int,
    val fileEntryCount: Int,
    val totalArchivePlainBytes: Long
)

data class ExternalSyncSummary(
    val syncedFiles: Int,
    val skippedExisting: Int,
    val failed: Int,
    val totalBytesSynced: Long
)

enum class UniversalSearchCategory(val labelHr: String) {
    MEDIA("Mediji"),
    ALBUM("Albumi"),
    SEXTING("Sexting"),
    PARTNER("Partneri"),
    SESSION("Dnevnik"),
    CHAT("Razgovori"),
    BOOKMARK("Linkovi"),
    WISHLIST("Lista želja"),
    ACCOUNT("18+ Računi")
}

data class UniversalSearchHit(
    val id: String,
    val category: UniversalSearchCategory,
    val title: String,
    val subtitle: String,
    val mediaType: String? = null,
    val partnerId: String? = null
)

/**
 * v5.0 Domenski upravitelj za održavanje trezora (#3 Koš za smeće, #5 Izvoz iz trezora,
 * #11 Čistač siročadi, #13 Verifikacija backupa & USB-C Sync, #15 Globalna pretraga, #18 Modularizacija).
 */
class VaultMaintenanceManager(
    private val context: Context,
    private val repo: VaultRepository
) {
    // --- #3 Koš za smeće (Soft Delete + Restore + Auto-Purge) ---
    suspend fun moveToTrash(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        repo.requireDb().mediaDao().softDelete(item.id, System.currentTimeMillis())
    }

    suspend fun restoreFromTrash(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        repo.requireDb().mediaDao().restoreFromTrash(item.id)
    }

    suspend fun permanentlyDeleteFromTrash(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        repo.permanentlyShredMediaItem(item)
    }

    suspend fun emptyTrash(): Int = withContext(Dispatchers.IO) {
        val trashed = repo.requireDb().mediaDao().getTrashedSnapshot()
        trashed.forEach { repo.permanentlyShredMediaItem(it) }
        trashed.size
    }

    suspend fun purgeExpiredTrash(): Int = withContext(Dispatchers.IO) {
        val days = repo.sessionManager.settings.value.trashRetentionDays
        val now = System.currentTimeMillis()
        val trashed = repo.requireDb().mediaDao().getTrashedSnapshot()
        var purged = 0
        for (item in trashed) {
            val delAt = item.deletedAt ?: continue
            if (VaultV5Helpers.isTrashExpired(delAt, now, days)) {
                repo.permanentlyShredMediaItem(item)
                purged++
            }
        }
        purged
    }

    // --- #11 Čistač siročadi (Orphan File Cleaner) ---
    suspend fun scanOrphanFiles(): List<OrphanFileInfo> = withContext(Dispatchers.IO) {
        val mediaDir = repo.sessionManager.getMediaDir()
        val db = repo.requireDb()
        val referenced = HashSet<String>()
        db.mediaDao().getAllIncludingTrashedSnapshot().forEach { m ->
            referenced.add(m.encryptedFileName)
            m.encryptedThumbName?.let { referenced.add(it) }
        }
        // Zadrži i intruder slike iz baze
        val basePath = mediaDir.canonicalPath
        val orphans = mutableListOf<OrphanFileInfo>()
        mediaDir.walkTopDown().forEach { f ->
            if (!f.isFile || f.name == ".nomedia") return@forEach
            val rel = f.canonicalPath.removePrefix(basePath).trimStart(File.separatorChar)
                .replace(File.separatorChar, '/')
            if (rel.startsWith("intruder_")) return@forEach
            if (rel !in referenced) {
                orphans.add(OrphanFileInfo(f, rel, f.length()))
            }
        }
        orphans.sortedByDescending { it.sizeBytes }
    }

    suspend fun shredOrphanFiles(files: List<OrphanFileInfo>): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val shred = repo.sessionManager.settings.value.secureShredEnabled
        var count = 0
        var bytes = 0L
        for (o in files) {
            if (o.file.exists()) {
                bytes += o.sizeBytes
                SecureFileShredder.shredAndDelete(o.file, shred)
                count++
            }
        }
        count to bytes
    }

    // --- #5 Izvoz pojedine datoteke natrag iz trezora ("Vrati iz trezora") ---
    suspend fun exportMediaToSafUri(item: MediaItemEntity, destUri: Uri): Result<Long> =
        withContext(Dispatchers.IO) {
            repo.sessionManager.beginProtectedWork()
            try {
                runCatching {
                    val out = context.contentResolver.openOutputStream(destUri)
                        ?: error("Nije moguće otvoriti odredišnu datoteku za pisanje.")
                    var written = 0L
                    out.use { os ->
                        repo.openRandomAccessReaderForItem(item).use { reader ->
                            val buf = ByteArray(reader.chunkSize)
                            var pos = 0L
                            while (pos < reader.plaintextLength) {
                                val r = reader.read(pos, buf, 0, buf.size)
                                if (r <= 0) break
                                os.write(buf, 0, r)
                                pos += r
                                written += r
                            }
                        }
                    }
                    written
                }
            } finally {
                repo.sessionManager.endProtectedWork()
            }
        }

    // --- #13 Verifikacija .mvault backup datoteke bez mijenjanja baze ---
    suspend fun verifyBackupFile(sourceUri: Uri, password: String): Result<BackupVerifySummary> =
        withContext(Dispatchers.IO) {
            repo.sessionManager.beginProtectedWork()
            try {
                runCatching {
                    context.contentResolver.openInputStream(sourceUri)?.use { ins ->
                        BackupCryptoCodec.verifyEncryptedBackup(password.toCharArray(), ins)
                    } ?: error("Nije moguće otvoriti .mvault datoteku.")
                }
            } finally {
                repo.sessionManager.endProtectedWork()
            }
        }

    // --- #13 1-tap Offline USB-C / SD Inkrementalni Sync enkriptiranih datoteka ---
    suspend fun syncVaultToExternalFolder(
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> }
    ): Result<ExternalSyncSummary> = withContext(Dispatchers.IO) {
        repo.sessionManager.beginProtectedWork()
        try {
            runCatching {
                val treeStr = repo.sessionManager.settings.value.externalStorageTreeUri
                    ?: error("Prvo odaberi vanjsku SD/USB-C mapu u Postavkama.")
                if (!repo.isExternalStorageAvailable()) {
                    error("Vanjska SD/USB-C pohrana trenutno nije spojena.")
                }
                val treeUri = Uri.parse(treeStr)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)

                // Pronađi već sinkronizirane nazive datoteka u vanjskoj mapi
                val existingNames = HashSet<String>()
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        c.getString(0)?.let { existingNames.add(it) }
                    }
                }

                val mediaDir = repo.sessionManager.getMediaDir()
                val basePath = mediaDir.canonicalPath
                val localFiles = mediaDir.walkTopDown()
                    .filter { it.isFile && it.name != ".nomedia" && !it.name.endsWith(".tmp") }
                    .toList()

                var synced = 0
                var skipped = 0
                var failed = 0
                var bytesSynced = 0L

                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
                localFiles.forEachIndexed { idx, file ->
                    val safeName = "sync_" + file.canonicalPath.removePrefix(basePath)
                        .trimStart(File.separatorChar)
                        .replace(File.separatorChar, '_')
                    onProgress(idx + 1, localFiles.size, file.name)
                    if (safeName in existingNames) {
                        skipped++
                        return@forEachIndexed
                    }
                    val ok = runCatching {
                        val dstUri = DocumentsContract.createDocument(
                            context.contentResolver,
                            parentDocUri,
                            "application/octet-stream",
                            safeName
                        ) ?: error("Neuspjelo kreiranje na SD/USB")
                        context.contentResolver.openOutputStream(dstUri)?.use { os ->
                            file.inputStream().use { ins -> ins.copyTo(os, 65_536) }
                        } ?: error("Neuspjelo pisanje na SD/USB")
                        bytesSynced += file.length()
                    }.isSuccess
                    if (ok) synced++ else failed++
                }

                ExternalSyncSummary(synced, skipped, failed, bytesSynced)
            }
        } finally {
            repo.sessionManager.endProtectedWork()
        }
    }

    // --- #15 Globalna pretraga kroz cijeli trezor (Universal Search) ---
    suspend fun searchAll(rawQuery: String): List<UniversalSearchHit> = withContext(Dispatchers.IO) {
        val q = rawQuery.trim().lowercase()
        if (q.length < 2) return@withContext emptyList()

        val db = repo.requireDb()
        val hits = mutableListOf<UniversalSearchHit>()

        db.mediaDao().getAllSnapshot()
            .filter {
                it.title.lowercase().contains(q) ||
                    it.tagsCsv.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
            .take(30)
            .forEach { m ->
                hits.add(
                    UniversalSearchHit(
                        id = m.id,
                        category = UniversalSearchCategory.MEDIA,
                        title = m.title,
                        subtitle = "${m.type} • ${m.tagsCsv.ifBlank { "Bez tagova" }}",
                        mediaType = m.type
                    )
                )
            }

        db.albumDao().getAllSnapshot()
            .filter { it.name.lowercase().contains(q) }
            .forEach { a ->
                hits.add(UniversalSearchHit(a.id, UniversalSearchCategory.ALBUM, a.name, "Album"))
            }

        db.sextingNoteDao().getAllSnapshot()
            .filter {
                it.title.lowercase().contains(q) ||
                    it.content.lowercase().contains(q) ||
                    it.tagsCsv.lowercase().contains(q)
            }
            .take(20)
            .forEach { n ->
                hits.add(
                    UniversalSearchHit(
                        n.id,
                        UniversalSearchCategory.SEXTING,
                        n.title.ifBlank { n.category },
                        n.content.take(90)
                    )
                )
            }

        val partners = db.partnerDao().getAllSnapshot()
        val partnerNames = partners.associate { it.id to it.name }
        partners
            .filter {
                it.name.lowercase().contains(q) ||
                    it.platform.lowercase().contains(q) ||
                    it.preferences.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
            .forEach { p ->
                hits.add(
                    UniversalSearchHit(
                        p.id,
                        UniversalSearchCategory.PARTNER,
                        p.name,
                        p.platform.ifBlank { p.preferences.take(60) },
                        partnerId = p.id
                    )
                )
            }

        db.sessionLogDao().getAllSnapshot()
            .filter { it.title.lowercase().contains(q) || it.notes.lowercase().contains(q) }
            .take(15)
            .forEach { s ->
                hits.add(
                    UniversalSearchHit(
                        s.id,
                        UniversalSearchCategory.SESSION,
                        s.title,
                        "${partnerNames[s.partnerId] ?: "Solo"} • ${"★".repeat(s.rating.coerceIn(1, 5))}"
                    )
                )
            }

        db.chatArchiveDao().getAllSnapshot()
            .filter { it.title.lowercase().contains(q) || it.messagesJson.lowercase().contains(q) }
            .take(15)
            .forEach { c ->
                hits.add(
                    UniversalSearchHit(
                        c.id,
                        UniversalSearchCategory.CHAT,
                        c.title,
                        "Razgovor (${partnerNames[c.partnerId] ?: "Partner"}) • ${c.messageCount} poruka",
                        partnerId = c.partnerId
                    )
                )
            }

        db.bookmarkDao().getAllSnapshot()
            .filter {
                it.title.lowercase().contains(q) ||
                    it.url.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
            .take(15)
            .forEach { b ->
                hits.add(UniversalSearchHit(b.id, UniversalSearchCategory.BOOKMARK, b.title, b.url))
            }

        db.wishlistDao().getAllSnapshot()
            .filter {
                it.title.lowercase().contains(q) ||
                    it.category.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
            .take(15)
            .forEach { w ->
                hits.add(UniversalSearchHit(w.id, UniversalSearchCategory.WISHLIST, w.title, "${w.category} • ${w.price}"))
            }

        db.adultAccountDao().getAllSnapshot()
            .filter {
                it.serviceName.lowercase().contains(q) ||
                    it.username.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
            .take(15)
            .forEach { acc ->
                hits.add(UniversalSearchHit(acc.id, UniversalSearchCategory.ACCOUNT, acc.serviceName, acc.username))
            }

        hits
    }
}
