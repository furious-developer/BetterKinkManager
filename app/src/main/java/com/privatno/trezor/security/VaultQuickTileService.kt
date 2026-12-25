package com.privatno.trezor.security

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.privatno.trezor.MainActivity
import com.privatno.trezor.VaultApp

/**
 * Neutralna Android Quick Settings pločica (#41):
 * - Ako je trezor otključan -> jednim tapom trenutno zaključava.
 * - Ako je zaključan -> otvara neutralni Kalkulator ekran.
 */
class VaultQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? VaultApp ?: return
        if (app.sessionManager.sessionState.value is VaultSessionState.Unlocked) {
            app.lockVaultImmediately()
            syncTileState()
        } else {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    4101,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val app = application as? VaultApp
        val unlocked = app?.sessionManager?.sessionState?.value is VaultSessionState.Unlocked
        tile.label = if (unlocked) "Zaključaj" else "Kalkulator"
        tile.state = if (unlocked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
