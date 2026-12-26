package com.privatno.trezor.data

import com.privatno.trezor.media.CropRect
import com.privatno.trezor.media.PhotoFilter

/**
 * Pure-Kotlin v5.0 pomoćne funkcije (100% unit-testabilne):
 * - #16 Sexting Smart varijable ({ime})
 * - #3 Provjera isteka stavki u Košu za smeće
 * - #17 Privacy Studio 1-tap Preseti (Telegram / Reddit / Tease / Original)
 */
object VaultV5Helpers {

    /**
     * Zamjenjuje `{ime}` (case-insensitive) stvarnim imenom partnera ako je odabran,
     * ili urednim neutralnim tekstom ako partner nije odabran.
     */
    fun resolveSextingVariables(template: String, partnerName: String?): String {
        val cleanName = partnerName?.trim().orEmpty()
        val replacement = if (cleanName.isNotEmpty()) cleanName else "ljubavi"
        return template.replace(Regex("\\{\\s*ime\\s*\\}", RegexOption.IGNORE_CASE), replacement)
    }

    fun isTrashExpired(deletedAtMs: Long, nowMs: Long, retentionDays: Int = 30): Boolean {
        if (deletedAtMs <= 0L) return false
        val maxAgeMs = retentionDays.coerceAtLeast(1).toLong() * 24L * 60L * 60L * 1000L
        return (nowMs - deletedAtMs) >= maxAgeMs
    }

    fun daysLeftInTrash(deletedAtMs: Long, nowMs: Long, retentionDays: Int = 30): Int {
        val maxAgeMs = retentionDays.coerceAtLeast(1).toLong() * 24L * 60L * 60L * 1000L
        val remaining = (deletedAtMs + maxAgeMs - nowMs).coerceAtLeast(0L)
        return ((remaining + 86_399_999L) / 86_400_000L).toInt()
    }

    fun shouldShowBackupReminder(
        lastBackupTimestampMs: Long,
        mediaCount: Int,
        nowMs: Long = System.currentTimeMillis(),
        intervalDays: Int = 30
    ): Boolean {
        if (mediaCount < 5) return false
        if (lastBackupTimestampMs <= 0L) return true
        val thresholdMs = intervalDays.toLong() * 24L * 60L * 60L * 1000L
        return (nowMs - lastBackupTimestampMs) >= thresholdMs
    }
}

enum class PrivacyPreset(
    val labelHr: String,
    val descriptionHr: String,
    val filter: PhotoFilter,
    val teaseBlurPercent: Float,
    val autoDetectFaces: Boolean,
    val squareCrop: Boolean,
    val suggestWatermark: Boolean
) {
    TELEGRAM(
        labelHr = "Telegram",
        descriptionHr = "Low-Light + Auto-Hide lica + vodeni žig",
        filter = PhotoFilter.WARM_LOW_LIGHT,
        teaseBlurPercent = 0f,
        autoDetectFaces = true,
        squareCrop = false,
        suggestWatermark = true
    ),
    REDDIT(
        labelHr = "Reddit",
        descriptionHr = "Auto-Hide lica + 1:1 kvadrat + bez EXIF-a",
        filter = PhotoFilter.NONE,
        teaseBlurPercent = 0f,
        autoDetectFaces = true,
        squareCrop = true,
        suggestWatermark = false
    ),
    TEASE(
        labelHr = "Tease",
        descriptionHr = "Noir B&W + 60% Tease Blur",
        filter = PhotoFilter.NOIR_BW,
        teaseBlurPercent = 0.60f,
        autoDetectFaces = false,
        squareCrop = false,
        suggestWatermark = false
    ),
    ORIGINAL(
        labelHr = "Reset",
        descriptionHr = "Vrati izvorne postavke",
        filter = PhotoFilter.NONE,
        teaseBlurPercent = 0f,
        autoDetectFaces = false,
        squareCrop = false,
        suggestWatermark = false
    );

    fun cropFor(width: Int, height: Int): CropRect {
        if (!squareCrop || width <= 0 || height <= 0) return CropRect()
        return if (width > height) {
            val frac = height.toFloat() / width.toFloat()
            val pad = (1f - frac) / 2f
            CropRect(left = pad, top = 0f, right = 1f - pad, bottom = 1f)
        } else {
            val frac = width.toFloat() / height.toFloat()
            val pad = (1f - frac) / 2f
            CropRect(left = 0f, top = pad, right = 1f, bottom = 1f - pad)
        }
    }
}
