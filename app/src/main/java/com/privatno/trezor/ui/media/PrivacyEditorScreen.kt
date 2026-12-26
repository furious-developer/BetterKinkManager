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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.privatno.trezor.data.PrivacyPreset
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultV3Helpers
import com.privatno.trezor.media.CensorMode
import com.privatno.trezor.media.CensorShape
import com.privatno.trezor.media.CensorShapeType
import com.privatno.trezor.media.CensorStroke
import com.privatno.trezor.media.CropRect
import com.privatno.trezor.media.PhotoFilter
import com.privatno.trezor.media.PrivacyEditSpec
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.ToneAdjustments
import com.privatno.trezor.media.WatermarkConfig
import com.privatno.trezor.media.WatermarkStyle
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private enum class EditorPanel(val label: String) {
    CENSOR("Cenzura"),
    CROP("Obreži"),
    FILTERS("Filteri & Tease"),
    WATERMARK("Žig & Partner")
}

private enum class DrawTool(val label: String) {
    BRUSH("Kist"),
    RECT("Pravokutnik"),
    OVAL("Elipsa"),
    EYE_BAR("Traka za oči")
}

/**
 * Privacy Editor v3:
 * - Kist + Geometrijski oblici cenzure (#30: Pravokutnik, Elipsa, Traka za oči)
 * - Progresivni Tease Blur (#6) + 1-tap estetski filteri (#31: Noir, Low-Light, Soft Glow, Vinjeta)
 * - Crop + Svjetlina/Kontrast/Boje
 * - Micro-ID pečat (#35: #P04-2512) + Upozorenje 'Već poslano ovom partneru!' (#34)
 * - Spremanje kopije u mapu 'Uređene slike' (edited_images/)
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
    val shareLogs by repository.observeShareLogsForMedia(mediaId).collectAsState(initial = emptyList())

    var sourceBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var activePanel by remember { mutableStateOf(EditorPanel.CENSOR) }
    var drawTool by remember { mutableStateOf(DrawTool.BRUSH) }
    var censorMode by remember { mutableStateOf(CensorMode.BLUR) }
    var brushRadiusFraction by remember { mutableFloatStateOf(0.055f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var cropRect by remember { mutableStateOf(CropRect()) }
    var tone by remember { mutableStateOf(ToneAdjustments()) }
    var photoFilter by remember { mutableStateOf(PhotoFilter.NONE) }
    var teaseBlur by remember { mutableFloatStateOf(0f) }

    val strokes = remember { mutableStateListOf<CensorStroke>() }
    val shapes = remember { mutableStateListOf<CensorShape>() }
    val undoOrder = remember { mutableStateListOf<Boolean>() } // true = stroke, false = shape

    var activePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var activeShapeDrag by remember { mutableStateOf<Pair<Pair<Float, Float>, Pair<Float, Float>>?>(null) }

    var watermarkText by remember { mutableStateOf("") }
    var watermarkOpacity by remember { mutableFloatStateOf(0.32f) }
    var watermarkStyle by remember { mutableStateOf(WatermarkStyle.DIAGONAL_GRID) }
    var selectedPartnerId by remember { mutableStateOf<String?>(null) }
    var useMicroStamp by remember { mutableStateOf(false) }

    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    // #34 Provjera je li ova slika već poslana odabranom partneru
    val duplicatePartnerWarning = remember(selectedPartnerId, shareLogs) {
        val pid = selectedPartnerId ?: return@remember null
        val prev = shareLogs.firstOrNull { it.partnerId == pid } ?: return@remember null
        "⚠ Već poslano ovom partneru (${formatDateTime(prev.sharedAt)})!"
    }

    LaunchedEffect(item?.id) {
        val cur = item ?: return@LaunchedEffect
        sourceBytes = withContext(Dispatchers.IO) { repository.decryptMediaToBytes(cur) }
    }

    LaunchedEffect(
        sourceBytes, rotationDegrees, cropRect, tone, photoFilter, teaseBlur,
        strokes.size, shapes.size, watermarkText, watermarkOpacity, watermarkStyle
    ) {
        val raw = sourceBytes ?: return@LaunchedEffect
        val spec = PrivacyEditSpec(
            rotationDegrees = rotationDegrees,
            crop = cropRect,
            tone = tone,
            filter = photoFilter,
            teaseBlurPercent = teaseBlur,
            strokes = strokes.toList(),
            shapes = shapes.toList(),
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Text("Privacy Studio v3", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary, modifier = Modifier.weight(1f))
            IconButton(
                onClick = {
                    if (undoOrder.isNotEmpty()) {
                        val wasStroke = undoOrder.removeAt(undoOrder.lastIndex)
                        if (wasStroke && strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
                        else if (!wasStroke && shapes.isNotEmpty()) shapes.removeAt(shapes.lastIndex)
                    }
                },
                enabled = undoOrder.isNotEmpty()
            ) { Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Poništi", tint = VaultColors.AccentBright) }
            IconButton(onClick = {
                rotationDegrees = (rotationDegrees + 90) % 360
                strokes.clear(); shapes.clear(); undoOrder.clear()
            }) { Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotiraj 90°", tint = VaultColors.AccentBright) }
        }

        // Interaktivni Canvas
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black).padding(8.dp),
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
                        .pointerInput(drawTool, censorMode, brushRadiusFraction) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val pt = (start.x / size.width).coerceIn(0f, 1f) to (start.y / size.height).coerceIn(0f, 1f)
                                    if (drawTool == DrawTool.BRUSH) activePoints = listOf(pt)
                                    else activeShapeDrag = pt to pt
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pt = (change.position.x / size.width).coerceIn(0f, 1f) to (change.position.y / size.height).coerceIn(0f, 1f)
                                    if (drawTool == DrawTool.BRUSH) activePoints = activePoints + pt
                                    else activeShapeDrag = activeShapeDrag?.first?.let { it to pt }
                                },
                                onDragEnd = {
                                    if (drawTool == DrawTool.BRUSH && activePoints.isNotEmpty()) {
                                        strokes.add(CensorStroke(censorMode, brushRadiusFraction, activePoints))
                                        undoOrder.add(true)
                                        activePoints = emptyList()
                                    } else {
                                        activeShapeDrag?.let { (a, b) ->
                                            val st = when (drawTool) {
                                                DrawTool.RECT -> CensorShapeType.RECT
                                                DrawTool.OVAL -> CensorShapeType.OVAL
                                                else -> CensorShapeType.EYE_BAR
                                            }
                                            shapes.add(CensorShape(st, censorMode, a.first, a.second, b.first, b.second))
                                            undoOrder.add(false)
                                        }
                                        activeShapeDrag = null
                                    }
                                },
                                onDragCancel = { activePoints = emptyList(); activeShapeDrag = null }
                            )
                        }
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Uređivanje slike",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (activePoints.isNotEmpty() || activeShapeDrag != null) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val overlayColor = when (censorMode) {
                                CensorMode.SOLID_BLACK -> Color(0xCC0D0E10)
                                CensorMode.BLUR -> Color(0x8894A3B8)
                                CensorMode.PIXELATE -> Color(0x88CBD5E1)
                            }
                            if (activePoints.isNotEmpty()) {
                                val strokePx = brushRadiusFraction * minOf(size.width, size.height) * 2f
                                if (activePoints.size == 1) {
                                    drawCircle(overlayColor, strokePx / 2f, Offset(activePoints[0].first * size.width, activePoints[0].second * size.height))
                                } else {
                                    val p = Path().apply {
                                        moveTo(activePoints[0].first * size.width, activePoints[0].second * size.height)
                                        for (i in 1 until activePoints.size) lineTo(activePoints[i].first * size.width, activePoints[i].second * size.height)
                                    }
                                    drawPath(p, overlayColor, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                            }
                            activeShapeDrag?.let { (a, b) ->
                                val l = min(a.first, b.first) * size.width
                                val t = min(a.second, b.second) * size.height
                                val w = (max(a.first, b.first) - min(a.first, b.first)) * size.width
                                val h = (max(a.second, b.second) - min(a.second, b.second)) * size.height
                                if (drawTool == DrawTool.OVAL) {
                                    drawOval(overlayColor, topLeft = Offset(l, t), size = Size(w, h))
                                } else {
                                    drawRect(overlayColor, topLeft = Offset(l, t), size = Size(w, h.coerceAtLeast(24f)))
                                }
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
            // #17 1-tap Privacy Studio Preseti (Telegram / Reddit / Tease / Reset)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PrivacyPreset.entries) { preset ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            if (preset == PrivacyPreset.ORIGINAL) {
                                photoFilter = PhotoFilter.NONE
                                teaseBlur = 0f
                                cropRect = CropRect()
                                tone = ToneAdjustments()
                                strokes.clear()
                                shapes.clear()
                                undoOrder.clear()
                                statusMsg = "Postavke vraćene na original."
                            } else {
                                photoFilter = preset.filter
                                teaseBlur = preset.teaseBlurPercent
                                previewBitmap?.let { b ->
                                    cropRect = preset.cropFor(b.width, b.height)
                                }
                                if (preset.suggestWatermark && watermarkText.isBlank()) {
                                    watermarkText = "Privatno"
                                }
                                if (preset.autoDetectFaces && sourceBytes != null) {
                                    val targetCrop = previewBitmap?.let { b -> preset.cropFor(b.width, b.height) } ?: cropRect
                                    scope.launch {
                                        val detected = withContext(Dispatchers.IO) {
                                            PrivacyImageProcessor.detectFaceCensorShapes(
                                                sourceBytes = sourceBytes!!,
                                                rotationDegrees = rotationDegrees,
                                                crop = targetCrop,
                                                mode = censorMode
                                            )
                                        }
                                        detected.forEach { shapes.add(it); undoOrder.add(false) }
                                        statusMsg = "Profil '${preset.labelHr}' primijenjen" +
                                            if (detected.isNotEmpty()) " (${detected.size} lica sakriveno)!" else "!"
                                    }
                                } else {
                                    statusMsg = "Profil '${preset.labelHr}' primijenjen!"
                                }
                            }
                        },
                        label = { Text("⚡ ${preset.labelHr}") }
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EditorPanel.entries) { panel ->
                    FilterChip(selected = activePanel == panel, onClick = { activePanel = panel }, label = { Text(panel.label) })
                }
            }

            when (activePanel) {
                EditorPanel.CENSOR -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = !busy && sourceBytes != null,
                            onClick = {
                                val raw = sourceBytes ?: return@OutlinedButton
                                busy = true
                                scope.launch {
                                    val shapeChoice = if (drawTool == DrawTool.EYE_BAR) CensorShapeType.EYE_BAR else CensorShapeType.OVAL
                                    val detected = withContext(Dispatchers.Default) {
                                        PrivacyImageProcessor.detectFaceCensorShapes(raw, rotationDegrees, cropRect, censorMode, shapeChoice)
                                    }
                                    if (detected.isNotEmpty()) {
                                        detected.forEach { shapes.add(it); undoOrder.add(false) }
                                        statusMsg = "Auto-sakriveno lica: ${detected.size} (#51)"
                                    } else {
                                        statusMsg = "Lice nije automatski prepoznato — označi ručno prstom."
                                    }
                                    busy = false
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Auto-sakrij lice (100% offline #51)") }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DrawTool.entries) { tool ->
                            FilterChip(selected = drawTool == tool, onClick = { drawTool = tool }, label = { Text(tool.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CensorMode.entries.forEach { mode ->
                            FilterChip(selected = censorMode == mode, onClick = { censorMode = mode }, label = { Text(mode.labelHr) })
                        }
                    }
                    if (drawTool == DrawTool.BRUSH) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Debljina", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                            Slider(value = brushRadiusFraction, onValueChange = { brushRadiusFraction = it }, valueRange = 0.025f..0.12f, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        }
                    }
                }

                EditorPanel.CROP -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = cropRect.isFull(), onClick = { cropRect = CropRect(); strokes.clear(); shapes.clear() }, label = { Text("Original") })
                        FilterChip(selected = cropRect.top >= 0.24f && cropRect.left == 0f, onClick = { cropRect = CropRect(0f, 0.25f, 1f, 1f); strokes.clear(); shapes.clear() }, label = { Text("Izreži vrh (bez lica)") })
                        FilterChip(selected = cropRect.left == 0.1f && cropRect.right == 0.9f, onClick = { cropRect = CropRect(0.1f, 0.1f, 0.9f, 0.9f); strokes.clear(); shapes.clear() }, label = { Text("Zoom 80%") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Vrh ${(cropRect.top * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(value = cropRect.top, onValueChange = { cropRect = cropRect.copy(top = it.coerceAtMost(cropRect.bottom - 0.15f)) }, valueRange = 0f..0.6f, modifier = Modifier.weight(1f).padding(start = 6.dp))
                        Text("Dno ${((1f - cropRect.bottom) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(value = 1f - cropRect.bottom, onValueChange = { cropRect = cropRect.copy(bottom = (1f - it).coerceAtLeast(cropRect.top + 0.15f)) }, valueRange = 0f..0.6f, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    }
                }

                EditorPanel.FILTERS -> {
                    // #31 1-tap estetski filteri
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(PhotoFilter.entries) { f ->
                            FilterChip(selected = photoFilter == f, onClick = { photoFilter = f }, label = { Text(f.labelHr) })
                        }
                    }
                    // #6 Progresivni Tease Blur
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Tease Blur ${(teaseBlur * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VaultColors.AccentBright)
                        Slider(value = teaseBlur, onValueChange = { teaseBlur = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Svjetlina", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(value = tone.brightness, onValueChange = { tone = tone.copy(brightness = it) }, valueRange = -0.35f..0.35f, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Text("Kontrast", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                        Slider(value = tone.contrast, onValueChange = { tone = tone.copy(contrast = it) }, valueRange = 0.6f..1.6f, modifier = Modifier.weight(1f).padding(start = 6.dp))
                        TextButton(onClick = { tone = ToneAdjustments(); photoFilter = PhotoFilter.NONE; teaseBlur = 0f }) { Text("Reset") }
                    }
                }

                EditorPanel.WATERMARK -> {
                    if (duplicatePartnerWarning != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(VaultColors.Warning.copy(alpha = 0.22f))
                                .padding(8.dp)
                        ) {
                            Text(duplicatePartnerWarning, color = VaultColors.Warning, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = { watermarkText = it },
                        label = { Text("Vodeni žig ili Micro-ID pečat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (partners.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = !useMicroStamp,
                                onClick = {
                                    useMicroStamp = false
                                    partners.find { it.id == selectedPartnerId }?.let { watermarkText = "Za: ${it.name}" }
                                },
                                label = { Text("Ime partnera") }
                            )
                            FilterChip(
                                selected = useMicroStamp,
                                onClick = {
                                    useMicroStamp = true
                                    watermarkStyle = WatermarkStyle.CORNER
                                    partners.find { it.id == selectedPartnerId }?.let { watermarkText = VaultV3Helpers.buildMicroWatermarkStamp(it) }
                                },
                                label = { Text("Micro-ID (#P01-ddMM)") }
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                            items(partners, key = { it.id }) { p ->
                                val alreadySent = shareLogs.any { it.partnerId == p.id }
                                FilterChip(
                                    selected = selectedPartnerId == p.id,
                                    onClick = {
                                        if (selectedPartnerId == p.id) selectedPartnerId = null
                                        else {
                                            selectedPartnerId = p.id
                                            watermarkText = if (useMicroStamp) {
                                                watermarkStyle = WatermarkStyle.CORNER
                                                VaultV3Helpers.buildMicroWatermarkStamp(p)
                                            } else "Za: ${p.name}"
                                        }
                                    },
                                    label = { Text(if (alreadySent) "⚠ ${p.name}" else p.name) }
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
                            Slider(value = watermarkOpacity, onValueChange = { watermarkOpacity = it }, valueRange = 0.10f..0.75f, modifier = Modifier.weight(1f).padding(start = 10.dp))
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
                                val spec = PrivacyEditSpec(rotationDegrees, cropRect, tone, photoFilter, teaseBlur, strokes.toList(), shapes.toList(), WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle))
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext false
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()
                                val editedImagesAlbumId = repository.getOrCreateAlbumId("Uređene slike")
                                repository.importBytes(cleanJpeg, "${baseTitle}_uredeno", "image/jpeg", MediaTypes.IMAGE, editedImagesAlbumId, "edited_images")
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
                                val spec = PrivacyEditSpec(rotationDegrees, cropRect, tone, photoFilter, teaseBlur, strokes.toList(), shapes.toList(), WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle))
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext null
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()

                                selectedPartnerId?.let { pid ->
                                    repository.logSharedMedia(pid, currentItem.id, watermarkText.trim(), "Safe Share iz Privacy Studija v3")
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
