package com.privatno.trezor.ui.partners

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.UploadFile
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.privatno.trezor.data.ChatArchiveEntity
import com.privatno.trezor.data.ChatArchiveParser
import com.privatno.trezor.data.KinkEntryEntity
import com.privatno.trezor.data.KinkMatchCodec
import com.privatno.trezor.data.KinkOwners
import com.privatno.trezor.data.KinkStatuses
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.PartnerEntity
import com.privatno.trezor.data.SessionLogEntity
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV3Helpers
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import com.privatno.trezor.ui.theme.formatDateTime
import kotlinx.coroutines.launch
import java.util.UUID

private val presetKinkSuggestions = listOf(
    "Sexting" to "Sexting & dirty talk",
    "Sexting" to "Glasovne poruke",
    "Sexting" to "Razmjena fotki / videa",
    "Roleplay" to "Roleplay scenariji",
    "BDSM" to "Dominacija / Submisivnost",
    "BDSM" to "Vezanje / Bondage",
    "BDSM" to "Povez za oči",
    "BDSM" to "Spanking",
    "Fetiši" to "Donje rublje / čarape",
    "Fetiši" to "Igračke / vibratori",
    "Javno/Rizik" to "Rizik na javnom mjestu",
    "Ostalo" to "Snimanje za privatnu kolekciju"
)

@Composable
fun PartnersScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onOpenPartner: (String) -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val partners by repository.observePartners().collectAsState(initial = emptyList())
    val myKinks by repository.observeKinksForOwner(KinkOwners.SELF).collectAsState(initial = emptyList())
    val sessionLogs by repository.observeSessionLogs().collectAsState(initial = emptyList())
    val allMedia by repository.observeVisualMedia().collectAsState(initial = emptyList())

    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Partneri, 1 = Moja Kink Matrica, 2 = Dnevnik (#16)
    var showAddPartnerDialog by remember { mutableStateOf(false) }
    var showAddKinkDialog by remember { mutableStateOf(false) }
    var showBoundaryCardDialog by remember { mutableStateOf(false) }
    var showZeroLeakMatchDialog by remember { mutableStateOf(false) }
    var editingSessionLog by remember { mutableStateOf<SessionLogEntity?>(null) }
    var showSessionLogDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val partnerMap = remember(partners) { partners.associateBy { it.id } }
    val mediaMap = remember(allMedia) { allMedia.associateBy { it.id } }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    when (subTab) {
                        0 -> showAddPartnerDialog = true
                        1 -> showAddKinkDialog = true
                        else -> { editingSessionLog = null; showSessionLogDialog = true }
                    }
                },
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Dodaj")
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            TabRow(
                selectedTabIndex = subTab,
                containerColor = VaultColors.Surface,
                contentColor = VaultColors.AccentBright
            ) {
                Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Partneri (${partners.size})", maxLines = 1) })
                Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Kink Matrica", maxLines = 1) })
                Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Dnevnik (${sessionLogs.size})", maxLines = 1) })
            }

            when (subTab) {
                0 -> {
                if (partners.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = VaultColors.TextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Dodaj partnere kako bi pratio preferencije, Kink poklapanja i koje si slike kome već poslao.",
                                color = VaultColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 86.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(partners, key = { it.id }) { p ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onOpenPartner(p.id) }
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(p.name, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                        if (p.platform.isNotBlank()) {
                                            Text(p.platform, style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                                        }
                                    }
                                    if (p.preferences.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "Voli: ${p.preferences}",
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
                // Moja Kink Matrica (SELF) + #38 Kartica pravila + #19 Zero-Leak Match
                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (myKinks.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showBoundaryCardDialog = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Granice (#38)", maxLines = 1)
                                }
                                Button(
                                    onClick = { showZeroLeakMatchDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Handshake, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Match kod (#19)", maxLines = 1)
                                }
                            }
                        }
                        KinkMatrixSection(
                            ownerId = KinkOwners.SELF,
                            entries = myKinks,
                            onCycleStatus = { entry ->
                                scope.launch {
                                    repository.upsertKinkEntry(
                                        entry.copy(status = nextKinkStatus(entry.status), updatedAt = System.currentTimeMillis())
                                    )
                                }
                            },
                            onQuickAddPreset = { cat, name ->
                                scope.launch {
                                    repository.upsertKinkEntry(
                                        KinkEntryEntity(
                                            id = UUID.randomUUID().toString(),
                                            ownerId = KinkOwners.SELF,
                                            kinkName = name,
                                            category = cat,
                                            status = KinkStatuses.YES,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    )
                                }
                            },
                            onDelete = { id -> scope.launch { repository.deleteKinkEntry(id) } }
                        )
                    }
                }

                // #16 Privatni Dnevnik susreta (Session Log)
                else -> {
                    if (sessionLogs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(Icons.Outlined.EventNote, contentDescription = null, tint = VaultColors.TextSecondary)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Bilježi privatne susrete, datume, ocjene (1–5★) i poveži fotke ili videe iz trezora.",
                                    color = VaultColors.TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(sessionLogs, key = { it.id }) { log ->
                                val linkedPartner = log.partnerId?.let { partnerMap[it]?.name }
                                val linkedMedia = log.linkedMediaIds().mapNotNull { mediaMap[it] }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(log.title, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                                Text(
                                                    buildString {
                                                        append(formatDateTime(log.dateMs).substringBefore(" "))
                                                        if (!linkedPartner.isNullOrBlank()) append(" • $linkedPartner")
                                                        append(" • ${"★".repeat(log.rating.coerceIn(1, 5))}")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = VaultColors.AccentBright
                                                )
                                            }
                                            IconButton(onClick = { editingSessionLog = log; showSessionLogDialog = true }) {
                                                Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { scope.launch { repository.deleteSessionLog(log.id) } }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                            }
                                        }
                                        if (log.notes.isNotBlank()) {
                                            Text(log.notes, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                                        }
                                        if (linkedMedia.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(linkedMedia, key = { "${log.id}_${it.id}" }) { m ->
                                                    AsyncImage(
                                                        model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                                                        imageLoader = imageLoader,
                                                        contentDescription = m.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(64.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable {
                                                                if (m.type == MediaTypes.VIDEO) onOpenVideo(m.id) else onOpenImage(m.id)
                                                            }
                                                    )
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
        }
    }

    // #19 Zero-Leak Kink Match dijalog
    if (showZeroLeakMatchDialog) {
        val myCode = remember(myKinks) { KinkMatchCodec.exportYesCode(myKinks) }
        var partnerCodeInput by remember { mutableStateOf("") }
        var matchResults by remember { mutableStateOf<List<String>?>(null) }
        var matchError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showZeroLeakMatchDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Zero-Leak Kink Match (#19)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Tvoj kod sadrži samo SHA-256 otiske tvojih 'DA' stavki. Partner nikad ne može vidjeti ono što mu se ne poklapa s njegovim 'DA' popisom!",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = {
                            copySensitiveToClipboard(context, "Kink Match kod", myCode, repository.sessionManager.settings.value.clipboardAutoWipeSeconds)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kopiraj moj BKM-MATCH1 kod")
                    }
                    OutlinedTextField(
                        value = partnerCodeInput,
                        onValueChange = { partnerCodeInput = it; matchError = null },
                        label = { Text("Zalijepi partnerov BKM-MATCH1 kod") },
                        minLines = 2,
                        maxLines = 4
                    )
                    Button(
                        onClick = {
                            val res = KinkMatchCodec.findMutualMatches(myKinks, partnerCodeInput)
                            if (res == null) {
                                matchResults = null
                                matchError = "Neispravan format koda (mora počinjati s BKM-MATCH1:)."
                            } else {
                                matchError = null
                                matchResults = res
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Usporedi poklapanja") }

                    matchError?.let { Text(it, color = VaultColors.Danger, style = MaterialTheme.typography.labelMedium) }
                    matchResults?.let { matches ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(VaultColors.SurfaceElevated)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = if (matches.isEmpty()) "Nema zajedničkih 'DA' poklapanja za ovaj kod."
                                else "✓ Zajednički 'DA' (${matches.size}):\n${matches.joinToString("\n• ", prefix = "• ")}",
                                color = if (matches.isEmpty()) VaultColors.TextSecondary else VaultColors.Success,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showZeroLeakMatchDialog = false }) { Text("Zatvori") } }
        )
    }

    // #16 Dijalog za dodavanje / uređivanje zapisa u Dnevniku susreta
    if (showSessionLogDialog) {
        val existing = editingSessionLog
        var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
        var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }
        var rating by remember(existing) { mutableIntStateOf(existing?.rating ?: 5) }
        var partnerId by remember(existing) { mutableStateOf(existing?.partnerId) }
        var linkedMediaIds by remember(existing) { mutableStateOf(existing?.linkedMediaIds() ?: emptyList()) }

        AlertDialog(
            onDismissRequest = { showSessionLogDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text(if (existing == null) "Novi zapis susreta" else "Uredi susret") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naslov (npr. Vikend noć)") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Ocjena:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        (1..5).forEach { r ->
                            IconButton(onClick = { rating = r }, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    Icons.Outlined.Star,
                                    contentDescription = "$r zvjezdica",
                                    tint = if (r <= rating) VaultColors.Warning else VaultColors.TextSecondary
                                )
                            }
                        }
                    }
                    if (partners.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(selected = partnerId == null, onClick = { partnerId = null }, label = { Text("Solo / Bez") })
                            }
                            items(partners, key = { it.id }) { p ->
                                FilterChip(selected = partnerId == p.id, onClick = { partnerId = p.id }, label = { Text(p.name) })
                            }
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Dojmovi i bilješke") }, minLines = 3)
                    if (allMedia.isNotEmpty()) {
                        Text("Poveži medije (${linkedMediaIds.size}):", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(allMedia.take(25), key = { it.id }) { m ->
                                val picked = m.id in linkedMediaIds
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                                        .clickable {
                                            linkedMediaIds = if (picked) linkedMediaIds - m.id else linkedMediaIds + m.id
                                        }
                                        .padding(if (picked) 2.5.dp else 0.dp)
                                ) {
                                    AsyncImage(
                                        model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                                        imageLoader = imageLoader,
                                        contentDescription = m.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val now = System.currentTimeMillis()
                            scope.launch {
                                repository.upsertSessionLog(
                                    SessionLogEntity(
                                        id = existing?.id ?: UUID.randomUUID().toString(),
                                        partnerId = partnerId,
                                        title = title.trim(),
                                        dateMs = existing?.dateMs ?: now,
                                        rating = rating,
                                        notes = notes.trim(),
                                        linkedMediaIdsCsv = linkedMediaIds.joinToString(","),
                                        createdAt = existing?.createdAt ?: now
                                    )
                                )
                            }
                            showSessionLogDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showSessionLogDialog = false }) { Text("Odustani") } }
        )
    }

    // #38 Dijalog za karticu pravila i granica
    if (showBoundaryCardDialog) {
        var includeMaybe by remember { mutableStateOf(true) }
        val cardText = remember(myKinks, includeMaybe) {
            VaultV3Helpers.generateBoundaryCard(myKinks, includeMaybe = includeMaybe)
        }
        AlertDialog(
            onDismissRequest = { showBoundaryCardDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Kartica pravila i granica") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeMaybe, onCheckedChange = { includeMaybe = it })
                        Text("Uključi 'MOŽDA' stavke", style = MaterialTheme.typography.bodyMedium)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(VaultColors.SurfaceElevated)
                            .padding(12.dp)
                    ) {
                        Text(cardText, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        copySensitiveToClipboard(context, "Kartica granica", cardText, repository.sessionManager.settings.value.clipboardAutoWipeSeconds)
                        showBoundaryCardDialog = false
                    }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                        Text(" Kopiraj")
                    }
                    Button(
                        onClick = {
                            repository.sessionManager.markShareGraceWindow(90_000L)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, cardText)
                            }
                            context.startActivity(Intent.createChooser(send, "Podijeli karticu granica"))
                            showBoundaryCardDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                    ) { Text("Podijeli") }
                }
            },
            dismissButton = { TextButton(onClick = { showBoundaryCardDialog = false }) { Text("Zatvori") } }
        )
    }

    if (showAddPartnerDialog) {
        PartnerEditorDialog(
            existing = null,
            onDismiss = { showAddPartnerDialog = false },
            onSave = { partner ->
                scope.launch { repository.upsertPartner(partner) }
                showAddPartnerDialog = false
            }
        )
    }

    if (showAddKinkDialog) {
        AddKinkDialog(
            ownerId = KinkOwners.SELF,
            onDismiss = { showAddKinkDialog = false },
            onSave = { entry ->
                scope.launch { repository.upsertKinkEntry(entry) }
                showAddKinkDialog = false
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
    val myKinks by repository.observeKinksForOwner(KinkOwners.SELF).collectAsState(initial = emptyList())
    val partnerKinks by repository.observeKinksForOwner(partnerId).collectAsState(initial = emptyList())
    val chatArchives by repository.observeChatArchivesForPartner(partnerId).collectAsState(initial = emptyList())

    var detailTab by remember { mutableIntStateOf(0) } // 0 = Poslano, 1 = Kink Matrica, 2 = Razgovori (#54)
    var showEditDialog by remember { mutableStateOf(false) }
    var showAddKinkDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var viewingChat by remember { mutableStateOf<ChatArchiveEntity?>(null) }
    var chatImportStatus by remember { mutableStateOf<String?>(null) }

    val importChatLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = repository.importChatArchiveFromUri(partnerId, uri)
                chatImportStatus = res.fold(
                    onSuccess = { "Uvezeno ${it.messageCount} poruka u enkriptiranu arhivu!" },
                    onFailure = { "Greška uvoza: ${it.message}" }
                )
            }
        }
    }

    val p = partner
    if (p == null) {
        Box(modifier = Modifier.fillMaxSize().background(VaultColors.BgPrimary), contentAlignment = Alignment.Center) {
            Text("Učitavanje...", color = VaultColors.TextSecondary)
        }
        return
    }

    val mediaMap = remember(allMedia) { allMedia.associateBy { it.id } }

    // Zajednička poklapanja između SELF i ovog partnera
    val mutualMatches = remember(myKinks, partnerKinks) {
        val myYes = myKinks.filter { it.status == KinkStatuses.YES }.map { it.kinkName.lowercase() }.toSet()
        val myMaybe = myKinks.filter { it.status == KinkStatuses.MAYBE }.map { it.kinkName.lowercase() }.toSet()
        val exact = partnerKinks.filter { it.status == KinkStatuses.YES && it.kinkName.lowercase() in myYes }.map { it.kinkName }
        val potential = partnerKinks.filter {
            (it.status == KinkStatuses.YES && it.kinkName.lowercase() in myMaybe) ||
                (it.status == KinkStatuses.MAYBE && it.kinkName.lowercase() in myYes)
        }.map { it.kinkName }
        exact to potential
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

        Card(
            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.preferences.isNotBlank()) {
                    Text("Voli: ${p.preferences}", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                }
                if (p.boundaries.isNotBlank()) {
                    Text("Granice: ${p.boundaries}", style = MaterialTheme.typography.bodyMedium, color = VaultColors.Warning)
                }
                if (p.notes.isNotBlank()) {
                    Text(p.notes, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                }
                if (mutualMatches.first.isNotEmpty()) {
                    Text(
                        "✓ Zajednički 'DA': ${mutualMatches.first.joinToString(", ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.Success
                    )
                }
            }
        }

        TabRow(
            selectedTabIndex = detailTab,
            containerColor = VaultColors.Surface,
            contentColor = VaultColors.AccentBright,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            Tab(selected = detailTab == 0, onClick = { detailTab = 0 }, text = { Text("Poslano (${shareLogs.size})", maxLines = 1) })
            Tab(selected = detailTab == 1, onClick = { detailTab = 1 }, text = { Text("Kinks (${partnerKinks.size})", maxLines = 1) })
            Tab(selected = detailTab == 2, onClick = { detailTab = 2 }, text = { Text("Chat (${chatArchives.size})", maxLines = 1) })
        }

        when (detailTab) {
            0 -> {
            if (shareLogs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Još nema zabilježenih slanja za ovog partnera.", color = VaultColors.TextSecondary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(12.dp),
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
                                        if (media.type == MediaTypes.VIDEO) onOpenVideo(media.id) else onOpenImage(media.id)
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
                                Text(formatDateTime(log.sharedAt).substringBefore(" "), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                if (log.watermarkText.isNotBlank()) {
                                    Text("WM: ${log.watermarkText}", color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
            1 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (mutualMatches.second.isNotEmpty()) "Potencijalno (DA+MOŽDA): ${mutualMatches.second.joinToString(", ")}"
                        else "Dodirni status za promjenu (DA / MOŽDA / NE)",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showAddKinkDialog = true }) { Text("+ Dodaj") }
                }
                KinkMatrixSection(
                    ownerId = partnerId,
                    entries = partnerKinks,
                    onCycleStatus = { entry ->
                        scope.launch {
                            repository.upsertKinkEntry(
                                entry.copy(status = nextKinkStatus(entry.status), updatedAt = System.currentTimeMillis())
                            )
                        }
                    },
                    onQuickAddPreset = { cat, name ->
                        scope.launch {
                            repository.upsertKinkEntry(
                                KinkEntryEntity(UUID.randomUUID().toString(), partnerId, name, cat, KinkStatuses.YES, "", System.currentTimeMillis())
                            )
                        }
                    },
                    onDelete = { id -> scope.launch { repository.deleteKinkEntry(id) } }
                )
            }
            }
            // #54 Arhiva uvezenih WhatsApp / Telegram .txt sexting razgovora
            else -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            repository.sessionManager.markShareGraceWindow(300_000L)
                            importChatLauncher.launch(arrayOf("text/plain", "*/*"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Uvezi .txt razgovor (WhatsApp / Telegram)")
                    }
                    chatImportStatus?.let {
                        Text(it, color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
                    }
                    if (chatArchives.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Uvezi izvezeni .txt chat razgovor i čitaj ga u enkriptiranim oblačićima bez traga u WhatsAppu.",
                                color = VaultColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(chatArchives, key = { it.id }) { arch ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().clickable { viewingChat = arch }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = VaultColors.AccentBright)
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(arch.title, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                            Text("${arch.messageCount} poruka • ${formatDateTime(arch.importedAt)}", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                                        }
                                        IconButton(onClick = { scope.launch { repository.deleteChatArchive(arch.id) } }) {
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

    // #54 Preglednik chat oblačića za uvezeni razgovor
    viewingChat?.let { arch ->
        val msgs = remember(arch.id) { ChatArchiveParser.fromJson(arch.messagesJson) }
        val firstSender = msgs.firstOrNull()?.sender
        AlertDialog(
            onDismissRequest = { viewingChat = null },
            containerColor = VaultColors.BgPrimary,
            title = { Text("${arch.title} (${msgs.size})") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(400.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(msgs) { m ->
                        val alignEnd = firstSender != null && m.sender != firstSender
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (alignEnd) VaultColors.SurfaceElevated else VaultColors.Surface)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = if (m.timestamp.isNotBlank()) "${m.sender} • ${m.timestamp}" else m.sender,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (alignEnd) VaultColors.AccentBright else VaultColors.Warning
                                )
                                Text(m.text, style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewingChat = null }) { Text("Zatvori") } }
        )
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

    if (showAddKinkDialog) {
        AddKinkDialog(
            ownerId = partnerId,
            onDismiss = { showAddKinkDialog = false },
            onSave = { entry ->
                scope.launch { repository.upsertKinkEntry(entry) }
                showAddKinkDialog = false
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
                TextButton(onClick = { scope.launch { repository.deletePartner(p.id); onBack() } }) {
                    Text("Obriši", color = VaultColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Odustani") } }
        )
    }
}

@Composable
private fun KinkMatrixSection(
    ownerId: String,
    entries: List<KinkEntryEntity>,
    onCycleStatus: (KinkEntryEntity) -> Unit,
    onQuickAddPreset: (category: String, name: String) -> Unit,
    onDelete: (String) -> Unit
) {
    val existingNames = remember(entries) { entries.map { it.kinkName.lowercase() }.toSet() }
    val availablePresets = remember(existingNames) {
        presetKinkSuggestions.filter { it.second.lowercase() !in existingNames }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 86.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (availablePresets.isNotEmpty()) {
            item {
                Text("Brzo dodavanje:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availablePresets) { (cat, name) ->
                        FilterChip(
                            selected = false,
                            onClick = { onQuickAddPreset(cat, name) },
                            label = { Text("+ $name") }
                        )
                    }
                }
            }
        }
        items(entries, key = { it.id }) { entry ->
            val (badgeText, badgeColor) = when (entry.status) {
                KinkStatuses.YES -> "DA" to VaultColors.Success
                KinkStatuses.NO -> "NE" to VaultColors.Danger
                else -> "MOŽDA" to VaultColors.Warning
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(VaultColors.Surface)
                    .clickable { onCycleStatus(entry) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.kinkName, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                    Text(entry.category, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.22f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(badgeText, color = badgeColor, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = { onDelete(entry.id) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.TextSecondary)
                }
            }
        }
    }
}

private fun nextKinkStatus(current: String): String = when (current) {
    KinkStatuses.YES -> KinkStatuses.MAYBE
    KinkStatuses.MAYBE -> KinkStatuses.NO
    else -> KinkStatuses.YES
}

@Composable
private fun AddKinkDialog(
    ownerId: String,
    onDismiss: () -> Unit,
    onSave: (KinkEntryEntity) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Sexting") }
    var status by remember { mutableStateOf(KinkStatuses.YES) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface,
        title = { Text("Dodaj u Kink matricu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Naziv (npr. Roleplay, Bondage...)") }, singleLine = true)
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Kategorija") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(KinkStatuses.YES to "DA", KinkStatuses.MAYBE to "MOŽDA", KinkStatuses.NO to "NE").forEach { (st, lbl) ->
                        FilterChip(selected = status == st, onClick = { status = st }, label = { Text(lbl) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            KinkEntryEntity(UUID.randomUUID().toString(), ownerId, name.trim(), category.ifBlank { "Ostalo" }.trim(), status, "", System.currentTimeMillis())
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
            ) { Text("Spremi") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Odustani") } }
    )
}

@Composable
private fun PartnerEditorDialog(
    existing: PartnerEntity?,
    onDismiss: () -> Unit,
    onSave: (PartnerEntity) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var platform by remember(existing) { mutableStateOf(existing?.platform ?: "") }
    var microCode by remember(existing) { mutableStateOf(existing?.microCode ?: "") }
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
                OutlinedTextField(value = microCode, onValueChange = { if (it.length <= 6) microCode = it.uppercase() }, label = { Text("Micro-ID kod za žig (npr. P01, opcionalno)") }, singleLine = true)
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
                                existing?.id ?: UUID.randomUUID().toString(),
                                name.trim(), platform.trim(), preferences.trim(), boundaries.trim(), notes.trim(),
                                existing?.createdAt ?: System.currentTimeMillis(),
                                microCode.trim()
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
            ) { Text("Spremi") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Odustani") } }
    )
}
