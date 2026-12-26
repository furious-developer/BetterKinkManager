package com.privatno.trezor.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import com.privatno.trezor.data.StorageStats
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.data.VaultTransferManager
import com.privatno.trezor.media.EncryptedMediaKey
import com.privatno.trezor.security.LauncherIdentity
import com.privatno.trezor.security.SafeShareCleaner
import com.privatno.trezor.security.StealthManager
import com.privatno.trezor.security.VaultMode
import com.privatno.trezor.ui.theme.VaultColors
import com.privatno.trezor.ui.theme.formatBytes
import com.privatno.trezor.ui.theme.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    repository: VaultRepository,
    transferManager: VaultTransferManager,
    onRequestEnableBiometric: () -> Unit,
    onOpenIntruderLog: () -> Unit,
    onOpenTrash: () -> Unit = {},
    onLockNow: () -> Unit,
    onWindowSecurityChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by repository.sessionManager.settings.collectAsState()
    val isRealMode = repository.sessionManager.currentMode() == VaultMode.REAL
    val unackIntruders by repository.observeUnacknowledgedIntruderCount().collectAsState(initial = 0)
    val trashedItems by repository.observeTrashedMedia().collectAsState(initial = emptyList())
    val activeTransfer by transferManager.progress.collectAsState()
    val transferBanner by transferManager.lastBannerMessage.collectAsState()

    var storageStats by remember { mutableStateOf<StorageStats?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val busyBackup = activeTransfer != null

    var showChangePinDialog by remember { mutableStateOf(false) }
    var showDecoyPinDialog by remember { mutableStateOf(false) }
    var showAlbumPinDialog by remember { mutableStateOf(false) }
    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExportIncremental by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingVerifyUri by remember { mutableStateOf<Uri?>(null) }

    val verifyBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingVerifyUri = uri
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            repository.sessionManager.updateSettings { it.copy(intruderPhotoEnabled = true) }
            statusMessage = "Tiha Intruder fotka je uključena."
        } else {
            statusMessage = "Dozvola kamere je potrebna za tihu Intruder fotku."
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) pendingExportUri = uri
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    // #49 Odabir vanjske SD kartice / USB-C OTG mape (SAF persistable permission)
    val externalStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            repository.sessionManager.updateSettings { it.copy(externalStorageTreeUri = treeUri.toString()) }
            statusMessage = "Vanjska SD / USB-C pohrana uspješno povezana!"
        }
    }

    LaunchedEffect(Unit) {
        storageStats = runCatching { repository.getStorageStats() }.getOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Postavke", style = MaterialTheme.typography.titleLarge, color = VaultColors.TextPrimary)
            OutlinedButton(onClick = onLockNow) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Zaključaj")
            }
        }

        val displayMsg = statusMessage ?: transferBanner
        if (displayMsg != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(VaultColors.SurfaceElevated)
                    .clickable { statusMessage = null; transferManager.clearBanner() }
                    .padding(12.dp)
            ) {
                Text(displayMsg, color = VaultColors.AccentBright, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // 1. Sigurnost i zaključavanje
        SettingsSectionCard("Sigurnost i zaključavanje") {
            SettingsActionRow(
                title = "Promijeni PIN",
                subtitle = "Re-enkriptira samo master ključ (bez diranja videa)",
                onClick = { showChangePinDialog = true }
            )

            if (isRealMode) {
                SettingsActionRow(
                    title = if (settings.hasAlbumPin) "Zaseban PIN za albume (#12): AKTIVAN" else "Postavi zaseban PIN za zaključane albume (#12)",
                    subtitle = "Ako je postavljen, zaključani albumi traže ovaj PIN umjesto glavnog PIN-a",
                    onClick = { showAlbumPinDialog = true }
                )
            }

            if (isRealMode) {
                SettingsToggleRow(
                    title = "Otključavanje biometrijom",
                    subtitle = "Dugi pritisak na '=' u Kalkulatoru ili gumb na PIN ekranu",
                    checked = settings.biometricEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            onRequestEnableBiometric()
                        } else {
                            repository.sessionManager.disableBiometric()
                            statusMessage = "Biometrija isključena."
                        }
                    }
                )
            }

            SettingsToggleRow(
                title = "Blokiraj screenshotove (FLAG_SECURE)",
                subtitle = "Sprječava snimanje zaslona i skriva sadržaj u nedavnim aplikacijama",
                checked = settings.flagSecureEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(flagSecureEnabled = enabled) }
                    onWindowSecurityChanged(enabled)
                }
            )

            SettingsToggleRow(
                title = "Face-Down Panic Lock",
                subtitle = "Okretanje mobitela ekranom prema dolje trenutno gasi video i zaključava trezor",
                checked = settings.panicLockEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(panicLockEnabled = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Shake-to-Lock (#40)",
                subtitle = "Naglo dvostruko protresanje mobitela trenutno zaključava trezor",
                checked = settings.shakeToLockEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(shakeToLockEnabled = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Minimiziraj na početni ekran pri Panicu (#40)",
                subtitle = "Nakon Panic zaključavanja automatski prebacuje na Android Home zaslon",
                checked = settings.panicMinimizeToHome,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(panicMinimizeToHome = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Mute-Start za videozapise (#21)",
                subtitle = "Svi videi počinju utišani dok ručno ne uključiš zvuk (+ automatska pauza pri odspajanju slušalica)",
                checked = settings.muteStartVideos,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(muteStartVideos = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Jump to Action u Video Playeru (#60)",
                subtitle = "Preskače uvodnih 20% kad prvi put otvoriš dulji video (>2 min)",
                checked = settings.videoJumpToAction,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(videoJumpToAction = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Pozadinska audio reprodukcija (#10)",
                subtitle = "Ne zaključava trezor dok slušaš ASMR/video zvuk sa zaključanim ekranom",
                checked = settings.backgroundAudioPlayback,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(backgroundAudioPlayback = enabled) }
                }
            )

            SettingsActionRow(
                title = "Koš za smeće (#3) — ${trashedItems.size} stavki",
                subtitle = "Obrisane datoteke čuvaju se ${settings.trashRetentionDays} dana prije trajnog Shreddinga",
                onClick = onOpenTrash
            )

            Text(
                "Korak premotavanja u Video Playeru (#60)",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 30, 60).forEach { sec ->
                    FilterChip(
                        selected = settings.videoSeekStepSeconds == sec,
                        onClick = { repository.sessionManager.updateSettings { it.copy(videoSeekStepSeconds = sec) } },
                        label = { Text("±${sec}s") }
                    )
                }
            }

            SettingsToggleRow(
                title = "Secure Shredder pri brisanju (#44)",
                subtitle = "Prepisuje enkriptirane datoteke nasumičnim bajtovima prije brisanja",
                checked = settings.secureShredEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(secureShredEnabled = enabled) }
                }
            )

            Text(
                "Automatsko zaključavanje u pozadini",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Odmah", 30 to "30 sek", 120 to "2 min").forEach { (sec, lbl) ->
                    FilterChip(
                        selected = settings.autoLockSeconds == sec,
                        onClick = {
                            repository.sessionManager.updateSettings { it.copy(autoLockSeconds = sec) }
                        },
                        label = { Text(lbl) }
                    )
                }
            }

            Text(
                "Auto-brisanje međuspremnika (kopirani tekst/link)",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Isklj.", 30 to "30 sek", 60 to "60 sek").forEach { (sec, lbl) ->
                    FilterChip(
                        selected = settings.clipboardAutoWipeSeconds == sec,
                        onClick = {
                            repository.sessionManager.updateSettings { it.copy(clipboardAutoWipeSeconds = sec) }
                        },
                        label = { Text(lbl) }
                    )
                }
            }
        }

        // 2. Prerušavanje (Stealth)
        SettingsSectionCard("Prerušavanje (Stealth)") {
            SettingsToggleRow(
                title = "Lažni ekran Kalkulator",
                subtitle = "Otvaranje prikazuje radni kalkulator; PIN + '=' otključava trezor",
                checked = settings.stealthCalculatorEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(stealthCalculatorEnabled = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Fake Crash maska (#12)",
                subtitle = "Prikazuje lažnu grešku 'Aplikacija je prestala raditi'; DUGI PRITISAK na 'U redu' otvara otključavanje",
                checked = settings.fakeCrashLockEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(fakeCrashLockEnabled = enabled) }
                }
            )

            SettingsToggleRow(
                title = "Travel Mode / Skriveni albumi (#59)",
                subtitle = "Skriva albume označene kao skrivene (dugi pritisak na album). Upiši '#otkrij' u pretragu za privremeni prikaz",
                checked = settings.travelModeEnabled,
                onCheckedChange = { enabled ->
                    repository.sessionManager.updateSettings { it.copy(travelModeEnabled = enabled) }
                }
            )

            Text(
                "Ikona i naziv aplikacije u izborniku",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LauncherIdentity.entries.forEach { id ->
                    FilterChip(
                        selected = settings.launcherIdentity == id,
                        onClick = {
                            repository.sessionManager.updateSettings { it.copy(launcherIdentity = id) }
                            StealthManager.applyLauncherIdentity(context, id)
                            statusMessage = "Ikona promijenjena u '${id.labelHr}'. Launcher se može osvježiti za par sekundi."
                        },
                        label = { Text(id.labelHr) }
                    )
                }
            }
            Text(
                "Savjet (#41): Možeš dodati i neutralnu Quick Settings pločicu te Home-screen widget 'Kalkulator'.",
                style = MaterialTheme.typography.labelMedium,
                color = VaultColors.TextSecondary
            )
        }

        // 3. Napredna zaštita — VIDLJIVO ISKLJUČIVO U REAL MODU (skriveno u Decoy modu!)
        if (isRealMode) {
            SettingsSectionCard("Decoy trezor i Intruder Log") {
                SettingsActionRow(
                    title = if (settings.hasDecoyPin) "Lažni PIN (Decoy Vault): AKTIVAN" else "Postavi lažni PIN (Decoy Vault)",
                    subtitle = "Drugi PIN otvara potpuno odvojen, čist trezor bez traga pravog sadržaja",
                    onClick = { showDecoyPinDialog = true }
                )

                SettingsActionRow(
                    title = if (unackIntruders > 0) {
                        "Sigurnosni dnevnik (Intruder Log) — $unackIntruders novih!"
                    } else {
                        "Sigurnosni dnevnik (Intruder Log)"
                    },
                    subtitle = "Pregled pogrešnih pokušaja PIN-a i tajnih fotki prednjom kamerom",
                    onClick = onOpenIntruderLog
                )

                SettingsToggleRow(
                    title = "Tiha fotka nakon 3 pogrešna PIN-a",
                    subtitle = "Prednjom kamerom tiho enkriptira fotku uljeza u RSA dropbox",
                    checked = settings.intruderPhotoEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                repository.sessionManager.updateSettings { it.copy(intruderPhotoEnabled = true) }
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        } else {
                            repository.sessionManager.updateSettings { it.copy(intruderPhotoEnabled = false) }
                        }
                    }
                )

                SettingsToggleRow(
                    title = "Auto-Wipe nakon previše pogrešnih PIN-ova",
                    subtitle = "OPREZ: Trajno briše pravi trezor i ključeve ako se prekorači limit (isključeno po defaultu)",
                    checked = settings.autoWipeEnabled,
                    onCheckedChange = { enabled ->
                        repository.sessionManager.updateSettings { it.copy(autoWipeEnabled = enabled) }
                    }
                )

                if (settings.autoWipeEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15).forEach { limit ->
                            FilterChip(
                                selected = settings.autoWipeMaxAttempts == limit,
                                onClick = {
                                    repository.sessionManager.updateSettings { it.copy(autoWipeMaxAttempts = limit) }
                                },
                                label = { Text("$limit pokušaja") }
                            )
                        }
                    }
                }
            }
        }

        // 4. Enkriptirani Backup (.mvault) + #42 Inkrementalni backup
        SettingsSectionCard("Enkriptirani Backup (.mvault)") {
            Text(
                buildString {
                    append("Izvezi cijeli trezor ili samo nove stavke od zadnjeg backupa (#42) u lozinkom zaštićenu .mvault datoteku.")
                    if (settings.lastBackupTimestampMs > 0L) {
                        append("\nZadnji backup: ${formatDateTime(settings.lastBackupTimestampMs)}")
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextSecondary
            )
            if (busyBackup) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Obrada enkriptiranog backupa...", color = VaultColors.AccentBright)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        pendingExportIncremental = false
                        repository.sessionManager.markShareGraceWindow(300_000L)
                        exportBackupLauncher.launch("trezor_backup_${System.currentTimeMillis() / 1000}.mvault")
                    },
                    enabled = !busyBackup,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Puni izvoz", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        repository.sessionManager.markShareGraceWindow(300_000L)
                        importBackupLauncher.launch(arrayOf("*/*"))
                    },
                    enabled = !busyBackup,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Uvezi", maxLines = 1)
                }
            }
            if (settings.lastBackupTimestampMs > 0L) {
                OutlinedButton(
                    onClick = {
                        pendingExportIncremental = true
                        repository.sessionManager.markShareGraceWindow(300_000L)
                        exportBackupLauncher.launch("trezor_diff_${System.currentTimeMillis() / 1000}.mvault")
                    },
                    enabled = !busyBackup,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Brzi inkrementalni backup (samo novo od zadnjeg #42)")
                }
            }
            OutlinedButton(
                onClick = {
                    repository.sessionManager.markShareGraceWindow(300_000L)
                    verifyBackupLauncher.launch(arrayOf("*/*"))
                },
                enabled = !busyBackup,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Provjeri integritet .mvault datoteke (#13)")
            }
        }

        // 4.5 Vanjska SD kartica / USB-C OTG pohrana (#49) — samo u REAL modu
        if (isRealMode) {
            val extConnected = remember(settings.externalStorageTreeUri) { repository.isExternalStorageAvailable() }
            SettingsSectionCard("Vanjska pohrana (SD / USB-C OTG — #49)") {
                Text(
                    text = when {
                        settings.externalStorageTreeUri == null -> "Nije postavljeno — poveži mapu na SD kartici ili USB-C sticku za O(1) streaming velikih filmova bez kopiranja na mobitel."
                        extConnected -> "Status: SPOJENO i spremno za streaming."
                        else -> "Status: Postavljeno, ali SD/USB stick trenutno nije spojen."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (extConnected) VaultColors.Success else VaultColors.TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            repository.sessionManager.markShareGraceWindow(300_000L)
                            externalStorageLauncher.launch(null)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (settings.externalStorageTreeUri == null) "Odaberi SD/USB mapu" else "Promijeni mapu") }
                    if (settings.externalStorageTreeUri != null) {
                        OutlinedButton(
                            onClick = {
                                repository.sessionManager.updateSettings {
                                    it.copy(externalStorageTreeUri = null, importVideosToExternal = false)
                                }
                                statusMessage = "Veza s vanjskom pohranom uklonjena."
                            }
                        ) { Text("Odspoji") }
                    }
                }
                if (settings.externalStorageTreeUri != null) {
                    SettingsToggleRow(
                        title = "Uvozi nove videe izravno na SD/USB-C",
                        subtitle = "Enkriptira velike filmove ravno na vanjsku memoriju",
                        checked = settings.importVideosToExternal,
                        onCheckedChange = { enabled ->
                            repository.sessionManager.updateSettings { it.copy(importVideosToExternal = enabled) }
                        }
                    )
                    OutlinedButton(
                        enabled = !busyBackup && extConnected,
                        onClick = { transferManager.startExternalSync() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("1-tap USB-C / SD Inkrementalni Sync (#13)")
                    }
                }
            }
        }

        // 5. Pohrana i privatnost
        SettingsSectionCard("Pohrana i offline status") {
            storageStats?.let { st ->
                Text(
                    "Mediji: ${st.imageCount} slika/GIF • ${st.videoCount} videa • ${st.audioCount} audio" +
                        if (st.externalCount > 0) " (${st.externalCount} na SD/USB)" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VaultColors.TextPrimary
                )
                Text(
                    "Zauzeće enkriptiranih datoteka: ${formatBytes(st.totalEncryptedBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary
                )
            }
            Text(
                "Mrežne dozvole: 0 (100% offline, bez interneta i telemetrije)",
                style = MaterialTheme.typography.labelMedium,
                color = VaultColors.Success
            )
            OutlinedButton(
                onClick = {
                    SafeShareCleaner.cleanAllTransientCaches(context)
                    statusMessage = "Privremeni Safe Share i kamera cache je očišćen."
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Očisti privremeni cache")
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    // Dijalog promjene PIN-a
    if (showChangePinDialog) {
        var oldPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Promjena PIN-a") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) oldPin = it },
                        label = { Text("Trenutni PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("Novi PIN (4–12 znamenki)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("Ponovi novi PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    if (err != null) Text(err!!, color = VaultColors.Danger)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            newPin.length < 4 -> err = "Novi PIN mora imati barem 4 znamenke."
                            newPin != confirmPin -> err = "Novi PIN-ovi se ne podudaraju."
                            else -> {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        repository.sessionManager.changePin(oldPin, newPin)
                                    }
                                    if (ok) {
                                        statusMessage = "PIN je uspješno promijenjen."
                                        showChangePinDialog = false
                                    } else {
                                        err = "Trenutni PIN je pogrešan ili se podudara s lažnim PIN-om."
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    )
                ) { Text("Spremi") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Odustani") }
            }
        )
    }

    // Dijalog za Decoy PIN
    if (showDecoyPinDialog) {
        var decoyPin by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDecoyPinDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Decoy Vault (Lažni PIN)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Unosom ovog PIN-a u Kalkulator otvara se potpuno zaseban, prazan trezor bez ikakvog traga pravih podataka.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VaultColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = decoyPin,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) decoyPin = it },
                        label = { Text("Lažni PIN (4–12 znamenki)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    if (err != null) Text(err!!, color = VaultColors.Danger)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (decoyPin.length < 4) {
                            err = "PIN mora imati barem 4 znamenke."
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    repository.sessionManager.setupDecoyPin(decoyPin)
                                }
                                if (ok) {
                                    statusMessage = "Decoy PIN postavljen."
                                    showDecoyPinDialog = false
                                } else {
                                    err = "Lažni PIN mora biti različit od pravog PIN-a."
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.AccentBright,
                        contentColor = VaultColors.BgPrimary
                    )
                ) { Text("Postavi") }
            },
            dismissButton = {
                Row {
                    if (settings.hasDecoyPin) {
                        TextButton(
                            onClick = {
                                repository.sessionManager.removeDecoyPin()
                                statusMessage = "Decoy trezor uklonjen."
                                showDecoyPinDialog = false
                            }
                        ) { Text("Ukloni", color = VaultColors.Danger) }
                    }
                    TextButton(onClick = { showDecoyPinDialog = false }) { Text("Odustani") }
                }
            }
        )
    }

    // Dijalog za lozinku backup izvoza (#1 preko globalnog TransferManagera!)
    pendingExportUri?.let { uri ->
        BackupPasswordDialog(
            title = if (pendingExportIncremental) "Lozinka za inkrementalni backup (#42)" else "Lozinka za enkriptirani backup",
            confirmLabel = if (pendingExportIncremental) "Izvezi novo (.mvault)" else "Izvezi .mvault",
            onDismiss = { pendingExportUri = null },
            onConfirm = { password ->
                val isInc = pendingExportIncremental
                pendingExportUri = null
                transferManager.startBackupExport(uri, password, incrementalOnly = isInc)
            }
        )
    }

    // Dijalog za lozinku backup uvoza
    pendingImportUri?.let { uri ->
        BackupPasswordDialog(
            title = "Lozinka backup datoteke",
            confirmLabel = "Uvezi .mvault",
            onDismiss = { pendingImportUri = null },
            onConfirm = { password ->
                pendingImportUri = null
                transferManager.startBackupImport(uri, password)
            }
        )
    }

    // #13 Dijalog za verifikaciju .mvault backup datoteke bez uvoza
    pendingVerifyUri?.let { uri ->
        BackupPasswordDialog(
            title = "Provjera .mvault backupa (#13)",
            confirmLabel = "Provjeri integritet",
            onDismiss = { pendingVerifyUri = null },
            onConfirm = { password ->
                pendingVerifyUri = null
                transferManager.startBackupVerify(uri, password)
            }
        )
    }

    // #12 Dijalog za zaseban PIN zaključanih albuma
    if (showAlbumPinDialog) {
        var newAlbumPin by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAlbumPinDialog = false },
            containerColor = VaultColors.Surface,
            title = { Text("Zaseban PIN za albume (#12)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Postavi zaseban PIN (4–12 znamenki) za zaključane albume, odvojen od glavnog PIN-a trezora.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VaultColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = newAlbumPin,
                        onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) { newAlbumPin = it; err = null } },
                        label = { Text("Album PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    if (err != null) Text(err!!, color = VaultColors.Danger)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newAlbumPin.length < 4) {
                            err = "PIN mora imati barem 4 znamenke."
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { repository.sessionManager.setAlbumPin(newAlbumPin) }
                                if (ok) {
                                    statusMessage = "Zaseban Album PIN je postavljen."
                                    showAlbumPinDialog = false
                                } else err = "Nije moguće postaviti Album PIN."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.AccentBright, contentColor = VaultColors.BgPrimary)
                ) { Text("Spremi") }
            },
            dismissButton = {
                Row {
                    if (settings.hasAlbumPin) {
                        TextButton(onClick = {
                            repository.sessionManager.clearAlbumPin()
                            statusMessage = "Zaseban Album PIN uklonjen (koristi se glavni PIN)."
                            showAlbumPinDialog = false
                        }) { Text("Ukloni", color = VaultColors.Danger) }
                    }
                    TextButton(onClick = { showAlbumPinDialog = false }) { Text("Odustani") }
                }
            }
        )
    }
}

@Composable
fun IntruderLogScreen(
    repository: VaultRepository,
    imageLoader: ImageLoader,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val logs by repository.observeIntruderLogs().collectAsState(initial = emptyList())

    LaunchedEffect(Unit) {
        repository.markAllIntrudersAcknowledged()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Natrag", tint = VaultColors.TextPrimary)
            }
            Text(
                text = "Sigurnosni dnevnik (${logs.size})",
                style = MaterialTheme.typography.titleLarge,
                color = VaultColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (logs.isNotEmpty()) {
                TextButton(onClick = { scope.launch { repository.clearAllIntruderLogs() } }) {
                    Text("Očisti sve", color = VaultColors.Danger)
                }
            }
        }

        if (logs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = VaultColors.Success)
                    Spacer(Modifier.height(8.dp))
                    Text("Nema zabilježenih neovlaštenih pokušaja ulaska.", color = VaultColors.TextSecondary)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (log.encryptedPhotoFileName != null) {
                                AsyncImage(
                                    model = EncryptedMediaKey(log.encryptedPhotoFileName),
                                    imageLoader = imageLoader,
                                    contentDescription = "Fotka pokušaja",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Uneseni PIN: ${log.attemptedPin}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = VaultColors.Danger
                                )
                                Text(
                                    text = formatDateTime(log.timestamp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VaultColors.TextSecondary
                                )
                            }
                            IconButton(onClick = { scope.launch { repository.deleteIntruderLog(log) } }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Obriši", tint = VaultColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = VaultColors.AccentBright)
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = VaultColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = VaultColors.TextPrimary)
        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = VaultColors.TextSecondary)
    }
}

@Composable
private fun BackupPasswordDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultColors.Surface,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = pwd,
                onValueChange = { pwd = it },
                label = { Text("Backup lozinka (min. 6 znakova)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true
            )
        },
        confirmButton = {
            Button(
                onClick = { if (pwd.length >= 6) onConfirm(pwd) },
                enabled = pwd.length >= 6,
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultColors.AccentBright,
                    contentColor = VaultColors.BgPrimary
                )
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Odustani") }
        }
    )
}
