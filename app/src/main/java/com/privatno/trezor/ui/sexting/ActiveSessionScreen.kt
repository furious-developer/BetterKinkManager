package com.privatno.trezor.ui.sexting

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV5Helpers
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.VideoTrimmerAndSafeShare
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #55 Aktivna Sexting Sesija (Brza ladica za slanje):
 * Pripremi 5–10 fotki/videa i omiljene tekstualne predloške u jednu kompaktnu traku.
 * Jednim dodirom šalješ (Safe Share bez EXIF-a) ili kopiraš poruku uz live oznaku '✓ Poslano u ovoj sesiji'.
 */
@Composable
fun ActiveSessionScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by repository.sessionManager.settings.collectAsState()

    val allMedia by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val allNotes by repository.observeSextingNotes().collectAsState(initial = emptyList())
    val partners by repository.observePartners().collectAsState(initial = emptyList())

    var activePartnerId by remember { mutableStateOf<String?>(null) }
    var queuedMediaIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var queuedNoteIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var sentMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sentNoteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMediaPicker by remember { mutableStateOf(false) }
    var showNotePicker by remember { mutableStateOf(false) }
    var busyItemId by remember { mutableStateOf<String?>(null) }

    val mediaMap = remember(allMedia) { allMedia.associateBy { it.id } }
    val noteMap = remember(allNotes) { allNotes.associateBy { it.id } }
    val activePartnerName = remember(activePartnerId, partners) {
        partners.find { it.id == activePartnerId }?.name
    }

    fun sendMediaItem(item: MediaItemEntity) {
        if (busyItemId != null) return
        busyItemId = item.id
        scope.launch {
            val chooser: Intent? = if (item.type == MediaTypes.VIDEO) {
                VideoTrimmerAndSafeShare.createSafeShareVideoIntent(context, repository, item)
            } else {
                withContext(Dispatchers.IO) {
                    val plain = repository.decryptMediaToBytes(item)
                    val clean = PrivacyImageProcessor.stripMetadataOnly(plain) ?: plain
                    PrivacyImageProcessor.createSafeShareChooserIntent(context, clean, repository.sessionManager)
                }
            }
            busyItemId = null
            if (chooser != null) {
                sentMediaIds = sentMediaIds + item.id
                activePartnerId?.let { pid ->
                    repository.logSharedMedia(pid, item.id, note = "Aktivna sesija")
                }
                context.startActivity(chooser)
            } else {
                snackbarHostState.showSnackbar("Nije moguće pripremiti Safe Share za ovu datoteku.")
            }
        }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                Icon(Icons.Outlined.Bolt, contentDescription = null, tint = VaultColors.Warning, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Aktivna Sesija (#55)", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
                    Text(
                        "Poslano: ${sentMediaIds.size}/${queuedMediaIds.size} medija • ${sentNoteIds.size}/${queuedNoteIds.size} poruka",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary
                    )
                }
                if (sentMediaIds.isNotEmpty() || sentNoteIds.isNotEmpty()) {
                    TextButton(onClick = { sentMediaIds = emptySet(); sentNoteIds = emptySet() }) {
                        Text("Reset ✓")
                    }
                }
            }

            // Opcionalni odabir partnera za automatsko logiranje slanja
            if (partners.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        FilterChip(
                            selected = activePartnerId == null,
                            onClick = { activePartnerId = null },
                            label = { Text("Bez loga partnera") }
                        )
                    }
                    items(partners, key = { it.id }) { p ->
                        FilterChip(
                            selected = activePartnerId == p.id,
                            onClick = { activePartnerId = p.id },
                            label = { Text("Partner: ${p.name}") }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showMediaPicker = true },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mediji (${queuedMediaIds.size})")
                }
                OutlinedButton(
                    onClick = { showNotePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Poruke (${queuedNoteIds.size})")
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (queuedMediaIds.isEmpty() && queuedNoteIds.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Pripremi brzu ladicu za sexting", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                Text(
                                    "Odaberi 5–10 fotki/videa i omiljene poruke. Sve ti je na jednom ekranu za 1-tap Safe Share bez EXIF metapodataka i bez kopanja po albumima.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = VaultColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                if (queuedMediaIds.isNotEmpty()) {
                    item {
                        Text("Mediji u sesiji", style = MaterialTheme.typography.titleMedium, color = VaultColors.AccentBright)
                    }
                    items(queuedMediaIds, key = { "m_$it" }) { id ->
                        val item = mediaMap[id] ?: return@items
                        val isSent = id in sentMediaIds
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSent) VaultColors.SurfaceElevated else VaultColors.Surface
                            ),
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
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (item.type == MediaTypes.VIDEO) onOpenVideo(item.id) else onOpenImage(item.id)
                                        }
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, color = VaultColors.TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (isSent) "✓ Poslano u ovoj sesiji" else "Spremno za Safe Share",
                                        color = if (isSent) VaultColors.Success else VaultColors.TextSecondary,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Button(
                                    enabled = busyItemId == null,
                                    onClick = { sendMediaItem(item) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isSent) VaultColors.Surface else VaultColors.AccentBright,
                                        contentColor = if (isSent) VaultColors.TextPrimary else VaultColors.BgPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (busyItemId == item.id) "..." else "Pošalji")
                                }
                                IconButton(onClick = { queuedMediaIds = queuedMediaIds - id }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Ukloni", tint = VaultColors.TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                if (queuedNoteIds.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("Poruke u sesiji", style = MaterialTheme.typography.titleMedium, color = VaultColors.AccentBright)
                    }
                    items(queuedNoteIds, key = { "n_$it" }) { id ->
                        val note = noteMap[id] ?: return@items
                        val resolvedText = remember(note.content, activePartnerName) {
                            VaultV5Helpers.resolveSextingVariables(note.content, activePartnerName)
                        }
                        val isSent = id in sentNoteIds
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSent) VaultColors.SurfaceElevated else VaultColors.Surface
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(resolvedText, color = VaultColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (isSent) {
                                        Text("✓ Kopirano / poslano", color = VaultColors.Success, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                IconButton(onClick = {
                                    val sec = settings.clipboardAutoWipeSeconds
                                    copySensitiveToClipboard(context, "Poruka", resolvedText, autoWipeSeconds = sec)
                                    sentNoteIds = sentNoteIds + id
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Poruka kopirana" + if (sec > 0) " (auto-brisanje ${sec}s)" else "")
                                    }
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj", tint = VaultColors.AccentBright)
                                }
                                IconButton(onClick = {
                                    sentNoteIds = sentNoteIds + id
                                    repository.sessionManager.markShareGraceWindow(90_000L)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, resolvedText)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Pošalji poruku"))
                                }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Podijeli", tint = VaultColors.AccentBright)
                                }
                                IconButton(onClick = { queuedNoteIds = queuedNoteIds - id }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Ukloni", tint = VaultColors.TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMediaPicker) {
        AlertDialog(
            onDismissRequest = { showMediaPicker = false },
            containerColor = VaultColors.Surface,
            title = { Text("Odaberi medije za sesiju") },
            text = {
                LazyColumn(
                    modifier = Modifier.height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(allMedia.take(60), key = { it.id }) { m ->
                        val selected = m.id in queuedMediaIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) VaultColors.SurfaceElevated else Color.Transparent)
                                .border(1.dp, if (selected) VaultColors.AccentBright else VaultColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                .clickable {
                                    queuedMediaIds = if (selected) queuedMediaIds - m.id else queuedMediaIds + m.id
                                }
                                .padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                                imageLoader = imageLoader,
                                contentDescription = m.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(m.title, color = VaultColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (selected) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = VaultColors.AccentBright, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMediaPicker = false }) { Text("Gotovo") } }
        )
    }

    if (showNotePicker) {
        AlertDialog(
            onDismissRequest = { showNotePicker = false },
            containerColor = VaultColors.Surface,
            title = { Text("Odaberi poruke za sesiju") },
            text = {
                if (allNotes.isEmpty()) {
                    Text("Nema spremljenih predložaka u kartici Sexting.", color = VaultColors.TextSecondary)
                } else {
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(allNotes, key = { it.id }) { n ->
                            val selected = n.id in queuedNoteIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) VaultColors.SurfaceElevated else Color.Transparent)
                                    .border(1.dp, if (selected) VaultColors.AccentBright else VaultColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                    .clickable {
                                        queuedNoteIds = if (selected) queuedNoteIds - n.id else queuedNoteIds + n.id
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(n.content, color = VaultColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (selected) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = VaultColors.AccentBright, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showNotePicker = false }) { Text("Gotovo") } }
        )
    }
}
