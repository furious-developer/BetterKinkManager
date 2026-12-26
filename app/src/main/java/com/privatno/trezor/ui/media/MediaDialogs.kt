package com.privatno.trezor.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.AlbumEntity
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors

/**
 * #2 + #7 ModalBottomSheet za odabir načina uvoza mape/datoteka:
 * - Kopiraj u trezor (sigurno, originali ostaju)
 * - Premjesti / Move-Import (briše svaki original čim se verificira enkriptirano MYKV zaglavlje -> 0 dupliranja prostora!)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportModeBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    onPickMode: (deleteOriginalsAfterVerify: Boolean) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
            Text(
                "Odaberi želiš li zadržati originale na uređaju ili ih automatski brisati fajl-po-fajl nakon provjere enkripcije (idealno za 15+ GB videa bez dupliranja prostora).",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextSecondary
            )
            Button(
                onClick = { onPickMode(false) },
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.FolderCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Kopiraj u trezor (zadrži originale)")
            }
            OutlinedButton(
                onClick = { onPickMode(true) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Premjesti u trezor — Move-Import (#2)")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * #6 + #7 + #13 + #59 ModalBottomSheet za opcije albuma:
 * PIN brava, Travel Mode skriveno, odabir prilagođene naslovnice albuma i jasno brisanje (zadrži medije vs Koš).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumOptionsBottomSheet(
    album: AlbumEntity,
    albumMedia: List<MediaItemEntity>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onToggleLocked: (Boolean) -> Unit,
    onToggleHidden: (Boolean) -> Unit,
    onSelectCover: (String?) -> Unit,
    onDeleteAlbumOnly: () -> Unit,
    onDeleteAlbumAndTrashMedia: () -> Unit
) {
    var locked by remember(album.id) { mutableStateOf(album.isLocked) }
    var hidden by remember(album.id) { mutableStateOf(album.isHidden) }
    var coverId by remember(album.id) { mutableStateOf(album.coverMediaId) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Album '${album.name}' (${albumMedia.size})", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PIN brava albuma (#13)", color = VaultColors.TextPrimary)
                    Text("Traži PIN (ili Album PIN) pri otvaranju albuma", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                }
                Switch(checked = locked, onCheckedChange = { locked = it; onToggleLocked(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sakrij u Travel Modeu (#59)", color = VaultColors.TextPrimary)
                    Text("Nevidljivo dok je Travel Mode uključen ('#otkrij')", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                }
                Switch(checked = hidden, onCheckedChange = { hidden = it; onToggleHidden(it) })
            }

            if (albumMedia.isNotEmpty()) {
                Text("Naslovnica albuma (#6)", style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (coverId == null) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                                .clickable { coverId = null; onSelectCover(null) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Auto", color = if (coverId == null) VaultColors.BgPrimary else VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    items(albumMedia.take(25), key = { it.id }) { m ->
                        val picked = coverId == m.id
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (picked) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                                .clickable { coverId = m.id; onSelectCover(m.id) }
                                .padding(if (picked) 2.5.dp else 0.dp)
                        ) {
                            AsyncImage(
                                model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                                imageLoader = imageLoader,
                                contentDescription = m.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(6.dp))
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDeleteAlbumOnly,
                    modifier = Modifier.weight(1f)
                ) { Text("Obriši samo album (mediji ostaju)", maxLines = 2) }
                TextButton(
                    onClick = onDeleteAlbumAndTrashMedia,
                    modifier = Modifier.weight(1f)
                ) { Text("Obriši album + medije u Koš", color = VaultColors.Danger, maxLines = 2) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * #7 + #9 ModalBottomSheet za Sortiranje i Gustoću mreže (2 / 3 / 4 stupca).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryDisplayBottomSheet(
    currentGridColumns: Int,
    sortLabels: List<String>,
    selectedSortIndex: Int,
    onDismiss: () -> Unit,
    onSelectColumns: (Int) -> Unit,
    onSelectSortIndex: (Int) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Prikaz i sortiranje", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
            Text("Broj stupaca mreže (#9)", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2 to "2 stupca", 3 to "3 stupca", 4 to "4 stupca").forEach { (cols, lbl) ->
                    FilterChip(
                        selected = currentGridColumns == cols,
                        onClick = { onSelectColumns(cols) },
                        label = { Text(lbl) }
                    )
                }
            }
            Text("Sortiranje", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sortLabels.indices.toList()) { idx ->
                    FilterChip(
                        selected = selectedSortIndex == idx,
                        onClick = { onSelectSortIndex(idx) },
                        label = { Text(sortLabels[idx]) }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
