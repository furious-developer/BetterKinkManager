package com.privatno.trezor.ui.sexting

import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.SextingCategories
import com.privatno.trezor.data.SextingNoteEntity
import com.privatno.trezor.data.SextingSetEntity
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

private enum class SextingFilter(val label: String, val cat: String?) {
    ALL("Sve", null),
    TEMPLATE("Predlošci", SextingCategories.TEMPLATE),
    FANTASY("Fantazije", SextingCategories.FANTASY),
    NOTE("Bilješke", SextingCategories.NOTE),
    FAVORITES("Favoriti", null)
}

private data class BuiltInPrompt(val intensity: String, val type: String, val text: String)

private val builtInPrompts = listOf(
    // BLAGO (SOFT)
    BuiltInPrompt("SOFT", "QUESTION", "Koji dio mog tijela ti je prvi pao na pamet danas?"),
    BuiltInPrompt("SOFT", "QUESTION", "Opiši mi u tri riječi što bi mi napravio/la da smo sad sami u sobi."),
    BuiltInPrompt("SOFT", "DARE", "Pošalji mi jednu tease fotku na kojoj se vidi samo detalj — bez otkrivanja svega."),
    BuiltInPrompt("SOFT", "DARE", "Snimi mi glasovnu poruku od 10 sekundi šaptom i reci što ti nedostaje."),
    BuiltInPrompt("SOFT", "PROMPT", "Cijeli dan pokušavam biti fokusiran/a, ali mi se stalno vraćaju slike od zadnji put..."),
    BuiltInPrompt("SOFT", "PROMPT", "Imam na sebi nešto što bi ti se jako svidjelo skinuti s mene večeras."),
    // VRUĆE (MEDIUM)
    BuiltInPrompt("MEDIUM", "QUESTION", "Koja ti je omiljena poza kad želiš da traje polako, a koja kad izgubiš kontrolu?"),
    BuiltInPrompt("MEDIUM", "QUESTION", "Da me sad možeš zavezati na 10 minuta, od čega bi krenuo/la?"),
    BuiltInPrompt("MEDIUM", "DARE", "Pošalji sliku iz kuta koji nikad prije nisam vidio/la — imaš 3 minute."),
    BuiltInPrompt("MEDIUM", "DARE", "Opiši detaljno, korak po korak, zadnji put kad si mislio/la na mene dok si bio/la sam/a."),
    BuiltInPrompt("MEDIUM", "PROMPT", "Reci mi točno što želiš da ti napravim kad se vidimo — bez cenzure."),
    BuiltInPrompt("MEDIUM", "PROMPT", "Ako budeš dobar/a, možda večeras dobiješ još jednu sliku koja nije za svačije oči."),
    // DIVLJE (WILD)
    BuiltInPrompt("WILD", "DARE", "Pošalji kratki 5-sekundni video ili glasovnu upravo sada, bez uređivanja."),
    BuiltInPrompt("WILD", "DARE", "Sljedećih 15 minuta ja biram svaki tvoj potez — napiši 'Spremna/Spreman' ako prihvaćaš."),
    BuiltInPrompt("WILD", "QUESTION", "Koji je tvoj najluđi fetiš ili scenarij koji nikome drugome nisi priznao/la?"),
    BuiltInPrompt("WILD", "PROMPT", "Zamisli da sam ti iza leđa, ruke su mi na tvojim bokovima i šapućem ti na uho što slijedi..."),
    BuiltInPrompt("WILD", "DARE", "Napiši najprljaviju poruku koju možeš smisliti u jednoj rečenici — bez ublažavanja."),
    BuiltInPrompt("WILD", "QUESTION", "Bismo li večeras igrali uloge (dominantno / submisivno) preko poruka?")
)

private val diceActions = listOf(
    "Pošalji tease fotku", "Snimi šaptavu glasovnu", "Opiši u detalje", "Zatraži naredbu za",
    "Pošalji crno-bijelu fotku", "Snimi 5s video", "Napiši fantaziju o", "Igraj ulogu dominacije nad"
)

private val diceTargets = listOf(
    "donje rublje / bez njega", "vrat i usne", "pogled u ogledalu", "tuš / kupaonica",
    "spavaća soba u polumraku", "omiljeni fetiš", "spori tease (3 poruke)", "potpuna kontrola 10 min"
)

@Composable
fun SextingScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by repository.sessionManager.settings.collectAsState()

    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Poruke, 1 = Setovi, 2 = Kink Dice, 3 = Tihi Tajmer (#18)
    val haptic = LocalHapticFeedback.current

    val notes by repository.observeSextingNotes().collectAsState(initial = emptyList())
    val sets by repository.observeSextingSets().collectAsState(initial = emptyList())
    val allSteps by repository.observeAllSextingSetSteps().collectAsState(initial = emptyList())
    val allSetSendLogs by repository.observeAllSetSendLogs().collectAsState(initial = emptyList())
    val partners by repository.observePartners().collectAsState(initial = emptyList())
    val allMedia by repository.observeVisualMedia().collectAsState(initial = emptyList())
    val customPrompts by repository.observeCustomPrompts().collectAsState(initial = emptyList())

    var selectedFilter by remember { mutableStateOf(SextingFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<SextingNoteEntity?>(null) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showCreateSetDialog by remember { mutableStateOf(false) }
    var setToAddStep by remember { mutableStateOf<SextingSetEntity?>(null) }
    var setToLogPartner by remember { mutableStateOf<SextingSetEntity?>(null) }
    var showAddPromptDialog by remember { mutableStateOf(false) }

    // Kink Dice state
    var diceIntensity by remember { mutableStateOf("ALL") } // ALL, SOFT, MEDIUM, WILD
    var currentPromptText by remember { mutableStateOf("Dodirni 'Zavrti' za novu sexting ideju, izazov ili kombinaciju kockica.") }
    var currentDiceCombo by remember { mutableStateOf<Pair<String, String>?>(null) }

    // #18 Tihi Tajmer (Game / Edging / Task Timer — bez ikakvih sustavnih notifikacija!)
    var timerTotalSec by remember { mutableIntStateOf(180) }
    var timerRemainingSec by remember { mutableIntStateOf(180) }
    var timerRunning by remember { mutableStateOf(false) }
    var timerPulseIntervalSec by remember { mutableIntStateOf(0) } // 0 = samo na kraju, 30 ili 60s
    var timerFinishedFlag by remember { mutableStateOf(false) }

    LaunchedEffect(timerRunning) {
        if (!timerRunning) return@LaunchedEffect
        timerFinishedFlag = false
        while (timerRunning && timerRemainingSec > 0) {
            delay(1000L)
            timerRemainingSec -= 1
            if (timerPulseIntervalSec > 0 && timerRemainingSec > 0 && timerRemainingSec % timerPulseIntervalSec == 0) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        if (timerRunning && timerRemainingSec <= 0) {
            timerRunning = false
            timerFinishedFlag = true
            repeat(3) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                delay(220L)
            }
        }
    }

    val filteredNotes = remember(notes, selectedFilter, searchQuery) {
        notes.filter { n ->
            val catOk = when (selectedFilter) {
                SextingFilter.ALL -> true
                SextingFilter.FAVORITES -> n.isFavorite
                else -> n.category == selectedFilter.cat
            }
            val q = searchQuery.trim().lowercase()
            val qOk = q.isEmpty() || n.title.lowercase().contains(q) || n.content.lowercase().contains(q) || n.tagsCsv.lowercase().contains(q)
            catOk && qOk
        }
    }

    val mediaMap = remember(allMedia) { allMedia.associateBy { it.id } }
    val partnerMap = remember(partners) { partners.associateBy { it.id } }

    fun copyWithToast(text: String) {
        val wipeSec = settings.clipboardAutoWipeSeconds
        copySensitiveToClipboard(context, "Privatni tekst", text, autoWipeSeconds = wipeSec)
        scope.launch {
            val suffix = if (wipeSec > 0) " (auto-brisanje za ${wipeSec}s)" else ""
            snackbarHostState.showSnackbar("Kopirano$suffix")
        }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (subTab != 3) {
                FloatingActionButton(
                    onClick = {
                        when (subTab) {
                            0 -> { editingNote = null; showNoteDialog = true }
                            1 -> showCreateSetDialog = true
                            else -> showAddPromptDialog = true
                        }
                    },
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Dodaj")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(
                selectedTabIndex = subTab,
                containerColor = VaultColors.Surface,
                contentColor = VaultColors.AccentBright
            ) {
                Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Poruke (${notes.size})", maxLines = 1) })
                Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Setovi (${sets.size})", maxLines = 1) })
                Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Dice", maxLines = 1) })
                Tab(selected = subTab == 3, onClick = { subTab = 3 }, text = { Text("Tajmer", maxLines = 1) })
            }

            when (subTab) {
                0 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(SextingFilter.entries) { f ->
                                FilterChip(selected = selectedFilter == f, onClick = { selectedFilter = f }, label = { Text(f.label) })
                            }
                        }
                        IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                            Icon(if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search, contentDescription = "Pretraži", tint = VaultColors.AccentBright)
                        }
                    }

                    if (showSearch) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Pretraži predloške, fantazije...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }

                    if (filteredNotes.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Nema spremljenih predložaka ili bilješki.", color = VaultColors.TextSecondary)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredNotes, key = { it.id }) { note ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    note.title.ifBlank { categoryLabelHr(note.category) },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = VaultColors.TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    buildString {
                                                        append(categoryLabelHr(note.category))
                                                        if (note.tagsCsv.isNotBlank()) append(" • ${note.tagsCsv}")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = VaultColors.TextSecondary
                                                )
                                            }
                                            IconButton(onClick = { scope.launch { repository.toggleSextingFavorite(note) } }, modifier = Modifier.size(34.dp)) {
                                                Icon(
                                                    if (note.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                                    contentDescription = "Favorit",
                                                    tint = if (note.isFavorite) VaultColors.AccentBright else VaultColors.TextSecondary
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(note.content, style = MaterialTheme.typography.bodyLarge, color = VaultColors.TextPrimary)
                                        // #58 Ugrađene ilustracije / slike uz priču ili bilješku
                                        val attachedIds = note.attachedMediaIds()
                                        if (attachedIds.isNotEmpty()) {
                                            Spacer(Modifier.height(8.dp))
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(attachedIds, key = { "${note.id}_$it" }) { mid ->
                                                    val m = mediaMap[mid]
                                                    if (m != null) {
                                                        AsyncImage(
                                                            model = EncryptedMediaKey(m.encryptedThumbName ?: m.encryptedFileName),
                                                            imageLoader = imageLoader,
                                                            contentDescription = m.title,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .size(72.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .clickable {
                                                                    if (m.type == MediaTypes.VIDEO) onOpenVideo(m.id)
                                                                    else onOpenImage(m.id)
                                                                }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            IconButton(onClick = { copyWithToast(note.content) }) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj", tint = VaultColors.AccentBright)
                                            }
                                            IconButton(onClick = {
                                                repository.sessionManager.markShareGraceWindow(90_000L)
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, note.content)
                                                }
                                                context.startActivity(Intent.createChooser(send, "Podijeli tekst"))
                                            }) {
                                                Icon(Icons.Outlined.Share, contentDescription = "Podijeli", tint = VaultColors.AccentBright)
                                            }
                                            IconButton(onClick = { editingNote = note; showNoteDialog = true }) {
                                                Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.TextSecondary)
                                            }
                                            IconButton(onClick = { scope.launch { repository.deleteSextingNote(note.id) } }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // v2.0 SEXTING SETOVI (Tease-to-Explicit paketi)
                1 -> {
                    if (sets.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Složi Tease → Explicit pakete fotki i poruka te prati kojem partneru si koji set već poslao.",
                                color = VaultColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 86.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(sets, key = { it.id }) { set ->
                                val steps = allSteps.filter { it.setId == set.id }.sortedBy { it.orderIndex }
                                val sentLogs = allSetSendLogs.filter { it.setId == set.id }
                                val sentPartnerNames = sentLogs.mapNotNull { partnerMap[it.partnerId]?.name }.distinct()

                                Card(
                                    colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(set.title, style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                                                if (set.description.isNotBlank()) {
                                                    Text(set.description, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                                                }
                                                Text(
                                                    text = if (sentPartnerNames.isEmpty()) "Nikome još nije poslano"
                                                    else "Poslano: ${sentPartnerNames.joinToString(", ")}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (sentPartnerNames.isEmpty()) VaultColors.Success else VaultColors.Warning
                                                )
                                            }
                                            IconButton(onClick = { setToLogPartner = set }) {
                                                Icon(Icons.Outlined.PersonAdd, contentDescription = "Zabilježi partneru", tint = VaultColors.AccentBright)
                                            }
                                            IconButton(onClick = { scope.launch { repository.deleteSextingSet(set.id) } }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši set", tint = VaultColors.Danger)
                                            }
                                        }

                                        // Koraci seta po redoslijedu
                                        steps.forEachIndexed { idx, step ->
                                            val media = step.mediaItemId?.let { mediaMap[it] }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(VaultColors.SurfaceElevated)
                                                    .clickable {
                                                        if (media != null) {
                                                            if (media.type == MediaTypes.VIDEO) onOpenVideo(media.id)
                                                            else onOpenImage(media.id)
                                                        } else if (step.caption.isNotBlank()) {
                                                            copyWithToast(step.caption)
                                                        }
                                                    }
                                                    .padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "${idx + 1}.",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = VaultColors.AccentBright,
                                                    modifier = Modifier.padding(end = 8.dp)
                                                )
                                                if (media != null) {
                                                    AsyncImage(
                                                        model = EncryptedMediaKey(media.encryptedThumbName ?: media.encryptedFileName),
                                                        imageLoader = imageLoader,
                                                        contentDescription = media.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp))
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                }
                                                Text(
                                                    text = step.caption.ifBlank { media?.title ?: "Korak" },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = VaultColors.TextPrimary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (step.caption.isNotBlank()) {
                                                    IconButton(onClick = { copyWithToast(step.caption) }, modifier = Modifier.size(30.dp)) {
                                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj", tint = VaultColors.AccentBright, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                                IconButton(onClick = { scope.launch { repository.deleteSextingSetStep(step.id) } }, modifier = Modifier.size(30.dp)) {
                                                    Icon(Icons.Outlined.Close, contentDescription = "Ukloni", tint = VaultColors.TextSecondary, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = { setToAddStep = set },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Dodaj korak (slika/video + poruka)")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // v2.0 KINK DICE & SEXTING IZAZOVI GENERATOR
                2 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("ALL" to "Sve", "SOFT" to "Blago", "MEDIUM" to "Vruće", "WILD" to "Divlje").forEach { (code, lbl) ->
                                FilterChip(selected = diceIntensity == code, onClick = { diceIntensity = code }, label = { Text(lbl) })
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                currentDiceCombo?.let { (act, tgt) ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(VaultColors.SurfaceElevated)
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(act, color = VaultColors.AccentBright, style = MaterialTheme.typography.labelMedium)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(VaultColors.SurfaceElevated)
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(tgt, color = VaultColors.Warning, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                Text(
                                    text = currentPromptText,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = VaultColors.TextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            val pool = buildList {
                                                addAll(builtInPrompts.filter { diceIntensity == "ALL" || it.intensity == diceIntensity }.map { it.text })
                                                addAll(customPrompts.filter { diceIntensity == "ALL" || it.intensity == diceIntensity }.map { it.text })
                                            }
                                            currentDiceCombo = null
                                            currentPromptText = if (pool.isNotEmpty()) pool[Random.nextInt(pool.size)] else "Dodaj vlastite kartice."
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                                    ) {
                                        Icon(Icons.Outlined.Casino, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Nova ideja")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val act = diceActions[Random.nextInt(diceActions.size)]
                                            val tgt = diceTargets[Random.nextInt(diceTargets.size)]
                                            currentDiceCombo = act to tgt
                                            currentPromptText = "$act: $tgt"
                                        }
                                    ) {
                                        Text("Zavrti kockice")
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { copyWithToast(currentPromptText) }) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Kopiraj")
                                    }
                                    TextButton(onClick = {
                                        repository.sessionManager.markShareGraceWindow(90_000L)
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, currentPromptText)
                                        }
                                        context.startActivity(Intent.createChooser(send, "Podijeli izazov"))
                                    }) {
                                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Podijeli")
                                    }
                                }
                            }
                        }

                        if (customPrompts.isNotEmpty()) {
                            Text("Moji vlastiti izazovi (${customPrompts.size})", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 80.dp)
                            ) {
                                items(customPrompts, key = { it.id }) { cp ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(VaultColors.Surface)
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(cp.text, color = VaultColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                            Text(cp.intensity, color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                                        }
                                        IconButton(onClick = { scope.launch { repository.deleteCustomPrompt(cp.id) } }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.Danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // #18 TIHI TAJMER (Game / Edging / Task Timer bez lockscreen notifikacija)
                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Outlined.Timer, contentDescription = null, tint = VaultColors.AccentBright, modifier = Modifier.size(28.dp))
                                Text(
                                    text = "%02d:%02d".format(timerRemainingSec / 60, timerRemainingSec % 60),
                                    style = MaterialTheme.typography.displaySmall,
                                    color = if (timerFinishedFlag) VaultColors.Success else VaultColors.TextPrimary
                                )
                                Text(
                                    text = when {
                                        timerFinishedFlag -> "Vrijeme je isteklo! (tiha vibracija)"
                                        timerRunning -> "Aktivan tihi tajmer — bez obavijesti na zaključanom ekranu"
                                        else -> "Odaberi trajanje za igru, edging ili zadatak"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VaultColors.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            if (timerRemainingSec <= 0) timerRemainingSec = timerTotalSec
                                            timerRunning = !timerRunning
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                                    ) {
                                        Icon(if (timerRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (timerRunning) "Pauza" else "Pokreni")
                                    }
                                    OutlinedButton(onClick = {
                                        timerRunning = false
                                        timerFinishedFlag = false
                                        timerRemainingSec = timerTotalSec
                                    }) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reset")
                                    }
                                }
                            }
                        }

                        Text("Brzi preseti", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(60 to "1 min", 180 to "3 min", 300 to "5 min", 600 to "10 min", 900 to "15 min")) { (sec, lbl) ->
                                FilterChip(
                                    selected = timerTotalSec == sec,
                                    onClick = {
                                        timerRunning = false
                                        timerFinishedFlag = false
                                        timerTotalSec = sec
                                        timerRemainingSec = sec
                                    },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Vibration, contentDescription = null, tint = VaultColors.AccentBright, modifier = Modifier.size(18.dp))
                            Text("Puls vibracije:", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                            listOf(0 to "Samo kraj", 30 to "Svakih 30s", 60 to "Svaku min").forEach { (pSec, lbl) ->
                                FilterChip(
                                    selected = timerPulseIntervalSec == pSec,
                                    onClick = { timerPulseIntervalSec = pSec },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dijalog: Nova/Uredi Sexting bilješka + #58 Ilustrirane priče (priložene slike iz trezora)
    if (showNoteDialog) {
        val existing = editingNote
        var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
        var content by remember(existing) { mutableStateOf(existing?.content ?: "") }
        var category by remember(existing) { mutableStateOf(existing?.category ?: SextingCategories.TEMPLATE) }
        var tags by remember(existing) { mutableStateOf(existing?.tagsCsv ?: "") }
        var attachedIds by remember(existing) { mutableStateOf(existing?.attachedMediaIds() ?: emptyList()) }

        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text(if (existing == null) "Novi zapis" else "Uredi zapis") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(SextingCategories.TEMPLATE to "Predložak", SextingCategories.FANTASY to "Fantazija", SextingCategories.NOTE to "Bilješka").forEach { (cat, lbl) ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(lbl) })
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naslov") }, singleLine = true)
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Tekst (koristi {ime} za ime partnera)") }, minLines = 4)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = { content = if (content.isEmpty() || content.endsWith(" ")) "$content{ime}" else "$content {ime}" },
                            label = { Text("+ Umetni {ime} (#16)") }
                        )
                    }
                    OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tagovi") }, singleLine = true)
                    if (allMedia.isNotEmpty()) {
                        Text("Priloži slike u priču (#58 — odabrano ${attachedIds.size}):", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(allMedia.take(30), key = { it.id }) { m ->
                                val picked = m.id in attachedIds
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                                        .clickable {
                                            attachedIds = if (picked) attachedIds - m.id else attachedIds + m.id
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
                        if (content.isNotBlank()) {
                            val now = System.currentTimeMillis()
                            scope.launch {
                                repository.upsertSextingNote(
                                    SextingNoteEntity(
                                        existing?.id ?: UUID.randomUUID().toString(), category, title.trim(), content.trim(),
                                        tags.trim(), existing?.isFavorite ?: false, existing?.createdAt ?: now, now,
                                        attachedIds.joinToString(",")
                                    )
                                )
                            }
                            showNoteDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showNoteDialog = false }) { Text("Odustani") } }
        )
    }

    // Dijalog: Novi Sexting Set
    if (showCreateSetDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateSetDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Novi Sexting Set") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Naziv seta (npr. Tuš Tease Set)") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Opis (opcionalno)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            scope.launch { repository.createSextingSet(title, desc) }
                            showCreateSetDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Kreiraj") }
            },
            dismissButton = { TextButton(onClick = { showCreateSetDialog = false }) { Text("Odustani") } }
        )
    }

    // Dijalog: Dodaj korak u Sexting Set
    setToAddStep?.let { targetSet ->
        var caption by remember { mutableStateOf("") }
        var pickedMediaId by remember { mutableStateOf<String?>(null) }
        val existingStepsCount = allSteps.count { it.setId == targetSet.id }
        AlertDialog(
            onDismissRequest = { setToAddStep = null },
            containerColor = VaultColors.Surface,
            title = { Text("Korak #${existingStepsCount + 1} za '${targetSet.title}'") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = caption, onValueChange = { caption = it }, label = { Text("Prateća poruka (opcionalno)") }, minLines = 2)
                    Text("Odaberi sliku/video (opcionalno):", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(allMedia.take(40), key = { it.id }) { m ->
                            val picked = pickedMediaId == m.id
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (picked) VaultColors.AccentBright else VaultColors.SurfaceElevated)
                                    .clickable { pickedMediaId = if (picked) null else m.id }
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
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (caption.isNotBlank() || pickedMediaId != null) {
                            scope.launch {
                                repository.addStepToSextingSet(targetSet.id, existingStepsCount, pickedMediaId, caption)
                            }
                            setToAddStep = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Dodaj") }
            },
            dismissButton = { TextButton(onClick = { setToAddStep = null }) { Text("Odustani") } }
        )
    }

    // Dijalog: Zabilježi slanje seta partneru
    setToLogPartner?.let { targetSet ->
        AlertDialog(
            onDismissRequest = { setToLogPartner = null },
            containerColor = VaultColors.Surface,
            title = { Text("Kome si poslao '${targetSet.title}'?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (partners.isEmpty()) {
                        Text("Prvo dodaj partnera u kartici 'Partneri'.", color = VaultColors.TextSecondary)
                    } else {
                        partners.forEach { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(VaultColors.SurfaceElevated)
                                    .clickable {
                                        scope.launch { repository.logSextingSetSent(targetSet.id, p.id) }
                                        setToLogPartner = null
                                    }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(p.name, color = VaultColors.TextPrimary)
                                Text(p.platform, color = VaultColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { setToLogPartner = null }) { Text("Zatvori") } }
        )
    }

    // Dijalog: Dodaj vlastiti Kink Dice izazov
    if (showAddPromptDialog) {
        var text by remember { mutableStateOf("") }
        var intensity by remember { mutableStateOf("MEDIUM") }
        AlertDialog(
            onDismissRequest = { showAddPromptDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Novi vlastiti izazov") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("SOFT" to "Blago", "MEDIUM" to "Vruće", "WILD" to "Divlje").forEach { (code, lbl) ->
                            FilterChip(selected = intensity == code, onClick = { intensity = code }, label = { Text(lbl) })
                        }
                    }
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Tekst ideje ili izazova") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (text.isNotBlank()) {
                            scope.launch { repository.addCustomPrompt(intensity, "DARE", text) }
                            showAddPromptDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = { TextButton(onClick = { showAddPromptDialog = false }) { Text("Odustani") } }
        )
    }
}

private fun categoryLabelHr(cat: String): String = when (cat) {
    SextingCategories.TEMPLATE -> "Predložak"
    SextingCategories.FANTASY -> "Fantazija"
    else -> "Bilješka"
}
