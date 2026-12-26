package com.privatno.trezor.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class VaultMode {
    REAL,
    DECOY
}

enum class LauncherIdentity(val aliasSuffix: String, val labelHr: String) {
    CALCULATOR(".LauncherCalculator", "Kalkulator"),
    NOTES(".LauncherNotes", "Bilješke"),
    VAULT(".LauncherVault", "Trezor")
}

sealed interface VaultSessionState {
    data object NeedsSetup : VaultSessionState
    data object Locked : VaultSessionState
    data class Unlocked(val mode: VaultMode) : VaultSessionState
}

enum class UnlockResult {
    REAL_UNLOCKED,
    DECOY_UNLOCKED,
    INVALID_PIN,
    WIPED_BY_AUTO_WIPE
}

data class VaultSettingsData(
    val stealthCalculatorEnabled: Boolean = true,
    val flagSecureEnabled: Boolean = true,
    val panicLockEnabled: Boolean = true,
    val shakeToLockEnabled: Boolean = false,
    val panicMinimizeToHome: Boolean = false,
    val biometricEnabled: Boolean = false,
    val intruderPhotoEnabled: Boolean = false,
    val hasDecoyPin: Boolean = false,
    val autoLockSeconds: Int = 30,
    val launcherIdentity: LauncherIdentity = LauncherIdentity.CALCULATOR,
    val autoWipeEnabled: Boolean = false,
    val autoWipeMaxAttempts: Int = 10,
    val clipboardAutoWipeSeconds: Int = 30,
    val muteStartVideos: Boolean = false,
    val secureShredEnabled: Boolean = true,
    val externalStorageTreeUri: String? = null,
    val importVideosToExternal: Boolean = false,
    // v4.0 postavke
    val fakeCrashLockEnabled: Boolean = false,
    val travelModeEnabled: Boolean = false,
    val videoSeekStepSeconds: Int = 10,
    val videoJumpToAction: Boolean = false,
    val lastBackupTimestampMs: Long = 0L,
    // v5.0 postavke
    val gridColumns: Int = 3,
    val backgroundAudioPlayback: Boolean = false,
    val trashRetentionDays: Int = 30,
    val hasAlbumPin: Boolean = false
)

/**
 * Upravlja životnim ciklusom ključeva u RAM-u, Real/Decoy trezorima, Auto-Wipe zaštitom i postavkama.
 */
class SessionKeyManager(private val context: Context) {

    private val metaFile = File(context.filesDir, "vault_meta.json")
    private val keystoreAlias = "com.privatno.trezor.bio.kek.v1"

    private val _sessionState = MutableStateFlow<VaultSessionState>(
        if (metaFile.exists()) VaultSessionState.Locked else VaultSessionState.NeedsSetup
    )
    val sessionState: StateFlow<VaultSessionState> = _sessionState.asStateFlow()

    private val _settings = MutableStateFlow(loadSettingsInternal())
    val settings: StateFlow<VaultSettingsData> = _settings.asStateFlow()

    @Volatile private var activeDek: ByteArray? = null
    @Volatile private var activeDbKey: ByteArray? = null
    @Volatile private var activeFilesKey: ByteArray? = null
    @Volatile private var activeRsaPrivateKey: ByteArray? = null
    @Volatile private var activeMode: VaultMode? = null
    @Volatile private var shareGraceUntilMs: Long = 0L
    private val activeProtectedWork = AtomicInteger(0)
    @Volatile private var backgroundMediaPlaying: Boolean = false

    fun setBackgroundMediaPlaying(playing: Boolean) {
        backgroundMediaPlaying = playing
    }

    fun isBackgroundAudioProtected(): Boolean =
        backgroundMediaPlaying && _settings.value.backgroundAudioPlayback

    fun isInitialized(): Boolean = metaFile.exists()
    fun currentMode(): VaultMode? = activeMode
    fun requireDbKey(): ByteArray = activeDbKey?.copyOf() ?: error("Trezor je zaključan")
    fun requireFilesKey(): ByteArray = activeFilesKey?.copyOf() ?: error("Trezor je zaključan")
    fun requireRsaPrivateKey(): ByteArray? = activeRsaPrivateKey?.copyOf()

    fun getIntruderPublicKey(): ByteArray? {
        if (!metaFile.exists()) return null
        return runCatching {
            val json = JSONObject(metaFile.readText())
            if (json.has("rsaPublicKey")) b64Decode(json.getString("rsaPublicKey")) else null
        }.getOrNull()
    }

    fun getMediaDir(): File {
        val dirName = when (activeMode) {
            VaultMode.REAL -> "files_real"
            VaultMode.DECOY -> "files_decoy"
            null -> error("Trezor je zaključan")
        }
        return File(context.filesDir, dirName).apply {
            mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    fun getDatabaseName(): String = when (activeMode) {
        VaultMode.REAL -> "real_vault.db"
        VaultMode.DECOY -> "decoy_vault.db"
        null -> error("Trezor je zaključan")
    }

    fun markShareGraceWindow(durationMs: Long = 120_000L) {
        val target = System.currentTimeMillis() + durationMs
        if (target > shareGraceUntilMs) shareGraceUntilMs = target
    }

    fun isWithinShareGraceWindow(): Boolean = System.currentTimeMillis() < shareGraceUntilMs

    fun beginProtectedWork() {
        activeProtectedWork.incrementAndGet()
    }

    fun endProtectedWork() {
        activeProtectedWork.updateAndGet { cur -> (cur - 1).coerceAtLeast(0) }
    }

    fun isProtectedWorkActive(): Boolean = activeProtectedWork.get() > 0

    @Synchronized
    fun setupInitialVault(
        pin: String,
        stealthCalculator: Boolean = true
    ) {
        require(pin.length in 4..12 && pin.all { it.isDigit() }) { "PIN mora imati 4 do 12 znamenki" }

        val dek = VaultCrypto.generateRandomBytes(VaultCrypto.KEY_SIZE_BYTES)
        val salt = VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)
        val kek = VaultCrypto.deriveKekFromPin(pin.toCharArray(), salt)

        val rsaPair = VaultCrypto.generateRsaKeyPair()
        val rsaPubBytes = rsaPair.public.encoded
        val rsaPrivBytes = rsaPair.private.encoded

        try {
            val wrappedDek = VaultCrypto.aesGcmEncrypt(kek, dek)
            val wrappedRsaPriv = VaultCrypto.aesGcmEncrypt(dek, rsaPrivBytes)

            val json = JSONObject().apply {
                put("version", 3)
                put("realSalt", b64Encode(salt))
                put("realWrappedDek", b64Encode(wrappedDek))
                // #14 Plausible deniability: uvijek zapiši nasumični decoy blok iste veličine da se izvana ne vidi postoji li Decoy PIN!
                put("decoySalt", b64Encode(VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)))
                put("decoyWrappedDek", b64Encode(VaultCrypto.generateRandomBytes(wrappedDek.size)))
                put("rsaPublicKey", b64Encode(rsaPubBytes))
                put("realWrappedRsaPriv", b64Encode(wrappedRsaPriv))
                put("stealthCalculatorEnabled", stealthCalculator)
                put("flagSecureEnabled", true)
                put("panicLockEnabled", true)
                put("biometricEnabled", false)
                put("intruderPhotoEnabled", false)
                put("autoLockSeconds", 30)
                put("launcherIdentity", LauncherIdentity.CALCULATOR.name)
                put("autoWipeEnabled", false)
                put("autoWipeMaxAttempts", 10)
                put("failedPinAttempts", 0)
                put("clipboardAutoWipeSeconds", 30)
            }
            writeMetaAtomic(json)
            activateSession(VaultMode.REAL, dek, rsaPrivBytes)
            _settings.value = loadSettingsInternal()
        } finally {
            VaultCrypto.wipe(kek)
        }
    }

    @Synchronized
    fun unlockWithPin(pin: String): UnlockResult {
        if (!metaFile.exists()) return UnlockResult.INVALID_PIN
        val json = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: return UnlockResult.INVALID_PIN
        val pinChars = pin.toCharArray()

        // 1. Pokušaj otključati PRAVI trezor
        if (json.has("realSalt") && json.has("realWrappedDek")) {
            val realSalt = b64Decode(json.getString("realSalt"))
            val realWrappedDek = b64Decode(json.getString("realWrappedDek"))
            val realKek = VaultCrypto.deriveKekFromPin(pinChars, realSalt)
            try {
                val dek = runCatching { VaultCrypto.aesGcmDecrypt(realKek, realWrappedDek) }.getOrNull()
                if (dek != null) {
                    if (json.optInt("failedPinAttempts", 0) != 0) {
                        json.put("failedPinAttempts", 0)
                        writeMetaAtomic(json)
                    }
                    val rsaPriv = if (json.has("realWrappedRsaPriv")) {
                        runCatching {
                            VaultCrypto.aesGcmDecrypt(dek, b64Decode(json.getString("realWrappedRsaPriv")))
                        }.getOrNull()
                    } else null
                    activateSession(VaultMode.REAL, dek, rsaPriv)
                    return UnlockResult.REAL_UNLOCKED
                }
            } finally {
                VaultCrypto.wipe(realKek)
            }
        }

        // 2. Pokušaj otključati DECOY trezor
        if (json.has("decoySalt") && json.has("decoyWrappedDek")) {
            val decoySalt = b64Decode(json.getString("decoySalt"))
            val decoyWrappedDek = b64Decode(json.getString("decoyWrappedDek"))
            val decoyKek = VaultCrypto.deriveKekFromPin(pinChars, decoySalt)
            try {
                val dekDecoy = runCatching { VaultCrypto.aesGcmDecrypt(decoyKek, decoyWrappedDek) }.getOrNull()
                if (dekDecoy != null) {
                    activateSession(VaultMode.DECOY, dekDecoy, null)
                    return UnlockResult.DECOY_UNLOCKED
                }
            } finally {
                VaultCrypto.wipe(decoyKek)
            }
        }

        // 3. Pogrešan PIN -> provjeri trajni brojač za opcionalni Auto-Wipe
        val autoWipeOn = json.optBoolean("autoWipeEnabled", false)
        if (autoWipeOn) {
            val maxAttempts = json.optInt("autoWipeMaxAttempts", 10).coerceIn(3, 50)
            val nextFailed = json.optInt("failedPinAttempts", 0) + 1
            if (nextFailed >= maxAttempts) {
                performEmergencyAutoWipe()
                return UnlockResult.WIPED_BY_AUTO_WIPE
            } else {
                json.put("failedPinAttempts", nextFailed)
                writeMetaAtomic(json)
            }
        }

        return UnlockResult.INVALID_PIN
    }

    /**
     * Kriptografsko samo-uništenje pravog trezora nakon previše pogrešnih pokušaja PIN-a.
     * Ako postoji Decoy trezor, Decoy ostaje netaknut dok je pravi trezor trajno izbrisan.
     */
    @Synchronized
    fun performEmergencyAutoWipe() {
        val shred = _settings.value.secureShredEnabled
        lock()
        context.deleteDatabase("real_vault.db")
        File(context.filesDir, "files_real").walkBottomUp().forEach { f ->
            if (f.isFile) SecureFileShredder.shredAndDelete(f, shred) else f.delete()
        }
        File(context.filesDir, "intruder_dropbox").walkBottomUp().forEach { f ->
            if (f.isFile) SecureFileShredder.shredAndDelete(f, shred) else f.delete()
        }
        SafeShareCleaner.cleanAllTransientCaches(context)
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(keystoreAlias)) ks.deleteEntry(keystoreAlias)
        }

        if (metaFile.exists()) {
            val json = runCatching { JSONObject(metaFile.readText()) }.getOrNull()
            val hasDecoy = json != null && json.has("decoySalt") && json.has("decoyWrappedDek")
            if (hasDecoy) {
                json!!.put("realSalt", b64Encode(VaultCrypto.generateRandomBytes(32)))
                json.put("realWrappedDek", b64Encode(VaultCrypto.generateRandomBytes(60)))
                json.remove("realWrappedRsaPriv")
                json.remove("bioIv")
                json.remove("bioWrappedDek")
                json.put("biometricEnabled", false)
                json.put("autoWipeEnabled", false)
                json.put("failedPinAttempts", 0)
                writeMetaAtomic(json)
                _settings.value = loadSettingsInternal()
                _sessionState.value = VaultSessionState.Locked
            } else {
                SecureFileShredder.shredAndDelete(metaFile, shred)
                _settings.value = VaultSettingsData()
                _sessionState.value = VaultSessionState.NeedsSetup
            }
        }
    }

    fun createBiometricEncryptCipher(): Cipher? {
        return runCatching {
            val secretKey = getOrCreateBiometricKey()
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, secretKey)
            }
        }.getOrNull()
    }

    fun createBiometricDecryptCipher(): Cipher? {
        if (!metaFile.exists()) return null
        return runCatching {
            val json = JSONObject(metaFile.readText())
            if (!json.optBoolean("biometricEnabled", false)) return null
            if (!json.has("bioIv") || !json.has("bioWrappedDek")) return null
            val iv = b64Decode(json.getString("bioIv"))
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val secretKey = keyStore.getKey(keystoreAlias, null) as? SecretKey ?: return null
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            }
        }.getOrNull()
    }

    @Synchronized
    fun completeEnableBiometric(authenticatedEncryptCipher: Cipher): Boolean {
        val dek = activeDek ?: return false
        if (activeMode != VaultMode.REAL) return false
        return runCatching {
            val wrapped = authenticatedEncryptCipher.doFinal(dek)
            val iv = authenticatedEncryptCipher.iv
            val json = JSONObject(metaFile.readText())
            json.put("biometricEnabled", true)
            json.put("bioIv", b64Encode(iv))
            json.put("bioWrappedDek", b64Encode(wrapped))
            writeMetaAtomic(json)
            _settings.value = loadSettingsInternal()
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun disableBiometric() {
        if (!metaFile.exists()) return
        val json = JSONObject(metaFile.readText())
        json.put("biometricEnabled", false)
        json.remove("bioIv")
        json.remove("bioWrappedDek")
        writeMetaAtomic(json)
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(keystoreAlias)) ks.deleteEntry(keystoreAlias)
        }
        _settings.value = loadSettingsInternal()
    }

    @Synchronized
    fun unlockWithBiometric(authenticatedDecryptCipher: Cipher): Boolean {
        if (!metaFile.exists()) return false
        return runCatching {
            val json = JSONObject(metaFile.readText())
            val wrapped = b64Decode(json.getString("bioWrappedDek"))
            val dek = authenticatedDecryptCipher.doFinal(wrapped)
            if (json.optInt("failedPinAttempts", 0) != 0) {
                json.put("failedPinAttempts", 0)
                writeMetaAtomic(json)
            }
            val rsaPriv = if (json.has("realWrappedRsaPriv")) {
                VaultCrypto.aesGcmDecrypt(dek, b64Decode(json.getString("realWrappedRsaPriv")))
            } else null
            activateSession(VaultMode.REAL, dek, rsaPriv)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun changePin(currentPin: String, newPin: String): Boolean {
        if (newPin.length !in 4..12 || !newPin.all { it.isDigit() }) return false
        if (!metaFile.exists()) return false
        val json = JSONObject(metaFile.readText())

        if (activeMode == VaultMode.REAL && json.has("decoySalt") && json.has("decoyWrappedDek")) {
            val decoyKek = VaultCrypto.deriveKekFromPin(newPin.toCharArray(), b64Decode(json.getString("decoySalt")))
            val collides = try {
                runCatching {
                    VaultCrypto.aesGcmDecrypt(decoyKek, b64Decode(json.getString("decoyWrappedDek")))
                }.isSuccess
            } finally {
                VaultCrypto.wipe(decoyKek)
            }
            if (collides) return false
        }

        val saltKey = if (activeMode == VaultMode.DECOY) "decoySalt" else "realSalt"
        val dekKey = if (activeMode == VaultMode.DECOY) "decoyWrappedDek" else "realWrappedDek"

        val oldSalt = b64Decode(json.getString(saltKey))
        val oldWrapped = b64Decode(json.getString(dekKey))
        val oldKek = VaultCrypto.deriveKekFromPin(currentPin.toCharArray(), oldSalt)
        val dek = try {
            runCatching { VaultCrypto.aesGcmDecrypt(oldKek, oldWrapped) }.getOrNull()
        } finally {
            VaultCrypto.wipe(oldKek)
        } ?: return false

        val newSalt = VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)
        val newKek = VaultCrypto.deriveKekFromPin(newPin.toCharArray(), newSalt)
        return try {
            val newWrapped = VaultCrypto.aesGcmEncrypt(newKek, dek)
            json.put(saltKey, b64Encode(newSalt))
            json.put(dekKey, b64Encode(newWrapped))
            writeMetaAtomic(json)
            true
        } finally {
            VaultCrypto.wipe(newKek, dek)
        }
    }

    @Synchronized
    fun setupDecoyPin(decoyPin: String): Boolean {
        if (activeMode != VaultMode.REAL) return false
        if (decoyPin.length !in 4..12 || !decoyPin.all { it.isDigit() }) return false
        val json = JSONObject(metaFile.readText())

        val realKekTest = VaultCrypto.deriveKekFromPin(decoyPin.toCharArray(), b64Decode(json.getString("realSalt")))
        val sameAsReal = try {
            runCatching {
                VaultCrypto.aesGcmDecrypt(realKekTest, b64Decode(json.getString("realWrappedDek")))
            }.isSuccess
        } finally {
            VaultCrypto.wipe(realKekTest)
        }
        if (sameAsReal) return false

        val decoyDek = VaultCrypto.generateRandomBytes(VaultCrypto.KEY_SIZE_BYTES)
        val decoySalt = VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)
        val decoyKek = VaultCrypto.deriveKekFromPin(decoyPin.toCharArray(), decoySalt)
        return try {
            context.deleteDatabase("decoy_vault.db")
            File(context.filesDir, "files_decoy").deleteRecursively()

            val wrapped = VaultCrypto.aesGcmEncrypt(decoyKek, decoyDek)
            json.put("decoySalt", b64Encode(decoySalt))
            json.put("decoyWrappedDek", b64Encode(wrapped))
            // #14 Šifrirana oznaka da Decoy postoji (vidljiva samo kad je otključan REAL trezor)
            activeDek?.let { rk ->
                val flagBlob = VaultCrypto.aesGcmEncrypt(rk, "DECOY_ON".toByteArray(Charsets.UTF_8))
                json.put("metaSeal", b64Encode(flagBlob))
            }
            writeMetaAtomic(json)
            _settings.value = loadSettingsInternal()
            true
        } finally {
            VaultCrypto.wipe(decoyDek, decoyKek)
        }
    }

    @Synchronized
    fun removeDecoyPin() {
        if (activeMode != VaultMode.REAL || !metaFile.exists()) return
        val json = JSONObject(metaFile.readText())
        // #14 Plausible deniability: zamijeni nasumičnim bajtovima iste veličine umjesto brisanja ključeva
        val realWrappedSize = runCatching { b64Decode(json.getString("realWrappedDek")).size }.getOrDefault(60)
        json.put("decoySalt", b64Encode(VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)))
        json.put("decoyWrappedDek", b64Encode(VaultCrypto.generateRandomBytes(realWrappedSize)))
        json.remove("metaSeal")
        writeMetaAtomic(json)
        context.deleteDatabase("decoy_vault.db")
        File(context.filesDir, "files_decoy").deleteRecursively()
        _settings.value = loadSettingsInternal()
    }

    // #12 Zaseban PIN za zaključane albume (neovisan o glavnom PIN-u)
    @Synchronized
    fun setAlbumPin(albumPin: String): Boolean {
        if (activeMode != VaultMode.REAL || !metaFile.exists()) return false
        if (albumPin.length !in 4..12 || !albumPin.all { it.isDigit() }) return false
        val salt = VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)
        val hash = VaultCrypto.deriveKekFromPin(albumPin.toCharArray(), salt, iterations = 120_000)
        return try {
            val json = JSONObject(metaFile.readText())
            json.put("albumPinSalt", b64Encode(salt))
            json.put("albumPinHash", b64Encode(hash))
            writeMetaAtomic(json)
            _settings.value = loadSettingsInternal()
            true
        } finally {
            VaultCrypto.wipe(hash)
        }
    }

    @Synchronized
    fun clearAlbumPin() {
        if (activeMode != VaultMode.REAL || !metaFile.exists()) return
        val json = JSONObject(metaFile.readText())
        json.remove("albumPinSalt")
        json.remove("albumPinHash")
        writeMetaAtomic(json)
        _settings.value = loadSettingsInternal()
    }

    fun verifyAlbumPin(candidatePin: String): Boolean {
        if (!metaFile.exists() || candidatePin.length !in 4..12) return false
        val json = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: return false
        if (json.has("albumPinSalt") && json.has("albumPinHash")) {
            val salt = b64Decode(json.getString("albumPinSalt"))
            val expected = b64Decode(json.getString("albumPinHash"))
            val derived = VaultCrypto.deriveKekFromPin(candidatePin.toCharArray(), salt, iterations = 120_000)
            return try {
                java.security.MessageDigest.isEqual(derived, expected)
            } finally {
                VaultCrypto.wipe(derived)
            }
        }
        // Ako zaseban Album PIN nije postavljen, fallback na glavni PIN trezora
        return verifyCurrentPinWithoutUnlocking(candidatePin)
    }

    private fun verifyCurrentPinWithoutUnlocking(pin: String): Boolean {
        val json = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: return false
        val salt = runCatching { b64Decode(json.getString("realSalt")) }.getOrNull() ?: return false
        val wrapped = runCatching { b64Decode(json.getString("realWrappedDek")) }.getOrNull() ?: return false
        val kek = VaultCrypto.deriveKekFromPin(pin.toCharArray(), salt)
        return try {
            runCatching {
                val dec = VaultCrypto.aesGcmDecrypt(kek, wrapped)
                VaultCrypto.wipe(dec)
            }.isSuccess
        } finally {
            VaultCrypto.wipe(kek)
        }
    }

    @Synchronized
    fun updateSettings(transform: (VaultSettingsData) -> VaultSettingsData) {
        if (!metaFile.exists()) return
        val updated = transform(_settings.value)
        val json = JSONObject(metaFile.readText())
        json.put("stealthCalculatorEnabled", updated.stealthCalculatorEnabled)
        json.put("flagSecureEnabled", updated.flagSecureEnabled)
        json.put("panicLockEnabled", updated.panicLockEnabled)
        json.put("shakeToLockEnabled", updated.shakeToLockEnabled)
        json.put("panicMinimizeToHome", updated.panicMinimizeToHome)
        json.put("intruderPhotoEnabled", updated.intruderPhotoEnabled)
        json.put("autoLockSeconds", updated.autoLockSeconds)
        json.put("launcherIdentity", updated.launcherIdentity.name)
        json.put("autoWipeEnabled", updated.autoWipeEnabled)
        json.put("autoWipeMaxAttempts", updated.autoWipeMaxAttempts)
        json.put("clipboardAutoWipeSeconds", updated.clipboardAutoWipeSeconds)
        json.put("muteStartVideos", updated.muteStartVideos)
        json.put("secureShredEnabled", updated.secureShredEnabled)
        if (updated.externalStorageTreeUri != null) {
            json.put("externalStorageTreeUri", updated.externalStorageTreeUri)
        } else {
            json.remove("externalStorageTreeUri")
        }
        json.put("importVideosToExternal", updated.importVideosToExternal)
        json.put("fakeCrashLockEnabled", updated.fakeCrashLockEnabled)
        json.put("travelModeEnabled", updated.travelModeEnabled)
        json.put("videoSeekStepSeconds", updated.videoSeekStepSeconds)
        json.put("videoJumpToAction", updated.videoJumpToAction)
        json.put("lastBackupTimestampMs", updated.lastBackupTimestampMs)
        json.put("gridColumns", updated.gridColumns.coerceIn(2, 4))
        json.put("backgroundAudioPlayback", updated.backgroundAudioPlayback)
        json.put("trashRetentionDays", updated.trashRetentionDays.coerceIn(7, 90))
        writeMetaAtomic(json)
        _settings.value = loadSettingsInternal()
    }

    @Synchronized
    fun lock() {
        VaultCrypto.wipe(activeDek, activeDbKey, activeFilesKey, activeRsaPrivateKey)
        activeDek = null
        activeDbKey = null
        activeFilesKey = null
        activeRsaPrivateKey = null
        activeMode = null
        _sessionState.value = if (metaFile.exists()) VaultSessionState.Locked else VaultSessionState.NeedsSetup
    }

    private fun activateSession(mode: VaultMode, dek: ByteArray, rsaPriv: ByteArray?) {
        VaultCrypto.wipe(activeDek, activeDbKey, activeFilesKey, activeRsaPrivateKey)
        activeDek = dek
        activeDbKey = VaultCrypto.hkdfSha256(dek, "db-key")
        activeFilesKey = VaultCrypto.hkdfSha256(dek, "file-key")
        activeRsaPrivateKey = rsaPriv
        activeMode = mode
        _settings.value = loadSettingsInternal()
        _sessionState.value = VaultSessionState.Unlocked(mode)
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(keystoreAlias)) {
            ks.deleteEntry(keystoreAlias)
        }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keystoreAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun loadSettingsInternal(): VaultSettingsData {
        if (!metaFile.exists()) return VaultSettingsData()
        return runCatching {
            val json = JSONObject(metaFile.readText())
            val identity = runCatching {
                LauncherIdentity.valueOf(json.optString("launcherIdentity", LauncherIdentity.CALCULATOR.name))
            }.getOrDefault(LauncherIdentity.CALCULATOR)
            VaultSettingsData(
                stealthCalculatorEnabled = json.optBoolean("stealthCalculatorEnabled", true),
                flagSecureEnabled = json.optBoolean("flagSecureEnabled", true),
                panicLockEnabled = json.optBoolean("panicLockEnabled", true),
                shakeToLockEnabled = json.optBoolean("shakeToLockEnabled", false),
                panicMinimizeToHome = json.optBoolean("panicMinimizeToHome", false),
                biometricEnabled = json.optBoolean("biometricEnabled", false),
                intruderPhotoEnabled = json.optBoolean("intruderPhotoEnabled", false),
                hasDecoyPin = detectHasDecoyPin(json),
                autoLockSeconds = json.optInt("autoLockSeconds", 30),
                launcherIdentity = identity,
                autoWipeEnabled = json.optBoolean("autoWipeEnabled", false),
                autoWipeMaxAttempts = json.optInt("autoWipeMaxAttempts", 10),
                clipboardAutoWipeSeconds = json.optInt("clipboardAutoWipeSeconds", 30),
                muteStartVideos = json.optBoolean("muteStartVideos", false),
                secureShredEnabled = json.optBoolean("secureShredEnabled", true),
                externalStorageTreeUri = json.optString("externalStorageTreeUri", "").takeIf { it.isNotBlank() },
                importVideosToExternal = json.optBoolean("importVideosToExternal", false),
                fakeCrashLockEnabled = json.optBoolean("fakeCrashLockEnabled", false),
                travelModeEnabled = json.optBoolean("travelModeEnabled", false),
                videoSeekStepSeconds = json.optInt("videoSeekStepSeconds", 10),
                videoJumpToAction = json.optBoolean("videoJumpToAction", false),
                lastBackupTimestampMs = json.optLong("lastBackupTimestampMs", 0L),
                gridColumns = json.optInt("gridColumns", 3).coerceIn(2, 4),
                backgroundAudioPlayback = json.optBoolean("backgroundAudioPlayback", false),
                trashRetentionDays = json.optInt("trashRetentionDays", 30).coerceIn(7, 90),
                hasAlbumPin = json.has("albumPinSalt") && json.has("albumPinHash")
            )
        }.getOrDefault(VaultSettingsData())
    }

    private fun detectHasDecoyPin(json: JSONObject): Boolean {
        val rk = activeDek
        if (activeMode == VaultMode.REAL && rk != null && json.has("metaSeal")) {
            return runCatching {
                val plain = VaultCrypto.aesGcmDecrypt(rk, b64Decode(json.getString("metaSeal")))
                String(plain, Charsets.UTF_8) == "DECOY_ON"
            }.getOrDefault(false)
        }
        // Kompatibilnost s v2 meta fajlovima prije uvođenja metaSeal paddinga
        return json.optInt("version", 2) < 3 && json.has("decoySalt") && json.has("decoyWrappedDek")
    }

    private fun writeMetaAtomic(json: JSONObject) {
        val tmp = File(metaFile.parentFile, "vault_meta.json.tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(metaFile)) {
            tmp.copyTo(metaFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun b64Encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun b64Decode(str: String): ByteArray = Base64.decode(str, Base64.NO_WRAP)
}
