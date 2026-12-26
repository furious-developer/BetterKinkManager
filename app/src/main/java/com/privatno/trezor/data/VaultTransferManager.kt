package com.privatno.trezor.data

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TransferProgress(
    val label: String,
    val detail: String,
    val done: Int = 0,
    val total: Int = 0,
    val cancellable: Boolean = true
) {
    val fraction: Float?
        get() = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
}

/**
 * #1 Globalni pozadinski TransferManager na razini aplikacije (AppScope):
 * Preživljava prebacivanje tabova i rotaciju ekrana! Podržava otkazivanje,
 * Move-Import (#2), Backup Export/Import/Verify (#13) i USB-C/SD Sync (#13).
 */
class VaultTransferManager(
    private val appScope: CoroutineScope,
    private val repository: VaultRepository
) {
    private val _progress = MutableStateFlow<TransferProgress?>(null)
    val progress: StateFlow<TransferProgress?> = _progress.asStateFlow()

    private val _lastBannerMessage = MutableStateFlow<String?>(null)
    val lastBannerMessage: StateFlow<String?> = _lastBannerMessage.asStateFlow()

    private val _pendingOriginalDeleteUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingOriginalDeleteUris: StateFlow<List<Uri>> = _pendingOriginalDeleteUris.asStateFlow()

    private var activeJob: Job? = null

    fun clearBanner() {
        _lastBannerMessage.value = null
    }

    fun clearPendingDeleteUris() {
        _pendingOriginalDeleteUris.value = emptyList()
    }

    fun cancelActiveTransfer() {
        activeJob?.cancel()
        activeJob = null
        _progress.value = null
    }

    fun startMultiFileImport(
        uris: List<Uri>,
        albumId: String?,
        deleteOriginalsAfterVerify: Boolean = false
    ) {
        if (uris.isEmpty()) return
        if (activeJob?.isActive == true) {
            _lastBannerMessage.value = "Prijenos je već u tijeku — pričekaj ili ga otkaži."
            return
        }
        activeJob = appScope.launch {
            _progress.value = TransferProgress("Uvoz medija", "Priprema...", 0, uris.size)
            var imported = 0
            var duplicates = 0
            var movedOriginalsDeleted = 0
            var failed = 0
            var firstError: String? = null
            val importedUris = mutableListOf<Uri>()
            try {
                uris.forEachIndexed { idx, uri ->
                    if (!isActive) throw CancellationException()
                    _progress.value = TransferProgress(
                        label = if (deleteOriginalsAfterVerify) "Premještanje u trezor" else "Uvoz u trezor",
                        detail = "Enkriptiranje ${idx + 1}/${uris.size}...",
                        done = idx,
                        total = uris.size
                    )
                    when (
                        val res = repository.importFromUri(
                            uri = uri,
                            albumId = albumId,
                            skipDuplicates = true,
                            deleteOriginalAfterVerify = deleteOriginalsAfterVerify
                        )
                    ) {
                        is ImportResult.Imported -> {
                            imported++
                            if (deleteOriginalsAfterVerify) movedOriginalsDeleted++ else importedUris.add(uri)
                        }
                        is ImportResult.Duplicate -> duplicates++
                        is ImportResult.Failed -> {
                            failed++
                            if (firstError == null) firstError = res.reason
                        }
                    }
                }
                _lastBannerMessage.value = buildString {
                    append("Uvezeno: $imported")
                    if (duplicates > 0) append(" • Već u trezoru/vraćeno: $duplicates")
                    if (movedOriginalsDeleted > 0) append(" • Obrisano originala: $movedOriginalsDeleted")
                    if (failed > 0) append(" • Grešaka: $failed")
                    if (!firstError.isNullOrBlank()) append("\nRazlog: $firstError")
                }
                if (importedUris.isNotEmpty() && !deleteOriginalsAfterVerify) {
                    _pendingOriginalDeleteUris.value = importedUris
                }
            } catch (_: CancellationException) {
                _lastBannerMessage.value = "Uvoz zaustavljen (do sad uvezeno: $imported)."
            } finally {
                _progress.value = null
            }
        }
    }

    fun startFolderImport(
        treeUri: Uri,
        deleteOriginalsAfterVerify: Boolean = false
    ) {
        if (activeJob?.isActive == true) {
            _lastBannerMessage.value = "Prijenos je već u tijeku — pričekaj ili ga otkaži."
            return
        }
        activeJob = appScope.launch {
            _progress.value = TransferProgress(
                label = if (deleteOriginalsAfterVerify) "Premještanje mape (#2)" else "Uvoz mape",
                detail = "Skeniranje datoteka...",
                done = 0,
                total = 0
            )
            try {
                val summary = repository.importFolderTree(
                    treeUri = treeUri,
                    skipDuplicates = true,
                    deleteOriginalsAfterVerify = deleteOriginalsAfterVerify,
                    shouldCancel = { !isActive }
                ) { done, total, folder ->
                    _progress.value = TransferProgress(
                        label = if (deleteOriginalsAfterVerify) "Premještanje '$folder'" else "Uvoz '$folder'",
                        detail = "$done / $total",
                        done = done,
                        total = total
                    )
                }
                _lastBannerMessage.value = buildString {
                    append("Mapa obrađena: ${summary.imported} novih • ${summary.albumsCreated} albuma")
                    if (summary.reassignedOrRestored > 0) append(" • Vraćeno u album: ${summary.reassignedOrRestored}")
                    if (summary.duplicates > 0) append(" • Duplikata: ${summary.duplicates}")
                    if (summary.deletedOriginals > 0) append(" • Obrisano originala: ${summary.deletedOriginals}")
                    if (summary.failed > 0) append(" • Grešaka: ${summary.failed}")
                    if (!summary.firstError.isNullOrBlank()) append("\nRazlog: ${summary.firstError}")
                }
            } catch (_: CancellationException) {
                _lastBannerMessage.value = "Uvoz mape je otkazan."
            } finally {
                _progress.value = null
            }
        }
    }

    fun startBackupExport(uri: Uri, password: String, incrementalOnly: Boolean) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            _progress.value = TransferProgress(
                label = if (incrementalOnly) "Inkrementalni backup" else "Puni .mvault backup",
                detail = "Enkriptiranje arhive...",
                cancellable = false
            )
            try {
                val res = repository.exportEncryptedBackup(uri, password, incrementalOnly = incrementalOnly)
                _lastBannerMessage.value = res.fold(
                    onSuccess = { cnt ->
                        if (incrementalOnly) "Inkrementalni backup uspješno izvezen ($cnt zapisa)."
                        else "Puni backup uspješno izvezen ($cnt zapisa)."
                    },
                    onFailure = { e -> "Greška pri izvozu: ${e.message}" }
                )
            } finally {
                _progress.value = null
            }
        }
    }

    fun startBackupImport(uri: Uri, password: String) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            _progress.value = TransferProgress(
                label = "Uvoz .mvault backupa",
                detail = "Dekriptiranje i spremanje...",
                cancellable = false
            )
            try {
                val res = repository.importEncryptedBackup(uri, password)
                _lastBannerMessage.value = res.fold(
                    onSuccess = { cnt -> "Backup uspješno uvezen ($cnt zapisa)." },
                    onFailure = { "Neispravna lozinka ili oštećena .mvault datoteka." }
                )
            } finally {
                _progress.value = null
            }
        }
    }

    fun startBackupVerify(uri: Uri, password: String) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            _progress.value = TransferProgress(
                label = "Provjera .mvault backupa",
                detail = "Provjera lozinke i GCM potpisa...",
                cancellable = false
            )
            try {
                val res = repository.maintenance.verifyBackupFile(uri, password)
                _lastBannerMessage.value = res.fold(
                    onSuccess = { v ->
                        "✓ Backup je 100% ispravan (v${v.manifestVersion}) • ${v.mediaCount} medija • ${v.fileEntryCount} enkriptiranih datoteka."
                    },
                    onFailure = { e ->
                        "✗ Provjera backupa nije uspjela: ${e.message ?: "Neispravna lozinka ili oštećena datoteka"}"
                    }
                )
            } finally {
                _progress.value = null
            }
        }
    }

    fun startExternalSync() {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            _progress.value = TransferProgress("USB-C / SD Sync", "Usporedba datoteka...", 0, 0)
            try {
                val res = repository.maintenance.syncVaultToExternalFolder { done, total, name ->
                    _progress.value = TransferProgress("USB-C / SD Sync", "$done/$total • $name", done, total)
                }
                _lastBannerMessage.value = res.fold(
                    onSuccess = { s ->
                        "USB-C/SD Sync gotov: ${s.syncedFiles} novih kopirano • ${s.skippedExisting} već postoji" +
                            if (s.failed > 0) " • Grešaka: ${s.failed}" else ""
                    },
                    onFailure = { e -> "Sync greška: ${e.message}" }
                )
            } finally {
                _progress.value = null
            }
        }
    }
}
