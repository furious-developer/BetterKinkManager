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
import androidx.compose.foundation.layout.height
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
import com.privatno.trezor.media.PrivacyEditSpec
import com.privatno.trezor.media.PrivacyImageProcessor
import com.privatno.trezor.media.WatermarkConfig
import com.privatno.trezor.media.WatermarkStyle
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Brzi Privacy Editor za nude sharing:
 * - Crtanje cenzure prstom (Zamućenje / Pikselizacija / Crna traka) + Undo + Rotacija
 * - Diskretni vodeni žig (npr. ime primatelja iz popisa Partnera)
 * - Safe Share (skida 100% EXIF/GPS i automatski bilježi partneru) ili Spremi kopiju u trezor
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

    var censorMode by remember { mutableStateOf(CensorMode.BLUR) }
    var brushRadiusFraction by remember { mutableFloatStateOf(0.055f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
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
        val raw = withContext(Dispatchers.IO) { repository.decryptFileToBytes(fname) }
        sourceBytes = raw
    }

    LaunchedEffect(sourceBytes, rotationDegrees, strokes.size, watermarkText, watermarkOpacity, watermarkStyle) {
        val raw = sourceBytes ?: return@LaunchedEffect
        val spec = PrivacyEditSpec(
            rotationDegrees = rotationDegrees,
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
        // Gornja traka
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Text(
                text = "Privacy Editor",
                style = MaterialTheme.typography.titleLarge,
                color = VaultColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                enabled = strokes.isNotEmpty()
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Poništi", tint = VaultColors.AccentBright)
            }
            IconButton(
                onClick = {
                    rotationDegrees = (rotationDegrees + 90) % 360
                    strokes.clear()
                }
            ) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotiraj 90°", tint = VaultColors.AccentBright)
            }
        }

        // Interaktivni Canvas pregled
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
                                    val nx = (start.x / size.width).coerceIn(0f, 1f)
                                    val ny = (start.y / size.height).coerceIn(0f, 1f)
                                    activePoints = listOf(nx to ny)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                    val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                    activePoints = activePoints + (nx to ny)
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

                    // Live potez dok prst klizi po ekranu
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
                                drawCircle(
                                    color = overlayColor,
                                    radius = strokePx / 2f,
                                    center = Offset(nx * size.width, ny * size.height)
                                )
                            } else {
                                val p = Path().apply {
                                    val (sx, sy) = activePoints[0]
                                    moveTo(sx * size.width, sy * size.height)
                                    for (i in 1 until activePoints.size) {
                                        val (px, py) = activePoints[i]
                                        lineTo(px * size.width, py * size.height)
                                    }
                                }
                                drawPath(
                                    path = p,
                                    color = overlayColor,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Alati cenzure i vodenog žiga
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VaultColors.Surface)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CensorMode.entries.forEach { mode ->
                    FilterChip(
                        selected = censorMode == mode,
                        onClick = { censorMode = mode },
                        label = { Text(mode.labelHr) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Debljina kista", style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
                Slider(
                    value = brushRadiusFraction,
                    onValueChange = { brushRadiusFraction = it },
                    valueRange = 0.025f..0.12f,
                    modifier = Modifier.weight(1f).padding(start = 10.dp)
                )
            }

            OutlinedTextField(
                value = watermarkText,
                onValueChange = { watermarkText = it },
                label = { Text("Vodeni žig (npr. ime primatelja — opcionalno)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (partners.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(partners, key = { it.id }) { p ->
                        FilterChip(
                            selected = selectedPartnerId == p.id,
                            onClick = {
                                if (selectedPartnerId == p.id) {
                                    selectedPartnerId = null
                                } else {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WatermarkStyle.entries.forEach { st ->
                        FilterChip(
                            selected = watermarkStyle == st,
                            onClick = { watermarkStyle = st },
                            label = { Text(st.labelHr) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Prozirnost (${(watermarkOpacity * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary
                    )
                    Slider(
                        value = watermarkOpacity,
                        onValueChange = { watermarkOpacity = it },
                        valueRange = 0.10f..0.75f,
                        modifier = Modifier.weight(1f).padding(start = 10.dp)
                    )
                }
            }

            if (statusMsg != null) {
                Text(statusMsg!!, color = VaultColors.Success, style = MaterialTheme.typography.bodyMedium)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val raw = sourceBytes ?: return@OutlinedButton
                        val baseTitle = item?.title ?: "Uređeno"
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val spec = PrivacyEditSpec(
                                    rotationDegrees = rotationDegrees,
                                    strokes = strokes.toList(),
                                    watermark = WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle)
                                )
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext false
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()
                                repository.importBytes(
                                    bytes = cleanJpeg,
                                    title = "${baseTitle}_uredeno",
                                    mimeType = "image/jpeg",
                                    type = MediaTypes.IMAGE
                                )
                                true
                            }
                            busy = false
                            statusMsg = if (ok) "Uređena kopija spremljena u trezor." else "Greška pri spremanju."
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
                                val spec = PrivacyEditSpec(
                                    rotationDegrees = rotationDegrees,
                                    strokes = strokes.toList(),
                                    watermark = WatermarkConfig(watermarkText, watermarkOpacity, watermarkStyle)
                                )
                                val finalBmp = PrivacyImageProcessor.renderProcessedBitmap(raw, spec) ?: return@withContext null
                                val cleanJpeg = PrivacyImageProcessor.encodeCleanJpeg(finalBmp, 92)
                                finalBmp.recycle()

                                selectedPartnerId?.let { pid ->
                                    repository.logSharedMedia(
                                        partnerId = pid,
                                        mediaItemId = currentItem.id,
                                        watermarkText = watermarkText.trim(),
                                        note = "Safe Share iz Privacy Editora"
                                    )
                                }

                                PrivacyImageProcessor.createSafeShareChooserIntent(
                                    context,
                                    cleanJpeg,
                                    repository.sessionManager
                                )
                            }
                            busy = false
                            if (chooser != null) {
                                context.startActivity(chooser)
                            }
                        }
                    },
                    enabled = !busy && sourceBytes != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    ),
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
