package com.privatno.trezor.ui.media

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedExoDataSource
import com.privatno.trezor.media.EncryptedExoDataSourceFactory
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pro Enkriptirani Video Player (Media3 ExoPlayer):
 * - O(1) streaming izravno iz Chunked AES-256-GCM datoteke bez raspakiravanja na disk
 * - Resume playback (nastavlja gdje si stao)
 * - Hold-to-2x speed (drži prst na videu za privremeno 2x ubrzanje)
 * - Oznake scena (Timestamp Bookmarks)
 * - A-B Loop (ponavljanje omiljene scene)
 * - Custom Thumbnail (postavi trenutni kadar kao naslovnu sličicu)
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoPlayerScreen(
    mediaId: String,
    repository: VaultRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val item by repository.observeMediaById(mediaId).collectAsState(initial = null)
    val bookmarks by repository.observeVideoBookmarks(mediaId).collectAsState(initial = emptyList())

    val media = item
    if (media == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("Učitavanje videa...", color = VaultColors.TextSecondary)
        }
        return
    }

    val exoPlayer = remember(media.id) {
        val factory = EncryptedExoDataSourceFactory(repository)
        val source = ProgressiveMediaSource.Factory(factory)
            .createMediaSource(MediaItem.fromUri(EncryptedExoDataSource.buildUri(media.encryptedFileName)))
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(source)
            prepare()
            // Resume playback ako postoji spremljena pozicija
            if (media.lastPositionMs > 3000L && (media.durationMs == 0L || media.lastPositionMs < media.durationMs - 5000L)) {
                seekTo(media.lastPositionMs)
            }
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(media.lastPositionMs) }
    var durationMs by remember { mutableLongStateOf(media.durationMs.coerceAtLeast(1L)) }
    var baseSpeed by remember { mutableFloatStateOf(1.0f) }
    var isHold2x by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var isLandscape by remember { mutableStateOf(false) }

    var loopStartMs by remember { mutableStateOf<Long?>(null) }
    var loopEndMs by remember { mutableStateOf<Long?>(null) }

    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    // Zabilježi pregled (playCount)
    LaunchedEffect(media.id) {
        repository.incrementPlayCount(media.id)
    }

    // Periodično osvježavanje vremena, A-B loop i spremanje Resume pozicije
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            isPlaying = exoPlayer.isPlaying
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d

            val a = loopStartMs
            val b = loopEndMs
            if (a != null && b != null && b > a + 500L && currentPosMs >= b) {
                exoPlayer.seekTo(a)
            }

            tick++
            if (tick % 12 == 0 && currentPosMs > 0L) {
                repository.updatePlaybackPosition(media.id, currentPosMs)
            }
            delay(250L)
        }
    }

    LaunchedEffect(feedbackBanner) {
        if (feedbackBanner != null) {
            delay(2200L)
            feedbackBanner = null
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            scope.launch {
                runCatching { repository.updatePlaybackPosition(media.id, pos) }
            }
            exoPlayer.release()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                            val target = (exoPlayer.currentPosition + delta).coerceIn(0L, durationMs)
                            exoPlayer.seekTo(target)
                            feedbackBanner = if (delta < 0) "-10 sek" else "+10 sek"
                        },
                        onPress = {
                            val longPressJob = scope.launch {
                                delay(380L)
                                isHold2x = true
                                exoPlayer.playbackParameters = PlaybackParameters(2.0f)
                            }
                            tryAwaitRelease()
                            longPressJob.cancel()
                            if (isHold2x) {
                                isHold2x = false
                                exoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
                            }
                        }
                    )
                }
        )

        // Indikator za Hold-to-2x
        if (isHold2x) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("2.0× ubrzano", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (feedbackBanner != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(feedbackBanner!!, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (showControls) {
            // Gornja traka
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = Color.White)
                }
                Text(
                    text = media.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        scope.launch {
                            val ok = repository.updateVideoThumbnailAtPosition(media.id, exoPlayer.currentPosition)
                            feedbackBanner = if (ok) "Naslovna sličica ažurirana!" else "Nije moguće spremiti kadar"
                        }
                    }
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = "Postavi kao naslovnu", tint = Color.White)
                }
                IconButton(onClick = { scope.launch { repository.toggleMediaFavorite(media) } }) {
                    Icon(
                        if (media.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorit",
                        tint = if (media.isFavorite) VaultColors.AccentBright else Color.White
                    )
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                }
            }

            // Donje kontrole (Oznake scena + Seekbar + Brzina + A-B Loop)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.76f))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .align(Alignment.BottomCenter)
            ) {
                // Traka oznaka scena (Timestamp Bookmarks)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(VaultColors.SurfaceElevated)
                                .clickable { showAddBookmarkDialog = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.BookmarkAdd,
                                contentDescription = "Označi scenu",
                                tint = VaultColors.AccentBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Označi scenu", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    items(bookmarks, key = { it.id }) { bm ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(VaultColors.Surface)
                                .combinedClickable(
                                    onClick = { exoPlayer.seekTo(bm.positionMs) },
                                    onLongClick = {
                                        scope.launch { repository.deleteVideoBookmark(bm.id) }
                                        feedbackBanner = "Oznaka '${bm.label}' obrisana"
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${formatDurationMs(bm.positionMs)} ${bm.label}",
                                color = VaultColors.TextPrimary,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                // Seekbar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatDurationMs(currentPosMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = currentPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                        onValueChange = { pos ->
                            currentPosMs = pos.toLong()
                            exoPlayer.seekTo(pos.toLong())
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = VaultColors.AccentBright,
                            activeTrackColor = VaultColors.AccentBright,
                            inactiveTrackColor = VaultColors.SurfaceBorder
                        ),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(
                        formatDurationMs(durationMs),
                        color = VaultColors.TextSecondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                // Glavni gumbi reprodukcije + A-B Loop + Brzina + Rotacija
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Brzina
                    Text(
                        text = "${baseSpeed}×",
                        color = VaultColors.AccentBright,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(VaultColors.SurfaceElevated)
                            .clickable {
                                val speeds = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)
                                val nextIdx = (speeds.indexOf(baseSpeed) + 1) % speeds.size
                                baseSpeed = speeds[nextIdx]
                                exoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
                            }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    )

                    // A-B Loop gumb
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (loopStartMs != null) VaultColors.AccentBright else VaultColors.SurfaceElevated
                            )
                            .clickable {
                                when {
                                    loopStartMs == null -> {
                                        loopStartMs = exoPlayer.currentPosition
                                        feedbackBanner = "Loop A: ${formatDurationMs(loopStartMs!!)}"
                                    }
                                    loopEndMs == null -> {
                                        val end = exoPlayer.currentPosition
                                        if (end > loopStartMs!! + 500L) {
                                            loopEndMs = end
                                            feedbackBanner = "A-B Loop aktivan (${formatDurationMs(loopStartMs!!)} – ${formatDurationMs(end)})"
                                        } else {
                                            loopStartMs = null
                                            loopEndMs = null
                                        }
                                    }
                                    else -> {
                                        loopStartMs = null
                                        loopEndMs = null
                                        feedbackBanner = "A-B Loop isključen"
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val fg = if (loopStartMs != null) VaultColors.BgPrimary else VaultColors.TextPrimary
                        Icon(Icons.Outlined.Repeat, contentDescription = "A-B Loop", tint = fg, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = when {
                                loopStartMs == null -> "A-B"
                                loopEndMs == null -> "Postavi B"
                                else -> "A-B ON"
                            },
                            color = fg,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // -10s / Play-Pause / +10s
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                        }) {
                            Icon(Icons.Outlined.Replay10, contentDescription = "-10s", tint = Color.White)
                        }
                        IconButton(onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        }) {
                            Icon(
                                if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs))
                        }) {
                            Icon(Icons.Outlined.Forward10, contentDescription = "+10s", tint = Color.White)
                        }
                    }

                    // Mute & Rotacija
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            isMuted = !isMuted
                            exoPlayer.volume = if (isMuted) 0f else 1f
                        }) {
                            Icon(
                                if (isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                contentDescription = "Zvuk",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = {
                            isLandscape = !isLandscape
                            activity?.requestedOrientation = if (isLandscape) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                        }) {
                            Icon(Icons.Outlined.ScreenRotation, contentDescription = "Rotiraj", tint = Color.White)
                        }
                    }
                }
            }
        }
    }

    if (showAddBookmarkDialog) {
        val snapPos = exoPlayer.currentPosition
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Označi scenu (${formatDurationMs(snapPos)})") },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Naziv scene (npr. Favorit)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.addVideoBookmark(media.id, snapPos, label.ifBlank { "Scena" })
                        }
                        showAddBookmarkDialog = false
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

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Obrisati videozapis?") },
            text = { Text("Enkriptirani video i njegove oznake scena bit će trajno obrisani.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        exoPlayer.pause()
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
