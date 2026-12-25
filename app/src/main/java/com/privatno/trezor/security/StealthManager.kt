package com.privatno.trezor.security

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.Window
import android.view.WindowManager
import java.io.File

object StealthManager {
    fun applyLauncherIdentity(context: Context, target: LauncherIdentity) {
        val pm = context.packageManager
        val pkg = context.packageName
        LauncherIdentity.entries.forEach { identity ->
            val component = ComponentName(pkg, "$pkg${identity.aliasSuffix}")
            val desiredState = if (identity == target) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(component) != desiredState) {
                pm.setComponentEnabledSetting(
                    component,
                    desiredState,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    fun applyWindowSecurity(window: Window, secureEnabled: Boolean) {
        if (secureEnabled) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

object SafeShareCleaner {
    fun safeShareDir(context: Context): File = File(context.cacheDir, "safe_share").apply { mkdirs() }
    fun camTempDir(context: Context): File = File(context.cacheDir, "cam_tmp").apply {
        mkdirs()
        val nomedia = File(this, ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
    }
    fun audioTempDir(context: Context): File = File(context.cacheDir, "audio_tmp").apply {
        mkdirs()
        val nomedia = File(this, ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
    }

    fun cleanAllTransientCaches(context: Context, shred: Boolean = true) {
        safeShareDir(context).listFiles()?.forEach { SecureFileShredder.shredAndDelete(it, shred) }
        camTempDir(context).listFiles()?.filter { it.name != ".nomedia" }?.forEach { SecureFileShredder.shredAndDelete(it, shred) }
        audioTempDir(context).listFiles()?.filter { it.name != ".nomedia" }?.forEach { SecureFileShredder.shredAndDelete(it, shred) }
    }

    fun cleanOldSafeShareFiles(context: Context, maxAgeMs: Long = 300_000L, shred: Boolean = true) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        safeShareDir(context).listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) SecureFileShredder.shredAndDelete(file, shred)
        }
    }
}
