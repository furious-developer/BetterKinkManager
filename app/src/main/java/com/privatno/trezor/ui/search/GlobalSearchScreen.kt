package com.privatno.trezor.ui.search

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.UniversalSearchCategory
import com.privatno.trezor.data.UniversalSearchHit
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.delay

/**
 * #15 Globalna pretraga kroz cijeli trezor (Mediji, Albumi, Sexting, Partneri,
 * Dnevnik susreta, Chat arhive, Linkovi, Lista želja i 18+ Računi).
 */
@Composable
fun GlobalSearchScreen(
    repository: VaultRepository,
    onBack: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenPartner: (String) -> Unit,
    onJumpToTab: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<UniversalSearchCategory?>(null) }
    var hits by remember { mutableStateOf<List<UniversalSearchHit>>(emptyList()) }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(180L)
        hits = repository.maintenance.searchAll(query)
    }

    val filteredHits = remember(hits, selectedCategory) {
        if (selectedCategory == null) hits else hits.filter { it.category == selectedCategory }
    }
    val categoriesPresent = remember(hits) { hits.map { it.category }.distinct() }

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
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Pretraži cijeli trezor (#15)...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Očisti")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
        }

        if (categoriesPresent.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("Sve (${hits.size})") }
                    )
                }
                items(categoriesPresent) { cat ->
                    val cnt = hits.count { it.category == cat }
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text("${cat.labelHr} ($cnt)") }
                    )
                }
            }
        }

        if (query.trim().length < 2) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Upiši barem 2 znaka za pretragu slika, videa, albuma, sexting poruka, partnera, chatova, linkova, želja i 18+ računa.",
                    color = VaultColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(28.dp)
                )
            }
        } else if (filteredHits.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nema rezultata za '$query'.", color = VaultColors.TextSecondary)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredHits, key = { "${it.category.name}_${it.id}" }) { hit ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (hit.category) {
                                    UniversalSearchCategory.MEDIA -> {
                                        if (hit.mediaType == MediaTypes.VIDEO) onOpenVideo(hit.id)
                                        else onOpenImage(hit.id)
                                    }
                                    UniversalSearchCategory.ALBUM -> onJumpToTab("tab_media")
                                    UniversalSearchCategory.SEXTING -> onJumpToTab("tab_sexting")
                                    UniversalSearchCategory.PARTNER, UniversalSearchCategory.CHAT -> {
                                        val pid = hit.partnerId ?: hit.id
                                        onOpenPartner(pid)
                                    }
                                    UniversalSearchCategory.SESSION -> onJumpToTab("tab_partners")
                                    UniversalSearchCategory.BOOKMARK,
                                    UniversalSearchCategory.WISHLIST,
                                    UniversalSearchCategory.ACCOUNT -> onJumpToTab("tab_audio_links")
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = hit.category.labelHr.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.AccentBright
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = hit.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = VaultColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (hit.subtitle.isNotBlank()) {
                                Text(
                                    text = hit.subtitle,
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
