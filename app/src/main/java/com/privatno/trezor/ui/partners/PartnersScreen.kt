package com.privatno.trezor.ui.partners

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonOutline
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.PartnerEntity
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDateTime
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun PartnersScreen(
    repository: VaultRepository,
    onOpenPartner: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val partners by repository.observePartners().collectAsState(initial = emptyList())
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Novi partner")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Text(
                text = "Partneri (${partners.size})",
                style = MaterialTheme.typography.titleLarge,
                color = VaultColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )

            if (partners.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = VaultColors.TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Dodaj partnere kako bi pratio preferencije i koje si slike/videe kome već poslao.",
                            color = VaultColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 86.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(partners, key = { it.id }) { p ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPartner(p.id) }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = p.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = VaultColors.TextPrimary
                                    )
                                    if (p.platform.isNotBlank()) {
                                        Text(
                                            text = p.platform,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = VaultColors.AccentBright
                                        )
                                    }
                                }
                                if (p.preferences.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Voli: ${p.preferences}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = VaultColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        PartnerEditorDialog(
            existing = null,
            onDismiss = { showAddDialog = false },
            onSave = { partner ->
                scope.launch { repository.upsertPartner(partner) }
                showAddDialog = false
            }
        )
    }
}

@Composable
fun PartnerDetailScreen(
    partnerId: String,
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val partner by repository.observePartnerById(partnerId).collectAsState(initial = null)
    val shareLogs by repository.observeShareLogsForPartner(partnerId).collectAsState(initial = emptyList())
    val allMedia by repository.observeVisualMedia().collectAsState(initial = emptyList())

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val p = partner
    if (p == null) {
        Box(modifier = Modifier.fillMaxSize().background(VaultColors.BgPrimary), contentAlignment = Alignment.Center) {
            Text("Učitavanje...", color = VaultColors.TextSecondary)
        }
        return
    }

    val mediaMap = remember(allMedia) { allMedia.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                if (p.platform.isNotBlank()) {
                    Text(p.platform, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                }
            }
            IconButton(onClick = { showEditDialog = true }) {
                Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.AccentBright)
            }
            IconButton(onClick = { showDeleteConfirm = true }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
            }
        }

        // Kartica detalja
        Card(
            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p.preferences.isNotBlank()) {
                    Text("Preferencije / kinks:", style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                    Text(p.preferences, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                }
                if (p.boundaries.isNotBlank()) {
                    Text("Granice:", style = MaterialTheme.typography.labelMedium, color = VaultColors.Warning)
                    Text(p.boundaries, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                }
                if (p.notes.isNotBlank()) {
                    Text("Bilješke:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                    Text(p.notes, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                }
                if (p.preferences.isBlank() && p.boundaries.isBlank() && p.notes.isBlank()) {
                    Text("Dodirni olovku za unos preferencija, granica i bilješki.", color = VaultColors.TextSecondary)
                }
            }
        }

        Text(
            text = "Poslano ovom partneru (${shareLogs.size})",
            style = MaterialTheme.typography.titleMedium,
            color = VaultColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (shareLogs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Još nema zabilježenih slanja za ovog partnera.",
                    color = VaultColors.TextSecondary
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(shareLogs, key = { it.id }) { log ->
                    val media = mediaMap[log.mediaItemId]
                    Box(
                        modifier = Modifier
                            .aspectRatio(0.85f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(VaultColors.Surface)
                            .clickable {
                                if (media != null) {
                                    if (media.type == MediaTypes.VIDEO) onOpenVideo(media.id)
                                    else onOpenImage(media.id)
                                }
                            }
                    ) {
                        if (media != null) {
                            AsyncImage(
                                model = EncryptedMediaKey(media.encryptedThumbName ?: media.encryptedFileName),
                                imageLoader = imageLoader,
                                contentDescription = media.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(4.dp)
                        ) {
                            Text(
                                text = formatDateTime(log.sharedAt).substringBefore(" "),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                            if (log.watermarkText.isNotBlank()) {
                                Text(
                                    text = "WM: ${log.watermarkText}",
                                    color = VaultColors.AccentBright,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        PartnerEditorDialog(
            existing = p,
            onDismiss = { showEditDialog = false },
            onSave = { updated ->
                scope.launch { repository.upsertPartner(updated) }
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = VaultColors.Surface,
            title = { Text("Obrisati profil '${p.name}'?") },
            text = { Text("Briše se profil i njegova evidencija slanja (same slike ostaju u trezoru).") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            repository.deletePartner(p.id)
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
private fun PartnerEditorDialog(
    existing: PartnerEntity?,
    onDismiss: () -> Unit,
    onSave: (PartnerEntity) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var platform by remember(existing) { mutableStateOf(existing?.platform ?: "") }
    var preferences by remember(existing) { mutableStateOf(existing?.preferences ?: "") }
    var boundaries by remember(existing) { mutableStateOf(existing?.boundaries ?: "") }
    var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface,
        title = { Text(if (existing == null) "Novi partner" else "Uredi partnera") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Ime / Nadimak") }, singleLine = true)
                OutlinedTextField(value = platform, onValueChange = { platform = it }, label = { Text("Platforma (Telegram, WhatsApp, Snap...)") }, singleLine = true)
                OutlinedTextField(value = preferences, onValueChange = { preferences = it }, label = { Text("Što voli / preferencije") }, minLines = 2)
                OutlinedTextField(value = boundaries, onValueChange = { boundaries = it }, label = { Text("Granice / ne slati") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Bilješke") }, minLines = 2)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            PartnerEntity(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                name = name.trim(),
                                platform = platform.trim(),
                                preferences = preferences.trim(),
                                boundaries = boundaries.trim(),
                                notes = notes.trim(),
                                createdAt = existing?.createdAt ?: System.currentTimeMillis()
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                )
            ) { Text("Spremi") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Odustani") }
        }
    )
}
