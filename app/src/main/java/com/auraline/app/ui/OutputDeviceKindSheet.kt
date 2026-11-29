package com.auraline.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.ui.theme.AuraTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputDeviceKindSheet(
    deviceName: String,
    selectedKind: OutputDeviceKind,
    suggestedKind: OutputDeviceKind?,
    allowForget: Boolean,
    onSelect: (OutputDeviceKind) -> Unit,
    onForget: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AuraTheme.colors
    var selection by remember(deviceName, selectedKind, suggestedKind) {
        mutableStateOf(suggestedKind ?: selectedKind.takeUnless { it == OutputDeviceKind.UNKNOWN })
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (selectedKind == OutputDeviceKind.UNKNOWN) "¿Qué tipo de dispositivo es?" else "Tipo de salida",
                color = colors.textPrimary,
                fontSize = 20.sp
            )
            Text(text = deviceName, color = colors.textSecondary, fontSize = 13.sp)
            OutputDeviceKind.values()
                .filter { it != OutputDeviceKind.UNKNOWN }
                .forEach { kind ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selection = kind }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selection == kind,
                            onClick = { selection = kind }
                        )
                        Text(kind.label, color = colors.textPrimary, fontSize = 14.sp)
                    }
                }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (allowForget) {
                    TextButton(onClick = onForget) {
                        Text("Olvidar", color = colors.textSecondary)
                    }
                } else {
                    TextButton(onClick = { onSelect(OutputDeviceKind.UNKNOWN) }) {
                        Text("Omitir", color = colors.textSecondary)
                    }
                }
                Button(
                    onClick = { selection?.let(onSelect) },
                    enabled = selection != null,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Text(if (allowForget) "Guardar" else "Continuar", color = colors.background)
                }
            }
        }
    }
}