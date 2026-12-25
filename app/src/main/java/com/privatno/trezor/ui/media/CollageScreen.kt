package com.privatno.trezor.ui.media

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.CollageLayout
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.WatermarkConfig
import com.privatno.trezor.media.WatermarkStyle
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kolaž / Tease Grid kreator (2×1, 1×2, 2×2 — #32).
 * Sprema rezultat u zasebnu mapu 'Uređene slike' (edited_images/) ili dijeli putem Safe Sharea bez EXIF-a.
 */
@Composable
fun CollageScreen(
    mediaIds: List<String>,
    repository: VaultRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var rawList by remember { mutableStateOf<List<ByteArray>>(emptyList()) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var layout by remember {
        mutableStateOf(if (mediaIds.size >= 3) CollageLayout.GRID_2X2 else CollageLayout.HORIZONTAL_2)
    }
    var spacing by remember { mutableFloatStateOf(16f) }
    var watermarkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mediaIds) {
        val loaded = withContext(Dispatchers.IO) {
            mediaIds.mapNotNull { id ->
                repository.getMediaById(id)?.let { item ->
                    runCatching { repository.decryptMediaToBytes(item) }.getOrNull()
                }
            }
        }
        rawList = loaded
    }

    LaunchedEffect(rawList, layout, spacing, watermarkText) {
        if (rawList.isEmpty()) return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            PrivacyImageProcessor.renderCollageBitmap(
                imagesBytes = rawList,
                layout = layout,
                spacingPx = spacing.toInt(),
                watermark = WatermarkConfig(watermarkText, 0.35f, WatermarkStyle.CORNER),
                outputSize = 1200
            )
        }
        val old = previewBmp
        previewBmp = rendered
        old?.recycle()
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
            Text("Kolaž kreator (${mediaIds.size} slike)", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
        }

        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black).padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBmp
            if (bmp == null) CircularProgressIndicator(color = VaultColors.AccentBright)
            else Image(bitmap = bmp.asImageBitmap(), contentDescription = "Kolaž", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }

        Column(
            modifier = Modifier.fillMaxWidth().background(VaultColors.Surface).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CollageLayout.entries.forEach { l ->
                    FilterChip(selected = layout == l, onClick = { layout = l }, label = { Text(l.labelHr) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Razmak", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                Slider(value = spacing, onValueChange = { spacing = it }, valueRange = 0f..40f, modifier = Modifier.weight(1f).padding(start = 10.dp))
            }
            OutlinedTextField(
                value = watermarkText,
                onValueChange = { watermarkText = it },
                label = { Text("Vodeni žig (opcionalno)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (statusMsg != null) Text(statusMsg!!, color = VaultColors.Success, style = MaterialTheme.typography.bodyMedium)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !busy && rawList.isNotEmpty(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val finalBmp = PrivacyImageProcessor.renderCollageBitmap(
                                    rawList, layout, spacing.toInt(),
                                    WatermarkConfig(watermarkText, 0.35f, WatermarkStyle.CORNER),
                                    outputSize = 1600
                                ) ?: return@withContext false
                                val jpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()
                                val albId = repository.getOrCreateAlbumId("Uređene slike")
                                repository.importBytes(jpeg, "Kolaz_${System.currentTimeMillis() % 100000}", "image/jpeg", MediaTypes.IMAGE, albId, "edited_images")
                                true
                            }
                            busy = false
                            statusMsg = if (ok) "Kolaž spremljen u 'Uređene slike'." else "Greška pri izradi kolaža."
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Spremi")
                }

                Button(
                    enabled = !busy && rawList.isNotEmpty(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val chooser = withContext(Dispatchers.IO) {
                                val finalBmp = PrivacyImageProcessor.renderCollageBitmap(
                                    rawList, layout, spacing.toInt(),
                                    WatermarkConfig(watermarkText, 0.35f, WatermarkStyle.CORNER),
                                    outputSize = 1600
                                ) ?: return@withContext null
                                val jpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()
                                PrivacyImageProcessor.createSafeShareChooserIntent(context, jpeg, repository.sessionManager)
                            }
                            busy = false
                            if (chooser != null) context.startActivity(chooser)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Safe Share")
                }
            }
        }
    }
}
