package com.privatno.trezor.ui.media

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.media.CensorMode
import com.privatno.trezor.media.CensorStroke
import com.privatno.trezor.media.CropRect
import com.privatno.trezor.media.PrivacyEditSpec
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.ToneAdjustments
import com.privatno.trezor.media.WatermarkConfig
import com.privatno.trezor.media.WatermarkStyle
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditorPanel(val label: String) {
    CENSOR("Cenzura"),
    CROP("Obreži"),
    TONE("Boje"),
    WATERMARK("Žig")
}

/**
 * Privacy Editor v2:
 * - Cenzura prstom (Zamućenje / Pikselizacija / Crna traka)
 * - Obrezivanje (Crop + brzi preset 'Bez glave / gornji crop')
 * - Svjetlina, kontrast i zasićenje
 * - Vodeni žig (uz brzi odabir partnera) + Safe Share bez EXIF-a
 */
@Composable
fun PrivacyEditorScreen(
    mediaId: String,
    repository: VaultRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val item by repository.observeMediaById(mediaId).collectAsState(initial = null)
    val partners by repository.observePartners().collectAsState(initial = emptyList())

    var sourceBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var activePanel by remember { mutableStateOf(EditorPanel.CENSOR) }
    var censorMode by remember { mutableStateOf(CensorMode.BLUR) }
    var brushRadiusFraction by remember { mutableFloatStateOf(0.055f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var cropRect by remember { mutableStateOf(CropRect()) }
    var tone by remember { mutableStateOf(ToneAdjustments()) }
    val strokes = remember { mutableStateListOf<CensorStroke>() }
    var activePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }

    var watermarkText by remember { mutableStateOf("") }
    var watermarkOpacity by remember { mutableFloatStateOf(0.32f) }
    var watermarkStyle by remember { mutableStateOf(WatermarkStyle.DIAGONAL_GRID) }
    var selectedPartnerId by remember { mutableStateOf<String?>(null) }

    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item?.encryptedFileName) {
        val fname = item?.encryptedFileName ?: return@LaunchedEffect
        sourceBytes = withContext(Dispatchers.IO) { repository.decryptFileToBytes(fname) }
    }

    LaunchedEffect(sourceBytes, rotationDegrees, cropRect, tone, strokes.size, watermarkText, watermarkOpacity, watermarkStyle) {
        val raw = sourceBytes ?: return@LaunchedEffect
        val spec = PrivacyEditSpec(
            rotationDegrees = rotationDegrees,
            crop = cropRect,
            tone = tone,
            strokes = strokes.toList(),
            watermark = WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle)
        )
        val rendered = withContext(Dispatchers.Default) {
            PrivacyImageProcessor.renderProcessedBitmap(raw, spec)
        }
        val old = previewBitmap
        previewBitmap = rendered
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Text("Privacy Editor v2", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                enabled = strokes.isNotEmpty()
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Poništi", tint = VaultColors.AccentBright)
            }
            IconButton(onClick = { rotationDegrees = (rotationDegrees + 90) % 360; strokes.clear() }) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotiraj 90°", tint = VaultColors.AccentBright)
            }
        }

        // Interaktivni Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.Black)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (bmp == null) {
                CircularProgressIndicator(color = VaultColors.AccentBright)
            } else {
                val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.3f, 3.0f)
                BoxWithConstraints(
                    modifier = Modifier
                        .aspectRatio(aspect)
                        .pointerInput(censorMode, brushRadiusFraction) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    activePoints = listOf(
                                        (start.x / size.width).coerceIn(0f, 1f) to
                                            (start.y / size.height).coerceIn(0f, 1f)
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activePoints = activePoints + (
                                        (change.position.x / size.width).coerceIn(0f, 1f) to
                                            (change.position.y / size.height).coerceIn(0f, 1f)
                                        )
                                },
                                onDragEnd = {
                                    if (activePoints.isNotEmpty()) {
                                        strokes.add(CensorStroke(censorMode, brushRadiusFraction, activePoints))
                                        activePoints = emptyList()
                                    }
                                },
                                onDragCancel = { activePoints = emptyList() }
                            )
                        }
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Uređivanje slike",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (activePoints.isNotEmpty()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokePx = (brushRadiusFraction * minOf(size.width, size.height) * 2f)
                            val overlayColor = when (censorMode) {
                                CensorMode.SOLID_BLACK -> Color(0xCC0D0E10)
                                CensorMode.BLUR -> Color(0x8894A3B8)
                                CensorMode.PIXELATE -> Color(0x88CBD5E1)
                            }
                            if (activePoints.size == 1) {
                                val (nx, ny) = activePoints[0]
                                drawCircle(overlayColor, strokePx / 2f, Offset(nx * size.width, ny * size.height))
                            } else {
                                val p = Path().apply {
                                    moveTo(activePoints[0].first * size.width, activePoints[0].second * size.height)
                                    for (i in 1 until activePoints.size) {
                                        lineTo(activePoints[i].first * size.width, activePoints[i].second * size.height)
                                    }
                                }
                                drawPath(p, overlayColor, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                }
            }
        }

        // Kontrolna ploča
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VaultColors.Surface)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                EditorPanel.entries.forEach { panel ->
                    FilterChip(
                        selected = activePanel == panel,
                        onClick = { activePanel = panel },
                        label = { Text(panel.label) }
                    )
                }
            }

            when (activePanel) {
                EditorPanel.CENSOR -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CensorMode.entries.forEach { mode ->
                            FilterChip(
                                selected = censorMode == mode,
                                onClick = { censorMode = mode },
                                label = { Text(mode.labelHr) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Debljina", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = brushRadiusFraction,
                            onValueChange = { brushRadiusFraction = it },
                            valueRange = 0.025f..0.12f,
                            modifier = Modifier.weight(1f).padding(start = 10.dp)
                        )
                    }
                }

                EditorPanel.CROP -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = cropRect.isFull(),
                            onClick = { cropRect = CropRect(); strokes.clear() },
                            label = { Text("Original") }
                        )
                        FilterChip(
                            selected = cropRect.top >= 0.24f && cropRect.left == 0f,
                            onClick = { cropRect = CropRect(0f, 0.25f, 1f, 1f); strokes.clear() },
                            label = { Text("Izreži vrh (bez lica)") }
                        )
                        FilterChip(
                            selected = cropRect.left == 0.1f && cropRect.right == 0.9f,
                            onClick = { cropRect = CropRect(0.1f, 0.1f, 0.9f, 0.9f); strokes.clear() },
                            label = { Text("Zoom 80%") }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Vrh ${(cropRect.top * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = cropRect.top,
                            onValueChange = { cropRect = cropRect.copy(top = it.coerceAtMost(cropRect.bottom - 0.15f)) },
                            valueRange = 0f..0.6f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        Text("Dno ${((1f - cropRect.bottom) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = 1f - cropRect.bottom,
                            onValueChange = { cropRect = cropRect.copy(bottom = (1f - it).coerceAtLeast(cropRect.top + 0.15f)) },
                            valueRange = 0f..0.6f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                }

                EditorPanel.TONE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Svjetlina", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = tone.brightness,
                            onValueChange = { tone = tone.copy(brightness = it) },
                            valueRange = -0.35f..0.35f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kontrast", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = tone.contrast,
                            onValueChange = { tone = tone.copy(contrast = it) },
                            valueRange = 0.6f..1.6f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Boje", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(
                            value = tone.saturation,
                            onValueChange = { tone = tone.copy(saturation = it) },
                            valueRange = 0f..1.6f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        TextButton(onClick = { tone = ToneAdjustments() }) { Text("Reset") }
                    }
                }

                EditorPanel.WATERMARK -> {
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = { watermarkText = it },
                        label = { Text("Vodeni žig (npr. ime primatelja)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (partners.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                            items(partners, key = { it.id }) { p ->
                                FilterChip(
                                    selected = selectedPartnerId == p.id,
                                    onClick = {
                                        if (selectedPartnerId == p.id) selectedPartnerId = null
                                        else {
                                            selectedPartnerId = p.id
                                            watermarkText = "Za: ${p.name}"
                                        }
                                    },
                                    label = { Text(p.name) }
                                )
                            }
                        }
                    }
                    if (watermarkText.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WatermarkStyle.entries.forEach { st ->
                                FilterChip(selected = watermarkStyle == st, onClick = { watermarkStyle = st }, label = { Text(st.labelHr) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Prozirnost ${(watermarkOpacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                            Slider(
                                value = watermarkOpacity,
                                onValueChange = { watermarkOpacity = it },
                                valueRange = 0.10f..0.75f,
                                modifier = Modifier.weight(1f).padding(start = 10.dp)
                            )
                        }
                    }
                }
            }

            if (statusMsg != null) {
                Text(statusMsg!!, color = VaultColors.Success, style = MaterialTheme.typography.bodyMedium)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val raw = sourceBytes ?: return@OutlinedButton
                        val baseTitle = item?.title ?: "Uređeno"
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val spec = PrivacyEditSpec(rotationDegrees, cropRect, tone, strokes.toList(), WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle))
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext false
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()
                                val editedImagesAlbumId = repository.getOrCreateAlbumId("Uređene slike")
                                repository.importBytes(
                                    bytes = cleanJpeg,
                                    title = "${baseTitle}_uredeno",
                                    mimeType = "image/jpeg",
                                    type = MediaTypes.IMAGE,
                                    albumId = editedImagesAlbumId,
                                    subFolder = "edited_images"
                                )
                                true
                            }
                            busy = false
                            statusMsg = if (ok) "Spremljeno u mapu 'Uređene slike'." else "Greška pri spremanju."
                        }
                    },
                    enabled = !busy && sourceBytes != null,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Spremi kopiju")
                }

                Button(
                    onClick = {
                        val raw = sourceBytes ?: return@Button
                        val currentItem = item ?: return@Button
                        busy = true
                        scope.launch {
                            val chooser = withContext(Dispatchers.IO) {
                                val spec = PrivacyEditSpec(rotationDegrees, cropRect, tone, strokes.toList(), WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle))
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext null
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()

                                selectedPartnerId?.let { pid ->
                                    repository.logSharedMedia(pid, currentItem.id, watermarkText.trim(), "Safe Share iz Privacy Editora")
                                }
                                PrivacyImageProcessor.createSafeShareChooserIntent(context, cleanJpeg, repository.sessionManager)
                            }
                            busy = false
                            if (chooser != null) context.startActivity(chooser)
                        }
                    },
                    enabled = !busy && sourceBytes != null,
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
