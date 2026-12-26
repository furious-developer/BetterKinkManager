package com.privatno.trezor.ui.media

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.VideoTrimmerAndSafeShare
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatBytes
import com.privatno.trezor.ui.theme.formatDateTime
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v4.0.2 Preglednik medija sa glatkim Swipe listanjem (HorizontalPager kroz slike, GIF-ove i videe),
 * podrškom za opseg albuma (Album / Sve), pinch-to-zoomom bez blokiranja swipea i double-tap zoomom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    mediaId: String,
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenPrivacyEditor: (String) -> Unit,
    onOpenVideo: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val allVisual by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val albums by repository.observeAlbums().collectAsState(initial = emptyList())
    val partners by repository.observePartners().collectAsState(initial = emptyList())

    val openedItem = remember(allVisual, mediaId) { allVisual.find { it.id == mediaId } }
    val originAlbumId = remember(openedItem?.id) { openedItem?.albumId }
    var scopeToAlbum by remember(originAlbumId) { mutableStateOf(originAlbumId != null) }

    val imageItems = remember(allVisual, originAlbumId, scopeToAlbum) {
        if (scopeToAlbum && originAlbumId != null) {
            val inAlbum = allVisual.filter { it.albumId == originAlbumId }
            if (inAlbum.isNotEmpty()) inAlbum else allVisual
        } else {
            allVisual
        }
    }

    if (imageItems.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Učitavanje...", color = VaultColors.TextSecondary)
        }
        return
    }

    val initialIndex = remember(mediaId, imageItems.isNotEmpty(), scopeToAlbum) {
        imageItems.indexOfFirst { it.id == mediaId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { imageItems.size }
    val currentMedia = imageItems.getOrNull(pagerState.currentPage) ?: return
    val shareLogs by repository.observeShareLogsForMedia(currentMedia.id).collectAsState(initial = emptyList())

    var showChrome by remember { mutableStateOf(true) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showLogPartnerDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var statusToast by remember { mutableStateOf<String?>(null) }
    var currentPageZoomed by remember { mutableStateOf(false) }
    val filmstripState = rememberLazyListState()

    // #5 Izvoz pojedine datoteke natrag iz trezora ("Vrati iz trezora")
    val exportSingleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        if (destUri != null) {
            scope.launch {
                statusToast = "Dekriptiranje i izvoz..."
                val res = repository.maintenance.exportMediaToSafUri(currentMedia, destUri)
                statusToast = res.fold(
                    onSuccess = { sz -> "Izvezeno iz trezora (${formatBytes(sz)})!" },
                    onFailure = { e -> "Greška izvoza: ${e.message}" }
                )
            }
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        currentPageZoomed = false
        runCatching { filmstripState.animateScrollToItem((pagerState.currentPage - 2).coerceAtLeast(0)) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            // #8 Swipe-down za glatko zatvaranje preglednika (kad slika nije zumirana)
            .pointerInput(currentPageZoomed) {
                if (currentPageZoomed) return@pointerInput
                var dragDown = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragDown = 0f },
                    onVerticalDrag = { _, dragAmount -> dragDown += dragAmount },
                    onDragEnd = { if (dragDown > 150f) onBack(); dragDown = 0f }
                )
            }
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !currentPageZoomed,
            key = { idx -> imageItems[idx].id },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val pageItem = imageItems[page]
            if (pageItem.type == MediaTypes.VIDEO) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { onOpenVideo(pageItem.id) },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = EncryptedMediaKey(pageItem.encryptedThumbName ?: pageItem.encryptedFileName),
                        imageLoader = imageLoader,
                        contentDescription = pageItem.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(horizontal = 22.dp, vertical = 14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(VaultColors.AccentBright),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.PlayArrow,
                                contentDescription = "Pokreni video",
                                tint = VaultColors.BgPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (pageItem.durationMs > 0L) "Video • ${formatDurationMs(pageItem.durationMs)}" else "Otvori video",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            } else {
                ZoomableEncryptedImage(
                    item = pageItem,
                    imageLoader = imageLoader,
                    onToggleChrome = { showChrome = !showChrome },
                    onZoomChanged = { zoomed ->
                        if (page == pagerState.currentPage) currentPageZoomed = zoomed
                    }
                )
            }
        }

        // Gornja traka
        if (showChrome) Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentMedia.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${pagerState.currentPage + 1}/${imageItems.size} • ${formatBytes(currentMedia.sizeBytes)} • ${if (shareLogs.isEmpty()) "Nikad poslano" else "Poslano ${shareLogs.size}×"}",
                    color = VaultColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (originAlbumId != null) {
                TextButton(onClick = {
                    val keepId = currentMedia.id
                    val nextScope = !scopeToAlbum
                    scopeToAlbum = nextScope
                    val nextList = if (nextScope) {
                        val inAlbum = allVisual.filter { it.albumId == originAlbumId }
                        if (inAlbum.isNotEmpty()) inAlbum else allVisual
                    } else allVisual
                    val targetIdx = nextList.indexOfFirst { it.id == keepId }.coerceAtLeast(0)
                    scope.launch { pagerState.scrollToPage(targetIdx) }
                }) {
                    Text(
                        text = if (scopeToAlbum) "Album" else "Sve",
                        color = VaultColors.AccentBright,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            IconButton(onClick = { scope.launch { repository.toggleMediaFavorite(currentMedia) } }) {
                Icon(
                    if (currentMedia.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Favorit",
                    tint = if (currentMedia.isFavorite) VaultColors.AccentBright else Color.White
                )
            }
            IconButton(onClick = { showEditDialog = true }) {
                Icon(Icons.Outlined.Edit, contentDescription = "Uredi detalje", tint = Color.White)
            }
        }

        if (statusToast != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.8f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(statusToast!!, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Donja traka akcija + #8 Filmstrip minijature na dnu
        if (showChrome) Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.78f))
                .navigationBarsPadding()
                .align(Alignment.BottomCenter)
        ) {
            if (imageItems.size > 1) {
                LazyRow(
                    state = filmstripState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(imageItems, key = { _, it -> "fs_${it.id}" }) { idx, m ->
                        val active = idx == pagerState.currentPage
                        AsyncImage(
                            model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                            imageLoader = imageLoader,
                            contentDescription = m.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(if (active) 46.dp else 38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (active) 2.dp else 0.dp,
                                    color = if (active) VaultColors.AccentBright else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable { scope.launch { pagerState.scrollToPage(idx) } }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
            if (currentMedia.type == MediaTypes.IMAGE) {
                ViewerActionButton(
                    icon = Icons.Outlined.Brush,
                    label = "Editor",
                    onClick = { onOpenPrivacyEditor(currentMedia.id) }
                )
            }
            ViewerActionButton(
                icon = Icons.Outlined.Download,
                label = "Izvezi",
                onClick = {
                    val ext = when {
                        currentMedia.type == MediaTypes.VIDEO -> "mp4"
                        currentMedia.type == MediaTypes.GIF -> "gif"
                        else -> "jpg"
                    }
                    repository.sessionManager.markShareGraceWindow(180_000L)
                    exportSingleLauncher.launch("${currentMedia.title}.$ext")
                }
            )
            ViewerActionButton(
                icon = Icons.Outlined.Share,
                label = "Safe Share",
                onClick = {
                    scope.launch {
                        statusToast = if (currentMedia.type == MediaTypes.VIDEO) "Priprema videa za Safe Share..." else "Uklanjanje EXIF metapodataka..."
                        val chooser = if (currentMedia.type == MediaTypes.VIDEO) {
                            VideoTrimmerAndSafeShare.createSafeShareVideoIntent(context, repository, currentMedia)
                        } else {
                            withContext(Dispatchers.IO) {
                                val raw = repository.decryptMediaToBytes(currentMedia)
                                val clean = PrivacyImageProcessor.stripMetadataOnly(raw)
                                if (clean != null) {
                                    PrivacyImageProcessor.createSafeShareChooserIntent(
                                        context,
                                        clean,
                                        repository.sessionManager
                                    )
                                } else null
                            }
                        }
                        statusToast = null
                        if (chooser != null) context.startActivity(chooser)
                        else statusToast = "Nije moguće pripremiti datoteku za dijeljenje"
                    }
                }
            )
            ViewerActionButton(
                icon = Icons.Outlined.PersonAdd,
                label = "Partneru",
                onClick = { showLogPartnerDialog = true }
            )
            ViewerActionButton(
                icon = Icons.Outlined.DeleteOutline,
                label = "Obriši",
                tint = VaultColors.Danger,
                onClick = { showDeleteConfirm = true }
            )
            }
        }
    }

    // #7 Material 3 ModalBottomSheet za detalje i organizaciju medija
    if (showEditDialog) {
        var title by remember(currentMedia.id) { mutableStateOf(currentMedia.title) }
        var tags by remember(currentMedia.id) { mutableStateOf(currentMedia.tagsCsv) }
        var notes by remember(currentMedia.id) { mutableStateOf(currentMedia.notes) }
        var selectedAlbumId by remember(currentMedia.id) { mutableStateOf(currentMedia.albumId) }
        var albumDropdownExpanded by remember { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { showEditDialog = false },
            containerColor = VaultColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Detalji i organizacija", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naziv") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tagovi (odvojeni zarezom)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(
                    expanded = albumDropdownExpanded,
                    onExpandedChange = { albumDropdownExpanded = it }
                ) {
                    val currentAlbumName = albums.find { it.id == selectedAlbumId }?.name ?: "Bez albuma"
                    OutlinedTextField(
                        value = currentAlbumName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Album") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(albumDropdownExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                    )
                    ExposedDropdownMenu(
                        expanded = albumDropdownExpanded,
                        onDismissRequest = { albumDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Bez albuma") },
                            onClick = { selectedAlbumId = null; albumDropdownExpanded = false }
                        )
                        albums.forEach { alb ->
                            DropdownMenuItem(
                                text = { Text(alb.name) },
                                onClick = { selectedAlbumId = alb.id; albumDropdownExpanded = false }
                            )
                        }
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješke") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ocjena:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                    for (star in 1..5) {
                        Icon(
                            imageVector = if (star <= currentMedia.rating) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                            contentDescription = "$star★",
                            tint = if (star <= currentMedia.rating) VaultColors.Warning else VaultColors.TextSecondary,
                            modifier = Modifier.clickable {
                                val next = if (currentMedia.rating == star) 0 else star
                                scope.launch { repository.updateMediaRating(currentMedia.id, next) }
                            }
                        )
                    }
                }
                if (shareLogs.isNotEmpty()) {
                    Text(
                        text = "Poslano (${shareLogs.size}): " +
                            shareLogs.mapNotNull { log ->
                                partners.find { it.id == log.partnerId }?.name?.let { n ->
                                    "$n (${formatDateTime(log.sharedAt)})"
                                }
                            }.joinToString(", "),
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showEditDialog = false }) { Text("Odustani") }
                    Button(
                        onClick = {
                            scope.launch {
                                repository.updateMediaMetadata(currentMedia.id, title.ifBlank { currentMedia.title }, tags, notes)
                                repository.assignMediaToAlbum(currentMedia.id, selectedAlbumId)
                            }
                            showEditDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                    ) { Text("Spremi") }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showLogPartnerDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLogPartnerDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Zabilježi slanje partneru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (partners.isEmpty()) {
                        Text("Prvo dodaj partnera u kartici 'Partneri'.", color = VaultColors.TextSecondary)
                    } else {
                        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Napomena (opcionalno)") }, singleLine = true)
                        partners.forEach { p ->
                            val prevLogs = shareLogs.filter { it.partnerId == p.id }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(VaultColors.SurfaceElevated)
                                    .clickable {
                                        scope.launch { repository.logSharedMedia(p.id, currentMedia.id, note = note) }
                                        showLogPartnerDialog = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.name, color = VaultColors.TextPrimary)
                                    Text(p.platform, color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                                }
                                if (prevLogs.isNotEmpty()) {
                                    Text(
                                        text = "⚠ Već poslano ovom partneru (${formatDateTime(prevLogs.first().sharedAt)})!",
                                        color = VaultColors.Warning,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLogPartnerDialog = false }) { Text("Zatvori") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Premjestiti u Koš za smeće?") },
            text = { Text("Datoteka ostaje u Košu ${repository.sessionManager.settings.value.trashRetentionDays} dana prije trajnog brisanja (možeš je vratiti 1 dodirom).") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val wasLast = imageItems.size <= 1
                        scope.launch {
                            repository.deleteMediaItem(currentMedia, permanent = false)
                            if (wasLast) onBack()
                        }
                        showDeleteConfirm = false
                    }
                ) { Text("U Koš", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Odustani") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomableEncryptedImage(
    item: MediaItemEntity,
    imageLoader: ImageLoader,
    onToggleChrome: () -> Unit,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        offset = if (nextScale > 1.02f) offset + panChange else Offset.Zero
        onZoomChanged(nextScale > 1.02f)
    }
    val modelKey = remember(item.encryptedFileName, item.type) {
        EncryptedMediaKey(item.encryptedFileName, isGif = item.type == MediaTypes.GIF)
    }

    AsyncImage(
        model = modelKey,
        imageLoader = imageLoader,
        contentDescription = item.title,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                            onZoomChanged(false)
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                            onZoomChanged(true)
                        }
                    }
                )
            }
            // Ključno: canPan = { scale > 1.02f } pušta 1-prstni horizontalni swipe izravno u HorizontalPager!
            .transformable(state = transformState, canPan = { scale > 1.02f })
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y
            )
    )
}

@Composable
private fun ViewerActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint)
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
    }
}
