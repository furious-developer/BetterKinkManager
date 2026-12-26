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
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.privatno.trezor.data.AdultAccountEntity
import com.privatno.trezor.data.BookmarkEntity
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV3Helpers
import com.privatno.trezor.data.WishlistItemEntity
import com.privatno.trezor.media.AudioPitchShifter
import com.privatno.trezor.media.EncryptedExoDataSource
import com.privatno.trezor.media.EncryptedExoDataSourceFactory
import com.privatno.trezor.media.EncryptedVoiceRecorder
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Audio (snimač + player + #36 Glasovni modulator Pitch Shift), Linkovi i #47 Enkriptirani 18+ Alt-Računi.
 */
@OptIn(UnstableApi::class)
@Composable
fun AudioLinksScreen(repository: VaultRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by repository.sessionManager.settings.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Audio, 1 = Linkovi, 2 = Računi (#47), 3 = Želje (#17)

    val audioItems by repository.observeAudio().collectAsState(initial = emptyList())
    val bookmarks by repository.observeBookmarks().collectAsState(initial = emptyList())
    val accounts by repository.observeAdultAccounts().collectAsState(initial = emptyList())
    val wishlist by repository.observeWishlist().collectAsState(initial = emptyList())

    val exoPlayer = remember { ExoPlayer.Builder(context).build() }
    var playingItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var isAudioPlaying by remember { mutableStateOf(false) }
    var audioPosMs by remember { mutableLongStateOf(0L) }
    var audioDurMs by remember { mutableLongStateOf(1L) }

    val recorder = remember { EncryptedVoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingMs by remember { mutableLongStateOf(0L) }

    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<AdultAccountEntity?>(null) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var editingWishlist by remember { mutableStateOf<WishlistItemEntity?>(null) }
    var showWishlistDialog by remember { mutableStateOf(false) }
    var audioToPitchShift by remember { mutableStateOf<MediaItemEntity?>(null) }
    var revealedPasswordIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val audioImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch { uris.forEach { uri -> repository.importFromUri(uri, forcedType = MediaTypes.AUDIO, skipDuplicates = true) } }
    }

    val recordPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && recorder.startRecording()) isRecording = true
    }

    fun copySensitive(label: String, text: String) {
        val sec = settings.clipboardAutoWipeSeconds
        copySensitiveToClipboard(context, label, text, autoWipeSeconds = sec)
        scope.launch {
            snackbarHostState.showSnackbar("$label kopiran" + if (sec > 0) " (auto-brisanje za ${sec}s)" else "")
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingMs = 0L
            while (isRecording) { delay(500L); recordingMs += 500L }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            isAudioPlaying = exoPlayer.isPlaying
            repository.sessionManager.setBackgroundMediaPlaying(isAudioPlaying)
            audioPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) audioDurMs = d
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            repository.sessionManager.setBackgroundMediaPlaying(false)
            recorder.stopAndDiscard()
            exoPlayer.release()
        }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    when (selectedTab) {
                        0 -> {
                            repository.sessionManager.markShareGraceWindow(300_000L)
                            audioImportLauncher.launch(arrayOf("audio/*"))
                        }
                        1 -> showAddBookmarkDialog = true
                        2 -> { editingAccount = null; showAccountDialog = true }
                        else -> { editingWishlist = null; showWishlistDialog = true }
                    }
                },
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ) { Icon(Icons.Outlined.Add, contentDescription = "Dodaj") }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = VaultColors.Surface,
                contentColor = VaultColors.AccentBright
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Audio (${audioItems.size})", maxLines = 1) })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Linkovi (${bookmarks.size})", maxLines = 1) })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Računi (${accounts.size})", maxLines = 1) })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Želje (${wishlist.size})", maxLines = 1) })
            }

            when (selectedTab) {
                0 -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (isRecording) "Snimanje glasa... ${formatDurationMs(recordingMs)}" else "Snimač glasovnih poruka",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isRecording) VaultColors.Danger else VaultColors.TextPrimary
                                )
                                Text("Snimka se odmah enkriptira u trezor.", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                            }
                            Button(
                                onClick = {
                                    if (isRecording) {
                                        isRecording = false
                                        val file = recorder.stopAndGetFile()
                                        if (file != null) {
                                            scope.launch {
                                                repository.importTempFileAndDelete(file, MediaTypes.AUDIO, "audio/mp4", "Glas_${System.currentTimeMillis() % 100000}")
                                            }
                                        }
                                    } else {
                                        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                        if (hasPerm) { if (recorder.startRecording()) isRecording = true }
                                        else recordPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isRecording) VaultColors.Danger else VaultColors.AccentBright,
                                    contentColor = VaultColors.BgPrimary
                                )
                            ) {
                                Icon(if (isRecording) Icons.Outlined.Stop else Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isRecording) "Spremi" else "Snimi")
                            }
                        }
                    }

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
                                Text(current.title, color = VaultColors.TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IconButton(onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }) {
                                    Icon(if (isAudioPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "Play/Pause", tint = VaultColors.AccentBright)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(formatDurationMs(audioPosMs), style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                                Slider(
                                    value = audioPosMs.toFloat().coerceIn(0f, audioDurMs.toFloat()),
                                    onValueChange = { audioPosMs = it.toLong(); exoPlayer.seekTo(it.toLong()) },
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
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = {
                                            if (playingItem?.id == item.id) {
                                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                            } else {
                                                val factory = EncryptedExoDataSourceFactory(repository)
                                                val src = ProgressiveMediaSource.Factory(factory)
                                                    .createMediaSource(MediaItem.fromUri(EncryptedExoDataSource.buildMediaUri(item.id)))
                                                exoPlayer.setMediaSource(src)
                                                exoPlayer.prepare()
                                                exoPlayer.playWhenReady = true
                                                playingItem = item
                                            }
                                        }) {
                                            val playingThis = playingItem?.id == item.id && isAudioPlaying
                                            Icon(if (playingThis) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "Pusti", tint = VaultColors.AccentBright)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.title, color = VaultColors.TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(formatDurationMs(item.durationMs), color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                                        }
                                        // #36 Glasovni modulator (Pitch shift)
                                        IconButton(onClick = { audioToPitchShift = item }) {
                                            Icon(Icons.Outlined.Tune, contentDescription = "Modulator glasa (#36)", tint = VaultColors.AccentBright)
                                        }
                                        IconButton(onClick = {
                                            scope.launch {
                                                val chooser = AudioPitchShifter.createSafeShareAudioIntent(context, repository, item)
                                                if (chooser != null) context.startActivity(chooser)
                                            }
                                        }) {
                                            Icon(Icons.Outlined.Share, contentDescription = "Podijeli audio", tint = VaultColors.AccentBright)
                                        }
                                        IconButton(onClick = {
                                            if (playingItem?.id == item.id) { exoPlayer.stop(); playingItem = null }
                                            scope.launch { repository.deleteMediaItem(item) }
                                        }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Nema spremljenih linkova. Dodirni '+' ili podijeli URL iz preglednika.", color = VaultColors.TextSecondary, modifier = Modifier.padding(24.dp))
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(bookmarks, key = { it.id }) { bm ->
                                Card(colors = CardDefaults.cardColors(containerColor = VaultColors.Surface), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(bm.title, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${bm.category} • ${bm.url}", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            IconButton(onClick = { scope.launch { repository.toggleBookmarkFavorite(bm) } }) {
                                                Icon(if (bm.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = "Favorit", tint = if (bm.isFavorite) VaultColors.AccentBright else VaultColors.TextSecondary)
                                            }
                                        }
                                        if (bm.notes.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(bm.notes, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            IconButton(onClick = { copySensitive("Link", bm.url) }) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj URL", tint = VaultColors.AccentBright)
                                            }
                                            IconButton(onClick = {
                                                runCatching {
                                                    val normalized = if (bm.url.startsWith("http://") || bm.url.startsWith("https://")) bm.url else "https://${bm.url}"
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                                }
                                            }) { Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Otvori", tint = VaultColors.AccentBright) }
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

                // #47 Enkriptirani trezor 18+ alt-računa i lozinki
                2 -> {
                    if (accounts.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(Icons.Outlined.Key, contentDescription = null, tint = VaultColors.TextSecondary)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Spremi lozinke i recovery kodove svojih anonimnih 18+ računa (Reddit alt, Telegram, Snap, FetLife...) u 100% offline enkriptiranu bazu.",
                                    color = VaultColors.TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(accounts, key = { it.id }) { acc ->
                                val revealed = acc.id in revealedPasswordIds
                                Card(colors = CardDefaults.cardColors(containerColor = VaultColors.Surface), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(acc.serviceName, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                                Text(
                                                    buildString {
                                                        append(acc.username)
                                                        if (acc.email.isNotBlank()) append(" • ${acc.email}")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = VaultColors.TextSecondary
                                                )
                                            }
                                            IconButton(onClick = { scope.launch { repository.toggleAdultAccountFavorite(acc) } }) {
                                                Icon(if (acc.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = "Favorit", tint = if (acc.isFavorite) VaultColors.AccentBright else VaultColors.TextSecondary)
                                            }
                                        }
                                        Text(
                                            text = "Lozinka: ${if (revealed) acc.password else "••••••••••••"}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = VaultColors.AccentBright
                                        )
                                        if (acc.recoveryCodes.isNotBlank() && revealed) {
                                            Text("Recovery: ${acc.recoveryCodes}", style = MaterialTheme.typography.labelMedium, color = VaultColors.Warning)
                                        }
                                        if (acc.notes.isNotBlank()) {
                                            Text(acc.notes, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            IconButton(onClick = {
                                                revealedPasswordIds = if (revealed) revealedPasswordIds - acc.id else revealedPasswordIds + acc.id
                                            }) {
                                                Icon(if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = "Prikaži", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { copySensitive("Korisničko ime", acc.username) }) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj korisničko ime", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { copySensitive("Lozinka", acc.password) }) {
                                                Icon(Icons.Outlined.Key, contentDescription = "Kopiraj lozinku", tint = VaultColors.AccentBright)
                                            }
                                            IconButton(onClick = { editingAccount = acc; showAccountDialog = true }) {
                                                Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { scope.launch { repository.deleteAdultAccount(acc.id) } }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // #17 Privatna lista želja / opreme / igračaka / rublja (Wishlist)
                else -> {
                    if (wishlist.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(Icons.Outlined.ShoppingBag, contentDescription = null, tint = VaultColors.TextSecondary)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Spremi privatnu listu želja za igračke, rublje, veličine, cijene i linkove — bez traga u pregledniku.",
                                    color = VaultColors.TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(wishlist, key = { it.id }) { w ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (w.purchased) VaultColors.SurfaceElevated else VaultColors.Surface
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                            Checkbox(
                                                checked = w.purchased,
                                                onCheckedChange = { scope.launch { repository.toggleWishlistPurchased(w) } }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (w.purchased) "✓ ${w.title}" else w.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = if (w.purchased) VaultColors.Success else VaultColors.TextPrimary
                                                )
                                                Text(
                                                    buildString {
                                                        append(w.category)
                                                        if (w.price.isNotBlank()) append(" • ${w.price}")
                                                        if (w.sizeInfo.isNotBlank()) append(" • Vel: ${w.sizeInfo}")
                                                        if (w.partnerName.isNotBlank()) append(" • Za: ${w.partnerName}")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = VaultColors.TextSecondary
                                                )
                                            }
                                            if (w.url.isNotBlank()) {
                                                IconButton(onClick = {
                                                    runCatching {
                                                        val norm = if (w.url.startsWith("http")) w.url else "https://${w.url}"
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(norm)))
                                                    }
                                                }) {
                                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Otvori link", tint = VaultColors.AccentBright)
                                                }
                                            }
                                            IconButton(onClick = { editingWishlist = w; showWishlistDialog = true }) {
                                                Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { scope.launch { repository.deleteWishlistItem(w.id) } }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                            }
                                        }
                                        if (w.notes.isNotBlank()) {
                                            Text(w.notes, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary, modifier = Modifier.padding(start = 12.dp))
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

    // Dijalog: #36 Glasovni modulator (Pitch shift) + #56 ASMR / Topli šapat filter
    audioToPitchShift?.let { sourceAudio ->
        var semitones by remember(sourceAudio.id) { mutableFloatStateOf(-4f) }
        var applyAsmrWarmth by remember(sourceAudio.id) { mutableStateOf(false) }
        var outTitle by remember(sourceAudio.id) { mutableStateOf("${sourceAudio.title}_anon") }
        var processing by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!processing) audioToPitchShift = null },
            containerColor = VaultColors.Surface,
            title = { Text("Glasovni modulator & ASMR (#36 / #56)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Pomak tona: ${if (semitones > 0) "+" else ""}${"%.1f".format(semitones)} polutonova",
                        color = VaultColors.AccentBright,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = semitones == -4f, onClick = { semitones = -4f }, label = { Text("Duboki (-4)") })
                        FilterChip(selected = semitones == 0f, onClick = { semitones = 0f }, label = { Text("Original (0)") })
                        FilterChip(selected = semitones == 3.5f, onClick = { semitones = 3.5f }, label = { Text("Viši (+3.5)") })
                    }
                    Slider(value = semitones, onValueChange = { semitones = it }, valueRange = -6f..6f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyAsmrWarmth, onCheckedChange = { applyAsmrWarmth = it })
                        Text("ASMR / Intimni topli šapat filter (#56)", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                    }
                    OutlinedTextField(value = outTitle, onValueChange = { outTitle = it }, label = { Text("Naziv novog zapisa") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = !processing && (kotlin.math.abs(semitones) >= 0.3f || applyAsmrWarmth),
                    onClick = {
                        processing = true
                        scope.launch {
                            val res = AudioPitchShifter.createModulatedAudioInVault(
                                context, repository, sourceAudio, semitones, outTitle, applyAsmrWarmth = applyAsmrWarmth
                            )
                            processing = false
                            audioToPitchShift = null
                            val msg = when (res) {
                                is ImportResult.Imported -> if (applyAsmrWarmth) "ASMR/modulirani glas spremljen u Audio!" else "Modulirani glas spremljen u Audio!"
                                is ImportResult.Duplicate -> "Identičan zapis već postoji."
                                is ImportResult.Failed -> res.reason
                            }
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text(if (processing) "Obrada..." else "Generiraj") }
            },
            dismissButton = { TextButton(enabled = !processing, onClick = { audioToPitchShift = null }) { Text("Odustani") } }
        )
    }

    // Dijalog: #17 Nova / Uredi stavka na Listi želja / opreme
    if (showWishlistDialog) {
        val existing = editingWishlist
        var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
        var category by remember(existing) { mutableStateOf(existing?.category ?: "Igračke") }
        var price by remember(existing) { mutableStateOf(existing?.price ?: "") }
        var sizeInfo by remember(existing) { mutableStateOf(existing?.sizeInfo ?: "") }
        var url by remember(existing) { mutableStateOf(existing?.url ?: "") }
        var partnerName by remember(existing) { mutableStateOf(existing?.partnerName ?: "") }
        var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }

        AlertDialog(
            onDismissRequest = { showWishlistDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text(if (existing == null) "Nova stavka želja (#17)" else "Uredi stavku") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Igračke", "Rublje", "BDSM / Oprema", "Ostalo").forEach { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naziv stavke") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Cijena") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sizeInfo, onValueChange = { sizeInfo = it }, label = { Text("Veličina") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = partnerName, onValueChange = { partnerName = it }, label = { Text("Za koga (opcionalno)") }, singleLine = true)
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Link (opcionalno)") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješka") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            scope.launch {
                                repository.upsertWishlistItem(
                                    WishlistItemEntity(
                                        id = existing?.id ?: UUID.randomUUID().toString(),
                                        title = title.trim(),
                                        category = category,
                                        price = price.trim(),
                                        sizeInfo = sizeInfo.trim(),
                                        url = url.trim(),
                                        partnerName = partnerName.trim(),
                                        purchased = existing?.purchased ?: false,
                                        notes = notes.trim(),
                                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                                    )
                                )
                            }
                            showWishlistDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showWishlistDialog = false }) { Text("Odustani") } }
        )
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
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Kategorija") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješka") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (url.isNotBlank()) {
                            scope.launch {
                                repository.upsertBookmark(
                                    BookmarkEntity(UUID.randomUUID().toString(), title.ifBlank { url }.trim(), url.trim(), category.ifBlank { "Općenito" }.trim(), "", notes.trim(), false, System.currentTimeMillis())
                                )
                            }
                            showAddBookmarkDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showAddBookmarkDialog = false }) { Text("Odustani") } }
        )
    }

    // Dijalog: #47 Novi / Uredi 18+ alt-račun
    if (showAccountDialog) {
        val existing = editingAccount
        var service by remember(existing) { mutableStateOf(existing?.serviceName ?: "") }
        var username by remember(existing) { mutableStateOf(existing?.username ?: "") }
        var email by remember(existing) { mutableStateOf(existing?.email ?: "") }
        var password by remember(existing) { mutableStateOf(existing?.password ?: "") }
        var recovery by remember(existing) { mutableStateOf(existing?.recoveryCodes ?: "") }
        var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }

        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text(if (existing == null) "Novi 18+ račun" else "Uredi račun") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = service, onValueChange = { service = it }, label = { Text("Servis (Reddit alt, Telegram, FetLife...)") }, singleLine = true)
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Korisničko ime / Handle") }, singleLine = true)
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email (opcionalno)") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Lozinka") }, singleLine = true, modifier = Modifier.weight(1f))
                        IconButton(onClick = { password = VaultV3Helpers.generateStrongPassword(18) }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Generiraj jaku lozinku", tint = VaultColors.AccentBright)
                        }
                    }
                    OutlinedTextField(value = recovery, onValueChange = { recovery = it }, label = { Text("2FA / Recovery kodovi (opcionalno)") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješke") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (service.isNotBlank() && username.isNotBlank()) {
                            scope.launch {
                                repository.upsertAdultAccount(
                                    AdultAccountEntity(
                                        id = existing?.id ?: UUID.randomUUID().toString(),
                                        serviceName = service.trim(),
                                        username = username.trim(),
                                        email = email.trim(),
                                        password = password,
                                        url = existing?.url ?: "",
                                        recoveryCodes = recovery.trim(),
                                        notes = notes.trim(),
                                        isFavorite = existing?.isFavorite ?: false,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            showAccountDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showAccountDialog = false }) { Text("Odustani") } }
        )
    }
}
