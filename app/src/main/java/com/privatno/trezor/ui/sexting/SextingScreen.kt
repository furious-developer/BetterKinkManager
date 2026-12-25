package com.privatno.trezor.ui.sexting

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatno.trezor.data.SextingCategories
import com.privatno.trezor.data.SextingNoteEntity
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.copySensitiveToClipboard
import kotlinx.coroutines.launch
import java.util.UUID

private enum class SextingFilter(val label: String, val cat: String?) {
    ALL("Sve", null),
    TEMPLATE("Predlošci", SextingCategories.TEMPLATE),
    FANTASY("Fantazije", SextingCategories.FANTASY),
    NOTE("Bilješke", SextingCategories.NOTE),
    FAVORITES("Favoriti", null)
}

@Composable
fun SextingScreen(repository: VaultRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val notes by repository.observeSextingNotes().collectAsState(initial = emptyList())

    var selectedFilter by remember { mutableStateOf(SextingFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<SextingNoteEntity?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }

    val filtered = remember(notes, selectedFilter, searchQuery) {
        notes.filter { n ->
            val catOk = when (selectedFilter) {
                SextingFilter.ALL -> true
                SextingFilter.FAVORITES -> n.isFavorite
                else -> n.category == selectedFilter.cat
            }
            val q = searchQuery.trim().lowercase()
            val qOk = q.isEmpty() ||
                n.title.lowercase().contains(q) ||
                n.content.lowercase().contains(q) ||
                n.tagsCsv.lowercase().contains(q)
            catOk && qOk
        }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingNote = null
                    showEditorDialog = true
                },
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Novi zapis")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Sexting & Bilješke (${filtered.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = VaultColors.TextPrimary
                )
                IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                    Icon(
                        if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search,
                        contentDescription = "Pretraži",
                        tint = VaultColors.AccentBright
                    )
                }
            }

            if (showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Pretraži predloške, fantazije, tagove...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                items(SextingFilter.entries) { f ->
                    FilterChip(
                        selected = selectedFilter == f,
                        onClick = { selectedFilter = f },
                        label = { Text(f.label) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Nema spremljenih predložaka ili bilješki.",
                        color = VaultColors.TextSecondary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 86.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { note ->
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
                                            text = note.title.ifBlank { categoryLabelHr(note.category) },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = VaultColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(categoryLabelHr(note.category))
                                                if (note.tagsCsv.isNotBlank()) append(" • ${note.tagsCsv}")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = VaultColors.TextSecondary
                                        )
                                    }
                                    IconButton(
                                        onClick = { scope.launch { repository.toggleSextingFavorite(note) } },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            if (note.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = "Favorit",
                                            tint = if (note.isFavorite) VaultColors.AccentBright else VaultColors.TextSecondary
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = note.content,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = VaultColors.TextPrimary,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(
                                        onClick = {
                                            copySensitiveToClipboard(context, "Privatni tekst", note.content)
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Kopirano (skriveno u pregledu međuspremnika)")
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopiraj", tint = VaultColors.AccentBright)
                                    }
                                    IconButton(
                                        onClick = {
                                            repository.sessionManager.markShareGraceWindow(90_000L)
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, note.content)
                                            }
                                            context.startActivity(Intent.createChooser(send, "Podijeli tekst"))
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Share, contentDescription = "Podijeli", tint = VaultColors.AccentBright)
                                    }
                                    IconButton(
                                        onClick = {
                                            editingNote = note
                                            showEditorDialog = true
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Uredi", tint = VaultColors.TextSecondary)
                                    }
                                    IconButton(
                                        onClick = { scope.launch { repository.deleteSextingNote(note.id) } }
                                    ) {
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

    if (showEditorDialog) {
        val existing = editingNote
        var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
        var content by remember(existing) { mutableStateOf(existing?.content ?: "") }
        var category by remember(existing) { mutableStateOf(existing?.category ?: SextingCategories.TEMPLATE) }
        var tags by remember(existing) { mutableStateOf(existing?.tagsCsv ?: "") }

        AlertDialog(
            onDismissRequest = { showEditorDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text(if (existing == null) "Novi zapis" else "Uredi zapis") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            SextingCategories.TEMPLATE to "Predložak",
                            SextingCategories.FANTASY to "Fantazija",
                            SextingCategories.NOTE to "Bilješka"
                        ).forEach { (cat, lbl) ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Naslov") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Tekst poruke / fantazije / bilješke") },
                        minLines = 4
                    )
                    OutlinedTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        label = { Text("Tagovi (odvojeni zarezom)") },
                        singleLine = true
                    )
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
                                        id = existing?.id ?: UUID.randomUUID().toString(),
                                        category = category,
                                        title = title.trim(),
                                        content = content.trim(),
                                        tagsCsv = tags.trim(),
                                        isFavorite = existing?.isFavorite ?: false,
                                        createdAt = existing?.createdAt ?: now,
                                        updatedAt = now
                                    )
                                )
                            }
                            showEditorDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    )
                ) { Text("Spremi") }
            },
            dismissButton = {
                TextButton(onClick = { showEditorDialog = false }) { Text("Odustani") }
            }
        )
    }
}

private fun categoryLabelHr(cat: String): String = when (cat) {
    SextingCategories.TEMPLATE -> "Predložak"
    SextingCategories.FANTASY -> "Fantazija"
    else -> "Bilješka"
}
