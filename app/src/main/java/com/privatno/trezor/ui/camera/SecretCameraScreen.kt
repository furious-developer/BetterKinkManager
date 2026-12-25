package com.privatno.trezor.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.outlined.Brightness2
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.security.SafeShareCleaner
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatDurationMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Tajna kamera v2 (CameraX):
 * - Foto i Video izravno u enkriptirani trezor (0 tragova u galeriji/cloudu)
 * - Samookidač (Off / 3s / 5s / 10s) s tihom vibracijom (#27)
 * - Burst način (1× / 3× / 5× uzastopnih fotki, #27)
 * - Okidanje tipkama za glasnoću (Volume-button shutter, #28)
 */
@Composable
fun SecretCameraScreen(
    repository: VaultRepository,
    volumeShutterEvents: SharedFlow<Unit>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasAudioPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasCameraPerm = result[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasAudioPerm = result[Manifest.permission.RECORD_AUDIO] == true || hasAudioPerm
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    if (!hasCameraPerm) {
        Column(
            modifier = Modifier.fillMaxSize().background(VaultColors.BgPrimary).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Tajna kamera zahtijeva dozvolu za kameru", style = MaterialTheme.typography.titleMedium, color = VaultColors.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text("Fotke i videi spremaju se izravno u enkriptirani trezor, bez galerije i clouda.", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
            ) { Text("Dopusti kameru") }
            Spacer(Modifier.height(10.dp))
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = VaultColors.SurfaceElevated, contentColor = VaultColors.TextPrimary)) { Text("Natrag") }
        }
        return
    }

    var isVideoMode by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var timerSeconds by remember { mutableIntStateOf(0) } // 0, 3, 5, 10 (#27)
    var burstCount by remember { mutableIntStateOf(1) }   // 1, 3, 5 (#27)
    var countdownRemaining by remember { mutableIntStateOf(0) }

    var isRecording by remember { mutableStateOf(false) }
    var blackoutMode by remember { mutableStateOf(false) } // #29 Black-Screen Stealth snimanje
    var recordingMs by remember { mutableLongStateOf(0L) }
    var capturedCount by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var busySaving by remember { mutableStateOf(false) }

    val previewView = remember { PreviewView(context) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var currentTempVideoFile by remember { mutableStateOf<File?>(null) }

    suspend fun takeOneEncryptedPhoto(ic: ImageCapture): Boolean {
        val jpeg = suspendCancellableCoroutine<ByteArray?> { cont ->
            ic.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bytes = runCatching { imageProxyToCleanJpeg(image, mirror = useFrontCamera) }.getOrNull()
                        image.close()
                        if (cont.isActive) cont.resume(bytes)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }
        if (jpeg != null) {
            repository.importBytes(
                bytes = jpeg,
                title = "Kamera_${System.currentTimeMillis() % 100000}",
                mimeType = "image/jpeg",
                type = MediaTypes.IMAGE
            )
            capturedCount++
            return true
        }
        return false
    }

    fun triggerShutter() {
        if (busySaving || countdownRemaining > 0) return
        if (!isVideoMode) {
            val ic = imageCapture ?: return
            scope.launch {
                busySaving = true
                if (timerSeconds > 0) {
                    for (sec in timerSeconds downTo 1) {
                        countdownRemaining = sec
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        delay(1000L)
                    }
                    countdownRemaining = 0
                }
                for (shot in 1..burstCount) {
                    statusBanner = if (burstCount > 1) "Burst $shot/$burstCount..." else "Enkriptiranje..."
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    takeOneEncryptedPhoto(ic)
                    if (shot < burstCount) delay(350L)
                }
                statusBanner = "Spremljeno u trezor ($capturedCount)"
                busySaving = false
            }
        } else {
            if (isRecording) {
                activeRecording?.stop()
                activeRecording = null
            } else {
                val vc = videoCapture ?: return
                val tmpFile = File(SafeShareCleaner.camTempDir(context), "vid_${UUID.randomUUID()}.mp4")
                currentTempVideoFile = tmpFile
                val outOptions = FileOutputOptions.Builder(tmpFile).build()
                var pending = vc.output.prepareRecording(context, outOptions)
                if (hasAudioPerm) {
                    @Suppress("MissingPermission")
                    pending = pending.withAudioEnabled()
                }
                activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> isRecording = true
                        is VideoRecordEvent.Finalize -> {
                            isRecording = false
                            val fileToEnc = currentTempVideoFile
                            currentTempVideoFile = null
                            if (!event.hasError() && fileToEnc != null && fileToEnc.exists()) {
                                busySaving = true
                                statusBanner = "Enkriptiranje videa..."
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        repository.importTempFileAndDelete(
                                            tempFile = fileToEnc,
                                            type = MediaTypes.VIDEO,
                                            mimeType = "video/mp4",
                                            title = "Video_${System.currentTimeMillis() % 100000}"
                                        )
                                    }
                                    capturedCount++
                                    statusBanner = "Video spremljen u trezor ($capturedCount)"
                                    busySaving = false
                                }
                            } else {
                                fileToEnc?.delete()
                                statusBanner = "Snimanje prekinuto"
                            }
                        }
                    }
                }
            }
        }
    }

    // #28 Volume-button okidač
    LaunchedEffect(volumeShutterEvents) {
        volumeShutterEvents.collect {
            triggerShutter()
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingMs = 0L
            while (isRecording) { delay(500L); recordingMs += 500L }
        }
    }

    LaunchedEffect(useFrontCamera, isVideoMode, flashMode) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                if (isVideoMode) {
                    val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
                    val vc = VideoCapture.withOutput(recorder)
                    videoCapture = vc; imageCapture = null
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, vc)
                } else {
                    val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setFlashMode(flashMode).build()
                    imageCapture = ic; videoCapture = null
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, ic)
                }
            } catch (e: Exception) {
                statusBanner = "Greška kamere: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            captureExecutor.shutdown()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // Veliko odbrojavanje samookidača (#27)
        if (countdownRemaining > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Text(countdownRemaining.toString(), color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Light)
            }
        }

        // Gornja traka: Natrag + Status + Timer + Burst + Flash
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (!isRecording) onBack() },
                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = Color.White) }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = when {
                        isRecording -> "● SNIMANJE ${formatDurationMs(recordingMs)}"
                        statusBanner != null -> statusBanner!!
                        capturedCount > 0 -> "Spremljeno: $capturedCount"
                        else -> "Vol+/− okida • Bez galerije"
                    },
                    color = if (isRecording) VaultColors.Danger else VaultColors.TextPrimary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (!isVideoMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Timer (#27)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (timerSeconds > 0) VaultColors.AccentBright else Color.Black.copy(alpha = 0.55f))
                            .clickable {
                                timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 5; 5 -> 10; else -> 0 }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val fg = if (timerSeconds > 0) VaultColors.BgPrimary else Color.White
                        Icon(Icons.Outlined.Timer, contentDescription = "Timer", tint = fg, modifier = Modifier.size(16.dp))
                        if (timerSeconds > 0) Text("${timerSeconds}s", color = fg, style = MaterialTheme.typography.labelMedium)
                    }
                    // Burst (#27)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (burstCount > 1) VaultColors.AccentBright else Color.Black.copy(alpha = 0.55f))
                            .clickable {
                                burstCount = when (burstCount) { 1 -> 3; 3 -> 5; else -> 1 }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val fg = if (burstCount > 1) VaultColors.BgPrimary else Color.White
                        Icon(Icons.Outlined.BurstMode, contentDescription = "Burst", tint = fg, modifier = Modifier.size(16.dp))
                        if (burstCount > 1) Text("${burstCount}×", color = fg, style = MaterialTheme.typography.labelMedium)
                    }
                    // Flash
                    IconButton(
                        onClick = {
                            flashMode = when (flashMode) {
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                else -> ImageCapture.FLASH_MODE_AUTO
                            }
                        },
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    ) {
                        val icon = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> Icons.Outlined.FlashOn
                            ImageCapture.FLASH_MODE_OFF -> Icons.Outlined.FlashOff
                            else -> Icons.Outlined.FlashAuto
                        }
                        Icon(icon, contentDescription = "Bljeskalica", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                IconButton(
                    onClick = { blackoutMode = true },
                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.Outlined.Brightness2, contentDescription = "Crni ekran (#29)", tint = VaultColors.AccentBright)
                }
            }
        }

        // Donje kontrole
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.65f))
                .navigationBarsPadding()
                .padding(vertical = 18.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Text(
                    "FOTO",
                    color = if (!isVideoMode) VaultColors.AccentBright else VaultColors.TextSecondary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = false }
                )
                Text(
                    "VIDEO",
                    color = if (isVideoMode) VaultColors.AccentBright else VaultColors.TextSecondary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = true }
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.size(48.dp))

                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(if (isRecording) RoundedCornerShape(10.dp) else CircleShape)
                        .background(
                            when {
                                isRecording -> VaultColors.Danger
                                isVideoMode -> VaultColors.Danger.copy(alpha = 0.85f)
                                busySaving -> VaultColors.Accent
                                else -> Color.White
                            }
                        )
                        .clickable(enabled = !busySaving) { triggerShutter() }
                )

                IconButton(
                    onClick = { if (!isRecording) useFrontCamera = !useFrontCamera },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(VaultColors.SurfaceElevated)
                ) { Icon(Icons.Outlined.Cameraswitch, contentDescription = "Okreni kameru", tint = Color.White) }
            }
        }

        // #29 Black-Screen Stealth overlay (izgleda kao ugašen mobitel dok snima — dvostruki dodir izlazi)
        if (blackoutMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { blackoutMode = false })
                    }
            )
        }
    }
}

private fun imageProxyToCleanJpeg(image: ImageProxy, mirror: Boolean): ByteArray? {
    val buffer = image.planes.firstOrNull()?.buffer ?: return null
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val rotation = image.imageInfo.rotationDegrees
    val matrix = Matrix().apply {
        if (rotation != 0) postRotate(rotation.toFloat())
        if (mirror) postScale(-1f, 1f)
    }
    val finalBmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    val out = ByteArrayOutputStream()
    finalBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
    if (finalBmp !== src) finalBmp.recycle()
    src.recycle()
    return out.toByteArray()
}
