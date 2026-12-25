package com.privatno.trezor.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.delay

/**
 * #57 Automatski fullscreen Slideshow za slike i GIF-ove (3s / 5s / 10s + Shuffle).
 */
@Composable
fun SlideshowScreen(
    albumId: String?,
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit
) {
    val allVisual by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val baseItems = remember(allVisual, albumId) {
        allVisual.filter {
            (it.type == MediaTypes.IMAGE || it.type == MediaTypes.GIF) &&
                (albumId.isNullOrBlank() || it.albumId == albumId)
        }
    }

    var shuffled by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }
    var intervalSec by remember { mutableIntStateOf(5) }
    var showOverlay by remember { mutableStateOf(true) }
    var currentIndex by remember { mutableIntStateOf(0) }

    val orderedItems = remember(baseItems, shuffled) {
        if (shuffled) baseItems.shuffled() else baseItems
    }

    LaunchedEffect(playing, intervalSec, orderedItems.size) {
        if (!playing || orderedItems.size <= 1) return@LaunchedEffect
        while (playing) {
            delay(intervalSec * 1000L)
            currentIndex = (currentIndex + 1) % orderedItems.size
        }
    }

    val current = orderedItems.getOrNull(currentIndex.coerceIn(0, (orderedItems.size - 1).coerceAtLeast(0)))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { showOverlay = !showOverlay }
    ) {
        if (current == null) {
            Text("Nema slika/GIF-ova za slideshow.", color = VaultColors.TextSecondary, modifier = Modifier.align(Alignment.Center))
        } else {
            AsyncImage(
                model = EncryptedMediaKey(current.encryptedFileName, isGif = current.type == MediaTypes.GIF),
                imageLoader = imageLoader,
                contentDescription = current.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (showOverlay) {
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
                Text(
                    text = if (orderedItems.isEmpty()) "Slideshow" else "Slideshow (${currentIndex + 1}/${orderedItems.size})",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { shuffled = !shuffled; currentIndex = 0 }) {
                    Icon(Icons.Outlined.Shuffle, contentDescription = "Nasumično", tint = if (shuffled) VaultColors.AccentBright else VaultColors.TextSecondary)
                }
                IconButton(onClick = { playing = !playing }) {
                    Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "Pauza", tint = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(3, 5, 10).forEach { sec ->
                    FilterChip(
                        selected = intervalSec == sec,
                        onClick = { intervalSec = sec },
                        label = { Text("${sec}s") }
                    )
                }
            }
        }
    }
}
