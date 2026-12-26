package com.privatno.trezor

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.ImageLoader
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultTransferManager
import com.privatno.trezor.media.createSecureImageLoader
import com.privatno.trezor.security.IntruderManager
import com.privatno.trezor.security.SafeShareCleaner
import com.privatno.trezor.security.SessionKeyManager
import com.privatno.trezor.security.VaultSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VaultApp : Application() {

    lateinit var sessionManager: SessionKeyManager
        private set

    lateinit var intruderManager: IntruderManager
        private set

    lateinit var repository: VaultRepository
        private set

    lateinit var transferManager: VaultTransferManager
        private set

    lateinit var secureImageLoader: ImageLoader
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingAutoLockRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        SafeShareCleaner.cleanAllTransientCaches(this)

        sessionManager = SessionKeyManager(this)
        intruderManager = IntruderManager(this)
        repository = VaultRepository(this, sessionManager, intruderManager)
        transferManager = VaultTransferManager(appScope, repository)
        secureImageLoader = createSecureImageLoader(this, repository)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (sessionManager.sessionState.value !is VaultSessionState.Unlocked) return
                // Ako korisnik upravo dijeli, bira datoteke, traje dugi uvoz/backup ili pozadinski audio, ne zaključavaj
                if (sessionManager.isWithinShareGraceWindow() ||
                    sessionManager.isProtectedWorkActive() ||
                    sessionManager.isBackgroundAudioProtected()
                ) return

                val timeoutSec = sessionManager.settings.value.autoLockSeconds
                cancelPendingAutoLock()
                if (timeoutSec <= 0) {
                    lockVaultImmediately()
                } else {
                    val r = Runnable { lockVaultImmediately() }
                    pendingAutoLockRunnable = r
                    mainHandler.postDelayed(r, timeoutSec * 1000L)
                }
            }

            override fun onStart(owner: LifecycleOwner) {
                cancelPendingAutoLock()
                SafeShareCleaner.cleanOldSafeShareFiles(this@VaultApp, maxAgeMs = 180_000L)
            }
        })
    }

    fun onVaultUnlocked() {
        repository.openForActiveSession()
        // #3 Automatsko čišćenje isteklih stavki iz Koša za smeće (>30 dana) pri otključavanju
        appScope.launch {
            runCatching { repository.maintenance.purgeExpiredTrash() }
        }
    }

    fun lockVaultImmediately() {
        cancelPendingAutoLock()
        transferManager.cancelActiveTransfer()
        sessionManager.setBackgroundMediaPlaying(false)
        repository.closeSession()
        secureImageLoader.memoryCache?.clear()
        sessionManager.lock()
        SafeShareCleaner.cleanOldSafeShareFiles(this, maxAgeMs = 30_000L)
    }

    private fun cancelPendingAutoLock() {
        pendingAutoLockRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoLockRunnable = null
    }
}
