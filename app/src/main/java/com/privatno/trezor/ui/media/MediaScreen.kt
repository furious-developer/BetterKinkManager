package com.privatno.trezor.ui.media

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.AlbumEntity
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.SmartPlaylistEntity
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV3Helpers
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.media.VideoTrimmerAndSafeShare
import com.privatno.trezor.security.UnlockResult
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private enum class MediaFilter(val label: String) {
    ALL("Sve"),
    IMAGES("Slike"),
    GIFS("GIF"),
    VIDEOS("Video"),
    FAVORITES("Favoriti"),
    NEVER_SHARED("Nikad poslano"),
    LONG_VIDEOS("Dugi >15m"),
    MOST_WATCHED("Najgledanije"),
    TOP_RATED("4–5★")
}

private enum class MediaSort(val label: String) {
    NEWEST("Najnovije"),
    RATING("Ocjena ★"),
    SIZE("Veličina ↓"),
    DURATION("Trajanje ↓"),
    PLAYS("Gledanost ↓")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenSecretCamera: () -> Unit,
    onOpenStorageCleaner: () -> Unit,
    onOpenCollage: (List<String>) -> Unit,
    onOpenSlideshow: (String?) -> Unit,
    onOpenActiveSession: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val mediaList by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val albums by repository.observeAlbums().collectAsState(initial = emptyList())
    val smartPlaylists by repository.observeSmartPlaylists().collectAsState(initial = emptyList())
    val sharedMediaIds by repository.observeAllSharedMediaIds().collectAsState(initial = emptyList())
    val settings by repository.sessionManager.settings.collectAsState()
    val sharedSet = remember(sharedMediaIds) { sharedMediaIds.toSet() }
    val hasExternalStorage = !settings.externalStorageTreeUri.isNullOrBlank()

    var selectedFilter by remember { mutableStateOf(MediaFilter.ALL) }
    var selectedSort by remember { mutableStateOf(MediaSort.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedAlbumId by remember { mutableStateOf<String?>(null) }
    var selectedSmartPlaylistId by remember { mutableStateOf<String?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    // v4.0: Blur-Thumbnails (#52), Dashboard (#48+#50), Zaključani albumi (#13), Travel Mode (#59)
    var blurThumbnails by remember { mutableStateOf(false) }
    var showDashboard by remember { mutableStateOf(true) }
    var unlockedAlbumIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var albumPendingPinUnlock by remember { mutableStateOf<AlbumEntity?>(null) }
    var travelRevealed by remember { mutableStateOf(false) }

    val hiddenAlbumIds = remember(albums, settings.travelModeEnabled, travelRevealed) {
        if (settings.travelModeEnabled && !travelRevealed) {
            albums.filter { it.isHidden }.map { it.id }.toSet()
        } else emptySet()
    }
    val visibleAlbums = remember(albums, hiddenAlbumIds) {
        albums.filter { it.id !in hiddenAlbumIds }
    }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val inSelectionMode = selectedIds.isNotEmpty()
    var showBatchTagDialog by remember { mutableStateOf(false) }
    var showBatchAlbumDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showMergePmvDialog by remember { mutableStateOf(false) }

    var importing by remember { mutableStateOf(false) }
    var importProgressText by remember { mutableStateOf("") }
    var lastImportSummary by remember { mutableStateOf<String?>(null) }
    var urisPendingOriginalDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }

    // Održi ekran budnim tijekom uvoza velikih videa da se uređaj ne zaključa usred enkripcije
    DisposableEffect(importing) {
        val win = (context as? Activity)?.window
        if (importing) win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    var showCreateAlbumDialog by remember { mutableStateOf(false) }
    var showCreateSmartPlaylistDialog by remember { mutableStateOf(false) }
    var albumForOptions by remember { mutableStateOf<AlbumEntity?>(null) }
    var smartPlaylistToDelete by remember { mutableStateOf<SmartPlaylistEntity?>(null) }

    // #48 Statistika videa za Dashboard
    val totalVideoDurationMs = remember(mediaList, hiddenAlbumIds) {
        mediaList.filter { it.type == MediaTypes.VIDEO && (it.albumId == null || it.albumId !in hiddenAlbumIds) }
            .sumOf { it.durationMs }
    }

    val tagCloud = remember(mediaList, hiddenAlbumIds) {
        val counts = linkedMapOf<String, Int>()
        mediaList.filter { it.albumId == null || it.albumId !in hiddenAlbumIds }.forEach { m ->
            m.tagList().forEach { tag ->
                val norm = tag.lowercase()
                counts[norm] = (counts[norm] ?: 0) + 1
            }
        }
        counts.entries.sortedByDescending { it.value }.take(20).map { it.key to it.value }
    }

    val deleteOriginalLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        urisPendingOriginalDelete = emptyList()
        if (res.resultCode == Activity.RESULT_OK) lastImportSummary = "Originalne datoteke uklonjene iz galerije."
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            var imported = 0; var duplicates = 0; var failed = 0
            var firstError: String? = null
            val importedUris = mutableListOf<Uri>()
            uris.forEachIndexed { idx, uri ->
                importProgressText = "Enkriptiranje ${idx + 1}/${uris.size}..."
                when (val res = repository.importFromUri(uri, albumId = selectedAlbumId, skipDuplicates = true)) {
                    is ImportResult.Imported -> { imported++; importedUris.add(uri) }
                    is ImportResult.Duplicate -> duplicates++
                    is ImportResult.Failed -> {
                        failed++
                        if (firstError == null) firstError = res.reason
                    }
                }
            }
            importing = false; importProgressText = ""
            lastImportSummary = buildString {
                append("Uvezeno: $imported")
                if (duplicates > 0) append(" • Duplikata: $duplicates")
                if (failed > 0) append(" • Grešaka: $failed")
                if (!firstError.isNullOrBlank()) append("\nRazlog: $firstError")
            }
            if (importedUris.isNotEmpty()) urisPendingOriginalDelete = importedUris
        }
    }

    val folderImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        importing = true; importProgressText = "Skeniranje mape..."
        scope.launch {
            val summary = repository.importFolderTree(treeUri, skipDuplicates = true) { done, total, folder ->
                importProgressText = "Mapa '$folder': $done/$total..."
            }
            importing = false; importProgressText = ""
            lastImportSummary = buildString {
                append("Mapa uvezena: ${summary.imported} stavki • ${summary.albumsCreated} novih albuma")
                if (summary.duplicates > 0) append(" • Duplikata: ${summary.duplicates}")
                if (summary.failed > 0) append(" • Grešaka: ${summary.failed}")
                if (!summary.firstError.isNullOrBlank()) append("\nRazlog: ${summary.firstError}")
            }
        }
    }

    val activeSmartPlaylist = remember(smartPlaylists, selectedSmartPlaylistId) {
        smartPlaylists.find { it.id == selectedSmartPlaylistId }
    }

    val filteredItems = remember(
        mediaList, selectedFilter, selectedSort, selectedAlbumId, activeSmartPlaylist, selectedTag, searchQuery, sharedSet, hiddenAlbumIds
    ) {
        val cleanQuery = if (searchQuery.trim().equals("#otkrij", ignoreCase = true)) "" else searchQuery.trim().lowercase()
        val base = mediaList.filter { item ->
            if (item.albumId != null && item.albumId in hiddenAlbumIds) return@filter false
            val playlistOk = activeSmartPlaylist == null ||
                VaultV3Helpers.matchesSmartPlaylist(item, activeSmartPlaylist, sharedSet)
            val albumOk = selectedAlbumId == null || item.albumId == selectedAlbumId
            val tagOk = selectedTag == null || item.tagList().any { it.equals(selectedTag, ignoreCase = true) }
            val filterOk = when (selectedFilter) {
                MediaFilter.ALL -> true
                MediaFilter.IMAGES -> item.type == MediaTypes.IMAGE
                MediaFilter.GIFS -> item.type == MediaTypes.GIF
                MediaFilter.VIDEOS -> item.type == MediaTypes.VIDEO
                MediaFilter.FAVORITES -> item.isFavorite
                MediaFilter.NEVER_SHARED -> item.id !in sharedSet
                MediaFilter.LONG_VIDEOS -> item.type == MediaTypes.VIDEO && item.durationMs >= 15 * 60 * 1000L
                MediaFilter.MOST_WATCHED -> item.type == MediaTypes.VIDEO && item.playCount > 0
                MediaFilter.TOP_RATED -> item.rating >= 4
            }
            val queryOk = cleanQuery.isEmpty() ||
                item.title.lowercase().contains(cleanQuery) ||
                item.tagsCsv.lowercase().contains(cleanQuery) ||
                item.notes.lowercase().contains(cleanQuery)
            playlistOk && albumOk && tagOk && filterOk && queryOk
        }
        when (selectedSort) {
            MediaSort.NEWEST -> base.sortedByDescending { it.createdAt }
            MediaSort.RATING -> base.sortedWith(compareByDescending<MediaItemEntity> { it.rating }.thenByDescending { it.createdAt })
            MediaSort.SIZE -> base.sortedByDescending { it.sizeBytes }
            MediaSort.DURATION -> base.sortedByDescending { it.durationMs }
            MediaSort.PLAYS -> base.sortedByDescending { it.playCount }
        }
    }

    val selectedMediaObjects = remember(mediaList, selectedIds) { mediaList.filter { it.id in selectedIds } }
    val canMakeCollage = selectedMediaObjects.size in 2..4 && selectedMediaObjects.all { it.type == MediaTypes.IMAGE }
    val canMergePmv = selectedMediaObjects.size >= 2 && selectedMediaObjects.all { it.type == MediaTypes.VIDEO }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        floatingActionButton = {
            if (!inSelectionMode) {
                FloatingActionButton(
                    onClick = {
                        repository.sessionManager.markShareGraceWindow(300_000L)
                        importLauncher.launch(arrayOf("image/*", "video/*"))
                    },
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                ) { Icon(Icons.Outlined.Add, contentDescription = "Uvezi medije") }
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (inSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(VaultColors.SurfaceElevated).padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedIds = emptySet() }) { Icon(Icons.Outlined.Close, contentDescription = "Odustani", tint = VaultColors.TextPrimary) }
                        Text("${selectedIds.size}", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canMakeCollage) {
                            IconButton(onClick = { val ids = selectedMediaObjects.map { it.id }; selectedIds = emptySet(); onOpenCollage(ids) }) {
                                Icon(Icons.Outlined.GridView, contentDescription = "Kolaž", tint = VaultColors.Success)
                            }
                        }
                        if (canMergePmv) {
                            IconButton(onClick = { showMergePmvDialog = true }) { Icon(Icons.Outlined.MovieCreation, contentDescription = "PMV", tint = VaultColors.Success) }
                        }
                        if (hasExternalStorage) {
                            IconButton(onClick = {
                                val targets = selectedMediaObjects.filter { !it.isExternal() }
                                scope.launch {
                                    var moved = 0
                                    targets.forEach { if (repository.moveMediaToExternalStorage(it).isSuccess) moved++ }
                                    selectedIds = emptySet(); lastImportSummary = "Prebačeno na SD/USB-C: $moved."
                                }
                            }) { Icon(Icons.Outlined.SdStorage, contentDescription = "Na SD/USB", tint = VaultColors.AccentBright) }
                        }
                        IconButton(onClick = {
                            selectedIds = if (selectedIds.size == filteredItems.size) emptySet() else filteredItems.map { it.id }.toSet()
                        }) { Icon(Icons.Outlined.SelectAll, contentDescription = "Sve", tint = VaultColors.AccentBright) }
                        IconButton(onClick = { showBatchTagDialog = true }) { Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = "Tagovi", tint = VaultColors.AccentBright) }
                        IconButton(onClick = { showBatchAlbumDialog = true }) { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "Album", tint = VaultColors.AccentBright) }
                        IconButton(onClick = { showBatchDeleteConfirm = true }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger) }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Mediji (${filteredItems.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = VaultColors.TextPrimary,
                        modifier = Modifier.clickable { showDashboard = !showDashboard }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // #52 Over-the-Shoulder Blur-Thumbnails prekidač
                        IconButton(onClick = { blurThumbnails = !blurThumbnails }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                if (blurThumbnails) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Zamuti sličice (#52)",
                                tint = if (blurThumbnails) VaultColors.Warning else VaultColors.AccentBright
                            )
                        }
                        IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }, modifier = Modifier.size(36.dp)) {
                            Icon(if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search, contentDescription = "Pretraži", tint = VaultColors.AccentBright)
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sortiraj", tint = VaultColors.AccentBright)
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                MediaSort.entries.forEach { s ->
                                    DropdownMenuItem(text = { Text(if (s == selectedSort) "✓ ${s.label}" else s.label) }, onClick = { selectedSort = s; showSortMenu = false })
                                }
                            }
                        }
                        IconButton(onClick = {
                            repository.sessionManager.markShareGraceWindow(300_000L)
                            folderImportLauncher.launch(null)
                        }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = "Uvezi mapu", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = onOpenStorageCleaner, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.CleaningServices, contentDescription = "Čistač", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = onOpenSecretCamera, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.CameraAlt, contentDescription = "Kamera", tint = VaultColors.AccentBright)
                        }
                    }
                }
            }

            // #48 + #50 Brzi Dashboard & Statistika kolekcije (dodirni naslov "Mediji" za sakrivanje/prikaz)
            if (showDashboard && !inSelectionMode) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Kolekcija: ${formatDurationMs(totalVideoDurationMs)} videa • ${mediaList.count { it.type != MediaTypes.VIDEO }} slika/GIF",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextSecondary
                            )
                            if (settings.travelModeEnabled) {
                                Text(
                                    text = if (travelRevealed) "Travel: OTKRIVENO" else "Travel ON",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VaultColors.Warning
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                DashboardPill("Nastavi video", Icons.Outlined.PlayCircleOutline) {
                                    scope.launch {
                                        val last = repository.getLastWatchedVideo() ?: repository.getRandomVideo()
                                        if (last != null) onOpenVideo(last.id)
                                        else lastImportSummary = "Nema videa za nastavak."
                                    }
                                }
                            }
                            item {
                                DashboardPill("Shuffle film", Icons.Outlined.Casino) {
                                    scope.launch {
                                        val rnd = repository.getRandomVideo()
                                        if (rnd != null) onOpenVideo(rnd.id)
                                        else lastImportSummary = "Nema videa za Shuffle."
                                    }
                                }
                            }
                            item {
                                DashboardPill("Aktivna sesija", Icons.Outlined.Bolt) { onOpenActiveSession() }
                            }
                            item {
                                DashboardPill("Slideshow", Icons.Outlined.Slideshow) { onOpenSlideshow(selectedAlbumId) }
                            }
                        }
                    }
                }
            }

            if (showSearch && !inSelectionMode) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { q ->
                        searchQuery = q
                        if (q.trim().equals("#otkrij", ignoreCase = true) && settings.travelModeEnabled) {
                            travelRevealed = true
                            lastImportSummary = "Skriveni albumi su privremeno otkriveni za ovu sesiju."
                        }
                    },
                    placeholder = { Text("Pretraži... (ili '#otkrij' za Travel Mode)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }

            if (importing) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(importProgressText, style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = VaultColors.AccentBright, trackColor = VaultColors.SurfaceElevated)
                }
            }

            if (lastImportSummary != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(VaultColors.SurfaceElevated).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(lastImportSummary!!, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { lastImportSummary = null }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Zatvori", tint = VaultColors.TextSecondary)
                    }
                }
            }

            if (urisPendingOriginalDelete.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(VaultColors.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ukloniti originale iz galerije?", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { urisPendingOriginalDelete = emptyList() }) { Text("Ne", color = VaultColors.TextSecondary) }
                    TextButton(onClick = {
                        val toDelete = urisPendingOriginalDelete
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                val pi = MediaStore.createDeleteRequest(context.contentResolver, toDelete)
                                deleteOriginalLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                            }.onFailure { urisPendingOriginalDelete = emptyList() }
                        } else {
                            toDelete.forEach { u -> runCatching { context.contentResolver.delete(u, null, null) } }
                            urisPendingOriginalDelete = emptyList()
                        }
                    }) { Text("Obriši", color = VaultColors.Danger) }
                }
            }

            LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 2.dp)) {
                items(MediaFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VaultColors.AccentBright,
                            selectedLabelColor = VaultColors.BgPrimary,
                            containerColor = VaultColors.Surface,
                            labelColor = VaultColors.TextSecondary
                        )
                    )
                }
            }

            // Albumi (sa #13 bravom i #59 Travel skrivenim albumima) + Smart Playlists
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedAlbumId == null && selectedSmartPlaylistId == null,
                        onClick = { selectedAlbumId = null; selectedSmartPlaylistId = null },
                        label = { Text("Sve") }
                    )
                }
                items(smartPlaylists, key = { "sp_${it.id}" }) { sp ->
                    val active = selectedSmartPlaylistId == sp.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                            .combinedClickable(
                                onClick = { selectedSmartPlaylistId = if (active) null else sp.id; selectedAlbumId = null },
                                onLongClick = { smartPlaylistToDelete = sp }
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) { Text("✦ ${sp.name}", style = MaterialTheme.typography.labelMedium, color = if (active) VaultColors.BgPrimary else VaultColors.AccentBright) }
                }
                items(visibleAlbums, key = { it.id }) { album ->
                    val active = selectedAlbumId == album.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) VaultColors.SurfaceElevated else VaultColors.Surface)
                            .combinedClickable(
                                onClick = {
                                    if (active) {
                                        selectedAlbumId = null
                                    } else if (album.isLocked && album.id !in unlockedAlbumIds) {
                                        albumPendingPinUnlock = album
                                    } else {
                                        selectedAlbumId = album.id
                                        selectedSmartPlaylistId = null
                                    }
                                },
                                onLongClick = { albumForOptions = album }
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (album.isLocked) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = VaultColors.Warning, modifier = Modifier.size(13.dp))
                            }
                            Text(
                                text = if (album.isHidden) "👁 ${album.name}" else album.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) VaultColors.AccentBright else VaultColors.TextSecondary
                            )
                        }
                    }
                }
                item {
                    IconButton(onClick = { showCreateAlbumDialog = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = "Novi album", tint = VaultColors.Accent)
                    }
                }
                item {
                    IconButton(onClick = { showCreateSmartPlaylistDialog = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "Nova Smart Playlista", tint = VaultColors.Accent)
                    }
                }
            }

            if (tagCloud.isNotEmpty()) {
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    if (selectedTag != null) {
                        item {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(VaultColors.Danger.copy(alpha = 0.25f))
                                    .combinedClickable(onClick = { selectedTag = null }).padding(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("✕ #$selectedTag", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextPrimary) }
                        }
                    }
                    items(tagCloud, key = { it.first }) { (tag, cnt) ->
                        val active = selectedTag.equals(tag, ignoreCase = true)
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (active) VaultColors.AccentBright else VaultColors.Surface)
                                .combinedClickable(onClick = { selectedTag = if (active) null else tag }).padding(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("#$tag ($cnt)", style = MaterialTheme.typography.labelMedium, color = if (active) VaultColors.BgPrimary else VaultColors.TextSecondary) }
                    }
                }
            }

            if (filteredItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nema medija za ovaj prikaz.", color = VaultColors.TextSecondary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 86.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        MediaGridTile(
                            item = item,
                            isShared = item.id in sharedSet,
                            isSelected = isSelected,
                            inSelectionMode = inSelectionMode,
                            blurThumbnail = blurThumbnails,
                            imageLoader = imageLoader,
                            onClick = {
                                if (inSelectionMode) {
                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                } else {
                                    if (item.type == MediaTypes.VIDEO) onOpenVideo(item.id) else onOpenImage(item.id)
                                }
                            },
                            onLongClick = {
                                selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                            }
                        )
                    }
                }
            }
        }
    }

    // #13 PIN potvrda za zaključani album
    albumPendingPinUnlock?.let { lockedAlbum ->
        var pinInput by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { albumPendingPinUnlock = null },
            containerColor = VaultColors.Surface,
            title = { Text("Zaključani album '${lockedAlbum.name}'") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Potvrdi svoj PIN za otvaranje ovog albuma.", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) { pinInput = it; err = null } },
                        label = { Text("PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    if (err != null) Text(err!!, color = VaultColors.Danger)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val res = repository.sessionManager.unlockWithPin(pinInput)
                                res == UnlockResult.REAL_UNLOCKED || res == UnlockResult.DECOY_UNLOCKED
                            }
                            if (ok) {
                                unlockedAlbumIds = unlockedAlbumIds + lockedAlbum.id
                                selectedAlbumId = lockedAlbum.id
                                selectedSmartPlaylistId = null
                                albumPendingPinUnlock = null
                            } else {
                                err = "Pogrešan PIN."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Otključaj") }
            },
            dismissButton = { TextButton(onClick = { albumPendingPinUnlock = null }) { Text("Odustani") } }
        )
    }

    // Opcije albuma (dugi pritisak): #13 Zaključaj + #59 Travel skriveno + Obriši
    albumForOptions?.let { alb ->
        var locked by remember(alb.id) { mutableStateOf(alb.isLocked) }
        var hidden by remember(alb.id) { mutableStateOf(alb.isHidden) }
        AlertDialog(
            onDismissRequest = { albumForOptions = null },
            containerColor = VaultColors.Surface,
            title = { Text("Postavke albuma '${alb.name}'") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dodatna PIN brava (#13)", color = VaultColors.TextPrimary)
                            Text("Traži potvrdu PIN-a pri otvaranju albuma", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        }
                        Switch(checked = locked, onCheckedChange = {
                            locked = it
                            scope.launch { repository.setAlbumLocked(alb.id, it) }
                        })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sakrij u Travel Modeu (#59)", color = VaultColors.TextPrimary)
                            Text("Nevidljivo dok je Travel Mode uključen (otkriva se s '#otkrij')", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        }
                        Switch(checked = hidden, onCheckedChange = {
                            hidden = it
                            scope.launch { repository.setAlbumHidden(alb.id, it) }
                        })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { albumForOptions = null }) { Text("Gotovo") } },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (selectedAlbumId == alb.id) selectedAlbumId = null
                        repository.deleteAlbum(alb.id)
                    }
                    albumForOptions = null
                }) { Text("Obriši album", color = VaultColors.Danger) }
            }
        )
    }

    if (showMergePmvDialog) {
        var pmvTitle by remember { mutableStateOf("Kompilacija_${System.currentTimeMillis() % 10000}") }
        var merging by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!merging) showMergePmvDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Spoji ${selectedMediaObjects.size} videa u kompilaciju") },
            text = { OutlinedTextField(value = pmvTitle, onValueChange = { pmvTitle = it }, label = { Text("Naziv kompilacije") }, singleLine = true) },
            confirmButton = {
                Button(
                    enabled = !merging,
                    onClick = {
                        merging = true; val clips = selectedMediaObjects
                        scope.launch {
                            val res = VideoTrimmerAndSafeShare.mergeEncryptedVideosToVault(context, repository, clips, pmvTitle)
                            merging = false; showMergePmvDialog = false; selectedIds = emptySet()
                            lastImportSummary = when (res) {
                                is ImportResult.Imported -> "Kompilacija spremljena u 'Uređeni videi'!"
                                is ImportResult.Duplicate -> "Identičan video već postoji."
                                is ImportResult.Failed -> res.reason
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text(if (merging) "Spajanje..." else "Spoji") }
            },
            dismissButton = { TextButton(enabled = !merging, onClick = { showMergePmvDialog = false }) { Text("Odustani") } }
        )
    }

    if (showCreateSmartPlaylistDialog) {
        var name by remember { mutableStateOf("") }
        var typeFilter by remember { mutableStateOf("VIDEO") }
        var reqTag by remember { mutableStateOf("") }
        var minDurStr by remember { mutableStateOf("0") }
        var minRat by remember { mutableStateOf(0) }
        var onlyUnwatched by remember { mutableStateOf(false) }
        var onlyNeverShared by remember { mutableStateOf(false) }
        var onlyFav by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCreateSmartPlaylistDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Nova Pametna Lista") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Naziv") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL" to "Sve", "VIDEO" to "Video", "IMAGE" to "Slike").forEach { (k, l) ->
                            FilterChip(selected = typeFilter == k, onClick = { typeFilter = k }, label = { Text(l) })
                        }
                    }
                    OutlinedTextField(value = reqTag, onValueChange = { reqTag = it }, label = { Text("Obavezni tag") }, singleLine = true)
                    OutlinedTextField(value = minDurStr, onValueChange = { if (it.all(Char::isDigit)) minDurStr = it }, label = { Text("Min. trajanje (min)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0, 3, 4, 5).forEach { r -> FilterChip(selected = minRat == r, onClick = { minRat = r }, label = { Text(if (r == 0) "Sve" else "${r}★+") }) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = onlyUnwatched, onCheckedChange = { onlyUnwatched = it }); Text("Samo nikad gledano") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = onlyNeverShared, onCheckedChange = { onlyNeverShared = it }); Text("Samo nikad poslano") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = onlyFav, onCheckedChange = { onlyFav = it }); Text("Samo favoriti") }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            scope.launch {
                                repository.upsertSmartPlaylist(
                                    SmartPlaylistEntity(UUID.randomUUID().toString(), name.trim(), typeFilter, reqTag.trim(), minDurStr.toIntOrNull() ?: 0, minRat, onlyUnwatched, onlyNeverShared, onlyFav, System.currentTimeMillis())
                                )
                            }
                            showCreateSmartPlaylistDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showCreateSmartPlaylistDialog = false }) { Text("Odustani") } }
        )
    }

    if (showCreateAlbumDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateAlbumDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Novi album") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Naziv albuma") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { if (name.isNotBlank()) { scope.launch { repository.createAlbum(name) }; showCreateAlbumDialog = false } },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showCreateAlbumDialog = false }) { Text("Odustani") } }
        )
    }

    if (showBatchTagDialog) {
        var tagsInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBatchTagDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Dodaj tagove (${selectedIds.size})") },
            text = { OutlinedTextField(value = tagsInput, onValueChange = { tagsInput = it }, label = { Text("Tagovi odvojeni zarezom") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { val ids = selectedIds; scope.launch { repository.batchAddTags(ids, tagsInput); selectedIds = emptySet() }; showBatchTagDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)) { Text("Primijeni") }
            },
            dismissButton = { TextButton(onClick = { showBatchTagDialog = false }) { Text("Odustani") } }
        )
    }

    if (showBatchAlbumDialog) {
        AlertDialog(
            onDismissRequest = { showBatchAlbumDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Premjesti ${selectedIds.size} stavki u album") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(VaultColors.SurfaceElevated)
                        .combinedClickable(onClick = { val ids = selectedIds; scope.launch { repository.batchAssignAlbum(ids, null); selectedIds = emptySet() }; showBatchAlbumDialog = false }).padding(12.dp)) {
                        Text("Bez albuma", color = VaultColors.TextSecondary)
                    }
                    visibleAlbums.forEach { alb ->
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(VaultColors.SurfaceElevated)
                            .combinedClickable(onClick = { val ids = selectedIds; scope.launch { repository.batchAssignAlbum(ids, alb.id); selectedIds = emptySet() }; showBatchAlbumDialog = false }).padding(12.dp)) {
                            Text(alb.name, color = VaultColors.TextPrimary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBatchAlbumDialog = false }) { Text("Zatvori") } }
        )
    }

    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Sigurno uništiti ${selectedIds.size} datoteka?") },
            text = { Text("Odabrane enkriptirane datoteke bit će prepisane i trajno uklonjene.") },
            confirmButton = {
                TextButton(onClick = { val toDelete = selectedMediaObjects; scope.launch { repository.batchDeleteMedia(toDelete); selectedIds = emptySet() }; showBatchDeleteConfirm = false }) {
                    Text("Obriši sve", color = VaultColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("Odustani") } }
        )
    }

    smartPlaylistToDelete?.let { sp ->
        AlertDialog(
            onDismissRequest = { smartPlaylistToDelete = null },
            containerColor = VaultColors.Surface,
            title = { Text("Obrisati pametnu listu '${sp.name}'?") },
            confirmButton = {
                TextButton(onClick = { scope.launch { if (selectedSmartPlaylistId == sp.id) selectedSmartPlaylistId = null; repository.deleteSmartPlaylist(sp.id) }; smartPlaylistToDelete = null }) {
                    Text("Obriši", color = VaultColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { smartPlaylistToDelete = null }) { Text("Odustani") } }
        )
    }
}

@Composable
private fun DashboardPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(VaultColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = VaultColors.AccentBright, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextPrimary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridTile(
    item: MediaItemEntity,
    isShared: Boolean,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    blurThumbnail: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val thumbKey = remember(item.encryptedThumbName, item.encryptedFileName) {
        EncryptedMediaKey(item.encryptedThumbName ?: item.encryptedFileName, isGif = false)
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(VaultColors.Surface)
            .then(if (isSelected) Modifier.border(2.5.dp, VaultColors.AccentBright, RoundedCornerShape(6.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(
            model = thumbKey,
            imageLoader = imageLoader,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (blurThumbnail) Modifier.blur(20.dp) else Modifier)
        )

        if (blurThumbnail) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)).padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    item.title,
                    color = VaultColors.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isSelected) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            Icon(Icons.Outlined.CheckCircle, contentDescription = "Odabrano", tint = VaultColors.AccentBright, modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp))
        } else if (isShared && !inSelectionMode) {
            Box(modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(8.dp).clip(CircleShape).background(VaultColors.Success))
        }

        if (item.rating > 0) {
            Box(modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text("${item.rating}★", color = VaultColors.Warning, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.isExternal()) {
            Box(modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text("SD", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.type == MediaTypes.VIDEO) {
            Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 5.dp, vertical = 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.PlayCircleOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(formatDurationMs(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Clip)
                }
            }
        } else if (item.type == MediaTypes.GIF) {
            Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 5.dp, vertical = 2.dp)) {
                Text("GIF", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.isFavorite) {
            Icon(Icons.Outlined.Favorite, contentDescription = "Favorit", tint = VaultColors.AccentBright, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp))
        }
    }
}
