package com.privatno.trezor.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume

data class DecryptedIntruderRecord(
    val attemptedPin: String,
    val timestamp: Long,
    val photoJpegBytes: ByteArray?
)

/**
 * Zero-Knowledge Intruder Dropbox:
 * Dok je trezor zaključan, bilježi pogrešne PIN pokušaje (i opcionalno tihu fotku prednjom kamerom
 * na 3.+ pokušaju) te ih enkriptira RSA-2048 javnim ključem. Čitljivo isključivo nakon otključavanja
 * pravog trezora.
 */
class IntruderManager(private val context: Context) {

    private val dropboxDir = File(context.filesDir, "intruder_dropbox").apply { mkdirs() }
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var consecutiveFailures = 0

    fun resetFailureCounter() {
        consecutiveFailures = 0
    }

    suspend fun recordFailedAttempt(
        attemptedPin: String,
        rsaPublicKey: ByteArray?,
        capturePhotoEnabled: Boolean,
        lifecycleOwner: LifecycleOwner?
    ) = withContext(Dispatchers.IO) {
        if (rsaPublicKey == null) return@withContext
        consecutiveFailures++

        var photoBytes: ByteArray? = null
        if (capturePhotoEnabled && consecutiveFailures >= 3 && lifecycleOwner != null) {
            val hasCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (hasCamera) {
                photoBytes = withTimeoutOrNull(4500L) {
                    captureSilentFrontPhoto(lifecycleOwner)
                }
            }
        }

        val payloadJson = JSONObject().apply {
            put("attemptedPin", attemptedPin)
            put("timestamp", System.currentTimeMillis())
            if (photoBytes != null) {
                put("photoB64", Base64.encodeToString(photoBytes, Base64.NO_WRAP))
            }
        }.toString().toByteArray(Charsets.UTF_8)

        runCatching {
            val sealed = VaultCrypto.hybridSeal(rsaPublicKey, payloadJson)
            val file = File(dropboxDir, "inc_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.sealed")
            file.writeBytes(sealed)
        }
        VaultCrypto.wipe(payloadJson, photoBytes)
    }

    /**
     * Dekriptira sve zapise iz dropboxa pomoću privatnog RSA ključa pravog trezora i briše .sealed fajlove.
     */
    suspend fun drainDropbox(rsaPrivateKey: ByteArray): List<DecryptedIntruderRecord> = withContext(Dispatchers.IO) {
        val files = dropboxDir.listFiles { f -> f.isFile && f.name.endsWith(".sealed") }
            ?.sortedBy { it.lastModified() }
            ?: return@withContext emptyList()

        val records = mutableListOf<DecryptedIntruderRecord>()
        for (file in files) {
            runCatching {
                val sealed = file.readBytes()
                val plain = VaultCrypto.hybridUnseal(rsaPrivateKey, sealed)
                val json = JSONObject(String(plain, Charsets.UTF_8))
                val pin = json.optString("attemptedPin", "")
                val ts = json.optLong("timestamp", file.lastModified())
                val photo = if (json.has("photoB64")) {
                    Base64.decode(json.getString("photoB64"), Base64.NO_WRAP)
                } else null
                records.add(DecryptedIntruderRecord(pin, ts, photo))
                VaultCrypto.wipe(plain)
            }
            file.delete()
        }
        records
    }

    private suspend fun captureSilentFrontPhoto(lifecycleOwner: LifecycleOwner): ByteArray? {
        return withContext(Dispatchers.Main) {
            val provider = runCatching {
                suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
                    val future = ProcessCameraProvider.getInstance(context)
                    future.addListener({
                        runCatching { cont.resume(future.get()) }
                    }, ContextCompat.getMainExecutor(context))
                }
            }.getOrNull() ?: return@withContext null

            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageCapture
                )
            } catch (_: Exception) {
                return@withContext null
            }

            val bytes = suspendCancellableCoroutine<ByteArray?> { cont ->
                imageCapture.takePicture(
                    cameraExecutor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val jpeg = runCatching { imageProxyToSmallJpeg(image) }.getOrNull()
                            image.close()
                            if (cont.isActive) cont.resume(jpeg)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }
            runCatching { provider.unbindAll() }
            bytes
        }
    }

    private fun imageProxyToSmallJpeg(image: ImageProxy): ByteArray? {
        val buffer = image.planes.firstOrNull()?.buffer ?: return null
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val rotation = image.imageInfo.rotationDegrees
        val matrix = Matrix().apply {
            if (rotation != 0) postRotate(rotation.toFloat())
            val scale = minOf(1f, 640f / maxOf(bmp.width, bmp.height).toFloat())
            postScale(scale, scale)
        }
        val finalBmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        val out = ByteArrayOutputStream()
        finalBmp.compress(Bitmap.CompressFormat.JPEG, 75, out)
        if (finalBmp !== bmp) finalBmp.recycle()
        bmp.recycle()
        return out.toByteArray()
    }
}
