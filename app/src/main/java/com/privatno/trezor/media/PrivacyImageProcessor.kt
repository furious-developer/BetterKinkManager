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
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.FaceDetector
import android.graphics.PointF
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

enum class CensorShapeType(val labelHr: String) {
    RECT("Pravokutnik"),
    OVAL("Elipsa"),
    EYE_BAR("Traka za oči")
}

data class CensorStroke(
    val mode: CensorMode,
    val radiusFraction: Float,
    val points: List<Pair<Float, Float>>
)

data class CensorShape(
    val shapeType: CensorShapeType,
    val mode: CensorMode,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class PhotoFilter(val labelHr: String) {
    NONE("Original"),
    NOIR_BW("Noir B&W"),
    WARM_LOW_LIGHT("Low-Light"),
    SOFT_GLOW("Soft Glow"),
    VIGNETTE("Vinjeta")
}

enum class WatermarkStyle(val labelHr: String) {
    CORNER("Donji kut"),
    DIAGONAL_GRID("Dijagonalna mreža")
}

data class WatermarkConfig(
    val text: String = "",
    val opacity: Float = 0.35f,
    val style: WatermarkStyle = WatermarkStyle.DIAGONAL_GRID
)

data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun isFull(): Boolean = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f
}

data class ToneAdjustments(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f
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
    val filter: PhotoFilter = PhotoFilter.NONE,
    val teaseBlurPercent: Float = 0f, // 0f..1f (#6)
    val strokes: List<CensorStroke> = emptyList(),
    val shapes: List<CensorShape> = emptyList(), // #30
    val watermark: WatermarkConfig = WatermarkConfig()
)

enum class CollageLayout(val labelHr: String) {
    HORIZONTAL_2("2×1"),
    VERTICAL_2("1×2"),
    GRID_2X2("2×2")
}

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
     * #51 100% offline prepoznavanje lica pomoću ugrađenog Android FaceDetector API-ja (0 MB dodataka).
     * Vraća normalizirane CensorShape oblike preko svakog pronađenog lica ili očiju.
     */
    fun detectFaceCensorShapes(
        sourceBytes: ByteArray,
        rotationDegrees: Int,
        crop: CropRect,
        mode: CensorMode,
        shapeType: CensorShapeType = CensorShapeType.OVAL
    ): List<CensorShape> {
        val decoded = decodeForEditor(sourceBytes, maxDimension = 1000) ?: return emptyList()
        val rotated = if (rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        val cropped = if (!crop.isFull()) {
            val x = (crop.left.coerceIn(0f, 0.9f) * rotated.width).toInt()
            val y = (crop.top.coerceIn(0f, 0.9f) * rotated.height).toInt()
            val cw = ((crop.right * rotated.width).toInt() - x).coerceAtLeast(16).coerceAtMost(rotated.width - x)
            val ch = ((crop.bottom * rotated.height).toInt() - y).coerceAtLeast(16).coerceAtMost(rotated.height - y)
            Bitmap.createBitmap(rotated, x, y, cw, ch).also { if (it !== rotated) rotated.recycle() }
        } else rotated

        // FaceDetector zahtijeva parnu širinu i RGB_565 format
        val evenW = (cropped.width and 1.inv()).coerceAtLeast(2)
        val h = cropped.height.coerceAtLeast(2)
        val rgb565 = Bitmap.createBitmap(evenW, h, Bitmap.Config.RGB_565)
        Canvas(rgb565).drawBitmap(cropped, 0f, 0f, null)
        cropped.recycle()

        val detector = FaceDetector(evenW, h, 8)
        val faces = arrayOfNulls<FaceDetector.Face>(8)
        val found = detector.findFaces(rgb565, faces)
        rgb565.recycle()

        val result = mutableListOf<CensorShape>()
        val mid = PointF()
        for (i in 0 until found) {
            val f = faces[i] ?: continue
            f.getMidPoint(mid)
            val eyeDist = f.eyesDistance().coerceAtLeast(evenW * 0.04f)
            if (shapeType == CensorShapeType.EYE_BAR) {
                val l = ((mid.x - eyeDist * 1.25f) / evenW).coerceIn(0f, 1f)
                val r = ((mid.x + eyeDist * 1.25f) / evenW).coerceIn(0f, 1f)
                val t = ((mid.y - eyeDist * 0.42f) / h).coerceIn(0f, 1f)
                val b = ((mid.y + eyeDist * 0.42f) / h).coerceIn(0f, 1f)
                result.add(CensorShape(CensorShapeType.EYE_BAR, CensorMode.SOLID_BLACK, l, t, r, b))
            } else {
                val l = ((mid.x - eyeDist * 1.35f) / evenW).coerceIn(0f, 1f)
                val r = ((mid.x + eyeDist * 1.35f) / evenW).coerceIn(0f, 1f)
                val t = ((mid.y - eyeDist * 1.45f) / h).coerceIn(0f, 1f)
                val b = ((mid.y + eyeDist * 1.85f) / h).coerceIn(0f, 1f)
                result.add(CensorShape(shapeType, mode, l, t, r, b))
            }
        }
        return result
    }

    /**
     * Privacy Studio v3 render pipeline:
     * Rotacija -> Crop -> Tonovi + Estetski filter (#31) -> Progresivni Tease Blur (#6)
     * -> Kist cenzura -> Oblici cenzure (#30) -> Vodeni žig / Micro-ID (#35).
     */
    fun renderProcessedBitmap(sourceBytes: ByteArray, spec: PrivacyEditSpec): Bitmap? {
        val decoded = decodeForEditor(sourceBytes, maxDimension = 2400) ?: return null
        val rotated = if (spec.rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(spec.rotationDegrees.toFloat()) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (r !== decoded) decoded.recycle()
            r
        } else decoded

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
        } else rotated

        var result = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val baseCanvas = Canvas(result)
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        val combinedMatrix = ColorMatrix()
        if (!spec.tone.isDefault()) {
            val satM = ColorMatrix().apply { setSaturation(spec.tone.saturation) }
            val c = spec.tone.contrast
            val t = (-0.5f * c + 0.5f + spec.tone.brightness) * 255f
            satM.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            combinedMatrix.postConcat(satM)
        }

        // #31 1-tap Estetski filteri
        when (spec.filter) {
            PhotoFilter.NONE -> Unit
            PhotoFilter.NOIR_BW -> {
                val bw = ColorMatrix().apply { setSaturation(0f) }
                bw.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.25f, 0f, 0f, 0f, -24f,
                            0f, 1.25f, 0f, 0f, -24f,
                            0f, 0f, 1.25f, 0f, -24f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
                combinedMatrix.postConcat(bw)
            }
            PhotoFilter.WARM_LOW_LIGHT -> {
                combinedMatrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, 0f, 0f, 0f, 16f,
                            0f, 1.08f, 0f, 0f, 10f,
                            0f, 0f, 0.94f, 0f, 4f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilter.SOFT_GLOW -> {
                combinedMatrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.06f, 0f, 0f, 0f, 10f,
                            0f, 1.04f, 0f, 0f, 8f,
                            0f, 0f, 1.02f, 0f, 6f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilter.VIGNETTE -> Unit
        }

        if (!spec.tone.isDefault() || spec.filter != PhotoFilter.NONE) {
            basePaint.colorFilter = ColorMatrixColorFilter(combinedMatrix)
        }
        baseCanvas.drawBitmap(cropped, 0f, 0f, basePaint)
        cropped.recycle()

        // Soft Glow overlay
        if (spec.filter == PhotoFilter.SOFT_GLOW) {
            val soft = createSoftBlurredCopy(result, divisor = 12, radius = 2)
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = 82 }
            baseCanvas.drawBitmap(soft, 0f, 0f, glowPaint)
            soft.recycle()
        }

        // Vinjeta (i za Noir i za Vinjeta filter)
        if (spec.filter == PhotoFilter.VIGNETTE || spec.filter == PhotoFilter.NOIR_BW) {
            val cx = result.width / 2f
            val cy = result.height / 2f
            val rad = max(cx, cy) * 1.18f
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx, cy, rad,
                    intArrayOf(Color.TRANSPARENT, Color.argb(40, 0, 0, 0), Color.argb(185, 0, 0, 0)),
                    floatArrayOf(0.45f, 0.78f, 1.0f),
                    Shader.TileMode.CLAMP
                )
            }
            baseCanvas.drawRect(0f, 0f, result.width.toFloat(), result.height.toFloat(), vigPaint)
        }

        // #6 Progresivni Tease Blur (globalno zamućenje cijele slike)
        if (spec.teaseBlurPercent > 0.02f) {
            val p = spec.teaseBlurPercent.coerceIn(0f, 1f)
            val div = (4 + (p * 26f)).toInt().coerceIn(4, 30)
            val rad = (1 + (p * 4f)).toInt().coerceIn(1, 5)
            val blurredFull = createSoftBlurredCopy(result, divisor = div, radius = rad)
            result.recycle()
            result = blurredFull
        }

        val canvas = Canvas(result)
        val w = result.width.toFloat()
        val h = result.height.toFloat()
        val baseDim = min(w, h)

        val needsBlur = spec.strokes.any { it.mode == CensorMode.BLUR } || spec.shapes.any { it.mode == CensorMode.BLUR }
        val needsPixelate = spec.strokes.any { it.mode == CensorMode.PIXELATE } || spec.shapes.any { it.mode == CensorMode.PIXELATE }

        val blurredCopy = if (needsBlur) createSoftBlurredCopy(result) else null
        val pixelatedCopy = if (needsPixelate) createPixelatedCopy(result) else null

        try {
            // Kist potezi
            for (stroke in spec.strokes) {
                if (stroke.points.isEmpty()) continue
                val strokeWidthPx = (stroke.radiusFraction * baseDim * 2f).coerceIn(12f, baseDim * 0.45f)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = strokeWidthPx
                    applyCensorStyle(stroke.mode, blurredCopy, pixelatedCopy)
                }
                if (stroke.points.size == 1) {
                    val (nx, ny) = stroke.points[0]
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(nx * w, ny * h, strokeWidthPx / 2f, paint)
                } else {
                    val path = Path().apply {
                        moveTo(stroke.points[0].first * w, stroke.points[0].second * h)
                        for (i in 1 until stroke.points.size) lineTo(stroke.points[i].first * w, stroke.points[i].second * h)
                    }
                    canvas.drawPath(path, paint)
                }
            }

            // #30 Geometrijski oblici cenzure (Pravokutnik, Elipsa, Traka za oči)
            for (shape in spec.shapes) {
                val rect = RectF(
                    min(shape.left, shape.right) * w,
                    min(shape.top, shape.bottom) * h,
                    max(shape.left, shape.right) * w,
                    max(shape.top, shape.bottom) * h
                )
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    val effectiveMode = if (shape.shapeType == CensorShapeType.EYE_BAR) CensorMode.SOLID_BLACK else shape.mode
                    applyCensorStyle(effectiveMode, blurredCopy, pixelatedCopy)
                }
                when (shape.shapeType) {
                    CensorShapeType.RECT -> canvas.drawRect(rect, paint)
                    CensorShapeType.OVAL -> canvas.drawOval(rect, paint)
                    CensorShapeType.EYE_BAR -> {
                        val barH = max(rect.height(), baseDim * 0.08f)
                        val cy = rect.centerY()
                        canvas.drawRoundRect(
                            RectF(rect.left, cy - barH / 2f, rect.right, cy + barH / 2f),
                            6f, 6f, paint
                        )
                    }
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

    /**
     * #32 Kolaž / Tease Grid kreator (2×1, 1×2, 2×2) bez EXIF metapodataka.
     */
    fun renderCollageBitmap(
        imagesBytes: List<ByteArray>,
        layout: CollageLayout,
        spacingPx: Int = 14,
        watermark: WatermarkConfig = WatermarkConfig(),
        outputSize: Int = 1440
    ): Bitmap? {
        val bitmaps = imagesBytes.mapNotNull { decodeForEditor(it, maxDimension = 1200) }
        if (bitmaps.isEmpty()) return null

        val outW = outputSize
        val outH = when (layout) {
            CollageLayout.HORIZONTAL_2 -> (outputSize * 0.65f).toInt()
            CollageLayout.VERTICAL_2 -> (outputSize * 1.35f).toInt()
            CollageLayout.GRID_2X2 -> outputSize
        }

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(13, 14, 16))

        val pad = spacingPx.coerceIn(0, 48)
        val slots: List<RectF> = when (layout) {
            CollageLayout.HORIZONTAL_2 -> {
                val cellW = (outW - pad * 3) / 2f
                val cellH = (outH - pad * 2).toFloat()
                listOf(
                    RectF(pad.toFloat(), pad.toFloat(), pad + cellW, pad + cellH),
                    RectF(pad * 2 + cellW, pad.toFloat(), pad * 2 + cellW * 2, pad + cellH)
                )
            }
            CollageLayout.VERTICAL_2 -> {
                val cellW = (outW - pad * 2).toFloat()
                val cellH = (outH - pad * 3) / 2f
                listOf(
                    RectF(pad.toFloat(), pad.toFloat(), pad + cellW, pad + cellH),
                    RectF(pad.toFloat(), pad * 2 + cellH, pad + cellW, pad * 2 + cellH * 2)
                )
            }
            CollageLayout.GRID_2X2 -> {
                val cellW = (outW - pad * 3) / 2f
                val cellH = (outH - pad * 3) / 2f
                listOf(
                    RectF(pad.toFloat(), pad.toFloat(), pad + cellW, pad + cellH),
                    RectF(pad * 2 + cellW, pad.toFloat(), pad * 2 + cellW * 2, pad + cellH),
                    RectF(pad.toFloat(), pad * 2 + cellH, pad + cellW, pad * 2 + cellH * 2),
                    RectF(pad * 2 + cellW, pad * 2 + cellH, pad * 2 + cellW * 2, pad * 2 + cellH * 2)
                )
            }
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        slots.forEachIndexed { idx, dst ->
            val srcBmp = bitmaps[idx % bitmaps.size]
            drawCenterCrop(canvas, srcBmp, dst, paint)
        }
        bitmaps.forEach { it.recycle() }

        if (watermark.text.isNotBlank()) {
            drawWatermark(canvas, outW.toFloat(), outH.toFloat(), watermark)
        }
        return out
    }

    private fun drawCenterCrop(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val dstAspect = dst.width() / dst.height().coerceAtLeast(1f)
        val srcAspect = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
        val srcRect = if (srcAspect > dstAspect) {
            val targetW = (src.height * dstAspect).toInt()
            val left = (src.width - targetW) / 2
            Rect(left, 0, left + targetW, src.height)
        } else {
            val targetH = (src.width / dstAspect).toInt()
            val top = (src.height - targetH) / 2
            Rect(0, top, src.width, top + targetH)
        }
        canvas.drawBitmap(src, srcRect, dst, paint)
    }

    private fun Paint.applyCensorStyle(mode: CensorMode, blurredCopy: Bitmap?, pixelatedCopy: Bitmap?) {
        when (mode) {
            CensorMode.SOLID_BLACK -> color = Color.rgb(12, 13, 16)
            CensorMode.BLUR -> shader = blurredCopy?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            CensorMode.PIXELATE -> shader = pixelatedCopy?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        }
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

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.safeshare", outFile)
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
        val textSize = (min(w, h) * 0.042f).coerceIn(22f, 72f)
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

    private fun createSoftBlurredCopy(src: Bitmap, divisor: Int = 16, radius: Int = 3): Bitmap {
        val smallW = (src.width / divisor).coerceAtLeast(16)
        val smallH = (src.height / divisor).coerceAtLeast(16)
        val tiny = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val blurSmall = boxBlur(tiny, radius = radius)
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
                    r += (px shr 16) and 0xFF; g += (px shr 8) and 0xFF; b += px and 0xFF; cnt++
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
                    r += (px shr 16) and 0xFF; g += (px shr 8) and 0xFF; b += px and 0xFF; cnt++
                }
                output[y * w + x] = (0xFF shl 24) or ((r / cnt) shl 16) or ((g / cnt) shl 8) or (b / cnt)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, w, 0, 0, w, h)
        }
    }
}
