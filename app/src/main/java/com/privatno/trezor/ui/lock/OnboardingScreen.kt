package com.privatno.trezor.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.privatno.trezor.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OnboardingScreen(
    onCreateVault: suspend (pin: String, stealthCalculator: Boolean) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var stealthCalc by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            tint = VaultColors.AccentBright,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        Text(
            text = "Postavljanje trezora",
            style = MaterialTheme.typography.headlineMedium,
            color = VaultColors.TextPrimary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "100% offline • AES-256 enkripcija • Bez računa i bez povrata zaboravljenog PIN-a",
            style = MaterialTheme.typography.bodyMedium,
            color = VaultColors.TextSecondary
        )

        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = pin,
            onValueChange = { input ->
                if (input.length <= 12 && input.all { it.isDigit() }) {
                    pin = input
                    errorMsg = null
                }
            },
            label = { Text("Tajni PIN (4–12 znamenki)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = confirmPin,
            onValueChange = { input ->
                if (input.length <= 12 && input.all { it.isDigit() }) {
                    confirmPin = input
                    errorMsg = null
                }
            },
            label = { Text("Ponovi PIN") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(18.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = VaultColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Prerušavanje kao Kalkulator",
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Otvaranje prikazuje radni kalkulator. Unesi svoj PIN i pritisni '=' za ulaz u trezor.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VaultColors.TextSecondary
                    )
                }
                Switch(
                    checked = stealthCalc,
                    onCheckedChange = { stealthCalc = it }
                )
            }
        }

        if (errorMsg != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = errorMsg!!,
                color = VaultColors.Danger,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = {
                when {
                    pin.length < 4 -> errorMsg = "PIN mora imati barem 4 znamenke."
                    pin != confirmPin -> errorMsg = "PIN-ovi se ne podudaraju."
                    else -> {
                        creating = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                onCreateVault(pin, stealthCalc)
                            }
                            creating = false
                        }
                    }
                }
            },
            enabled = !creating,
            colors = ButtonDefaults.buttonColors(
                containerColor = VaultColors.AccentBright,
                contentColor = VaultColors.BgPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            if (creating) {
                CircularProgressIndicator(
                    color = VaultColors.BgPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Text("Kreiraj enkriptirani trezor")
            }
        }
    }
}
