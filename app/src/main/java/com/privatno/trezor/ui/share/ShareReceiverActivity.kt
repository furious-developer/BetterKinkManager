package com.privatno.trezor.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.privatno.trezor.VaultApp
import com.privatno.trezor.data.BookmarkEntity
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.SextingCategories
import com.privatno.trezor.data.SextingNoteEntity
import com.privatno.trezor.security.StealthManager
import com.privatno.trezor.security.UnlockResult
import com.privatno.trezor.security.VaultSessionState
import com.privatno.trezor.ui.lock.PinLockScreen
import com.privatno.trezor.ui.theme.PrivatnoTrezorTheme
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Android Share Target:
 * Prima podijeljene slike, videe, audio ili tekst/linkove iz drugih aplikacija i sprema ih
 * direktno u enkriptirani trezor (uz provjeru PIN-a/biometrije ako je trezor zaključan).
 */
class ShareReceiverActivity : FragmentActivity() {

    private val app by lazy { application as VaultApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StealthManager.applyWindowSecurity(window, app.sessionManager.settings.value.flagSecureEnabled)

        val sharedUris = extractSharedUris(intent)
        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)?.trim()
        val sharedSubject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()

        setContent {
            PrivatnoTrezorTheme {
                val sessionState by app.sessionManager.sessionState.collectAsState()
                val settings by app.sessionManager.settings.collectAsState()

                when (sessionState) {
                    is VaultSessionState.NeedsSetup -> {
                        ShareStatusView(
                            done = true,
                            message = "Prvo otvori aplikaciju i postavi PIN trezora.",
                            onClose = { finish() }
                        )
                    }

                    is VaultSessionState.Locked -> {
                        PinLockScreen(
                            title = "Spremi privatno",
                            subtitle = "Otključaj trezor za enkriptirani uvoz podijeljenog sadržaja",
                            biometricAvailable = settings.biometricEnabled,
                            onTryPin = { pin ->
                                val res = app.sessionManager.unlockWithPin(pin)
                                if (res == UnlockResult.REAL_UNLOCKED || res == UnlockResult.DECOY_UNLOCKED) {
                                    app.intruderManager.resetFailureCounter()
                                    app.onVaultUnlocked()
                                } else if (res == UnlockResult.WIPED_BY_AUTO_WIPE) {
                                    app.lockVaultImmediately()
                                }
                                res
                            },
                            onFailedPinCandidate = { attempted ->
                                lifecycleScope.launch {
                                    app.intruderManager.recordFailedAttempt(
                                        attemptedPin = attempted,
                                        rsaPublicKey = app.sessionManager.getIntruderPublicKey(),
                                        capturePhotoEnabled = settings.intruderPhotoEnabled,
                                        lifecycleOwner = this@ShareReceiverActivity
                                    )
                                }
                            },
                            onRequestBiometric = { launchBiometricUnlock() }
                        )
                    }

                    is VaultSessionState.Unlocked -> {
                        var statusMsg by remember { mutableStateOf("Enkriptiranje i spremanje u trezor...") }
                        var finished by remember { mutableStateOf(false) }

                        LaunchedEffect(Unit) {
                            statusMsg = performImport(sharedUris, sharedText, sharedSubject)
                            finished = true
                        }

                        ShareStatusView(
                            done = finished,
                            message = statusMsg,
                            onClose = { finish() }
                        )
                    }
                }
            }
        }
    }

    private suspend fun performImport(
        uris: List<Uri>,
        text: String?,
        subject: String?
    ): String {
        if (uris.isNotEmpty()) {
            var imported = 0
            var duplicates = 0
            var failed = 0
            var firstError: String? = null
            for (uri in uris) {
                when (val res = app.repository.importFromUri(uri, skipDuplicates = true)) {
                    is ImportResult.Imported -> imported++
                    is ImportResult.Duplicate -> duplicates++
                    is ImportResult.Failed -> {
                        failed++
                        if (firstError == null) firstError = res.reason
                    }
                }
            }
            return buildString {
                append("Spremljeno u trezor: $imported")
                if (duplicates > 0) append("\nPreskočeno duplikata: $duplicates")
                if (failed > 0) append("\nNeuspješno: $failed")
                if (!firstError.isNullOrBlank()) append("\nRazlog: $firstError")
            }
        }

        if (!text.isNullOrBlank()) {
            val urlRegex = Regex("https?://\\S+")
            val urlMatch = urlRegex.find(text)
            return if (urlMatch != null) {
                val url = urlMatch.value
                val title = subject?.takeIf { it.isNotBlank() }
                    ?: text.replace(url, "").trim().takeIf { it.isNotBlank() }
                    ?: Uri.parse(url).host
                    ?: "Spremljeni link"
                app.repository.upsertBookmark(
                    BookmarkEntity(
                        id = UUID.randomUUID().toString(),
                        title = title.take(120),
                        url = url,
                        category = "Podijeljeno",
                        notes = if (text != url) text else "",
                        createdAt = System.currentTimeMillis()
                    )
                )
                "Link je enkriptirano spremljen u Privatne linkove."
            } else {
                val now = System.currentTimeMillis()
                app.repository.upsertSextingNote(
                    SextingNoteEntity(
                        id = UUID.randomUUID().toString(),
                        category = SextingCategories.NOTE,
                        title = subject?.takeIf { it.isNotBlank() } ?: "Podijeljena bilješka",
                        content = text,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                "Tekst je spremljen u Sexting bilješke."
            }
        }

        return "Nema podržanog sadržaja za uvoz."
    }

    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list ?: emptyList()
            }
            else -> emptyList()
        }
    }

    private fun launchBiometricUnlock() {
        val cipher = app.sessionManager.createBiometricDecryptCipher() ?: return
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authCipher = result.cryptoObject?.cipher ?: return
                    if (app.sessionManager.unlockWithBiometric(authCipher)) {
                        app.intruderManager.resetFailureCounter()
                        app.onVaultUnlocked()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Otključavanje trezora")
            .setNegativeButtonText("Koristi PIN")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}

@Composable
private fun ShareStatusView(
    done: Boolean,
    message: String,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (!done) {
            CircularProgressIndicator(color = VaultColors.AccentBright)
        } else {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = VaultColors.Success
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = message,
            color = VaultColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        if (done) {
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(0.6f)
            ) {
                Text("Zatvori")
            }
        }
    }
}
