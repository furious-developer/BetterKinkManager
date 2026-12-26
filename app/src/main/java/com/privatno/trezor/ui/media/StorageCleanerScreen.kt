package com.privatno.trezor.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.LaunchedEffect
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.OrphanFileInfo
import com.privatno.trezor.data.PerceptualHash
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatBytes
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.launch

/**
 * Čistač prostora & pregled najvećih / nikad gledanih fajlova (#15).
 * Omogućuje i brzo prebacivanje velikih videa na vanjsku SD / USB-C OTG pohranu (#49)!
 */
@Composable
fun StorageCleanerScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val allVisual by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val trashed by repository.observeTrashedMedia().collectAsState(initial = emptyList())
    val settings by repository.sessionManager.settings.collectAsState()
    val hasExternal = !settings.externalStorageTreeUri.isNullOrBlank()

    var mode by remember { mutableIntStateOf(0) } // 0 = Najveći, 1 = Nikad gledani, 2 = Slične slike (#53), 3 = Siročad (#11)
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scanningSimilar by remember { mutableStateOf(false) }
    var orphanFiles by remember { mutableStateOf<List<OrphanFileInfo>>(emptyList()) }
    var scanningOrphans by remember { mutableStateOf(false) }

    LaunchedEffect(mode) {
        if (mode == 2) {
            scanningSimilar = true
            repository.ensureDHashesForAllImages()
            scanningSimilar = false
        } else if (mode == 3) {
            scanningOrphans = true
            orphanFiles = repository.maintenance.scanOrphanFiles()
            scanningOrphans = false
        }
    }

    val similarGroups = remember(allVisual, mode) {
        if (mode == 2) {
            PerceptualHash.findSimilarGroups(
                allVisual.filter { it.type == MediaTypes.IMAGE || it.type == MediaTypes.GIF },
                maxDistance = 10
            )
        } else emptyList()
    }

    val items = remember(allVisual, mode) {
        when (mode) {
            0 -> allVisual.sortedByDescending { it.sizeBytes }.take(50)
            else -> allVisual.filter { it.type == MediaTypes.VIDEO && it.playCount == 0 }
                .sortedByDescending { it.sizeBytes }
        }
    }

    val selectedBytes = remember(allVisual, selectedIds) {
        allVisual.filter { it.id in selectedIds }.sumOf { it.sizeBytes }
    }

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
                Text("Čistač prostora", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                Text(
                    "Ukupno medija: ${formatBytes(allVisual.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary
                )
            }
            if (selectedIds.isEmpty()) {
                TextButton(onClick = onOpenTrash) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Koš (${trashed.size})")
                }
            }
            if (selectedIds.isNotEmpty()) {
                if (hasExternal) {
                    IconButton(onClick = {
                        val targets = allVisual.filter { it.id in selectedIds && !it.isExternal() }
                        scope.launch {
                            var moved = 0
                            targets.forEach { if (repository.moveMediaToExternalStorage(it).isSuccess) moved++ }
                            selectedIds = emptySet()
                            statusMsg = "Prebačeno na SD/USB-C: $moved stavki."
                        }
                    }) {
                        Icon(Icons.Outlined.SdStorage, contentDescription = "Prebaci na SD/USB", tint = VaultColors.AccentBright)
                    }
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši odabrano", tint = VaultColors.Danger)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { FilterChip(selected = mode == 0, onClick = { mode = 0; selectedIds = emptySet() }, label = { Text("Najveći") }) }
            item { FilterChip(selected = mode == 1, onClick = { mode = 1; selectedIds = emptySet() }, label = { Text("Nikad gledani") }) }
            item { FilterChip(selected = mode == 2, onClick = { mode = 2; selectedIds = emptySet() }, label = { Text("Slične slike (#53)") }) }
            item { FilterChip(selected = mode == 3, onClick = { mode = 3; selectedIds = emptySet() }, label = { Text("Siročad (#11)") }) }
        }

        if (selectedIds.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(VaultColors.SurfaceElevated)
                    .padding(10.dp)
            ) {
                Text(
                    "Odabrano ${selectedIds.size} stavki • Oslobađa ${formatBytes(selectedBytes)}",
                    color = VaultColors.AccentBright,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (statusMsg != null) {
            Text(
                statusMsg!!,
                color = VaultColors.Success,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (mode == 3) {
            if (scanningOrphans) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Skeniranje nereferenciranih (.tmp/.enc) datoteka...", color = VaultColors.AccentBright)
                }
            } else if (orphanFiles.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Trezor je čist — nema zaostalih 'siročadi' na disku.", color = VaultColors.Success)
                }
            } else {
                val orphanBytes = orphanFiles.sumOf { it.sizeBytes }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                val (cnt, freed) = repository.maintenance.shredOrphanFiles(orphanFiles)
                                orphanFiles = repository.maintenance.scanOrphanFiles()
                                statusMsg = "Sigurno uništeno $cnt siročadi (${formatBytes(freed)} oslobođeno)."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.Danger, contentColor = VaultColors.BgPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Secure Shred svih ${orphanFiles.size} siročadi (${formatBytes(orphanBytes)})")
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(orphanFiles, key = { it.relativeName }) { o ->
                            Card(colors = CardDefaults.cardColors(containerColor = VaultColors.Surface), shape = RoundedCornerShape(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(o.relativeName, color = VaultColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(formatBytes(o.sizeBytes), color = VaultColors.Warning, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        } else if (mode == 2) {
            if (scanningSimilar) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Analiza vizualne sličnosti (dHash)...", color = VaultColors.AccentBright)
                }
            } else if (similarGroups.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nisu pronađene vizualno slične fotografije.", color = VaultColors.TextSecondary)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(similarGroups.size) { idx ->
                        val group = similarGroups[idx]
                        Card(colors = CardDefaults.cardColors(containerColor = VaultColors.Surface), shape = RoundedCornerShape(12.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Slična grupa #${idx + 1} (${group.size} fotki) — označi višak za brisanje", style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(group, key = { it.id }) { img ->
                                        val checked = img.id in selectedIds
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (checked) VaultColors.Danger.copy(alpha = 0.25f) else VaultColors.SurfaceElevated)
                                                .clickable { selectedIds = if (checked) selectedIds - img.id else selectedIds + img.id }
                                                .padding(6.dp)
                                        ) {
                                            AsyncImage(
                                                model = EncryptedMediaKey(img.encryptedThumbName ?: img.encryptedFileName),
                                                imageLoader = imageLoader,
                                                contentDescription = img.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(86.dp).clip(RoundedCornerShape(6.dp))
                                            )
                                            Text("${img.width}×${img.height}", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                                            Text(if (checked) "✓ Obriši" else formatBytes(img.sizeBytes), style = MaterialTheme.typography.labelMedium, color = if (checked) VaultColors.Danger else VaultColors.TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, tint = VaultColors.Success)
                    Spacer(Modifier.height(8.dp))
                    Text("Sve je uredno — nema stavki u ovoj kategoriji.", color = VaultColors.TextSecondary)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.id }) { item ->
                    val checked = item.id in selectedIds
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                }
                            )
                            AsyncImage(
                                model = EncryptedMediaKey(item.encryptedThumbName ?: item.encryptedFileName),
                                imageLoader = imageLoader,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    color = VaultColors.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    buildString {
                                        append(formatBytes(item.sizeBytes))
                                        if (item.durationMs > 0) append(" • ${formatDurationMs(item.durationMs)}")
                                        if (item.isExternal()) append(" • SD/USB")
                                    },
                                    color = VaultColors.TextSecondary,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = VaultColors.Surface,
            title = { Text("Sigurno uništiti ${selectedIds.size} stavki?") },
            text = { Text("Oslobodit će se ${formatBytes(selectedBytes)}. Datoteke se trajno prepisuju i brišu.") },
            confirmButton = {
                TextButton(onClick = {
                    val toDel = allVisual.filter { it.id in selectedIds }
                    scope.launch {
                        repository.batchDeleteMedia(toDel)
                        selectedIds = emptySet()
                        statusMsg = "Obrisano ${toDel.size} stavki (${formatBytes(selectedBytes)})."
                    }
                    confirmDelete = false
                }) { Text("Obriši", color = VaultColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Odustani") } }
        )
    }
}
