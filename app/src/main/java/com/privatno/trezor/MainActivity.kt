package com.privatno.trezor

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.privatno.trezor.security.PanicSensorManager
import com.privatno.trezor.security.StealthManager
import com.privatno.trezor.security.UnlockResult
import com.privatno.trezor.security.VaultMode
import com.privatno.trezor.security.VaultSessionState
import com.privatno.trezor.ui.audio_links.AudioLinksScreen
import com.privatno.trezor.ui.camera.SecretCameraScreen
import com.privatno.trezor.ui.lock.CalculatorLockScreen
import com.privatno.trezor.ui.lock.OnboardingScreen
import com.privatno.trezor.ui.lock.PinLockScreen
import com.privatno.trezor.ui.media.MediaScreen
import com.privatno.trezor.ui.media.MediaViewerScreen
import com.privatno.trezor.ui.media.PrivacyEditorScreen
import com.privatno.trezor.ui.media.VideoPlayerScreen
import com.privatno.trezor.ui.partners.PartnerDetailScreen
import com.privatno.trezor.ui.partners.PartnersScreen
import com.privatno.trezor.ui.settings.IntruderLogScreen
import com.privatno.trezor.ui.settings.SettingsScreen
import com.privatno.trezor.ui.sexting.SextingScreen
import com.privatno.trezor.ui.theme.PrivatnoTrezorTheme
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.launch

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val mainTabs = listOf(
    BottomNavTab("tab_media", "Mediji", Icons.Outlined.PhotoLibrary),
    BottomNavTab("tab_sexting", "Sexting", Icons.Outlined.ChatBubbleOutline),
    BottomNavTab("tab_partners", "Partneri", Icons.Outlined.PeopleOutline),
    BottomNavTab("tab_audio_links", "Audio", Icons.Outlined.GraphicEq),
    BottomNavTab("tab_settings", "Postavke", Icons.Outlined.Settings)
)

class MainActivity : FragmentActivity() {

    private val app by lazy { application as VaultApp }
    private lateinit var panicSensor: PanicSensorManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        StealthManager.applyWindowSecurity(window, app.sessionManager.settings.value.flagSecureEnabled)

        panicSensor = PanicSensorManager(this) {
            runOnUiThread {
                app.lockVaultImmediately()
            }
        }

        setContent {
            PrivatnoTrezorTheme {
                val sessionState by app.sessionManager.sessionState.collectAsState()
                val settings by app.sessionManager.settings.collectAsState()

                // Face-Down Panic Lock aktivan je samo dok je trezor otključan i opcija uključena
                val panicActive = sessionState is VaultSessionState.Unlocked && settings.panicLockEnabled
                DisposableEffect(panicActive) {
                    if (panicActive) panicSensor.start() else panicSensor.stop()
                    onDispose { panicSensor.stop() }
                }

                when (val state = sessionState) {
                    is VaultSessionState.NeedsSetup -> {
                        OnboardingScreen(
                            onCreateVault = { pin, stealthCalc ->
                                app.sessionManager.setupInitialVault(pin, stealthCalc)
                                app.onVaultUnlocked()
                            }
                        )
                    }

                    is VaultSessionState.Locked -> {
                        val bioReady = settings.biometricEnabled && isBiometricHardwareAvailable()
                        val tryPin: suspend (String) -> UnlockResult = { pin ->
                            val res = app.sessionManager.unlockWithPin(pin)
                            if (res == UnlockResult.REAL_UNLOCKED || res == UnlockResult.DECOY_UNLOCKED) {
                                app.intruderManager.resetFailureCounter()
                                app.onVaultUnlocked()
                            } else if (res == UnlockResult.WIPED_BY_AUTO_WIPE) {
                                app.lockVaultImmediately()
                            }
                            res
                        }
                        val onFailed: (String) -> Unit = { attempted ->
                            lifecycleScope.launch {
                                app.intruderManager.recordFailedAttempt(
                                    attemptedPin = attempted,
                                    rsaPublicKey = app.sessionManager.getIntruderPublicKey(),
                                    capturePhotoEnabled = settings.intruderPhotoEnabled,
                                    lifecycleOwner = this@MainActivity
                                )
                            }
                        }

                        if (settings.stealthCalculatorEnabled) {
                            CalculatorLockScreen(
                                biometricAvailable = bioReady,
                                onTryPin = tryPin,
                                onFailedPinCandidate = onFailed,
                                onRequestBiometric = { promptBiometricUnlock() }
                            )
                        } else {
                            PinLockScreen(
                                title = "Otključavanje",
                                biometricAvailable = bioReady,
                                onTryPin = tryPin,
                                onFailedPinCandidate = onFailed,
                                onRequestBiometric = { promptBiometricUnlock() }
                            )
                        }
                    }

                    is VaultSessionState.Unlocked -> {
                        LaunchedEffect(state.mode) {
                            if (state.mode == VaultMode.REAL) {
                                app.repository.drainIntruderDropboxIfReal()
                            }
                        }
                        UnlockedVaultRoot(
                            app = app,
                            mode = state.mode,
                            onRequestEnableBiometric = { promptEnableBiometric() },
                            onLockNow = { app.lockVaultImmediately() },
                            onWindowSecurityChanged = { enabled ->
                                StealthManager.applyWindowSecurity(window, enabled)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        panicSensor.stop()
    }

    override fun onResume() {
        super.onResume()
        val unlocked = app.sessionManager.sessionState.value is VaultSessionState.Unlocked
        if (unlocked && app.sessionManager.settings.value.panicLockEnabled) {
            panicSensor.start()
        }
    }

    private fun isBiometricHardwareAvailable(): Boolean {
        val mgr = BiometricManager.from(this)
        return mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun promptEnableBiometric() {
        if (!isBiometricHardwareAvailable()) return
        val cipher = app.sessionManager.createBiometricEncryptCipher() ?: return
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authCipher = result.cryptoObject?.cipher ?: return
                    app.sessionManager.completeEnableBiometric(authCipher)
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Uključi biometrijsko otključavanje")
            .setSubtitle("Potvrdi otiskom prsta ili licem")
            .setNegativeButtonText("Odustani")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun promptBiometricUnlock() {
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
            .setTitle("Otključaj trezor")
            .setNegativeButtonText("Koristi PIN")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}

@Composable
private fun UnlockedVaultRoot(
    app: VaultApp,
    mode: VaultMode,
    onRequestEnableBiometric: () -> Unit,
    onLockNow: () -> Unit,
    onWindowSecurityChanged: (Boolean) -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = currentRoute in mainTabs.map { it.route }

    val unackIntruders by if (mode == VaultMode.REAL) {
        app.repository.observeUnacknowledgedIntruderCount().collectAsState(initial = 0)
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    }

    Scaffold(
        containerColor = VaultColors.BgPrimary,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = VaultColors.Surface) {
                    mainTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navController.navigate(tab.route) {
                                        popUpTo(mainTabs.first().route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                if (tab.route == "tab_settings" && unackIntruders > 0) {
                                    BadgedBox(
                                        badge = { Badge { Text(unackIntruders.toString()) } }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = VaultColors.AccentBright,
                                selectedTextColor = VaultColors.AccentBright,
                                unselectedIconColor = VaultColors.TextSecondary,
                                unselectedTextColor = VaultColors.TextSecondary,
                                indicatorColor = VaultColors.SurfaceElevated
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = if (showBottomBar) Modifier.padding(innerPadding) else Modifier) {
            NavHost(
                navController = navController,
                startDestination = "tab_media"
            ) {
                composable("tab_media") {
                    MediaScreen(
                        repository = app.repository,
                        imageLoader = app.secureImageLoader,
                        onOpenImage = { id -> navController.navigate("viewer/$id") },
                        onOpenVideo = { id -> navController.navigate("video/$id") },
                        onOpenSecretCamera = { navController.navigate("secret_camera") }
                    )
                }
                composable("tab_sexting") {
                    SextingScreen(
                        repository = app.repository,
                        imageLoader = app.secureImageLoader,
                        onOpenImage = { id -> navController.navigate("viewer/$id") },
                        onOpenVideo = { id -> navController.navigate("video/$id") }
                    )
                }
                composable("tab_partners") {
                    PartnersScreen(
                        repository = app.repository,
                        onOpenPartner = { id -> navController.navigate("partner/$id") }
                    )
                }
                composable("tab_audio_links") {
                    AudioLinksScreen(repository = app.repository)
                }
                composable("tab_settings") {
                    SettingsScreen(
                        repository = app.repository,
                        onRequestEnableBiometric = onRequestEnableBiometric,
                        onOpenIntruderLog = { navController.navigate("intruder_log") },
                        onLockNow = onLockNow,
                        onWindowSecurityChanged = onWindowSecurityChanged
                    )
                }
                composable(
                    route = "viewer/{mediaId}",
                    arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
                ) { entry ->
                    val mediaId = entry.arguments?.getString("mediaId") ?: return@composable
                    MediaViewerScreen(
                        mediaId = mediaId,
                        repository = app.repository,
                        imageLoader = app.secureImageLoader,
                        onBack = { navController.popBackStack() },
                        onOpenPrivacyEditor = { id -> navController.navigate("privacy_editor/$id") }
                    )
                }
                composable(
                    route = "video/{mediaId}",
                    arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
                ) { entry ->
                    val mediaId = entry.arguments?.getString("mediaId") ?: return@composable
                    VideoPlayerScreen(
                        mediaId = mediaId,
                        repository = app.repository,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = "privacy_editor/{mediaId}",
                    arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
                ) { entry ->
                    val mediaId = entry.arguments?.getString("mediaId") ?: return@composable
                    PrivacyEditorScreen(
                        mediaId = mediaId,
                        repository = app.repository,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable("secret_camera") {
                    SecretCameraScreen(
                        repository = app.repository,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = "partner/{partnerId}",
                    arguments = listOf(navArgument("partnerId") { type = NavType.StringType })
                ) { entry ->
                    val partnerId = entry.arguments?.getString("partnerId") ?: return@composable
                    PartnerDetailScreen(
                        partnerId = partnerId,
                        repository = app.repository,
                        imageLoader = app.secureImageLoader,
                        onBack = { navController.popBackStack() },
                        onOpenImage = { id -> navController.navigate("viewer/$id") },
                        onOpenVideo = { id -> navController.navigate("video/$id") }
                    )
                }
                composable("intruder_log") {
                    IntruderLogScreen(
                        repository = app.repository,
                        imageLoader = app.secureImageLoader,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
