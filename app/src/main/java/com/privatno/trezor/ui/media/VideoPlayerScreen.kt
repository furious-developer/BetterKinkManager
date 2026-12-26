package com.privatno.trezor.ui.media

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.privatno.trezor.media.VideoV4Tools
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedExoDataSource
import com.privatno.trezor.media.EncryptedExoDataSourceFactory
import com.privatno.trezor.media.VideoTrimmerAndSafeShare
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pro Video Player v3:
 * - Stream iz interne ili SD/USB-C OTG pohrane (#49)
 * - Mute-Start (#21) + Auto-Pause na odspajanje slušalica (#22)
 * - Horizontalni Flip/Mirror + Zoom (#23) + brza ocjena 1-5★ (#4)
 * - VLC geste (svjetlina/glasnoća), Hold-to-2x, Oznake scena, A-B Loop, Trimmer, Safe Share, Auto-Next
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
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val scope = rememberCoroutineScope()

    val settings by repository.sessionManager.settings.collectAsState()
    val allVideosRaw by repository.observeVideos().collectAsState(initial = emptyList())
    var activeMediaId by remember(mediaId) { mutableStateOf(mediaId) }
    val item by repository.observeMediaById(activeMediaId).collectAsState(initial = null)
    val bookmarks by repository.observeVideoBookmarks(activeMediaId).collectAsState(initial = emptyList())

    val originAlbumId = remember(item?.albumId, mediaId) { item?.albumId }
    val allVideos = remember(allVideosRaw, originAlbumId) {
        if (originAlbumId != null) {
            val inAlbum = allVideosRaw.filter { it.albumId == originAlbumId }
            if (inAlbum.size > 1) inAlbum else allVideosRaw
        } else {
            allVideosRaw
        }
    }

    val currentIndex = remember(allVideos, activeMediaId) { allVideos.indexOfFirst { it.id == activeMediaId } }
    val hasPrev = currentIndex > 0
    val hasNext = currentIndex >= 0 && currentIndex < allVideos.lastIndex

    val media = item
    if (media == null) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Učitavanje videa...", color = VaultColors.TextSecondary)
        }
        return
    }

    var isMuted by remember(media.id) { mutableStateOf(settings.muteStartVideos) }
    var isMirrored by remember(media.id) { mutableStateOf(false) }
    var videoZoom by remember(media.id) { mutableFloatStateOf(1f) }

    val exoPlayer = remember(media.id) {
        val factory = EncryptedExoDataSourceFactory(repository)
        val source = ProgressiveMediaSource.Factory(factory)
            .createMediaSource(MediaItem.fromUri(EncryptedExoDataSource.buildMediaUri(media.id)))
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(source)
            prepare()
            if (media.lastPositionMs > 3000L && (media.durationMs == 0L || media.lastPositionMs < media.durationMs - 5000L)) {
                seekTo(media.lastPositionMs)
            }
            volume = if (settings.muteStartVideos) 0f else 1f
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var currentPosMs by remember(media.id) { mutableLongStateOf(media.lastPositionMs) }
    var durationMs by remember(media.id) { mutableLongStateOf(media.durationMs.coerceAtLeast(1L)) }
    var baseSpeed by remember { mutableFloatStateOf(1.0f) }
    var isHold2x by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var isLandscape by remember { mutableStateOf(false) }
    var brightnessLevel by remember {
        mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.55f)
    }

    var loopStartMs by remember(media.id) { mutableStateOf<Long?>(null) }
    var loopEndMs by remember(media.id) { mutableStateOf<Long?>(null) }

    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var showTrimDialog by remember { mutableStateOf(false) }
    var showContactSheet by remember { mutableStateOf(false) } // #2 3x3 Contact Sheet
    var showGifDialog by remember { mutableStateOf(false) }    // #5 Video -> GIF
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var feedbackBanner by remember {
        mutableStateOf(if (settings.muteStartVideos) "Mute-Start aktivan (utišano)" else null)
    }

    // #1 + #10 Live Storyboard seek preview + RAM-keširan 12-frame storyboard za trenutno povlačenje bez lagga
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var lastPreviewBucket by remember { mutableLongStateOf(-1L) }
    var cachedStoryboard by remember(media.id) { mutableStateOf<List<VideoV4Tools.FrameStamp>>(emptyList()) }

    LaunchedEffect(media.id) {
        cachedStoryboard = VideoV4Tools.extractContactSheetFrames(repository, media, count = 12)
    }

    // #5 Izvoz pojedinog videa natrag iz trezora
    val exportVideoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/mp4")
    ) { destUri ->
        if (destUri != null) {
            scope.launch {
                feedbackBanner = "Izvoz videa iz trezora..."
                val res = repository.maintenance.exportMediaToSafUri(media, destUri)
                feedbackBanner = res.fold(
                    onSuccess = { "Video uspješno izvezen iz trezora!" },
                    onFailure = { e -> "Greška izvoza: ${e.message}" }
                )
            }
        }
    }

    // #10 Pozadinska audio zaštita kad korisnik sluša na slušalicama s ugašenim ekranom
    LaunchedEffect(isPlaying) {
        repository.sessionManager.setBackgroundMediaPlaying(isPlaying)
    }
    DisposableEffect(Unit) {
        onDispose { repository.sessionManager.setBackgroundMediaPlaying(false) }
    }

    // #60 Prilagodljivi skok + Jump to Action na prvu označenu scenu
    val seekStepMs = settings.videoSeekStepSeconds.coerceIn(5, 60) * 1000L
    var didAutoJumpAction by remember(media.id) { mutableStateOf(false) }
    LaunchedEffect(media.id, bookmarks, settings.videoJumpToAction) {
        if (!didAutoJumpAction && settings.videoJumpToAction && media.lastPositionMs < 3000L && bookmarks.isNotEmpty()) {
            didAutoJumpAction = true
            exoPlayer.seekTo(bookmarks.first().positionMs)
            feedbackBanner = "⚡ Jump to Action: ${bookmarks.first().label}"
        }
    }

    // #22 Auto-Pause pri odspajanju Bluetooth / žičnih slušalica
    DisposableEffect(exoPlayer) {
        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    exoPlayer.pause()
                    feedbackBanner = "Slušalice odspojene — pauzirano"
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        context.registerReceiver(noisyReceiver, filter)
        onDispose { runCatching { context.unregisterReceiver(noisyReceiver) } }
    }

    LaunchedEffect(media.id) {
        repository.incrementPlayCount(media.id)
    }

    DisposableEffect(exoPlayer, hasNext) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && loopStartMs == null && hasNext) {
                    allVideos.getOrNull(currentIndex + 1)?.let { activeMediaId = it.id }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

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
            scope.launch { runCatching { repository.updatePlaybackPosition(media.id, pos) } }
            exoPlayer.release()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = -1f
                w.attributes = lp
            }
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
            update = { pv -> pv.player = exoPlayer },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = if (isMirrored) -videoZoom else videoZoom,
                    scaleY = videoZoom
                )
                .pointerInput(media.id) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            val delta = if (offset.x < size.width / 2f) -seekStepMs else seekStepMs
                            val target = (exoPlayer.currentPosition + delta).coerceIn(0L, durationMs)
                            exoPlayer.seekTo(target)
                            feedbackBanner = if (delta < 0) "-${seekStepMs / 1000} sek" else "+${seekStepMs / 1000} sek"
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
                .pointerInput(media.id) {
                    var dragStartX = 0f
                    var volAccum = 0f
                    detectVerticalDragGestures(
                        onDragStart = { pos -> dragStartX = pos.x; volAccum = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaNorm = -dragAmount / size.height.coerceAtLeast(1)
                            if (dragStartX < size.width / 2f) {
                                brightnessLevel = (brightnessLevel + deltaNorm * 1.4f).coerceIn(0.05f, 1.0f)
                                activity?.window?.let { w ->
                                    val lp = w.attributes
                                    lp.screenBrightness = brightnessLevel
                                    w.attributes = lp
                                }
                                feedbackBanner = "Svjetlina ${(brightnessLevel * 100).toInt()}%"
                            } else {
                                val am = audioManager ?: return@detectVerticalDragGestures
                                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                volAccum += deltaNorm * maxVol * 1.3f
                                if (kotlin.math.abs(volAccum) >= 1f) {
                                    val step = volAccum.toInt()
                                    volAccum -= step
                                    val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val next = (cur + step).coerceIn(0, maxVol)
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                    feedbackBanner = "Glasnoća ${(next * 100 / maxVol)}%"
                                }
                            }
                        }
                    )
                }
                .pointerInput(media.id, currentIndex, allVideos.size) {
                    var totalDragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDragX = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            totalDragX += dragAmount
                            if (totalDragX < -75f && hasNext) {
                                feedbackBanner = "Sljedeći video → (${currentIndex + 2}/${allVideos.size})"
                            } else if (totalDragX > 75f && hasPrev) {
                                feedbackBanner = "← Prethodni video (${currentIndex}/${allVideos.size})"
                            }
                        },
                        onDragEnd = {
                            if (totalDragX < -120f && hasNext) {
                                val nextId = allVideos[currentIndex + 1].id
                                scope.launch { repository.updatePlaybackPosition(media.id, exoPlayer.currentPosition) }
                                activeMediaId = nextId
                            } else if (totalDragX > 120f && hasPrev) {
                                val prevId = allVideos[currentIndex - 1].id
                                scope.launch { repository.updatePlaybackPosition(media.id, exoPlayer.currentPosition) }
                                activeMediaId = prevId
                            }
                            totalDragX = 0f
                        }
                    )
                }
        )

        if (isHold2x) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) { Text("2.0× ubrzano", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium) }
        }

        if (feedbackBanner != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) { Text(feedbackBanner!!, color = Color.White, style = MaterialTheme.typography.bodyMedium) }
        }

        if (showControls) {
            // Gornja traka + brze zvjezdice ocjene (#4)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .statusBarsPadding()
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = Color.White)
                    }
                    Text(
                        text = if (currentIndex >= 0 && allVideos.size > 1) "${currentIndex + 1}/${allVideos.size} • ${media.title}" else media.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { isMirrored = !isMirrored; feedbackBanner = if (isMirrored) "Zrcalno ON" else "Zrcalno OFF" }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Flip, contentDescription = "Mirror (#23)", tint = if (isMirrored) VaultColors.AccentBright else Color.White)
                    }
                    IconButton(onClick = {
                        val levels = listOf(1f, 1.4f, 1.85f, 2.5f)
                        videoZoom = levels[(levels.indexOfFirst { kotlin.math.abs(it - videoZoom) < 0.05f }.coerceAtLeast(0) + 1) % levels.size]
                        feedbackBanner = "Zoom ${videoZoom}×"
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom (#23)", tint = if (videoZoom > 1.05f) VaultColors.AccentBright else Color.White)
                    }
                    IconButton(onClick = { showTrimDialog = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.ContentCut, contentDescription = "Izreži klip", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                feedbackBanner = "Priprema Safe Share videa..."
                                val chooser = VideoTrimmerAndSafeShare.createSafeShareVideoIntent(
                                    context, repository, media, loopStartMs ?: 0L, loopEndMs ?: Long.MAX_VALUE
                                )
                                if (chooser != null) { feedbackBanner = null; context.startActivity(chooser) }
                                else feedbackBanner = "Format videa nije podržan za Safe Share remux."
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Outlined.Share, contentDescription = "Safe Share", tint = Color.White) }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val ok = repository.updateVideoThumbnailAtPosition(media.id, exoPlayer.currentPosition)
                                feedbackBanner = if (ok) "Naslovna sličica ažurirana!" else "Nije moguće spremiti kadar"
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Outlined.Image, contentDescription = "Naslovna sličica", tint = Color.White) }
                    IconButton(onClick = { scope.launch { repository.toggleMediaFavorite(media) } }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (media.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Favorit",
                            tint = if (media.isFavorite) VaultColors.AccentBright else Color.White
                        )
                    }
                    IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                    }
                }

                // Brza ocjena 1-5★ (#4) + v4 brzi alati: 3×3 Contact Sheet (#2), Video->GIF (#5), Audio-ekstraktor (#26)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (star in 1..5) {
                            Icon(
                                imageVector = if (star <= media.rating) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                contentDescription = "$star zvjezdica",
                                tint = if (star <= media.rating) VaultColors.Warning else VaultColors.TextSecondary,
                                modifier = Modifier.size(21.dp).clickable {
                                    val next = if (media.rating == star) 0 else star
                                    scope.launch { repository.updateMediaRating(media.id, next) }
                                }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(onClick = { showContactSheet = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.GridView, contentDescription = "3×3 Contact Sheet (#2)", tint = VaultColors.AccentBright)
                        }
                        IconButton(onClick = { showGifDialog = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.GifBox, contentDescription = "Napravi GIF (#5)", tint = VaultColors.AccentBright)
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    feedbackBanner = "Spremanje kadra u 'Uređene slike'..."
                                    val res = VideoV4Tools.saveVideoFrameToVault(repository, media, exoPlayer.currentPosition)
                                    feedbackBanner = when (res) {
                                        is ImportResult.Imported -> "Kadar spremljen u 'Uređene slike'!"
                                        is ImportResult.Duplicate -> "Kadar već postoji."
                                        is ImportResult.Failed -> res.reason
                                    }
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = "Spremi kadar kao sliku (#10)", tint = VaultColors.AccentBright)
                        }
                        IconButton(
                            onClick = {
                                repository.sessionManager.markShareGraceWindow(180_000L)
                                exportVideoLauncher.launch("${media.title}.mp4")
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = "Izvezi video iz trezora (#5)", tint = VaultColors.AccentBright)
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    feedbackBanner = "Izvlačenje zvuka iz videa..."
                                    val res = VideoV4Tools.extractAudioFromEncryptedVideo(context, repository, media, "${media.title}_audio")
                                    feedbackBanner = when (res) {
                                        is ImportResult.Imported -> "Audio spremljen u karticu Audio!"
                                        is ImportResult.Duplicate -> "Audio već postoji."
                                        is ImportResult.Failed -> res.reason
                                    }
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Outlined.Audiotrack, contentDescription = "Izvuci audio (#26)", tint = VaultColors.AccentBright)
                        }
                    }
                }
            }

            // Donje kontrole
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.76f))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .align(Alignment.BottomCenter)
            ) {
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
                            Icon(Icons.Outlined.BookmarkAdd, contentDescription = "Označi scenu", tint = VaultColors.AccentBright, modifier = Modifier.size(16.dp))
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
                        ) { Text("${formatDurationMs(bm.positionMs)} ${bm.label}", color = VaultColors.TextPrimary, style = MaterialTheme.typography.labelMedium) }
                    }
                }

                // #1 Live Storyboard seek preview sličica iznad seekbara
                if (isSeeking) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.85f))
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val liveBmp = seekPreviewBmp ?: cachedStoryboard.minByOrNull {
                                kotlin.math.abs(it.positionMs - currentPosMs)
                            }?.bitmap
                            liveBmp?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(width = 148.dp, height = 84.dp).clip(RoundedCornerShape(6.dp))
                                )
                            }
                            Text(formatDurationMs(currentPosMs), color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDurationMs(currentPosMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = currentPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                        onValueChange = { pos ->
                            isSeeking = true
                            val posL = pos.toLong()
                            currentPosMs = posL
                            val bucket = posL / 2000L
                            if (bucket != lastPreviewBucket) {
                                lastPreviewBucket = bucket
                                scope.launch {
                                    val frame = VideoV4Tools.extractSeekPreviewFrame(repository, media, posL)
                                    val old = seekPreviewBmp
                                    seekPreviewBmp = frame
                                    old?.recycle()
                                }
                            }
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(currentPosMs)
                            isSeeking = false
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = VaultColors.AccentBright,
                            activeTrackColor = VaultColors.AccentBright,
                            inactiveTrackColor = VaultColors.SurfaceBorder
                        ),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(formatDurationMs(durationMs), color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${baseSpeed}×",
                        color = VaultColors.AccentBright,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(VaultColors.SurfaceElevated)
                            .clickable {
                                val speeds = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)
                                baseSpeed = speeds[(speeds.indexOf(baseSpeed) + 1) % speeds.size]
                                exoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (loopStartMs != null) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                            .clickable {
                                when {
                                    loopStartMs == null -> { loopStartMs = exoPlayer.currentPosition; feedbackBanner = "Loop A: ${formatDurationMs(loopStartMs!!)}" }
                                    loopEndMs == null -> {
                                        val end = exoPlayer.currentPosition
                                        if (end > loopStartMs!! + 500L) { loopEndMs = end; feedbackBanner = "A-B Loop aktivan" }
                                        else { loopStartMs = null; loopEndMs = null }
                                    }
                                    else -> { loopStartMs = null; loopEndMs = null; feedbackBanner = "A-B Loop isključen" }
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val fg = if (loopStartMs != null) VaultColors.BgPrimary else VaultColors.TextPrimary
                        Icon(Icons.Outlined.Repeat, contentDescription = "A-B Loop", tint = fg, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(when { loopStartMs == null -> "A-B"; loopEndMs == null -> "B?"; else -> "ON" }, color = fg, style = MaterialTheme.typography.labelMedium)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { allVideos.getOrNull(currentIndex - 1)?.let { activeMediaId = it.id } }, enabled = hasPrev, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.SkipPrevious, contentDescription = "Prethodni", tint = if (hasPrev) Color.White else VaultColors.TextSecondary)
                        }
                        IconButton(onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - seekStepMs).coerceAtLeast(0L)) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Replay10, contentDescription = "-${seekStepMs / 1000}s", tint = Color.White)
                        }
                        IconButton(onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }) {
                            Icon(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "Play/Pause", tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                        IconButton(onClick = { exoPlayer.seekTo((exoPlayer.currentPosition + seekStepMs).coerceAtMost(durationMs)) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Forward10, contentDescription = "+${seekStepMs / 1000}s", tint = Color.White)
                        }
                        IconButton(onClick = { allVideos.getOrNull(currentIndex + 1)?.let { activeMediaId = it.id } }, enabled = hasNext, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.SkipNext, contentDescription = "Sljedeći", tint = if (hasNext) Color.White else VaultColors.TextSecondary)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { isMuted = !isMuted; exoPlayer.volume = if (isMuted) 0f else 1f }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                if (isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = "Zvuk",
                                tint = if (isMuted) VaultColors.Warning else Color.White
                            )
                        }
                        IconButton(onClick = {
                            isLandscape = !isLandscape
                            activity?.requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.ScreenRotation, contentDescription = "Rotiraj", tint = Color.White)
                        }
                    }
                }
            }
        }
    }

    if (showTrimDialog) {
        val totalF = durationMs.toFloat().coerceAtLeast(1000f)
        val initStart = (loopStartMs ?: currentPosMs).toFloat().coerceIn(0f, totalF - 500f)
        val initEnd = (loopEndMs ?: (initStart + 20_000f)).toFloat().coerceIn(initStart + 500f, totalF)
        var range by remember(media.id) { mutableStateOf(initStart..initEnd) }
        var clipTitle by remember(media.id) { mutableStateOf("${media.title}_klip") }
        var trimming by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!trimming) showTrimDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Izreži kratki klip u trezor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Od ${formatDurationMs(range.start.toLong())} do ${formatDurationMs(range.endInclusive.toLong())} (${formatDurationMs((range.endInclusive - range.start).toLong())})",
                        color = VaultColors.AccentBright,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..totalF)
                    OutlinedTextField(value = clipTitle, onValueChange = { clipTitle = it }, label = { Text("Naziv klipa") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = !trimming,
                    onClick = {
                        trimming = true
                        scope.launch {
                            val res = VideoTrimmerAndSafeShare.trimEncryptedVideoToVault(
                                context, repository, media, range.start.toLong(), range.endInclusive.toLong(), clipTitle
                            )
                            trimming = false
                            showTrimDialog = false
                            feedbackBanner = when (res) {
                                is ImportResult.Imported -> "Klip spremljen u mapu 'Uređeni videi'!"
                                is ImportResult.Duplicate -> "Identičan klip već postoji."
                                is ImportResult.Failed -> res.reason
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text(if (trimming) "Izrezivanje..." else "Spremi klip") }
            },
            dismissButton = { TextButton(enabled = !trimming, onClick = { showTrimDialog = false }) { Text("Odustani") } }
        )
    }

    if (showAddBookmarkDialog) {
        val snapPos = exoPlayer.currentPosition
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Označi scenu (${formatDurationMs(snapPos)})") },
            text = { OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Naziv scene") }, singleLine = true) },
            confirmButton = {
                Button(
                    onClick = { scope.launch { repository.addVideoBookmark(media.id, snapPos, label.ifBlank { "Scena" }) }; showAddBookmarkDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showAddBookmarkDialog = false }) { Text("Odustani") } }
        )
    }

    // #2 3×3 Contact Sheet dijalog (9 kadrova filma — dodir skače ravno na tu scenu!)
    if (showContactSheet) {
        var frames by remember(media.id) { mutableStateOf<List<VideoV4Tools.FrameStamp>>(emptyList()) }
        var loadingSheet by remember(media.id) { mutableStateOf(true) }
        LaunchedEffect(media.id) {
            loadingSheet = true
            frames = VideoV4Tools.extractContactSheetFrames(repository, media, count = 9)
            loadingSheet = false
        }
        AlertDialog(
            onDismissRequest = { frames.forEach { it.bitmap.recycle() }; showContactSheet = false },
            containerColor = VaultColors.Surface,
            title = { Text("3×3 Contact Sheet — dodirni scenu") },
            text = {
                if (loadingSheet) {
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = VaultColors.AccentBright)
                    }
                } else if (frames.isEmpty()) {
                    Text("Nije moguće generirati kadrove za ovaj video.", color = VaultColors.TextSecondary)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.1f)
                    ) {
                        items(frames) { fr ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1.2f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        exoPlayer.seekTo(fr.positionMs)
                                        frames.forEach { it.bitmap.recycle() }
                                        showContactSheet = false
                                    }
                            ) {
                                Image(bitmap = fr.bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                Box(
                                    modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 1.dp)
                                ) { Text(formatDurationMs(fr.positionMs), color = Color.White, style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { frames.forEach { it.bitmap.recycle() }; showContactSheet = false }) { Text("Zatvori") } }
        )
    }

    // #5 Video -> Animirani GIF dijalog
    if (showGifDialog) {
        val startPos = exoPlayer.currentPosition
        var durSec by remember { mutableStateOf(4) }
        var gifTitle by remember { mutableStateOf("${media.title}_gif") }
        var converting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!converting) showGifDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Napravi animirani GIF od ${formatDurationMs(startPos)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Trajanje GIF-a (sprema se u mapu 'Uređene slike'):", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 4, 6).forEach { s ->
                            FilterChip(selected = durSec == s, onClick = { durSec = s }, label = { Text("${s}s") })
                        }
                    }
                    OutlinedTextField(value = gifTitle, onValueChange = { gifTitle = it }, label = { Text("Naziv GIF-a") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = !converting,
                    onClick = {
                        converting = true
                        scope.launch {
                            val res = VideoV4Tools.convertVideoClipToAnimatedGif(repository, media, startPos, durSec, gifTitle)
                            converting = false
                            showGifDialog = false
                            feedbackBanner = when (res) {
                                is ImportResult.Imported -> "GIF spremljen u mapu 'Uređene slike'!"
                                is ImportResult.Duplicate -> "Identičan GIF već postoji."
                                is ImportResult.Failed -> res.reason
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text(if (converting) "Generiranje..." else "Napravi GIF") }
            },
            dismissButton = { TextButton(enabled = !converting, onClick = { showGifDialog = false }) { Text("Odustani") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Sigurno uništiti videozapis?") },
            text = { Text("Enkriptirani video i njegove oznake scena bit će prepisani i trajno obrisani.") },
            confirmButton = {
                TextButton(onClick = { exoPlayer.pause(); scope.launch { repository.deleteMediaItem(media); onBack() } }) {
                    Text("Obriši", color = VaultColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Odustani") } }
        )
    }
}
