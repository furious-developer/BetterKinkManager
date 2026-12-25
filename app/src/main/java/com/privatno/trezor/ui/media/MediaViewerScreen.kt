package com.privatno.trezor.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatBytes
import com.privatno.trezor.ui.theme.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    mediaId: String,
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenPrivacyEditor: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val item by repository.observeMediaById(mediaId).collectAsState(initial = null)
    val albums by repository.observeAlbums().collectAsState(initial = emptyList())
    val partners by repository.observePartners().collectAsState(initial = emptyList())
    val shareLogs by repository.observeShareLogsForMedia(mediaId).collectAsState(initial = emptyList())

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + panChange else Offset.Zero
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showLogPartnerDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    val media = item
    if (media == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("Učitavanje...", color = VaultColors.TextSecondary)
        }
        return
    }

    val modelKey = remember(media.encryptedFileName, media.type) {
        EncryptedMediaKey(
            fileName = media.encryptedFileName,
            isGif = media.type == MediaTypes.GIF
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AsyncImage(
            model = modelKey,
            imageLoader = imageLoader,
            contentDescription = media.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .transformable(state = transformState)
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )

        // Gornja traka
        Row(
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
                    text = media.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${formatBytes(media.sizeBytes)} • ${if (shareLogs.isEmpty()) "Nikad poslano" else "Poslano ${shareLogs.size}×"}",
                    color = VaultColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            IconButton(onClick = { scope.launch { repository.toggleMediaFavorite(media) } }) {
                Icon(
                    if (media.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Favorit",
                    tint = if (media.isFavorite) VaultColors.AccentBright else Color.White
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

        // Donja traka akcija
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            if (media.type == MediaTypes.IMAGE) {
                ViewerActionButton(
                    icon = Icons.Outlined.Brush,
                    label = "Privacy Editor",
                    onClick = { onOpenPrivacyEditor(media.id) }
                )
            }
            ViewerActionButton(
                icon = Icons.Outlined.Share,
                label = "Safe Share",
                onClick = {
                    scope.launch {
                        statusToast = "Uklanjanje EXIF metapodataka..."
                        val chooser = withContext(Dispatchers.IO) {
                            val raw = repository.decryptFileToBytes(media.encryptedFileName)
                            val clean = PrivacyImageProcessor.stripMetadataOnly(raw)
                            if (clean != null) {
                                PrivacyImageProcessor.createSafeShareChooserIntent(
                                    context,
                                    clean,
                                    repository.sessionManager
                                )
                            } else null
                        }
                        statusToast = null
                        if (chooser != null) {
                            context.startActivity(chooser)
                        } else {
                            statusToast = "Nije moguće pripremiti sliku za dijeljenje"
                        }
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

    if (showEditDialog) {
        var title by remember { mutableStateOf(media.title) }
        var tags by remember { mutableStateOf(media.tagsCsv) }
        var notes by remember { mutableStateOf(media.notes) }
        var selectedAlbumId by remember { mutableStateOf(media.albumId) }
        var albumDropdownExpanded by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Detalji i organizacija") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Naziv") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        label = { Text("Tagovi (odvojeni zarezom)") },
                        singleLine = true
                    )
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
                            modifier = Modifier.menuAnchor()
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
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Bilješke") },
                        minLines = 2
                    )
                    if (shareLogs.isNotEmpty()) {
                        Text(
                            text = "Poslano partnerima (${shareLogs.size}): " +
                                shareLogs.mapNotNull { log ->
                                    partners.find { it.id == log.partnerId }?.name?.let { n ->
                                        "$n (${formatDateTime(log.sharedAt)})"
                                    }
                                }.joinToString(", "),
                            style = MaterialTheme.typography.labelMedium,
                            color = VaultColors.TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.updateMediaMetadata(media.id, title.ifBlank { media.title }, tags, notes)
                            repository.assignMediaToAlbum(media.id, selectedAlbumId)
                        }
                        showEditDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    )
                ) { Text("Spremi") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Odustani") }
            }
        )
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
                        Text(
                            "Prvo dodaj partnera u kartici 'Partneri'.",
                            color = VaultColors.TextSecondary
                        )
                    } else {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Napomena (opcionalno)") },
                            singleLine = true
                        )
                        partners.forEach { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(VaultColors.SurfaceElevated)
                                    .clickable {
                                        scope.launch {
                                            repository.logSharedMedia(p.id, media.id, note = note)
                                        }
                                        showLogPartnerDialog = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(p.name, color = VaultColors.TextPrimary)
                                Text(p.platform, color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogPartnerDialog = false }) { Text("Zatvori") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Trajno obrisati datoteku?") },
            text = { Text("Enkriptirana datoteka bit će trajno uklonjena iz trezora.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            repository.deleteMediaItem(media)
                            onBack()
                        }
                    }
                ) { Text("Obriši", color = VaultColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Odustani") }
            }
        )
    }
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
