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
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Tajna kamera (CameraX):
 * Fotke se hvataju direktno u RAM i enkriptiraju u trezor bez ikakvog zapisa u DCIM/galeriju.
 * Videozapisi se snimaju u interni zaštićeni cache (.nomedia), odmah enkriptiraju i brišu.
 */
@Composable
fun SecretCameraScreen(
    repository: VaultRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPerm = result[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasAudioPerm = result[Manifest.permission.RECORD_AUDIO] == true || hasAudioPerm
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    if (!hasCameraPerm) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(VaultColors.BgPrimary)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Tajna kamera zahtijeva dozvolu za kameru",
                style = MaterialTheme.typography.titleMedium,
                color = VaultColors.TextPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Fotografije i videozapisi spremaju se izravno u enkriptirani trezor, bez galerije i clouda.",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextSecondary
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                )
            ) {
                Text("Dopusti kameru")
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultColors.SurfaceElevated,
                    contentColor = VaultColors.TextPrimary
                )
            ) {
                Text("Natrag")
            }
        }
        return
    }

    var isVideoMode by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var isRecording by remember { mutableStateOf(false) }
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

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingMs = 0L
            while (isRecording) {
                delay(500L)
                recordingMs += 500L
            }
        }
    }

    LaunchedEffect(useFrontCamera, isVideoMode, flashMode) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val selector = if (useFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            try {
                provider.unbindAll()
                if (isVideoMode) {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.HD))
                        .build()
                    val vc = VideoCapture.withOutput(recorder)
                    videoCapture = vc
                    imageCapture = null
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, vc)
                } else {
                    val ic = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setFlashMode(flashMode)
                        .build()
                    imageCapture = ic
                    videoCapture = null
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Gornja traka
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (!isRecording) onBack()
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = Color.White)
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = when {
                        isRecording -> "● SNIMANJE ${formatDurationMs(recordingMs)}"
                        statusBanner != null -> statusBanner!!
                        capturedCount > 0 -> "Spremljeno u trezor: $capturedCount"
                        else -> "Tajna kamera (bez galerije)"
                    },
                    color = if (isRecording) VaultColors.Danger else VaultColors.TextPrimary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (!isVideoMode) {
                IconButton(
                    onClick = {
                        flashMode = when (flashMode) {
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                            else -> ImageCapture.FLASH_MODE_AUTO
                        }
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    val icon = when (flashMode) {
                        ImageCapture.FLASH_MODE_ON -> Icons.Outlined.FlashOn
                        ImageCapture.FLASH_MODE_OFF -> Icons.Outlined.FlashOff
                        else -> Icons.Outlined.FlashAuto
                    }
                    Icon(icon, contentDescription = "Bljeskalica", tint = Color.White)
                }
            } else {
                Spacer(Modifier.size(48.dp))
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
                    text = "FOTO",
                    color = if (!isVideoMode) VaultColors.AccentBright else VaultColors.TextSecondary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = false }
                )
                Text(
                    text = "VIDEO",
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

                // Okidač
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
                        .clickable(enabled = !busySaving) {
                            if (!isVideoMode) {
                                val ic = imageCapture ?: return@clickable
                                busySaving = true
                                statusBanner = "Enkriptiranje fotke..."
                                ic.takePicture(
                                    captureExecutor,
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val jpeg = runCatching {
                                                imageProxyToCleanJpeg(image, mirror = useFrontCamera)
                                            }.getOrNull()
                                            image.close()
                                            scope.launch {
                                                if (jpeg != null) {
                                                    repository.importBytes(
                                                        bytes = jpeg,
                                                        title = "Kamera_${System.currentTimeMillis() % 100000}",
                                                        mimeType = "image/jpeg",
                                                        type = MediaTypes.IMAGE
                                                    )
                                                    capturedCount++
                                                    statusBanner = "Spremljeno u trezor ($capturedCount)"
                                                } else {
                                                    statusBanner = "Greška obrade slike"
                                                }
                                                busySaving = false
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            scope.launch {
                                                statusBanner = "Greška okidanja"
                                                busySaving = false
                                            }
                                        }
                                    }
                                )
                            } else {
                                if (isRecording) {
                                    activeRecording?.stop()
                                    activeRecording = null
                                } else {
                                    val vc = videoCapture ?: return@clickable
                                    val tmpFile = File(
                                        SafeShareCleaner.camTempDir(context),
                                        "vid_${UUID.randomUUID()}.mp4"
                                    )
                                    currentTempVideoFile = tmpFile
                                    val outOptions = FileOutputOptions.Builder(tmpFile).build()
                                    var pending = vc.output.prepareRecording(context, outOptions)
                                    if (hasAudioPerm) {
                                        @Suppress("MissingPermission")
                                        pending = pending.withAudioEnabled()
                                    }
                                    activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                                        when (event) {
                                            is VideoRecordEvent.Start -> {
                                                isRecording = true
                                            }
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
                )

                IconButton(
                    onClick = { if (!isRecording) useFrontCamera = !useFrontCamera },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(VaultColors.SurfaceElevated)
                ) {
                    Icon(Icons.Outlined.Cameraswitch, contentDescription = "Okreni kameru", tint = Color.White)
                }
            }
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
