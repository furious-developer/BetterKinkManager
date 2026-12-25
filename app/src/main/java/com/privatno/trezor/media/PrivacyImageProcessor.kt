package com.privatno.trezor.media

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.core.content.FileProvider
import com.privatno.trezor.security.SafeShareCleaner
import com.privatno.trezor.security.SessionKeyManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import kotlin.math.max
import kotlin.math.min

enum class CensorMode(val labelHr: String) {
    BLUR("Zamućenje"),
    PIXELATE("Pikselizacija"),
    SOLID_BLACK("Crna traka")
}

data class CensorStroke(
    val mode: CensorMode,
    val radiusFraction: Float,
    val points: List<Pair<Float, Float>>
)

enum class WatermarkStyle(val labelHr: String) {
    CORNER("Donji kut"),
    DIAGONAL_GRID("Dijagonalna mreža")
}

data class WatermarkConfig(
    val text: String = "",
    val opacity: Float = 0.35f,
    val style: WatermarkStyle = WatermarkStyle.DIAGONAL_GRID
)

/**
 * Normalizirani pravokutnik obrezivanja (0f..1f).
 */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun isFull(): Boolean = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f
}

data class ToneAdjustments(
    val brightness: Float = 0f, // -0.35f .. +0.35f
    val contrast: Float = 1f,   // 0.6f .. 1.6f
    val saturation: Float = 1f  // 0f .. 1.6f
) {
    fun isDefault(): Boolean =
        kotlin.math.abs(brightness) < 0.01f &&
            kotlin.math.abs(contrast - 1f) < 0.01f &&
            kotlin.math.abs(saturation - 1f) < 0.01f
}

data class PrivacyEditSpec(
    val rotationDegrees: Int = 0,
    val crop: CropRect = CropRect(),
    val tone: ToneAdjustments = ToneAdjustments(),
    val strokes: List<CensorStroke> = emptyList(),
    val watermark: WatermarkConfig = WatermarkConfig()
)

object PrivacyImageProcessor {

    private val random = SecureRandom()

    fun decodeForEditor(sourceBytes: ByteArray, maxDimension: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
        val maxSide = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxSide / sample > maxDimension) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, opts)
    }

    /**
     * Primjenjuje rotaciju, obrezivanje (Crop), podešavanje svjetline/kontrasta/zasićenja,
     * cenzuru prstom (blur / pikselizacija / crna traka) i vodeni žig.
     */
    fun renderProcessedBitmap(sourceBytes: ByteArray, spec: PrivacyEditSpec): Bitmap? {
        val decoded = decodeForEditor(sourceBytes, maxDimension = 2400) ?: return null
        val rotated = if (spec.rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(spec.rotationDegrees.toFloat()) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (r !== decoded) decoded.recycle()
            r
        } else {
            decoded
        }

        // Crop
        val cropped = if (!spec.crop.isFull()) {
            val x = (spec.crop.left.coerceIn(0f, 0.9f) * rotated.width).toInt()
            val y = (spec.crop.top.coerceIn(0f, 0.9f) * rotated.height).toInt()
            val rightPx = (spec.crop.right.coerceIn(spec.crop.left + 0.08f, 1f) * rotated.width).toInt()
            val bottomPx = (spec.crop.bottom.coerceIn(spec.crop.top + 0.08f, 1f) * rotated.height).toInt()
            val cw = (rightPx - x).coerceAtLeast(16).coerceAtMost(rotated.width - x)
            val ch = (bottomPx - y).coerceAtLeast(16).coerceAtMost(rotated.height - y)
            val c = Bitmap.createBitmap(rotated, x, y, cw, ch)
            if (c !== rotated) rotated.recycle()
            c
        } else {
            rotated
        }

        // Svjetlina, kontrast i zasićenje
        val result = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!spec.tone.isDefault()) {
            val satMatrix = ColorMatrix().apply { setSaturation(spec.tone.saturation) }
            val c = spec.tone.contrast
            val t = (-0.5f * c + 0.5f + spec.tone.brightness) * 255f
            val contrastBright = ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            satMatrix.postConcat(contrastBright)
            basePaint.colorFilter = ColorMatrixColorFilter(satMatrix)
        }
        canvas.drawBitmap(cropped, 0f, 0f, basePaint)
        cropped.recycle()

        val w = result.width.toFloat()
        val h = result.height.toFloat()
        val baseDim = min(w, h)

        val needsBlur = spec.strokes.any { it.mode == CensorMode.BLUR }
        val needsPixelate = spec.strokes.any { it.mode == CensorMode.PIXELATE }

        val blurredCopy = if (needsBlur) createSoftBlurredCopy(result) else null
        val pixelatedCopy = if (needsPixelate) createPixelatedCopy(result) else null

        try {
            for (stroke in spec.strokes) {
                if (stroke.points.isEmpty()) continue
                val strokeWidthPx = (stroke.radiusFraction * baseDim * 2f).coerceIn(12f, baseDim * 0.45f)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = strokeWidthPx
                    when (stroke.mode) {
                        CensorMode.SOLID_BLACK -> color = Color.rgb(12, 13, 16)
                        CensorMode.BLUR -> {
                            shader = blurredCopy?.let {
                                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                            }
                        }
                        CensorMode.PIXELATE -> {
                            shader = pixelatedCopy?.let {
                                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                            }
                        }
                    }
                }

                if (stroke.points.size == 1) {
                    val (nx, ny) = stroke.points[0]
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(nx * w, ny * h, strokeWidthPx / 2f, paint)
                } else {
                    val path = Path()
                    val (sx, sy) = stroke.points[0]
                    path.moveTo(sx * w, sy * h)
                    for (i in 1 until stroke.points.size) {
                        val (px, py) = stroke.points[i]
                        path.lineTo(px * w, py * h)
                    }
                    canvas.drawPath(path, paint)
                }
            }
        } finally {
            blurredCopy?.recycle()
            pixelatedCopy?.recycle()
        }

        val wmText = spec.watermark.text.trim()
        if (wmText.isNotEmpty()) {
            drawWatermark(canvas, w, h, spec.watermark.copy(text = wmText))
        }

        return result
    }

    fun encodeCleanJpeg(bitmap: Bitmap, quality: Int = 92): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    fun stripMetadataOnly(sourceBytes: ByteArray): ByteArray? {
        val bmp = decodeForEditor(sourceBytes, maxDimension = 3200) ?: return null
        return try {
            encodeCleanJpeg(bmp, quality = 93)
        } finally {
            bmp.recycle()
        }
    }

    fun createSafeShareChooserIntent(
        context: Context,
        cleanJpegBytes: ByteArray,
        sessionManager: SessionKeyManager
    ): Intent {
        SafeShareCleaner.cleanOldSafeShareFiles(context, maxAgeMs = 120_000L)
        val dir = SafeShareCleaner.safeShareDir(context)
        val randNum = 100_000 + random.nextInt(899_999)
        val outFile = File(dir, "IMG_$randNum.jpg")
        outFile.writeBytes(cleanJpegBytes)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.safeshare",
            outFile
        )
        sessionManager.markShareGraceWindow(120_000L)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Safe Share (bez EXIF metapodataka)")
    }

    private fun drawWatermark(canvas: Canvas, w: Float, h: Float, config: WatermarkConfig) {
        val alpha = (config.opacity.coerceIn(0.08f, 0.85f) * 255).toInt()
        val textSize = (min(w, h) * 0.045f).coerceIn(22f, 76f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, 240, 244, 248)
            this.textSize = textSize
            isFakeBoldText = true
            setShadowLayer(4f, 1.5f, 1.5f, Color.argb((alpha * 0.8f).toInt(), 0, 0, 0))
        }

        when (config.style) {
            WatermarkStyle.CORNER -> {
                val tw = fillPaint.measureText(config.text)
                val pad = textSize * 0.9f
                canvas.drawText(config.text, w - tw - pad, h - pad, fillPaint)
            }
            WatermarkStyle.DIAGONAL_GRID -> {
                canvas.save()
                canvas.rotate(-28f, w / 2f, h / 2f)
                val tw = fillPaint.measureText(config.text)
                val stepX = max(tw + textSize * 2.4f, w * 0.34f)
                val stepY = max(textSize * 3.6f, h * 0.22f)
                var y = -h * 0.4f
                var row = 0
                while (y < h * 1.4f) {
                    var x = -w * 0.4f + if (row % 2 == 1) stepX * 0.5f else 0f
                    while (x < w * 1.4f) {
                        canvas.drawText(config.text, x, y, fillPaint)
                        x += stepX
                    }
                    y += stepY
                    row++
                }
                canvas.restore()
            }
        }
    }

    private fun createPixelatedCopy(src: Bitmap): Bitmap {
        val blockW = (src.width / 28).coerceAtLeast(12)
        val blockH = (src.height / 28).coerceAtLeast(12)
        val tiny = Bitmap.createScaledBitmap(src, blockW, blockH, false)
        val pix = Bitmap.createScaledBitmap(tiny, src.width, src.height, false)
        tiny.recycle()
        return pix
    }

    private fun createSoftBlurredCopy(src: Bitmap): Bitmap {
        val smallW = (src.width / 16).coerceAtLeast(16)
        val smallH = (src.height / 16).coerceAtLeast(16)
        val tiny = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val blurSmall = boxBlur(tiny, radius = 3)
        tiny.recycle()
        val up = Bitmap.createScaledBitmap(blurSmall, src.width, src.height, true)
        blurSmall.recycle()
        return up
    }

    private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val input = IntArray(w * h)
        val temp = IntArray(w * h)
        val output = IntArray(w * h)
        src.getPixels(input, 0, w, 0, 0, w, h)

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0; var cnt = 0
                for (dx in -radius..radius) {
                    val nx = (x + dx).coerceIn(0, w - 1)
                    val px = input[row + nx]
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                    cnt++
                }
                temp[row + x] = (0xFF shl 24) or ((r / cnt) shl 16) or ((g / cnt) shl 8) or (b / cnt)
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var r = 0; var g = 0; var b = 0; var cnt = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    val px = temp[ny * w + x]
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                    cnt++
                }
                output[y * w + x] = (0xFF shl 24) or ((r / cnt) shl 16) or ((g / cnt) shl 8) or (b / cnt)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, w, 0, 0, w, h)
        }
    }
}
