package com.privatno.trezor.ui.theme

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VaultColors {
    val BgPrimary = Color(0xFF0D0E10)
    val Surface = Color(0xFF16181C)
    val SurfaceElevated = Color(0xFF1F2229)
    val SurfaceBorder = Color(0xFF2B2F3A)
    val TextPrimary = Color(0xFFE6E8EC)
    val TextSecondary = Color(0xFF8E95A2)
    val Accent = Color(0xFF94A3B8)
    val AccentBright = Color(0xFFCBD5E1)
    val Danger = Color(0xFFCF6679)
    val Success = Color(0xFF6FA88B)
    val Warning = Color(0xFFD4A373)
}

private val NeutralDarkColorScheme = darkColorScheme(
    primary = VaultColors.AccentBright,
    onPrimary = VaultColors.BgPrimary,
    primaryContainer = VaultColors.SurfaceElevated,
    onPrimaryContainer = VaultColors.TextPrimary,
    secondary = VaultColors.Accent,
    onSecondary = VaultColors.BgPrimary,
    secondaryContainer = VaultColors.SurfaceElevated,
    onSecondaryContainer = VaultColors.TextPrimary,
    background = VaultColors.BgPrimary,
    onBackground = VaultColors.TextPrimary,
    surface = VaultColors.Surface,
    onSurface = VaultColors.TextPrimary,
    surfaceVariant = VaultColors.SurfaceElevated,
    onSurfaceVariant = VaultColors.TextSecondary,
    outline = VaultColors.SurfaceBorder,
    error = VaultColors.Danger,
    onError = VaultColors.BgPrimary
)

private val VaultTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp)
)

@Composable
fun PrivatnoTrezorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NeutralDarkColorScheme,
        typography = VaultTypography,
        content = content
    )
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun formatDateTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("dd.MM.yyyy. HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private val clipboardHandler = Handler(Looper.getMainLooper())
private var pendingClipboardWipe: Runnable? = null

/**
 * Kopira osjetljiv tekst uz EXTRA_IS_SENSITIVE i zakazuje automatsko brisanje međuspremnika
 * nakon [autoWipeSeconds] sekundi (0 = isključeno).
 */
fun copySensitiveToClipboard(
    context: Context,
    label: String,
    text: String,
    autoWipeSeconds: Int = 30
) {
    val appCtx = context.applicationContext
    val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)

    pendingClipboardWipe?.let { clipboardHandler.removeCallbacks(it) }
    if (autoWipeSeconds > 0) {
        val wipeTask = Runnable {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cm.clearPrimaryClip()
                } else {
                    cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }
        pendingClipboardWipe = wipeTask
        clipboardHandler.postDelayed(wipeTask, autoWipeSeconds * 1000L)
    }
}
