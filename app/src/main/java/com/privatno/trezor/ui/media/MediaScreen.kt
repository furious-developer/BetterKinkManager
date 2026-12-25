package com.privatno.trezor.ui.media

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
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
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.launch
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
    onOpenCollage: (List<String>) -> Unit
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

    var showCreateAlbumDialog by remember { mutableStateOf(false) }
    var showCreateSmartPlaylistDialog by remember { mutableStateOf(false) }
    var albumToDelete by remember { mutableStateOf<AlbumEntity?>(null) }
    var smartPlaylistToDelete by remember { mutableStateOf<SmartPlaylistEntity?>(null) }

    val tagCloud = remember(mediaList) {
        val counts = linkedMapOf<String, Int>()
        mediaList.forEach { m ->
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
        if (res.resultCode == Activity.RESULT_OK) {
            lastImportSummary = "Originalne datoteke su uklonjene iz galerije."
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            var imported = 0; var duplicates = 0; var failed = 0
            val importedUris = mutableListOf<Uri>()
            uris.forEachIndexed { idx, uri ->
                importProgressText = "Enkriptiranje ${idx + 1}/${uris.size}..."
                when (repository.importFromUri(uri, albumId = selectedAlbumId, skipDuplicates = true)) {
                    is ImportResult.Imported -> { imported++; importedUris.add(uri) }
                    is ImportResult.Duplicate -> duplicates++
                    is ImportResult.Failed -> failed++
                }
            }
            importing = false
            importProgressText = ""
            lastImportSummary = buildString {
                append("Uvezeno: $imported")
                if (duplicates > 0) append(" • Duplikata: $duplicates")
                if (failed > 0) append(" • Grešaka: $failed")
            }
            if (importedUris.isNotEmpty()) urisPendingOriginalDelete = importedUris
        }
    }

    // #3 Uvoz cijele mape (OpenDocumentTree -> podmape automatski postaju albumi)
    val folderImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        importing = true
        importProgressText = "Skeniranje mape..."
        scope.launch {
            val summary = repository.importFolderTree(treeUri, skipDuplicates = true) { done, total, folder ->
                importProgressText = "Mapa '$folder': $done/$total..."
            }
            importing = false
            importProgressText = ""
            lastImportSummary = "Mapa uvezena: ${summary.imported} stavki • ${summary.albumsCreated} novih albuma" +
                if (summary.duplicates > 0) " • ${summary.duplicates} duplikata" else ""
        }
    }

    val activeSmartPlaylist = remember(smartPlaylists, selectedSmartPlaylistId) {
        smartPlaylists.find { it.id == selectedSmartPlaylistId }
    }

    val filteredItems = remember(
        mediaList, selectedFilter, selectedSort, selectedAlbumId, activeSmartPlaylist, selectedTag, searchQuery, sharedSet
    ) {
        val base = mediaList.filter { item ->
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
            val query = searchQuery.trim().lowercase()
            val queryOk = query.isEmpty() ||
                item.title.lowercase().contains(query) ||
                item.tagsCsv.lowercase().contains(query) ||
                item.notes.lowercase().contains(query)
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

    val selectedMediaObjects = remember(mediaList, selectedIds) {
        mediaList.filter { it.id in selectedIds }
    }
    val canMakeCollage = selectedMediaObjects.size in 2..4 && selectedMediaObjects.all { it.type == MediaTypes.IMAGE }
    val canMergePmv = selectedMediaObjects.size >= 2 && selectedMediaObjects.all { it.type == MediaTypes.VIDEO }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        floatingActionButton = {
            if (!inSelectionMode) {
                FloatingActionButton(
                    onClick = { importLauncher.launch(arrayOf("image/*", "video/*")) },
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Uvezi medije")
                }
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (inSelectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(VaultColors.SurfaceElevated)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Odustani", tint = VaultColors.TextPrimary)
                        }
                        Text("${selectedIds.size}", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canMakeCollage) {
                            IconButton(onClick = {
                                val ids = selectedMediaObjects.map { it.id }
                                selectedIds = emptySet()
                                onOpenCollage(ids)
                            }) {
                                Icon(Icons.Outlined.GridView, contentDescription = "Kolaž (#32)", tint = VaultColors.Success)
                            }
                        }
                        if (canMergePmv) {
                            IconButton(onClick = { showMergePmvDialog = true }) {
                                Icon(Icons.Outlined.MovieCreation, contentDescription = "Spoji u PMV (#25)", tint = VaultColors.Success)
                            }
                        }
                        if (hasExternalStorage) {
                            IconButton(onClick = {
                                val targets = selectedMediaObjects.filter { !it.isExternal() }
                                scope.launch {
                                    var moved = 0
                                    targets.forEach { if (repository.moveMediaToExternalStorage(it).isSuccess) moved++ }
                                    selectedIds = emptySet()
                                    lastImportSummary = "Prebačeno na SD/USB-C: $moved stavki."
                                }
                            }) {
                                Icon(Icons.Outlined.SdStorage, contentDescription = "Na SD/USB", tint = VaultColors.AccentBright)
                            }
                        }
                        IconButton(onClick = {
                            selectedIds = if (selectedIds.size == filteredItems.size) emptySet()
                            else filteredItems.map { it.id }.toSet()
                        }) {
                            Icon(Icons.Outlined.SelectAll, contentDescription = "Označi sve", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = { showBatchTagDialog = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = "Dodaj tagove", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = { showBatchAlbumDialog = true }) {
                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "U album", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = { showBatchDeleteConfirm = true }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Mediji (${filteredItems.size})", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }, modifier = Modifier.size(38.dp)) {
                            Icon(if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search, contentDescription = "Pretraži", tint = VaultColors.AccentBright)
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(38.dp)) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sortiraj", tint = VaultColors.AccentBright)
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                MediaSort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(if (s == selectedSort) "✓ ${s.label}" else s.label) },
                                        onClick = { selectedSort = s; showSortMenu = false }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { folderImportLauncher.launch(null) }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = "Uvezi mapu (#3)", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = onOpenStorageCleaner, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Outlined.CleaningServices, contentDescription = "Čistač prostora (#15)", tint = VaultColors.AccentBright)
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val randomVid = repository.getRandomVideo()
                                    if (randomVid != null) onOpenVideo(randomVid.id)
                                    else lastImportSummary = "Nema videa za nasumični odabir."
                                }
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Outlined.Casino, contentDescription = "Shuffle", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = onOpenSecretCamera, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Outlined.CameraAlt, contentDescription = "Tajna kamera", tint = VaultColors.AccentBright)
                        }
                    }
                }
            }

            if (showSearch && !inSelectionMode) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Pretraži po naslovu, tagovima ili bilješkama...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VaultColors.SurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VaultColors.Surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ukloniti uvezene originale iz galerije?", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary, modifier = Modifier.weight(1f))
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

            // Filteri + Pametni filteri
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 2.dp)
            ) {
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

            // Albumi + Smart Playlists (#24)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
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
                                onClick = {
                                    selectedSmartPlaylistId = if (active) null else sp.id
                                    selectedAlbumId = null
                                },
                                onLongClick = { smartPlaylistToDelete = sp }
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "✦ ${sp.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) VaultColors.BgPrimary else VaultColors.AccentBright
                        )
                    }
                }
                items(albums, key = { it.id }) { album ->
                    val active = selectedAlbumId == album.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) VaultColors.SurfaceElevated else VaultColors.Surface)
                            .combinedClickable(
                                onClick = {
                                    selectedAlbumId = if (active) null else album.id
                                    selectedSmartPlaylistId = null
                                },
                                onLongClick = { albumToDelete = album }
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(album.name, style = MaterialTheme.typography.labelMedium, color = if (active) VaultColors.AccentBright else VaultColors.TextSecondary)
                    }
                }
                item {
                    IconButton(onClick = { showCreateAlbumDialog = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = "Novi album", tint = VaultColors.Accent)
                    }
                }
                item {
                    IconButton(onClick = { showCreateSmartPlaylistDialog = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "Nova Smart Playlista (#24)", tint = VaultColors.Accent)
                    }
                }
            }

            // Klikabilni Tag Cloud
            if (tagCloud.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    if (selectedTag != null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(VaultColors.Danger.copy(alpha = 0.25f))
                                    .combinedClickable(onClick = { selectedTag = null })
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("✕ #$selectedTag", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextPrimary) }
                        }
                    }
                    items(tagCloud, key = { it.first }) { (tag, cnt) ->
                        val active = selectedTag.equals(tag, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) VaultColors.AccentBright else VaultColors.Surface)
                                .combinedClickable(onClick = { selectedTag = if (active) null else tag })
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("#$tag ($cnt)", style = MaterialTheme.typography.labelMedium, color = if (active) VaultColors.BgPrimary else VaultColors.TextSecondary)
                        }
                    }
                }
            }

            if (filteredItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Text("Nema medija za ovaj prikaz", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Text("Koristi '+', uvoz cijele mape ili drži prst na stavci za Kolaž / PMV spajanje.", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                    }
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
                            imageLoader = imageLoader,
                            onClick = {
                                if (inSelectionMode) {
                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                } else {
                                    if (item.type == MediaTypes.VIDEO) onOpenVideo(item.id)
                                    else onOpenImage(item.id)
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

    // Dijalog za PMV spajanje klipova (#25)
    if (showMergePmvDialog) {
        var pmvTitle by remember { mutableStateOf("Kompilacija_${System.currentTimeMillis() % 10000}") }
        var merging by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!merging) showMergePmvDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Spoji ${selectedMediaObjects.size} videa u kompilaciju") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Lossless spajanje u jedan MP4 bez gubitka kvalitete (sprema se u mapu 'Uređeni videi'). Najbolje radi za klipove istog kodeka/rezolucije.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VaultColors.TextSecondary
                    )
                    OutlinedTextField(value = pmvTitle, onValueChange = { pmvTitle = it }, label = { Text("Naziv kompilacije") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = !merging,
                    onClick = {
                        merging = true
                        val clips = selectedMediaObjects
                        scope.launch {
                            val res = VideoTrimmerAndSafeShare.mergeEncryptedVideosToVault(context, repository, clips, pmvTitle)
                            merging = false
                            showMergePmvDialog = false
                            selectedIds = emptySet()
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

    // Dijalog za Smart Playlist (#24)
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
            title = { Text("Nova Pametna Lista (#24)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Naziv (npr. Dugi 5★ POV)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL" to "Sve", "VIDEO" to "Video", "IMAGE" to "Slike").forEach { (k, l) ->
                            FilterChip(selected = typeFilter == k, onClick = { typeFilter = k }, label = { Text(l) })
                        }
                    }
                    OutlinedTextField(value = reqTag, onValueChange = { reqTag = it }, label = { Text("Obavezni tag (opcionalno)") }, singleLine = true)
                    OutlinedTextField(value = minDurStr, onValueChange = { if (it.all(Char::isDigit)) minDurStr = it }, label = { Text("Min. trajanje (minuta)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Min ★:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        listOf(0, 3, 4, 5).forEach { r ->
                            FilterChip(selected = minRat == r, onClick = { minRat = r }, label = { Text(if (r == 0) "Sve" else "${r}★+") })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = onlyUnwatched, onCheckedChange = { onlyUnwatched = it })
                        Text("Samo nikad gledano", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = onlyNeverShared, onCheckedChange = { onlyNeverShared = it })
                        Text("Samo nikad poslano", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = onlyFav, onCheckedChange = { onlyFav = it })
                        Text("Samo favoriti", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            scope.launch {
                                repository.upsertSmartPlaylist(
                                    SmartPlaylistEntity(
                                        id = UUID.randomUUID().toString(),
                                        name = name.trim(),
                                        mediaTypeFilter = typeFilter,
                                        requiredTag = reqTag.trim(),
                                        minDurationMin = minDurStr.toIntOrNull() ?: 0,
                                        minRating = minRat,
                                        onlyUnwatched = onlyUnwatched,
                                        onlyNeverShared = onlyNeverShared,
                                        onlyFavorites = onlyFav,
                                        createdAt = System.currentTimeMillis()
                                    )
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
                Button(
                    onClick = {
                        if (name.isNotBlank()) { scope.launch { repository.createAlbum(name) }; showCreateAlbumDialog = false }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showCreateAlbumDialog = false }) { Text("Odustani") } }
        )
    }

    if (showBatchTagDialog) {
        var tagsInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBatchTagDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Dodaj tagove (${selectedIds.size} stavki)") },
            text = { OutlinedTextField(value = tagsInput, onValueChange = { tagsInput = it }, label = { Text("Tagovi odvojeni zarezom") }, singleLine = true) },
            confirmButton = {
                Button(
                    onClick = {
                        val ids = selectedIds
                        scope.launch { repository.batchAddTags(ids, tagsInput); selectedIds = emptySet() }
                        showBatchTagDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Primijeni") }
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
                    Box(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(VaultColors.SurfaceElevated)
                            .combinedClickable(onClick = {
                                val ids = selectedIds
                                scope.launch { repository.batchAssignAlbum(ids, null); selectedIds = emptySet() }
                                showBatchAlbumDialog = false
                            }).padding(12.dp)
                    ) { Text("Bez albuma", color = VaultColors.TextSecondary) }
                    albums.forEach { alb ->
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(VaultColors.SurfaceElevated)
                                .combinedClickable(onClick = {
                                    val ids = selectedIds
                                    scope.launch { repository.batchAssignAlbum(ids, alb.id); selectedIds = emptySet() }
                                    showBatchAlbumDialog = false
                                }).padding(12.dp)
                        ) { Text(alb.name, color = VaultColors.TextPrimary) }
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
                TextButton(onClick = {
                    val toDelete = selectedMediaObjects
                    scope.launch { repository.batchDeleteMedia(toDelete); selectedIds = emptySet() }
                    showBatchDeleteConfirm = false
                }) { Text("Obriši sve", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("Odustani") } }
        )
    }

    albumToDelete?.let { album ->
        AlertDialog(
            onDismissRequest = { albumToDelete = null },
            containerColor = VaultColors.Surface,
            title = { Text("Obrisati album '${album.name}'?") },
            text = { Text("Datoteke unutar albuma ostaju sačuvane u trezoru.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { if (selectedAlbumId == album.id) selectedAlbumId = null; repository.deleteAlbum(album.id) }
                    albumToDelete = null
                }) { Text("Obriši", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { albumToDelete = null }) { Text("Odustani") } }
        )
    }

    smartPlaylistToDelete?.let { sp ->
        AlertDialog(
            onDismissRequest = { smartPlaylistToDelete = null },
            containerColor = VaultColors.Surface,
            title = { Text("Obrisati pametnu listu '${sp.name}'?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { if (selectedSmartPlaylistId == sp.id) selectedSmartPlaylistId = null; repository.deleteSmartPlaylist(sp.id) }
                    smartPlaylistToDelete = null
                }) { Text("Obriši", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { smartPlaylistToDelete = null }) { Text("Odustani") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridTile(
    item: MediaItemEntity,
    isShared: Boolean,
    isSelected: Boolean,
    inSelectionMode: Boolean,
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
            modifier = Modifier.fillMaxSize()
        )

        if (isSelected) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            Icon(Icons.Outlined.CheckCircle, contentDescription = "Odabrano", tint = VaultColors.AccentBright, modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp))
        } else if (isShared && !inSelectionMode) {
            Box(modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(8.dp).clip(CircleShape).background(VaultColors.Success))
        }

        if (item.rating > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text("${item.rating}★", color = VaultColors.Warning, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.isExternal()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text("SD", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.type == MediaTypes.VIDEO) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.PlayCircleOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(formatDurationMs(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Clip)
                }
            }
        } else if (item.type == MediaTypes.GIF) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text("GIF", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (item.isFavorite) {
            Icon(Icons.Outlined.Favorite, contentDescription = "Favorit", tint = VaultColors.AccentBright, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp))
        }
    }
}
