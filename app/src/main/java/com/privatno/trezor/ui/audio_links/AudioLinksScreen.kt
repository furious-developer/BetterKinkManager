package com.privatno.trezor.ui.audio_links

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.privatno.trezor.data.BookmarkEntity
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedExoDataSource
import com.privatno.trezor.media.EncryptedExoDataSourceFactory
import com.privatno.trezor.media.EncryptedVoiceRecorder
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(UnstableApi::class)
@Composable
fun AudioLinksScreen(repository: VaultRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Audio, 1 = Linkovi

    val audioItems by repository.observeAudio().collectAsState(initial = emptyList())
    val bookmarks by repository.observeBookmarks().collectAsState(initial = emptyList())

    // Audio player (Media3 ExoPlayer nad enkriptiranim datotekama)
    val exoPlayer = remember { ExoPlayer.Builder(context).build() }
    var playingItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var isAudioPlaying by remember { mutableStateOf(false) }
    var audioPosMs by remember { mutableLongStateOf(0L) }
    var audioDurMs by remember { mutableLongStateOf(1L) }

    // Voice recorder
    val recorder = remember { EncryptedVoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingMs by remember { mutableLongStateOf(0L) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    val audioImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        scope.launch {
            uris.forEach { uri ->
                repository.importFromUri(uri, forcedType = MediaTypes.AUDIO, skipDuplicates = true)
            }
        }
    }

    val recordPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && recorder.startRecording()) {
            isRecording = true
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingMs = 0L
            while (isRecording) {
                delay(500L)
                recordingMs += 500L
            }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            isAudioPlaying = exoPlayer.isPlaying
            audioPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) audioDurMs = d
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder.stopAndDiscard()
            exoPlayer.release()
        }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (selectedTab == 0) {
                        audioImportLauncher.launch(arrayOf("audio/*"))
                    } else {
                        showAddBookmarkDialog = true
                    }
                },
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Dodaj")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = VaultColors.Surface,
                contentColor = VaultColors.AccentBright
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Audio (${audioItems.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Linkovi (${bookmarks.size})") }
                )
            }

            if (selectedTab == 0) {
                // Traka za snimanje glasa izravno u trezor
                Card(
                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isRecording) "Snimanje glasa... ${formatDurationMs(recordingMs)}" else "Snimač glasovnih poruka",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isRecording) VaultColors.Danger else VaultColors.TextPrimary
                            )
                            Text(
                                text = "Snimka se odmah enkriptira u trezor.",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextSecondary
                            )
                        }
                        Button(
                            onClick = {
                                if (isRecording) {
                                    isRecording = false
                                    val file = recorder.stopAndGetFile()
                                    if (file != null) {
                                        scope.launch {
                                            repository.importTempFileAndDelete(
                                                tempFile = file,
                                                type = MediaTypes.AUDIO,
                                                mimeType = "audio/mp4",
                                                title = "Glas_${System.currentTimeMillis() % 100000}"
                                            )
                                        }
                                    }
                                } else {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        if (recorder.startRecording()) isRecording = true
                                    } else {
                                        recordPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRecording) VaultColors.Danger else VaultColors.AccentBright,
                                contentColor = VaultColors.BgPrimary
                            )
                        ) {
                            Icon(
                                if (isRecording) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isRecording) "Spremi" else "Snimi")
                        }
                    }
                }

                // Aktivni mini enkriptirani audio player
                playingItem?.let { current ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(VaultColors.SurfaceElevated)
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = VaultColors.AccentBright)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                current.title,
                                color = VaultColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }) {
                                Icon(
                                    if (isAudioPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = VaultColors.AccentBright
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatDurationMs(audioPosMs), style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                            Slider(
                                value = audioPosMs.toFloat().coerceIn(0f, audioDurMs.toFloat()),
                                onValueChange = {
                                    audioPosMs = it.toLong()
                                    exoPlayer.seekTo(it.toLong())
                                },
                                valueRange = 0f..audioDurMs.toFloat().coerceAtLeast(1f),
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                            )
                            Text(formatDurationMs(audioDurMs), style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        }
                    }
                }

                if (audioItems.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Nema audio zapisa. Dodirni 'Snimi' ili '+' za uvoz.", color = VaultColors.TextSecondary)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 86.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(audioItems, key = { it.id }) { item ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (playingItem?.id == item.id) {
                                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                            } else {
                                                val factory = EncryptedExoDataSourceFactory(repository)
                                                val src = ProgressiveMediaSource.Factory(factory)
                                                    .createMediaSource(
                                                        MediaItem.fromUri(EncryptedExoDataSource.buildUri(item.encryptedFileName))
                                                    )
                                                exoPlayer.setMediaSource(src)
                                                exoPlayer.prepare()
                                                exoPlayer.playWhenReady = true
                                                playingItem = item
                                            }
                                        }
                                    ) {
                                        val playingThis = playingItem?.id == item.id && isAudioPlaying
                                        Icon(
                                            if (playingThis) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                            contentDescription = "Pusti",
                                            tint = VaultColors.AccentBright
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.title,
                                            color = VaultColors.TextPrimary,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            formatDurationMs(item.durationMs),
                                            color = VaultColors.TextSecondary,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (playingItem?.id == item.id) {
                                                exoPlayer.stop()
                                                playingItem = null
                                            }
                                            scope.launch { repository.deleteMediaItem(item) }
                                        }
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // LINKOVI / BOOKMARKSI (100% offline pohrana; otvara se vanjskim preglednikom po izboru)
                if (bookmarks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nema spremljenih linkova. Dodirni '+' ili podijeli URL iz preglednika.",
                            color = VaultColors.TextSecondary,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 86.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                bm.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = VaultColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${bm.category} • ${bm.url}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = VaultColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { scope.launch { repository.toggleBookmarkFavorite(bm) } }) {
                                            Icon(
                                                if (bm.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                                contentDescription = "Favorit",
                                                tint = if (bm.isFavorite) VaultColors.AccentBright else VaultColors.TextSecondary
                                            )
                                        }
                                    }
                                    if (bm.notes.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(bm.notes, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        IconButton(onClick = {
                                            copySensitiveToClipboard(
                                                context,
                                                "Link",
                                                bm.url,
                                                autoWipeSeconds = repository.sessionManager.settings.value.clipboardAutoWipeSeconds
                                            )
                                        }) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj URL", tint = VaultColors.AccentBright)
                                        }
                                        IconButton(onClick = {
                                            runCatching {
                                                val normalized = if (bm.url.startsWith("http://") || bm.url.startsWith("https://")) {
                                                    bm.url
                                                } else "https://${bm.url}"
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                            }
                                        }) {
                                            Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Otvori u pregledniku", tint = VaultColors.AccentBright)
                                        }
                                        IconButton(onClick = { scope.launch { repository.deleteBookmark(bm.id) } }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBookmarkDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Video") }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Novi privatni link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naziv") }, singleLine = true)
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL (https://...)") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Kategorija (Video, Profili, Stranice...)") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješka") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (url.isNotBlank()) {
                            scope.launch {
                                repository.upsertBookmark(
                                    BookmarkEntity(
                                        id = UUID.randomUUID().toString(),
                                        title = title.ifBlank { url }.trim(),
                                        url = url.trim(),
                                        category = category.ifBlank { "Općenito" }.trim(),
                                        notes = notes.trim(),
                                        createdAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            showAddBookmarkDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    )
                ) { Text("Spremi") }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) { Text("Odustani") }
            }
        )
    }
}
