package com.privatno.trezor.ui.lock

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatno.trezor.security.CalculatorEngine
import com.privatno.trezor.security.UnlockResult
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalculatorLockScreen(
    biometricAvailable: Boolean,
    onTryPin: suspend (String) -> UnlockResult,
    onFailedPinCandidate: (String) -> Unit,
    onRequestBiometric: () -> Unit
) {
    val engine = remember { CalculatorEngine() }
    var calcState by remember { mutableStateOf(engine.state) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        // Zaslon kalkulatora
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.End
        ) {
            if (calcState.expression.isNotEmpty()) {
                Text(
                    text = calcState.expression,
                    color = VaultColors.TextSecondary,
                    fontSize = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = calcState.display,
                color = VaultColors.TextPrimary,
                fontSize = if (calcState.display.length > 10) 40.sp else 56.sp,
                fontWeight = FontWeight.Light,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End
            )
        }

        Spacer(Modifier.height(8.dp))

        val rows = listOf(
            listOf("AC", "±", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("0", ".", "⌫", "=")
        )

        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { label ->
                    val isOp = label in listOf("÷", "×", "−", "+")
                    val isEquals = label == "="
                    val isTop = label in listOf("AC", "±", "%")

                    val bgColor = when {
                        isEquals -> VaultColors.AccentBright
                        isOp -> VaultColors.SurfaceElevated
                        isTop -> Color(0xFF1A1D23)
                        else -> VaultColors.Surface
                    }
                    val fgColor = when {
                        isEquals -> VaultColors.BgPrimary
                        isOp -> VaultColors.AccentBright
                        isTop -> VaultColors.Accent
                        else -> VaultColors.TextPrimary
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.08f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(bgColor)
                            .combinedClickable(
                                enabled = !checking,
                                onClick = {
                                    when (label) {
                                        "AC" -> calcState = engine.onClear()
                                        "±" -> calcState = engine.onToggleSign()
                                        "%" -> calcState = engine.onPercent()
                                        "÷" -> calcState = engine.onOperator(CalculatorEngine.Op.DIV)
                                        "×" -> calcState = engine.onOperator(CalculatorEngine.Op.MUL)
                                        "−" -> calcState = engine.onOperator(CalculatorEngine.Op.SUB)
                                        "+" -> calcState = engine.onOperator(CalculatorEngine.Op.ADD)
                                        "." -> calcState = engine.onDecimal()
                                        "⌫" -> calcState = engine.onBackspace()
                                        "=" -> {
                                            val evaluated = engine.onEquals()
                                            calcState = evaluated
                                            val pinCand = evaluated.secretPinCandidate
                                            if (pinCand != null) {
                                                checking = true
                                                scope.launch {
                                                    val res = withContext(Dispatchers.IO) { onTryPin(pinCand) }
                                                    checking = false
                                                    if (res == UnlockResult.INVALID_PIN) {
                                                        onFailedPinCandidate(pinCand)
                                                    } else {
                                                        calcState = engine.onClear()
                                                    }
                                                }
                                            }
                                        }
                                        else -> {
                                            if (label.length == 1 && label[0].isDigit()) {
                                                calcState = engine.onDigit(label[0])
                                            }
                                        }
                                    }
                                },
                                onLongClick = {
                                    // Diskretni biometrijski okidač: dugi pritisak na '='
                                    if (isEquals && biometricAvailable) {
                                        onRequestBiometric()
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = fgColor,
                            fontSize = if (label == "AC") 20.sp else 26.sp,
                            fontWeight = if (isEquals || isOp) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PinLockScreen(
    title: String = "Unesi PIN",
    subtitle: String? = null,
    biometricAvailable: Boolean,
    onTryPin: suspend (String) -> UnlockResult,
    onFailedPinCandidate: (String) -> Unit,
    onRequestBiometric: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 36.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = VaultColors.TextPrimary
            )
            if (subtitle != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VaultColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(28.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dots = maxOf(4, pin.length)
                repeat(dots) { idx ->
                    val filled = idx < pin.length
                    Box(
                        modifier = Modifier
                            .height(14.dp)
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .background(if (filled) VaultColors.AccentBright else VaultColors.SurfaceBorder)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = errorMsg ?: "",
                color = VaultColors.Danger,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("BIO", "0", "OK")
            )
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    row.forEach { key ->
                        when (key) {
                            "BIO" -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(64.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (biometricAvailable) {
                                        IconButton(onClick = onRequestBiometric) {
                                            Icon(
                                                imageVector = Icons.Outlined.Fingerprint,
                                                contentDescription = "Biometrija",
                                                tint = VaultColors.AccentBright
                                            )
                                        }
                                    } else if (pin.isNotEmpty()) {
                                        IconButton(onClick = { pin = pin.dropLast(1) }) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                                contentDescription = "Obriši",
                                                tint = VaultColors.TextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                            "OK" -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (pin.length >= 4 && !checking) VaultColors.AccentBright
                                            else VaultColors.SurfaceElevated
                                        )
                                        .combinedClickable(
                                            enabled = pin.length >= 4 && !checking,
                                            onClick = {
                                                val attempt = pin
                                                checking = true
                                                scope.launch {
                                                    val res = withContext(Dispatchers.IO) { onTryPin(attempt) }
                                                    checking = false
                                                    if (res == UnlockResult.INVALID_PIN) {
                                                        errorMsg = "Pogrešan PIN"
                                                        pin = ""
                                                        onFailedPinCandidate(attempt)
                                                    } else {
                                                        errorMsg = null
                                                        pin = ""
                                                    }
                                                }
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "OK",
                                        color = if (pin.length >= 4) VaultColors.BgPrimary else VaultColors.TextSecondary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(VaultColors.Surface)
                                        .combinedClickable(
                                            enabled = !checking,
                                            onClick = {
                                                if (pin.length < 12) {
                                                    pin += key
                                                    errorMsg = null
                                                }
                                            },
                                            onLongClick = {
                                                if (key == "0") pin = ""
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = key,
                                        color = VaultColors.TextPrimary,
                                        fontSize = 24.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (biometricAvailable && pin.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    IconButton(onClick = { pin = pin.dropLast(1) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Backspace,
                            contentDescription = "Obriši znamenku",
                            tint = VaultColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

/**
 * #12 Fake Crash maska:
 * Prikazuje realističnu sistemsku grešku "Aplikacija je prestala raditi".
 * Običan dodir na 'Zatvori' ili 'U redu' gasi aplikaciju, a DUGI PRITISAK na 'U redu' otvara PIN/biometriju!
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FakeCrashLockScreen(
    appName: String = "Kalkulator",
    onRevealUnlock: () -> Unit,
    onCloseApp: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0C)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(20.dp))
                .background(VaultColors.Surface)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "$appName se stalno zaustavlja",
                style = MaterialTheme.typography.titleLarge,
                color = VaultColors.TextPrimary
            )
            Text(
                text = "Aplikacija je neočekivano prestala raditi zbog interne pogreške sustava.",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(onClick = onCloseApp)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text("Zatvori aplikaciju", color = VaultColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = onCloseApp,
                            onLongClick = onRevealUnlock
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("U redu", color = VaultColors.AccentBright, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
