package com.privatno.trezor.ui.media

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV5Helpers
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatBytes
import kotlinx.coroutines.launch

/**
 * #3 Koš za smeće unutar trezora (30 dana prije automatskog trajnog Shreddinga).
 */
@Composable
fun TrashScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val trashed by repository.observeTrashedMedia().collectAsState(initial = emptyList())
    val settings by repository.sessionManager.settings.collectAsState()
    var showEmptyConfirm by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val now = System.currentTimeMillis()
    val totalBytes = remember(trashed) { trashed.sumOf { it.sizeBytes } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Koš za smeće (${trashed.size})", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                Text(
                    "Zauzeće: ${formatBytes(totalBytes)} • Auto-shredding nakon ${settings.trashRetentionDays} dana",
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary
                )
            }
            if (trashed.isNotEmpty()) {
                TextButton(onClick = { showEmptyConfirm = true }) {
                    Text("Isprazni", color = VaultColors.Danger)
                }
            }
        }

        statusMsg?.let { msg ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(VaultColors.SurfaceElevated)
                    .padding(10.dp)
            ) {
                Text(msg, color = VaultColors.AccentBright, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (trashed.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Koš za smeće je prazan.", color = VaultColors.TextSecondary)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(trashed, key = { it.id }) { item ->
                    val daysLeft = item.deletedAt?.let {
                        VaultV5Helpers.daysLeftInTrash(it, now, settings.trashRetentionDays)
                    } ?: settings.trashRetentionDays
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = EncryptedMediaKey(item.encryptedThumbName ?: item.encryptedFileName),
                                imageLoader = imageLoader,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = VaultColors.TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatBytes(item.sizeBytes)} • Još $daysLeft dana",
                                    color = VaultColors.TextSecondary,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repository.maintenance.restoreFromTrash(item)
                                    statusMsg = "Vraćeno u trezor: ${item.title}"
                                }
                            }) {
                                Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Vrati", tint = VaultColors.Success)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repository.maintenance.permanentlyDeleteFromTrash(item)
                                    statusMsg = "Trajno izbrisano (shredded): ${item.title}"
                                }
                            }) {
                                Icon(Icons.Outlined.DeleteForever, contentDescription = "Trajno obriši", tint = VaultColors.Danger)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Trajno isprazniti Koš (${trashed.size})?") },
            text = { Text("Sve stavke bit će trajno uništene Secure Shredderom bez mogućnosti povrata.") },
            confirmButton = {
                TextButton(onClick = {
                    showEmptyConfirm = false
                    scope.launch {
                        val cnt = repository.maintenance.emptyTrash()
                        statusMsg = "Koš ispražnjen ($cnt datoteka trajno uništeno)."
                    }
                }) { Text("Trajno obriši sve", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { showEmptyConfirm = false }) { Text("Odustani") } }
        )
    }
}
